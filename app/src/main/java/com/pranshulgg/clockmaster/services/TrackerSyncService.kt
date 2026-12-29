package com.pranshulgg.clockmaster.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pranshulgg.clockmaster.MainActivity
import com.pranshulgg.clockmaster.R
import com.pranshulgg.clockmaster.core.database.UsageSummaryEntity
import com.pranshulgg.clockmaster.core.datastore.TrackerPreferences
import com.pranshulgg.clockmaster.core.native.UsageStatsBridge
import com.pranshulgg.clockmaster.roomDB.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Transparent foreground service that periodically refreshes authorized
 * UsageStats, browser URLs, and notification queues into Room.
 */
class TrackerSyncService : Service() {

    companion object {
        const val CHANNEL_ID = "clockmaster_tracker_sync_channel"
        const val NOTIFICATION_ID = 2001
        const val PREFS_NAME = "tracker_service_prefs"
        const val KEY_ENABLED = "sync_service_enabled"
        const val ACTION_TRIGGER_SYNC = "com.pranshulgg.clockmaster.ACTION_TRIGGER_SYNC"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun setEnabledPref(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
        }

        fun isEnabledPref(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)
        }

        fun start(context: Context) {
            setEnabledPref(context, true)
            val intent = Intent(context, TrackerSyncService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            setEnabledPref(context, false)
            context.stopService(Intent(context, TrackerSyncService::class.java))
        }

        fun triggerSyncIfRunning(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, TrackerSyncService::class.java).apply {
                action = ACTION_TRIGGER_SYNC
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var periodicJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        startPeriodicLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TRIGGER_SYNC) {
            serviceScope.launch { runSyncPass() }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        periodicJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startPeriodicLoop() {
        periodicJob?.cancel()
        periodicJob = serviceScope.launch {
            while (isActive) {
                runSyncPass()
                delay(15 * 60_000L)
            }
        }
    }

    private suspend fun runSyncPass() {
        runCatching {
            val usageBridge = UsageStatsBridge(applicationContext)
            if (usageBridge.hasUsageAccess()) {
                val db = AppDatabase.getDatabase(applicationContext)
                val dao = db.trackerDao()
                val now = System.currentTimeMillis()
                val startOfDay = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
                val raw = usageBridge.getDailyUsageSummary(startOfDay, now)
                val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val entities = raw.mapNotNull { m ->
                    val pkg = m["packageName"]?.toString() ?: return@mapNotNull null
                    val sec = (m["totalUsageSeconds"] as? Number)?.toInt() ?: 0
                    if (sec <= 0) return@mapNotNull null
                    UsageSummaryEntity(
                        id = "${todayKey}_$pkg",
                        dateKey = todayKey,
                        packageName = pkg,
                        displayName = m["displayName"]?.toString() ?: pkg,
                        totalUsageSeconds = sec,
                        sessionCount = (m["sessionCount"] as? Number)?.toInt() ?: 1,
                        isBrowser = (m["isBrowser"] as? Boolean) ?: false,
                        lastUsedEpochMs = (m["lastUsedEpochMs"] as? Number)?.toLong()
                            ?: System.currentTimeMillis()
                    )
                }
                if (entities.isNotEmpty()) {
                    dao.upsertUsageSummaries(entities)
                }
                TrackerPreferences(applicationContext).setLastSyncAtMs(System.currentTimeMillis())
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Personal Tracker Sync",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Transparent background usage & diagnostics sync"
            }
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Personal Tracker active")
            .setContentText("Recording consented app usage & wellbeing stats")
            .setSmallIcon(R.mipmap.ic_launcher_main)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }
}
