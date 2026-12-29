package com.pranshulgg.clockmaster.features.tracker

import android.content.Context
import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.pranshulgg.clockmaster.core.data.LegacyTrackerDataMigrator
import com.pranshulgg.clockmaster.core.database.AuditLogEntity
import com.pranshulgg.clockmaster.core.database.BackupSnapshotEntity
import com.pranshulgg.clockmaster.core.database.BrowserVisitEntity
import com.pranshulgg.clockmaster.core.database.DeletionEventEntity
import com.pranshulgg.clockmaster.core.database.InstalledAppEntity
import com.pranshulgg.clockmaster.core.database.UsageSessionEntity
import com.pranshulgg.clockmaster.core.database.UsageSummaryEntity
import com.pranshulgg.clockmaster.core.datastore.TrackerPreferences
import com.pranshulgg.clockmaster.core.native.BatteryBridge
import com.pranshulgg.clockmaster.core.native.ConnectivityTrackerBridge
import com.pranshulgg.clockmaster.core.native.DeviceInfoBridge
import com.pranshulgg.clockmaster.core.native.PhoneDataBridge
import com.pranshulgg.clockmaster.core.native.SensorTrackerBridge
import com.pranshulgg.clockmaster.core.native.UsageStatsBridge
import com.pranshulgg.clockmaster.core.permissions.TrackerPermissionManager
import com.pranshulgg.clockmaster.features.tracker.shortform.ShortFormBridge
import com.pranshulgg.clockmaster.roomDB.AppDatabase
import com.pranshulgg.clockmaster.services.BrowserUrlAccessibilityService
import com.pranshulgg.clockmaster.services.DeviceWatchNotificationListenerService
import com.pranshulgg.clockmaster.services.NetworkApiVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

class TrackerRepository(private val context: Context) {

    private val db = AppDatabase.getDatabase(context)
    private val dao = db.trackerDao()
    val prefs = TrackerPreferences(context)
    val permissionManager = TrackerPermissionManager(context)

    private val usageBridge = UsageStatsBridge(context)
    private val sensorBridge = SensorTrackerBridge(context)
    private val connectivityBridge = ConnectivityTrackerBridge(context)
    private val phoneDataBridge = PhoneDataBridge(context)
    private val shortFormBridge = ShortFormBridge(context)
    private val batteryBridge = BatteryBridge(context)
    private val deviceInfoBridge = DeviceInfoBridge(context)
    private val legacyMigrator = LegacyTrackerDataMigrator(context, dao, prefs)

