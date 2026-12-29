package com.pranshulgg.clockmaster.core.permissions

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.pranshulgg.clockmaster.core.native.ConnectivityTrackerBridge
import com.pranshulgg.clockmaster.core.native.PhoneDataBridge
import com.pranshulgg.clockmaster.core.native.SensorTrackerBridge
import com.pranshulgg.clockmaster.core.native.UsageStatsBridge
import com.pranshulgg.clockmaster.features.tracker.shortform.ShortFormAccessibilityService
import com.pranshulgg.clockmaster.receiver.DeviceWatchAdminReceiver
import com.pranshulgg.clockmaster.services.BrowserUrlAccessibilityService
import com.pranshulgg.clockmaster.services.DeviceWatchNotificationListenerService

data class TrackerPermissionsSnapshot(
    val usageAccess: Boolean = false,
    val notifications: Boolean = false,
    val batteryOptimizationExempt: Boolean = false,
    val browserAccessibility: Boolean = false,
    val shortFormAccessibility: Boolean = false,
    val notificationListener: Boolean = false,
    val vpnPrepared: Boolean = false,
    val activityRecognition: Boolean = false,
    val location: Boolean = false,
    val phoneState: Boolean = false,
    val contacts: Boolean = false,
    val callLog: Boolean = false,
    val sms: Boolean = false,
    val deviceAdminActive: Boolean = false
) {
    val grantedCount: Int
        get() = listOf(
            usageAccess,
            notifications,
            batteryOptimizationExempt,
            browserAccessibility,
            shortFormAccessibility,
            notificationListener,
            vpnPrepared,
            activityRecognition,
            location,
            phoneState,
            contacts,
            callLog,
            sms,
            deviceAdminActive
        ).count { it }

    val totalCount: Int = 14
}

class TrackerPermissionManager(private val context: Context) {

    private val usageBridge = UsageStatsBridge(context)
    private val sensorBridge = SensorTrackerBridge(context)
    private val connectivityBridge = ConnectivityTrackerBridge(context)
    private val phoneDataBridge = PhoneDataBridge(context)

    fun snapshot(): TrackerPermissionsSnapshot {
        val phonePerms = phoneDataBridge.getPermissionStatuses()
        val locationGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val adminComponent = ComponentName(context, DeviceWatchAdminReceiver::class.java)
        val isAdmin = dpm?.isAdminActive(adminComponent) == true

        return TrackerPermissionsSnapshot(
            usageAccess = usageBridge.hasUsageAccess(),
            notifications = usageBridge.hasNotificationPermission(),
            batteryOptimizationExempt = usageBridge.isIgnoringBatteryOptimizations(),
            browserAccessibility = BrowserUrlAccessibilityService.isEnabled(context),
            shortFormAccessibility = ShortFormAccessibilityService.isEnabled(context),
            notificationListener = DeviceWatchNotificationListenerService.isEnabled(context),
            vpnPrepared = VpnService.prepare(context) == null,
            activityRecognition = sensorBridge.hasActivityRecognitionPermission(),
            location = locationGranted,
            phoneState = phonePerms["phoneState"] == true,
            contacts = phonePerms["contacts"] == true,
            callLog = phonePerms["callLog"] == true,
            sms = phonePerms["sms"] == true,
            deviceAdminActive = isAdmin
        )
    }

    fun openUsageAccessSettings() = usageBridge.openUsageAccessSettings()

    fun openBatteryOptimizationSettings() = usageBridge.openAppBatterySettings()

    fun openNotificationSettings() = usageBridge.openNotificationSettings()

    fun openNotificationListenerSettings() =
        DeviceWatchNotificationListenerService.openSettings(context)

    fun openAccessibilitySettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun openAppSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    fun buildDeviceAdminIntent(): Intent {
        val adminComponent = ComponentName(context, DeviceWatchAdminReceiver::class.java)
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enables accidental-uninstall protection for Clock Master."
            )
        }
    }

    fun deactivateDeviceAdmin() {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val adminComponent = ComponentName(context, DeviceWatchAdminReceiver::class.java)
        if (dpm?.isAdminActive(adminComponent) == true) {
            dpm.removeActiveAdmin(adminComponent)
        }
    }

    fun hasNetworkStatsPermission(): Boolean = connectivityBridge.hasUsageAccessPermission()
}
