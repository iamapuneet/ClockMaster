package com.pranshulgg.clockmaster.core.native

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import java.io.ByteArrayOutputStream

/**
 * Consent-based bridge over Android's official UsageStatsManager and PackageManager APIs.
 *
 * Strictly limited to:
 * - Checking and opening the system Usage Access settings screen
 * - Returning aggregated app usage duration summaries and foreground session events
 * - Returning authorized package inventory metadata for missing/reinstalled comparison
 * - Returning installed app icon PNG bytes for UI display
 *
 * Does NOT read screen content, messages, browsing URLs, or block user uninstalls.
 */
class UsageStatsBridge(private val context: Context) {

    private val knownBrowserPackages = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "org.mozilla.focus",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.brave.browser",
        "com.duckduckgo.mobile.android",
        "com.vivaldi.browser",
        "com.UCMobile.intl",
        "com.android.browser"
    )

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false

        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }

        if (mode == AppOpsManager.MODE_ALLOWED) {
            return true
        }

        // Some OEM skins report MODE_DEFAULT even when Usage Access works.
        if (mode == AppOpsManager.MODE_DEFAULT) {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = manager?.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - 60_000L * 60L,
                now
            )
            return !stats.isNullOrEmpty()
        }
        return false
    }

    fun openUsageAccessSettings(): Boolean {
        return try {
            val packageIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (packageIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(packageIntent)
            } else {
                val fallbackIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasNotificationPermission(): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val enabled = nm?.areNotificationsEnabled() ?: true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            return granted && enabled
        }
        return enabled
    }

    fun hasOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } else {
            true
        }
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    fun getPermissionStatuses(): Map<String, Any> {
        return mapOf(
            "usageAccess" to hasUsageAccess(),
            "notifications" to hasNotificationPermission(),
            "overlay" to hasOverlayPermission(),
            "batteryOptimizationExempt" to isIgnoringBatteryOptimizations(),
            "networkAvailable" to isNetworkAvailable(),
            "sdkInt" to Build.VERSION.SDK_INT,
            "packageName" to context.packageName
        )
    }

    fun openNotificationSettings(): Boolean {
        return try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openOverlaySettings(): Boolean {
        return try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openAppBatterySettings(): Boolean {
        return try {
            val batteryIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                null
            }
            if (batteryIntent != null && batteryIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(batteryIntent)
            } else {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getDailyUsageSummary(startTimeMs: Long, endTimeMs: Long): List<Map<String, Any>> {
        if (!hasUsageAccess()) {
            throw SecurityException("Usage Access permission has not been granted.")
        }

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as? UsageStatsManager
            ?: throw IllegalStateException("UsageStatsManager is unavailable on this device.")

        val pm = context.packageManager
        val statsMap = usageStatsManager.queryAndAggregateUsageStats(startTimeMs, endTimeMs)
        val browserPackages = getResolvedBrowserPackages(pm)

        return statsMap.values
            .filter { it.totalTimeInForeground >= 1000L }
            .sortedByDescending { it.totalTimeInForeground }
            .map { stat ->
                val pkg = stat.packageName
                val appLabel = getAppLabel(pm, pkg)
                val isBrowser = browserPackages.contains(pkg)
                mapOf(
                    "packageName" to pkg,
                    "displayName" to appLabel,
                    "totalUsageSeconds" to (stat.totalTimeInForeground / 1000L),
                    "firstTimeStamp" to stat.firstTimeStamp,
                    "lastTimeStamp" to stat.lastTimeStamp,
                    "lastTimeUsed" to stat.lastTimeUsed,
                    "isBrowser" to isBrowser,
                    "source" to "android_usage_stats"
                )
            }
    }

    fun getUsageEvents(startTimeMs: Long, endTimeMs: Long): List<Map<String, Any>> {
        if (!hasUsageAccess()) {
            throw SecurityException("Usage Access permission has not been granted.")
        }

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE)
            as? UsageStatsManager
            ?: throw IllegalStateException("UsageStatsManager is unavailable on this device.")

        val pm = context.packageManager
        val browserPackages = getResolvedBrowserPackages(pm)
        val events = usageStatsManager.queryEvents(startTimeMs, endTimeMs)
        val event = UsageEvents.Event()

        val activeStarts = mutableMapOf<String, Long>()
        val sessions = mutableListOf<Map<String, Any>>()

        val resumeType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_FOREGROUND
        }

        val pauseType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_PAUSED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_BACKGROUND
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp

            when (event.eventType) {
                resumeType -> {
                    activeStarts[pkg] = ts
                }
                pauseType -> {
                    val start = activeStarts.remove(pkg) ?: continue
                    val durationSec = ((ts - start) / 1000L).coerceAtLeast(0L)
                    if (durationSec >= 1L) {
                        sessions.add(
                            mapOf(
                                "eventId" to "${pkg}_${start}_${ts}",
                                "packageName" to pkg,
                                "displayName" to getAppLabel(pm, pkg),
                                "startTimeMs" to start,
                                "endTimeMs" to ts,
                                "durationSeconds" to durationSec,
                                "isBrowser" to browserPackages.contains(pkg),
                                "source" to "android_usage_events"
                            )
                        )
                    }
                }
            }
        }

        return sessions.sortedByDescending { it["endTimeMs"] as Long }.take(250)
    }

    /**
     * Returns authorized visible package inventory using PackageManager.
     * Subject to Android 11+ package visibility rules declared in AndroidManifest <queries>.
     */
    fun getInstalledAppsInventory(): List<Map<String, Any>> {
        val pm = context.packageManager
        val browserPackages = getResolvedBrowserPackages(pm)
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val uniquePackages = resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
        return uniquePackages.mapNotNull { pkg ->
            try {
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                val appInfo = pkgInfo.applicationInfo
                val isSystemApp = appInfo != null &&
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

                mapOf(
                    "packageName" to pkg,
                    "displayName" to getAppLabel(pm, pkg),
                    "versionName" to (pkgInfo.versionName ?: "1.0"),
                    "isSystemApp" to isSystemApp,
                    "isBrowser" to browserPackages.contains(pkg),
                    "firstInstallTimeMs" to pkgInfo.firstInstallTime,
                    "lastUpdateTimeMs" to pkgInfo.lastUpdateTime
                )
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }.sortedBy { (it["displayName"] as String).lowercase() }
    }

    fun getAppIconBytes(packageName: String): ByteArray? {
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = drawableToBitmap(drawable, 96)
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, stream)
            stream.toByteArray()
        } catch (_: Exception) {
            null
        }
    }

    private fun getAppLabel(pm: PackageManager, packageName: String): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private fun getResolvedBrowserPackages(pm: PackageManager): Set<String> {
        val result = knownBrowserPackages.toMutableSet()
        try {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    browserIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(browserIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolved.mapNotNullTo(result) { it.activityInfo?.packageName }
        } catch (_: Exception) {
            // Fall back to known browser package list.
        }
        return result
    }

    private fun drawableToBitmap(drawable: Drawable, maxSize: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, maxSize, maxSize, true)
        }
        val bitmap = Bitmap.createBitmap(maxSize, maxSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}

