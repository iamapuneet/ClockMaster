package com.pranshulgg.clockmaster.core.permissions

import android.os.Build

data class OemBatteryGuidance(
    val oemName: String,
    val steps: List<String>
)

object OemBatteryGuidanceProvider {
    fun forCurrentDevice(): OemBatteryGuidance {
        val m = Build.MANUFACTURER.lowercase()
        val b = Build.BRAND.lowercase()
        return when {
            m.contains("samsung") || b.contains("samsung") -> OemBatteryGuidance(
                oemName = "Samsung One UI",
                steps = listOf(
                    "Open Battery > Background usage limits.",
                    "Add Clock Master to 'Never auto sleeping apps'.",
                    "Set App battery usage to 'Unrestricted'."
                )
            )
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> OemBatteryGuidance(
                oemName = "Xiaomi / HyperOS / MIUI",
                steps = listOf(
                    "Enable Autostart in App Info > Autostart.",
                    "Set Battery saver to 'No restrictions'.",
                    "Lock Clock Master in Recents if needed."
                )
            )
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> OemBatteryGuidance(
                oemName = "ColorOS / OxygenOS / Realme UI",
                steps = listOf(
                    "Open App Info > Battery usage.",
                    "Enable 'Allow background activity' and 'Allow auto launch'."
                )
            )
            m.contains("vivo") || m.contains("iqoo") -> OemBatteryGuidance(
                oemName = "Funtouch OS / OriginOS",
                steps = listOf(
                    "Open Settings > Battery > Background power consumption.",
                    "Select Clock Master and allow High background power usage."
                )
            )
            else -> OemBatteryGuidance(
                oemName = "Android Standard",
                steps = listOf(
                    "Open App Info > App battery usage.",
                    "Select 'Unrestricted' so background sync & alarms stay reliable."
                )
            )
        }
    }
}
