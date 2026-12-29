package com.pranshulgg.clockmaster.core.native

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.security.MessageDigest

/**
 * Provides documented public Android device and system UI metadata.
 * Uses Settings.Secure.ANDROID_ID (app-signing-key scoped) hashed with SHA-256
 * so the same physical device maps to the same deviceId across uninstall/reinstall.
 */
class DeviceInfoBridge(private val context: Context) {

    @SuppressLint("HardwareIds")
    fun getStableDeviceId(): String {
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Exception) {
            null
        }
        val seed = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            "android_id:$androidId"
        } else {
            "hw:${Build.MANUFACTURER}:${Build.BRAND}:${Build.MODEL}:${Build.DEVICE}:${Build.BOARD}:${Build.HARDWARE}"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "dev_${hex.substring(0, 12)}"
    }

    fun getDeviceInfo(): Map<String, Any> {
        val resources = context.resources
        val displayMetrics = resources.displayMetrics
        val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isDarkMode = uiMode == Configuration.UI_MODE_NIGHT_YES
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isIgnoringBatteryOptimizations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } else {
            true
        }

        return mapOf(
            "stableDeviceId" to getStableDeviceId(),
            "manufacturer" to Build.MANUFACTURER,
            "brand" to Build.BRAND,
            "model" to Build.MODEL,
            "device" to Build.DEVICE,
            "product" to Build.PRODUCT,
            "androidVersion" to Build.VERSION.RELEASE,
            "sdk" to Build.VERSION.SDK_INT,
            "isDarkMode" to isDarkMode,
            "dynamicColorSupported" to (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S),
            "density" to displayMetrics.density.toDouble(),
            "screenWidthPx" to displayMetrics.widthPixels,
            "screenHeightPx" to displayMetrics.heightPixels,
            "isIgnoringBatteryOptimizations" to isIgnoringBatteryOptimizations,
            "isInteractive" to (powerManager?.isInteractive ?: true),
            "packageName" to context.packageName
        )
    }
}