    val usageSummariesFlow = dao.observeAllUsageSummaries()
    val recentSessionsFlow = dao.observeRecentSessions()
    val browserVisitsFlow = dao.observeBrowserVisits()
    val installedAppsFlow = dao.observeInstalledApps()
    val auditLogsFlow = dao.observeAuditLogs()
    val deletionEventsFlow = dao.observeDeletionEvents()
    val backupSnapshotsFlow = dao.observeBackupSnapshots()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        legacyMigrator.migrateIfNeeded()
        connectivityBridge.registerEventListeners()
        if (sensorBridge.isSignificantMotionAvailable()) {
            sensorBridge.armSignificantMotion()
        }
        syncNow()
    }

    suspend fun syncNow(): String = withContext(Dispatchers.IO) {
        val settings = prefs.state.first()
        if (!settings.monitoringEnabled) {
            return@withContext "Monitoring paused by owner."
        }

        val now = System.currentTimeMillis()
        val todayKey = formatDateKey(now)
        val startOfDay = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        var syncedApps = 0
        if (usageBridge.hasUsageAccess()) {
            val rawUsage = usageBridge.getDailyUsageSummary(startOfDay, now)
            val summaries = rawUsage.mapNotNull { row ->
                val pkg = row["packageName"]?.toString() ?: return@mapNotNull null
                val sec = (row["totalUsageSeconds"] as? Number)?.toInt() ?: 0
                if (sec <= 0) return@mapNotNull null
                UsageSummaryEntity(
                    id = "${todayKey}_$pkg",
                    dateKey = todayKey,
                    packageName = pkg,
                    displayName = row["displayName"]?.toString() ?: pkg,
                    totalUsageSeconds = sec,
                    sessionCount = (row["sessionCount"] as? Number)?.toInt() ?: 1,
                    isBrowser = (row["isBrowser"] as? Boolean) ?: false,
                    lastUsedEpochMs = (row["lastUsedEpochMs"] as? Number)?.toLong() ?: now
                )
            }
            if (summaries.isNotEmpty()) {
                dao.upsertUsageSummaries(summaries)
                syncedApps = summaries.size
            }

            val rawEvents = usageBridge.getUsageEvents(startOfDay, now)
            val sessions = rawEvents.take(120).mapIndexedNotNull { index, row ->
                val pkg = row["packageName"]?.toString() ?: return@mapIndexedNotNull null
                val startMs = (row["startEpochMs"] as? Number)?.toLong()
                    ?: (row["timestampEpochMs"] as? Number)?.toLong()
                    ?: now
                val endMs = (row["endEpochMs"] as? Number)?.toLong() ?: startMs
                val durationSec = ((endMs - startMs) / 1000L).toInt().coerceAtLeast(1)
                UsageSessionEntity(
                    id = "${todayKey}_${pkg}_${startMs}_$index",
                    dateKey = todayKey,
                    packageName = pkg,
                    displayName = row["displayName"]?.toString() ?: pkg,
                    startEpochMs = startMs,
                    endEpochMs = endMs,
                    durationSeconds = durationSec,
                    isBrowser = (row["isBrowser"] as? Boolean) ?: false
                )
            }
            if (sessions.isNotEmpty()) {
                dao.upsertUsageSessions(sessions)
            }
        }

        // App inventory comparison (installed / missing / reinstalled)
        val previousApps = dao.getAllInstalledApps().associateBy { it.packageName }
        val currentRaw = usageBridge.getInstalledAppsInventory()
        val currentMap = currentRaw.mapNotNull { row ->
            val pkg = row["packageName"]?.toString() ?: return@mapNotNull null
            pkg to row
        }.toMap()

        val updatedApps = mutableListOf<InstalledAppEntity>()
        currentMap.forEach { (pkg, row) ->
            val prev = previousApps[pkg]
            val nextStatus = if (prev != null && prev.status == "missing") "reinstalled" else "installed"
            updatedApps.add(
                InstalledAppEntity(
                    packageName = pkg,
                    displayName = row["displayName"]?.toString() ?: pkg,
                    versionName = row["versionName"]?.toString() ?: "",
                    isSystemApp = (row["isSystemApp"] as? Boolean) ?: false,
                    isBrowser = (row["isBrowser"] as? Boolean) ?: false,
                    status = nextStatus,
                    firstSeenEpochMs = prev?.firstSeenEpochMs ?: now,
                    lastSeenEpochMs = now
                )
            )
        }
        previousApps.values.forEach { prev ->
            if (!currentMap.containsKey(prev.packageName) && prev.status != "missing") {
                updatedApps.add(prev.copy(status = "missing", lastSeenEpochMs = now))
                dao.insertDeletionEvent(
                    DeletionEventEntity(
                        id = UUID.randomUUID().toString(),
                        targetType = "appInventory",
                        targetId = prev.packageName,
                        label = "${prev.displayName} (${prev.packageName})",
                        deletedAtEpochMs = now,
                        recoverableUntilEpochMs = now + 30L * 86_400_000L,
                        restored = false
                    )
                )
                dao.insertAuditLog(
                    AuditLogEntity(
                        id = UUID.randomUUID().toString(),
                        title = "App removed from device",
                        detail = "${prev.displayName} is no longer present in installed inventory.",
                        severity = "warning",
                        category = "inventory",
                        createdAtEpochMs = now
                    )
                )
            }
        }
        if (updatedApps.isNotEmpty()) {
            dao.upsertInstalledApps(updatedApps)
        }

        // Consume queued browser URL visits from AccessibilityService
        val queuedUrls = BrowserUrlAccessibilityService.consumeQueuedUrls(context)
        if (queuedUrls.isNotEmpty()) {
            val visits = queuedUrls.mapNotNull { row ->
                val url = row["url"]?.toString() ?: return@mapNotNull null
                val visitedAt = (row["visitedAtMs"] as? Number)?.toLong() ?: now
                val domain = row["domain"]?.toString()?.ifBlank { null }
                    ?: runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                BrowserVisitEntity(
                    id = "${visitedAt}_${url.hashCode()}",
                    dateKey = formatDateKey(visitedAt),
                    browserPackage = row["packageName"]?.toString() ?: "",
                    browserName = row["browserName"]?.toString() ?: "Browser",
                    url = url,
                    domain = domain,
                    visitedAtEpochMs = visitedAt
                )
            }
            if (visits.isNotEmpty()) {
                dao.insertBrowserVisits(visits)
            }
        }

        // Retention enforcement
        val cutoffMs = now - settings.retentionDays.toLong() * 86_400_000L
        val cutoffDateKey = formatDateKey(cutoffMs)
        dao.pruneUsageSummariesBefore(cutoffDateKey)
        dao.pruneUsageSessionsBefore(cutoffDateKey)
        dao.pruneBrowserVisitsBefore(cutoffMs)
        dao.pruneAuditLogsBefore(cutoffMs)

        prefs.setLastSyncAtMs(now)
        syncToFirebase(todayKey, now, syncedApps)
        dao.insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                title = "Diagnostics sync completed",
                detail = "Synced $syncedApps active apps and ${updatedApps.size} inventory records.",
                severity = "info",
                category = "sync",
                createdAtEpochMs = now
            )
        )
        "Synced $syncedApps apps"
    }

    suspend fun captureSensorSnapshot(): Map<String, Any?> = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            sensorBridge.captureSnapshot { map ->
                if (cont.isActive) cont.resume(map)
            }
        }
    }

    fun getAvailableSensors(): List<Map<String, Any>> = sensorBridge.getAvailableSensors()

    fun getSensorHistory(): List<Map<String, Any?>> = sensorBridge.getHistory()

    fun captureConnectivitySnapshot(): Map<String, Any?> = connectivityBridge.captureSnapshot()

    fun getConnectivityHistory(): List<Map<String, Any?>> = connectivityBridge.getHistory()

    fun getVpnRequests(): List<Map<String, Any?>> = NetworkApiVpnService.peekQueuedRequests(context)

    fun clearVpnRequests() {
        NetworkApiVpnService.consumeQueuedRequests(context)
    }

    fun getShortFormSummary(): Map<String, Any?> = shortFormBridge.getSummary()

    fun saveShortFormPolicy(raw: Map<String, Any?>): Map<String, Any?> =
        shortFormBridge.savePolicy(raw)

    fun grantShortFormOverride(minutes: Int = 5): Long =
        shortFormBridge.grantTemporaryOverride(minutes)

    fun getDeviceInfo(): Map<String, Any> = deviceInfoBridge.getDeviceInfo()

    fun getBatteryInfo(): Map<String, Any?> = batteryBridge.getBatteryInfo()

    fun getRecentNotifications(): List<Map<String, Any?>> =
        DeviceWatchNotificationListenerService.peekPending(context)

    fun getPhoneDataSummary(): Map<String, Any> = mapOf(
        "simCount" to if (phoneDataBridge.hasPhoneStatePermission()) {
            runCatching { phoneDataBridge.getSimDetails().size }.getOrDefault(0)
        } else 0,
        "contactsCount" to if (phoneDataBridge.hasContactsPermission()) {
            runCatching { phoneDataBridge.getContacts().size }.getOrDefault(0)
        } else 0,
        "callLogsCount" to if (phoneDataBridge.hasCallLogPermission()) {
            runCatching { phoneDataBridge.getCallLogs(100).size }.getOrDefault(0)
        } else 0,
        "smsCount" to if (phoneDataBridge.hasSmsPermission()) {
            runCatching { phoneDataBridge.getSmsMessages(100).size }.getOrDefault(0)
        } else 0
    )

    suspend fun createBackupSnapshot(): BackupSnapshotEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val exportJson = buildExportJson(days = 30)
        val bytes = exportJson.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }.take(16)
        val snapshot = BackupSnapshotEntity(
            id = UUID.randomUUID().toString(),
            label = "Backup ${SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(now))}",
            status = "verified",
            recordCount = dao.getUsageSummariesSince(formatDateKey(now - 30L * 86_400_000L)).size,
            sizeBytes = bytes.size.toLong(),
            checksum = digest,
            createdAtEpochMs = now
        )
        dao.insertBackupSnapshot(snapshot)
        dao.insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                title = "Backup snapshot created",
                detail = "${snapshot.label} (${snapshot.recordCount} records, sha256:${snapshot.checksum})",
                severity = "info",
                category = "backup",
                createdAtEpochMs = now
            )
        )
        snapshot
    }

    suspend fun buildExportJson(days: Int): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cutoffKey = formatDateKey(now - (days - 1).coerceAtLeast(0).toLong() * 86_400_000L)
        val rows = dao.getUsageSummariesSince(cutoffKey)
        val arr = JSONArray()
        rows.forEach { row ->
            arr.put(
                JSONObject().apply {
                    put("dateKey", row.dateKey)
                    put("packageName", row.packageName)
                    put("displayName", row.displayName)
                    put("totalUsageSeconds", row.totalUsageSeconds)
                    put("sessionCount", row.sessionCount)
                    put("isBrowser", row.isBrowser)
                }
            )
        }
        JSONObject().apply {
            put("periodDays", days)
            put("generatedAtEpochMs", now)
            put("apps", arr)
        }.toString(2)
    }

    suspend fun restoreDeletionEvent(id: String) = withContext(Dispatchers.IO) {
        dao.markDeletionRestored(id)
        dao.insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                title = "Deletion record restored",
                detail = "Marked deletion event $id as restored.",
                severity = "info",
                category = "protection",
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun logAudit(title: String, detail: String, severity: String = "info", category: String = "system") {
        withContext(Dispatchers.IO) {
            dao.insertAuditLog(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    detail = detail,
                    severity = severity,
                    category = category,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun syncToFirebase(todayKey: String, nowMs: Long, syncedApps: Int) {
        runCatching {
            val auth = FirebaseAuth.getInstance()
            val user = auth.currentUser
            if (user == null) {
                auth.signInAnonymously()
                return
            }
            val uid = user.uid
            val deviceId = deviceInfoBridge.getStableDeviceId()
            val info = deviceInfoBridge.getDeviceInfo()
            val db = FirebaseFirestore.getInstance()
            db.collection("users").document(uid)
                .collection("devices").document(deviceId)
                .set(
                    mapOf(
                        "deviceId" to deviceId,
                        "model" to (info["model"] ?: android.os.Build.MODEL),
                        "manufacturer" to (info["manufacturer"] ?: android.os.Build.MANUFACTURER),
                        "todayKey" to todayKey,
                        "syncedAppsCount" to syncedApps,
                        "lastSyncAtMs" to nowMs,
                        "lastSyncAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
        }
    }

    fun isNetworkAvailable(): Boolean = usageBridge.isNetworkAvailable()

    fun formatDateKey(epochMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
}
