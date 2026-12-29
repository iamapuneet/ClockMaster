package com.pranshulgg.clockmaster.features.tracker

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pranshulgg.clockmaster.core.database.AuditLogEntity
import com.pranshulgg.clockmaster.core.database.BackupSnapshotEntity
import com.pranshulgg.clockmaster.core.database.BrowserVisitEntity
import com.pranshulgg.clockmaster.core.database.DeletionEventEntity
import com.pranshulgg.clockmaster.core.database.InstalledAppEntity
import com.pranshulgg.clockmaster.core.database.UsageSessionEntity
import com.pranshulgg.clockmaster.core.database.UsageSummaryEntity
import com.pranshulgg.clockmaster.core.datastore.TrackerSettingsState
import com.pranshulgg.clockmaster.core.permissions.OemBatteryGuidance
import com.pranshulgg.clockmaster.core.permissions.OemBatteryGuidanceProvider
import com.pranshulgg.clockmaster.core.permissions.TrackerPermissionsSnapshot
import com.pranshulgg.clockmaster.services.NetworkApiVpnService
import com.pranshulgg.clockmaster.services.TrackerSyncService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrackerUiState(
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val isOnline: Boolean = true,
    val syncServiceRunning: Boolean = false,
    val vpnRunning: Boolean = false,
    val settings: TrackerSettingsState = TrackerSettingsState(),
    val permissions: TrackerPermissionsSnapshot = TrackerPermissionsSnapshot(),
    val oemGuidance: OemBatteryGuidance = OemBatteryGuidanceProvider.forCurrentDevice(),
    val usageSummaries: List<UsageSummaryEntity> = emptyList(),
    val recentSessions: List<UsageSessionEntity> = emptyList(),
    val browserVisits: List<BrowserVisitEntity> = emptyList(),
    val installedApps: List<InstalledAppEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val deletionEvents: List<DeletionEventEntity> = emptyList(),
    val backupSnapshots: List<BackupSnapshotEntity> = emptyList(),
    val deviceInfo: Map<String, Any> = emptyMap(),
    val batteryInfo: Map<String, Any?> = emptyMap(),
    val sensorSnapshot: Map<String, Any?> = emptyMap(),
    val availableSensors: List<Map<String, Any>> = emptyList(),
    val sensorHistory: List<Map<String, Any?>> = emptyList(),
    val connectivitySnapshot: Map<String, Any?> = emptyMap(),
    val connectivityHistory: List<Map<String, Any?>> = emptyList(),
    val vpnRequests: List<Map<String, Any?>> = emptyList(),
    val shortFormSummary: Map<String, Any?> = emptyMap(),
    val notifications: List<Map<String, Any?>> = emptyList(),
    val phoneDataSummary: Map<String, Any> = emptyMap()
)

class TrackerViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = TrackerRepository(application.applicationContext)
    val permissionManager = repo.permissionManager

    private val _liveHardware = MutableStateFlow(LiveHardwareState())
    private val _busyAndStatus = MutableStateFlow(BusyState())

    private data class LiveHardwareState(
        val isOnline: Boolean = true,
        val syncServiceRunning: Boolean = false,
        val vpnRunning: Boolean = false,
        val permissions: TrackerPermissionsSnapshot = TrackerPermissionsSnapshot(),
        val deviceInfo: Map<String, Any> = emptyMap(),
        val batteryInfo: Map<String, Any?> = emptyMap(),
        val sensorSnapshot: Map<String, Any?> = emptyMap(),
        val availableSensors: List<Map<String, Any>> = emptyList(),
        val sensorHistory: List<Map<String, Any?>> = emptyList(),
        val connectivitySnapshot: Map<String, Any?> = emptyMap(),
        val connectivityHistory: List<Map<String, Any?>> = emptyList(),
        val vpnRequests: List<Map<String, Any?>> = emptyList(),
        val shortFormSummary: Map<String, Any?> = emptyMap(),
        val notifications: List<Map<String, Any?>> = emptyList(),
        val phoneDataSummary: Map<String, Any> = emptyMap()
    )

    private data class BusyState(
        val isBusy: Boolean = false,
        val statusMessage: String? = null
    )

    private val roomListsFlow = combine(
        repo.usageSummariesFlow,
        repo.recentSessionsFlow,
        repo.browserVisitsFlow,
        repo.installedAppsFlow,
        repo.auditLogsFlow
    ) { summaries, sessions, visits, apps, logs ->
        RoomSlice1(summaries, sessions, visits, apps, logs)
    }

    private data class RoomSlice1(
        val summaries: List<UsageSummaryEntity>,
        val sessions: List<UsageSessionEntity>,
        val visits: List<BrowserVisitEntity>,
        val apps: List<InstalledAppEntity>,
        val logs: List<AuditLogEntity>
    )

    private val roomLists2Flow = combine(
        repo.deletionEventsFlow,
        repo.backupSnapshotsFlow,
        repo.prefs.state
    ) { deletions, backups, settings ->
        Triple(deletions, backups, settings)
    }

    val uiState: StateFlow<TrackerUiState> = combine(
        roomListsFlow,
        roomLists2Flow,
        _liveHardware.asStateFlow(),
        _busyAndStatus.asStateFlow()
    ) { s1, s2, hw, busy ->
        TrackerUiState(
            isBusy = busy.isBusy,
            statusMessage = busy.statusMessage,
            isOnline = hw.isOnline,
            syncServiceRunning = hw.syncServiceRunning,
            vpnRunning = hw.vpnRunning,
            settings = s2.third,
            permissions = hw.permissions,
            usageSummaries = s1.summaries,
            recentSessions = s1.sessions,
            browserVisits = s1.visits,
            installedApps = s1.apps,
            auditLogs = s1.logs,
            deletionEvents = s2.first,
            backupSnapshots = s2.second,
            deviceInfo = hw.deviceInfo,
            batteryInfo = hw.batteryInfo,
            sensorSnapshot = hw.sensorSnapshot,
            availableSensors = hw.availableSensors,
            sensorHistory = hw.sensorHistory,
            connectivitySnapshot = hw.connectivitySnapshot,
            connectivityHistory = hw.connectivityHistory,
            vpnRequests = hw.vpnRequests,
            shortFormSummary = hw.shortFormSummary,
            notifications = hw.notifications,
            phoneDataSummary = hw.phoneDataSummary
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TrackerUiState()
    )

    init {
        viewModelScope.launch {
            runCatching { repo.initialize() }
            refreshHardware()
        }
    }

    fun refreshHardware() {
        viewModelScope.launch {
            runCatching {
                val perms = permissionManager.snapshot()
                val sensorSnap = runCatching { repo.captureSensorSnapshot() }.getOrDefault(emptyMap())
                _liveHardware.value = LiveHardwareState(
                    isOnline = runCatching { repo.isNetworkAvailable() }.getOrDefault(true),
                    syncServiceRunning = TrackerSyncService.isRunning,
                    vpnRunning = NetworkApiVpnService.isRunning,
                    permissions = perms,
                    deviceInfo = runCatching { repo.getDeviceInfo() }.getOrDefault(emptyMap()),
                    batteryInfo = runCatching { repo.getBatteryInfo() }.getOrDefault(emptyMap()),
                    sensorSnapshot = sensorSnap,
                    availableSensors = runCatching { repo.getAvailableSensors() }.getOrDefault(emptyList()),
                    sensorHistory = runCatching { repo.getSensorHistory() }.getOrDefault(emptyList()),
                    connectivitySnapshot = runCatching { repo.captureConnectivitySnapshot() }.getOrDefault(emptyMap()),
                    connectivityHistory = runCatching { repo.getConnectivityHistory() }.getOrDefault(emptyList()),
                    vpnRequests = runCatching { repo.getVpnRequests() }.getOrDefault(emptyList()),
                    shortFormSummary = runCatching { repo.getShortFormSummary() }.getOrDefault(emptyMap()),
                    notifications = runCatching { repo.getRecentNotifications() }.getOrDefault(emptyList()),
                    phoneDataSummary = runCatching { repo.getPhoneDataSummary() }.getOrDefault(emptyMap())
                )
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _busyAndStatus.value = BusyState(isBusy = true)
            val msg = runCatching { repo.syncNow() }.getOrElse { it.message ?: "Sync failed" }
            refreshHardware()
            _busyAndStatus.value = BusyState(isBusy = false, statusMessage = msg)
        }
    }

    fun clearStatusMessage() {
        _busyAndStatus.value = _busyAndStatus.value.copy(statusMessage = null)
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.prefs.setMonitoringEnabled(enabled)
            repo.logAudit(
                title = if (enabled) "Monitoring resumed" else "Monitoring paused",
                detail = if (enabled) "Owner enabled diagnostics tracking." else "Owner paused diagnostics tracking.",
                category = "privacy"
            )
        }
    }

    fun setRetentionDays(days: Int) {
        viewModelScope.launch {
            repo.prefs.setRetentionDays(days)
            repo.logAudit("Retention updated", "Retention window set to $days days.", category = "privacy")
        }
    }

    fun setWifiOnlySync(wifiOnly: Boolean) {
        viewModelScope.launch { repo.prefs.setWifiOnlySync(wifiOnly) }
    }

    fun setAutoBackup(enabled: Boolean) {
        viewModelScope.launch { repo.prefs.setAutoBackup(enabled) }
    }

    fun setDriveConnection(connected: Boolean, email: String?) {
        viewModelScope.launch {
            repo.prefs.setDriveConnection(connected, email)
            repo.logAudit(
                title = if (connected) "Backup account linked" else "Backup account disconnected",
                detail = email ?: "Local backup mode",
                category = "backup"
            )
        }
    }

    fun createBackupSnapshot() {
        viewModelScope.launch {
            _busyAndStatus.value = BusyState(isBusy = true)
            val snap = repo.createBackupSnapshot()
            _busyAndStatus.value = BusyState(isBusy = false, statusMessage = "Created ${snap.label}")
        }
    }

    fun restoreDeletionEvent(id: String) {
        viewModelScope.launch {
            repo.restoreDeletionEvent(id)
            _busyAndStatus.value = BusyState(statusMessage = "Restored record")
        }
    }

    fun saveShortFormPolicy(raw: Map<String, Any?>) {
        repo.saveShortFormPolicy(raw)
        refreshHardware()
        _busyAndStatus.value = BusyState(statusMessage = "Short-form policy saved")
    }

    fun grantShortFormOverride(minutes: Int = 5) {
        repo.grantShortFormOverride(minutes)
        refreshHardware()
        _busyAndStatus.value = BusyState(statusMessage = "Granted ${minutes}m temporary override")
    }

    fun toggleBackgroundSyncService(enable: Boolean) {
        val ctx = getApplication<Application>().applicationContext
        if (enable) TrackerSyncService.start(ctx) else TrackerSyncService.stop(ctx)
        refreshHardware()
    }

    fun prepareVpnIntent(): Intent? {
        val ctx = getApplication<Application>().applicationContext
        return VpnService.prepare(ctx)
    }

    fun toggleVpnMonitor(enable: Boolean) {
        val ctx = getApplication<Application>().applicationContext
        if (enable) NetworkApiVpnService.start(ctx) else NetworkApiVpnService.stop(ctx)
        refreshHardware()
    }

    fun clearVpnRequests() {
        repo.clearVpnRequests()
        refreshHardware()
    }

    suspend fun buildExportJson(days: Int): String = repo.buildExportJson(days)
}
