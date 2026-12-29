package com.pranshulgg.clockmaster.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * Official Android DeviceAdmin / DeviceOwner receiver.
 *
 * - On standard devices: user explicitly activates Device Admin for accidental-uninstall guard.
 * - On self-managed / enterprise devices provisioned via ADB:
 *   `adb shell dpm set-device-owner com.devicewatch.device_watch/.DeviceWatchAdminReceiver`
 *   unlocks official `DevicePolicyManager.setUninstallBlocked(...)`.
 *
 * Never hides itself or traps the user.
 */
class DeviceWatchAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(
            context,
            "DeviceWatch protection enabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(
            context,
            "DeviceWatch protection disabled",
            Toast.LENGTH_SHORT
        ).show()
    }
}

