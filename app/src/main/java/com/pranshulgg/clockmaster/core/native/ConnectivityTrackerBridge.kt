package com.pranshulgg.clockmaster.core.native

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.util.Calendar

class ConnectivityTrackerBridge(private val context: Context) {

    companion object {
        private const val PREF_NAME = "dw_connectivity_tracker_prefs"
        private const val KEY_HISTORY = "connectivity_history_json"
        private const val MAX_HISTORY = 80
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private var receiverRegistered = false

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val devName = safeBtName(intent)
                    appendEvent("Bluetooth", "Connected: $devName")
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val devName = safeBtName(intent)
                    appendEvent("Bluetooth", "Disconnected: $devName")
                }
                "android.hardware.usb.action.USB_STATE" -> {
                    val connected = intent.getBooleanExtra("connected", false)
                    val mtp = intent.getBooleanExtra("mtp", false)
                    val ptp = intent.getBooleanExtra("ptp", false)
                    val rndis = intent.getBooleanExtra("rndis", false)
                    val mode = when {
                        !connected -> "USB Disconnected"
                        mtp -> "USB Data (MTP)"
                        ptp -> "USB Photo (PTP)"
                        rndis -> "USB Tethering"
                        else -> "USB Charging"
                    }
                    appendEvent("USB", mode)
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    appendEvent("USB OTG", "OTG device attached")
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    appendEvent("USB OTG", "OTG device detached")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeBtName(intent: Intent): String {
        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        return if (hasBluetoothPermission()) {
            device?.name ?: device?.address ?: "Device"
        } else {
            device?.address ?: "Device"
        }
    }

    fun registerEventListeners() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction("android.hardware.usb.action.USB_STATE")
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(eventReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(eventReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
        }
    }

    fun hasBluetoothPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasUsageAccessPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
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
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun captureSnapshot(): Map<String, Any?> {
        return mapOf(
            "timestampMs" to System.currentTimeMillis(),
            "wifi" to getWifiInfo(),
            "bluetooth" to getBluetoothInfo(),
            "usb" to getUsbInfo(),
            "dataUsage" to getDataUsageInfo(),
            "hasBluetoothPermission" to hasBluetoothPermission(),
            "hasLocationPermission" to hasLocationPermission()
        )
    }

    @Suppress("DEPRECATION")
    private fun getDataUsageInfo(): Map<String, Any?> {
        val now = System.currentTimeMillis()
        val hasUsageAccess = hasUsageAccessPermission()

        val connMgr = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeCaps = connMgr?.activeNetwork?.let { connMgr.getNetworkCapabilities(it) }
        val activeTransport = when {
            activeCaps == null -> "Offline"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        }

        // Since boot via TrafficStats (works without Usage Access)
        val bootMobileRx = TrafficStats.getMobileRxBytes().let { if (it < 0) 0L else it }
        val bootMobileTx = TrafficStats.getMobileTxBytes().let { if (it < 0) 0L else it }
        val bootTotalRx = TrafficStats.getTotalRxBytes().let { if (it < 0) 0L else it }
        val bootTotalTx = TrafficStats.getTotalTxBytes().let { if (it < 0) 0L else it }
        val bootWifiRx = (bootTotalRx - bootMobileRx).coerceAtLeast(0L)
        val bootWifiTx = (bootTotalTx - bootMobileTx).coerceAtLeast(0L)

        val sinceBoot = buildPeriodMap(
            mobileRx = bootMobileRx,
            mobileTx = bootMobileTx,
            wifiRx = bootWifiRx,
            wifiTx = bootWifiTx
        )

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfToday = cal.timeInMillis
        val sevenDaysAgo = now - 7L * 24L * 60L * 60L * 1000L
        val thirtyDaysAgo = now - 30L * 24L * 60L * 60L * 1000L

        var today = emptyPeriodMap()
        var last7Days = emptyPeriodMap()
        var last30Days = emptyPeriodMap()
        var topApps = emptyList<Map<String, Any?>>()

        if (hasUsageAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            if (nsm != null) {
                today = queryDevicePeriodUsage(nsm, startOfToday, now)
                last7Days = queryDevicePeriodUsage(nsm, sevenDaysAgo, now)
                last30Days = queryDevicePeriodUsage(nsm, thirtyDaysAgo, now)
                topApps = queryTopAppsToday(nsm, startOfToday, now)
            }
        }

        return mapOf(
            "hasUsageAccess" to hasUsageAccess,
            "activeTransport" to activeTransport,
            "today" to today,
            "last7Days" to last7Days,
            "last30Days" to last30Days,
            "sinceBoot" to sinceBoot,
            "topApps" to topApps
        )
    }

    @Suppress("DEPRECATION")
    private fun queryDevicePeriodUsage(
        nsm: NetworkStatsManager,
        startMs: Long,
        endMs: Long
    ): Map<String, Any?> {
        var mobileRx = 0L
        var mobileTx = 0L
        var wifiRx = 0L
        var wifiTx = 0L

        try {
            val mob = nsm.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, startMs, endMs)
            mobileRx = mob.rxBytes.coerceAtLeast(0L)
            mobileTx = mob.txBytes.coerceAtLeast(0L)
        } catch (_: Exception) {
        }

        try {
            val wifi = nsm.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, null, startMs, endMs)
            wifiRx = wifi.rxBytes.coerceAtLeast(0L)
            wifiTx = wifi.txBytes.coerceAtLeast(0L)
        } catch (_: Exception) {
        }

