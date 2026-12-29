package com.pranshulgg.clockmaster.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.notification.NotificationListenerService
import com.pranshulgg.clockmaster.services.DeviceWatchNotificationListenerService
import com.pranshulgg.clockmaster.services.NetworkApiVpnService
import com.pranshulgg.clockmaster.services.TrackerSyncService

/**
 * Restarts enabled tracker background services after device reboot or app update.
 */
class TrackerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val shouldRestart = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"

        if (!shouldRestart) return

        if (TrackerSyncService.isEnabledPref(context)) {
            runCatching { TrackerSyncService.start(context) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                DeviceWatchNotificationListenerService.isEnabled(context)
            ) {
                runCatching {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, DeviceWatchNotificationListenerService::class.java)
                    )
                }
            }
        }

        if (NetworkApiVpnService.isEnabledPref(context)) {
            runCatching {
                if (VpnService.prepare(context) == null) {
                    NetworkApiVpnService.start(context)
                }
            }
        }
    }
}