        return buildPeriodMap(mobileRx, mobileTx, wifiRx, wifiTx)
    }

    @Suppress("DEPRECATION")
    private fun queryTopAppsToday(
        nsm: NetworkStatsManager,
        startMs: Long,
        endMs: Long
    ): List<Map<String, Any?>> {
        val mobileMap = HashMap<Int, Long>()
        val wifiMap = HashMap<Int, Long>()

        fun accumulate(type: Int, target: HashMap<Int, Long>) {
            var stats: NetworkStats? = null
            try {
                stats = nsm.querySummary(type, null, startMs, endMs)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val uid = bucket.uid
                    if (uid < 0) continue
                    val bytes = (bucket.rxBytes + bucket.txBytes).coerceAtLeast(0L)
                    if (bytes > 0L) {
                        target[uid] = (target[uid] ?: 0L) + bytes
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    stats?.close()
                } catch (_: Exception) {
                }
            }
        }

        accumulate(ConnectivityManager.TYPE_MOBILE, mobileMap)
        accumulate(ConnectivityManager.TYPE_WIFI, wifiMap)

        val allUids = (mobileMap.keys + wifiMap.keys).toSet()
        val pm = context.packageManager
        val entries = mutableListOf<Map<String, Any?>>()

        for (uid in allUids) {
            val mBytes = mobileMap[uid] ?: 0L
            val wBytes = wifiMap[uid] ?: 0L
            val total = mBytes + wBytes
            if (total <= 0L) continue

            val pkgs = pm.getPackagesForUid(uid)
            val pkg = pkgs?.firstOrNull() ?: "uid:$uid"
            val label = try {
                if (pkgs != null && pkgs.isNotEmpty()) {
                    val appInfo = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } else {
                    "System ($uid)"
                }
            } catch (_: Exception) {
                pkg
            }

            entries.add(
                mapOf(
                    "uid" to uid,
                    "packageName" to pkg,
                    "appName" to label,
                    "mobileBytes" to mBytes,
                    "wifiBytes" to wBytes,
                    "totalBytes" to total
                )
            )
        }

        entries.sortByDescending { (it["totalBytes"] as? Long) ?: 0L }
        return entries.take(15)
    }

    private fun buildPeriodMap(
        mobileRx: Long,
        mobileTx: Long,
        wifiRx: Long,
        wifiTx: Long
    ): Map<String, Any?> {
        val mobileTotal = mobileRx + mobileTx
        val wifiTotal = wifiRx + wifiTx
        return mapOf(
            "mobile" to mapOf(
                "rxBytes" to mobileRx,
                "txBytes" to mobileTx,
                "totalBytes" to mobileTotal
            ),
            "wifi" to mapOf(
                "rxBytes" to wifiRx,
                "txBytes" to wifiTx,
                "totalBytes" to wifiTotal
            ),
            "totalBytes" to (mobileTotal + wifiTotal)
        )
    }

    private fun emptyPeriodMap(): Map<String, Any?> = buildPeriodMap(0L, 0L, 0L, 0L)

    @Suppress("DEPRECATION")
    private fun getWifiInfo(): Map<String, Any?> {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val connMgr = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val enabled = wifiMgr?.isWifiEnabled ?: false
        val activeNetwork = connMgr?.activeNetwork
        val caps = if (activeNetwork != null) connMgr.getNetworkCapabilities(activeNetwork) else null
        val isWifiConnected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        var ssid = "Not connected"
        var bssid = ""
        var rssi = 0
        var linkSpeedMbps = 0
        var frequencyMhz = 0
        var band = "Unknown"
        var localIp = ""

        if (isWifiConnected && wifiMgr != null) {
            val info = wifiMgr.connectionInfo
            if (info != null) {
                val rawSsid = info.ssid?.removePrefix("\"")?.removeSuffix("\"") ?: ""
                ssid = if (rawSsid.isBlank() || rawSsid == "<unknown ssid>") {
                    if (hasLocationPermission()) "Connected (Hidden/Unknown)" else "Location permission needed"
                } else {
                    rawSsid
                }
                bssid = info.bssid ?: ""
                rssi = info.rssi
                linkSpeedMbps = info.linkSpeed
                frequencyMhz = info.frequency
                band = when {
                    frequencyMhz >= 5900 -> "6 GHz"
                    frequencyMhz >= 4900 -> "5 GHz"
                    frequencyMhz >= 2400 -> "2.4 GHz"
                    else -> "Unknown"
                }
            }
            val linkProps = if (activeNetwork != null) connMgr.getLinkProperties(activeNetwork) else null
            localIp = linkProps?.linkAddresses
                ?.mapNotNull { it.address as? Inet4Address }
                ?.firstOrNull()
                ?.hostAddress ?: ""
        }

        return mapOf(
            "enabled" to enabled,
            "connected" to isWifiConnected,
            "ssid" to ssid,
            "bssid" to bssid,
            "rssiDbm" to rssi,
            "linkSpeedMbps" to linkSpeedMbps,
            "frequencyMhz" to frequencyMhz,
            "band" to band,
            "localIp" to localIp
        )
    }

    @SuppressLint("MissingPermission")
    private fun getBluetoothInfo(): Map<String, Any?> {
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btMgr?.adapter
        val supported = adapter != null
        val enabled = adapter?.isEnabled == true
        val devices = mutableListOf<Map<String, Any?>>()

        if (supported && enabled && hasBluetoothPermission()) {
            val bonded = adapter?.bondedDevices ?: emptySet()
            for (d in bonded) {
                var isConnected = false
                try {
                    val m = d.javaClass.getMethod("isConnected")
                    isConnected = (m.invoke(d) as? Boolean) ?: false
                } catch (_: Exception) {
                }
                devices.add(
                    mapOf(
                        "name" to (d.name ?: "Unknown"),
                        "address" to (d.address ?: ""),
                        "connected" to isConnected,
                        "type" to when (d.type) {
                            BluetoothDevice.DEVICE_TYPE_LE -> "BLE"
                            BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Classic"
                            BluetoothDevice.DEVICE_TYPE_DUAL -> "Dual"
                            else -> "Unknown"
                        }
                    )
                )
            }
            devices.sortByDescending { it["connected"] == true }
        }

        return mapOf(
            "supported" to supported,
            "enabled" to enabled,
            "devices" to devices
        )
    }

    private fun getUsbInfo(): Map<String, Any?> {
        val usbSticky = context.registerReceiver(
            null,
            IntentFilter("android.hardware.usb.action.USB_STATE")
        )
        val connected = usbSticky?.getBooleanExtra("connected", false) ?: false
        val mtp = usbSticky?.getBooleanExtra("mtp", false) ?: false
        val ptp = usbSticky?.getBooleanExtra("ptp", false) ?: false
        val rndis = usbSticky?.getBooleanExtra("rndis", false) ?: false
        val midi = usbSticky?.getBooleanExtra("midi", false) ?: false
        val adb = usbSticky?.getBooleanExtra("adb", false) ?: false

        val mode = when {
            !connected -> "Disconnected"
            mtp -> "File Transfer (MTP)"
            ptp -> "Photo Transfer (PTP)"
            rndis -> "USB Tethering"
            midi -> "MIDI"
            else -> "Charging Only"
        }

        val usbMgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val otgList = mutableListOf<Map<String, Any?>>()
        usbMgr?.deviceList?.values?.forEach { dev ->
            otgList.add(
                mapOf(
                    "deviceName" to dev.deviceName,
                    "manufacturer" to (dev.manufacturerName ?: "Unknown"),
                    "product" to (dev.productName ?: "USB Device"),
                    "vendorId" to dev.vendorId,
                    "productId" to dev.productId
                )
            )
        }

        return mapOf(
            "connected" to connected,
            "mode" to mode,
            "adb" to adb,
            "otgDevices" to otgList
        )
    }

    private fun appendEvent(category: String, message: String) {
        try {
            val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
            val arr = JSONArray(raw)
            val item = JSONObject().apply {
                put("timestampMs", System.currentTimeMillis())
                put("category", category)
                put("message", message)
            }
            val next = JSONArray()
            next.put(item)
            val limit = kotlin.math.min(arr.length(), MAX_HISTORY - 1)
            for (i in 0 until limit) {
                next.put(arr.get(i))
            }
            prefs.edit().putString(KEY_HISTORY, next.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun getHistory(): List<Map<String, Any?>> {
        val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        val list = mutableListOf<Map<String, Any?>>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    mapOf(
                        "timestampMs" to obj.optLong("timestampMs"),
                        "category" to obj.optString("category"),
                        "message" to obj.optString("message")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }
}

