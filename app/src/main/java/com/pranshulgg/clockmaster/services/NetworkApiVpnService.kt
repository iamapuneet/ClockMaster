package com.pranshulgg.clockmaster.services

import com.pranshulgg.clockmaster.MainActivity
import com.pranshulgg.clockmaster.R

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Local on-device VpnService that monitors outbound HTTP & HTTPS connections across
 * all apps on the device (excluding DeviceWatch itself).
 *
 * - For plaintext HTTP: captures method, full URL, content-type, and request payload
 *   (never capturing or storing responses).
 * - For encrypted HTTPS: captures TLS SNI domain, port, protocol, and source app package
 *   (Android blocks decrypting other apps' TLS bodies without root/CA).
 */
class NetworkApiVpnService : VpnService() {

    companion object {
        private const val TAG = "DeviceWatchApiVpn"
        private const val PREFS_NAME = "devicewatch_api_requests"
        private const val KEY_QUEUE = "api_events_json"
        private const val KEY_ENABLED = "vpn_tracker_enabled"
        private const val KEY_BLOCKED_DOMAINS = "blocked_domains_csv"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages_csv"
        private const val MAX_QUEUE_SIZE = 200
        private const val MAX_PAYLOAD_CHARS = 4096
        private const val CHANNEL_ID = "dw_api_vpn_channel"
        private const val NOTIFICATION_ID = 4109

        @Volatile
        private var blockedDomainsCache: Set<String> = emptySet()

        @Volatile
        private var blockedPackagesCache: Set<String> = emptySet()

        private val SENSITIVE_CLEARTEXT_REGEX = Regex(
            "(password|passwd|token|secret|otp|authorization|api_key|apikey)",
            RegexOption.IGNORE_CASE
        )

        const val ACTION_START = "com.devicewatch.device_watch.START_API_VPN"
        const val ACTION_STOP = "com.devicewatch.device_watch.STOP_API_VPN"

        @Volatile
        var isRunning: Boolean = false
            private set

        private val BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.brave.browser",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.sec.android.app.sbrowser",
            "com.duckduckgo.mobile.android",
            "com.vivaldi.browser",
            "com.kiwibrowser.browser"
        )

        private val HTTP_METHODS = listOf(
            "GET ", "POST ", "PUT ", "DELETE ", "PATCH ", "HEAD ", "OPTIONS "
        )

        fun isEnabledPref(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun setEnabledPref(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
        }

        fun updateFirewallRules(
            context: Context,
            domains: Collection<String>,
            packages: Collection<String>
        ) {
            val normDomains = domains
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            val normPackages = packages
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            blockedDomainsCache = normDomains
            blockedPackagesCache = normPackages
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BLOCKED_DOMAINS, normDomains.joinToString(","))
                .putString(KEY_BLOCKED_PACKAGES, normPackages.joinToString(","))
                .apply()
        }

        fun loadFirewallRules(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            blockedDomainsCache = (prefs.getString(KEY_BLOCKED_DOMAINS, "") ?: "")
                .split(',')
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            blockedPackagesCache = (prefs.getString(KEY_BLOCKED_PACKAGES, "") ?: "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }

        fun isConnectionBlocked(packageName: String, domain: String): Boolean {
            if (packageName.isNotBlank() && blockedPackagesCache.contains(packageName)) {
                return true
            }
            val lower = domain.lowercase(Locale.US)
            if (lower.isNotBlank()) {
                for (rule in blockedDomainsCache) {
                    if (lower == rule || lower.endsWith(".$rule")) {
                        return true
                    }
                }
            }
            return false
        }

        fun start(context: Context) {
            setEnabledPref(context, true)
            val intent = Intent(context, NetworkApiVpnService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            setEnabledPref(context, false)
            val intent = Intent(context, NetworkApiVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        @Synchronized
        fun consumeQueuedRequests(context: Context): List<Map<String, Any>> {
            val list = peekQueuedRequests(context)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_QUEUE)
                .apply()
            return list
        }

        @Synchronized
        fun peekQueuedRequests(context: Context): List<Map<String, Any>> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return emptyList()
            }
            val list = mutableListOf<Map<String, Any>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    mapOf(
                        "id" to obj.optString("id"),
                        "url" to obj.optString("url"),
                        "domain" to obj.optString("domain"),
                        "path" to obj.optString("path"),
                        "method" to obj.optString("method"),
                        "protocol" to obj.optString("protocol"),
                        "port" to obj.optInt("port"),
                        "contentType" to obj.optString("contentType"),
                        "requestPayload" to obj.optString("requestPayload"),
                        "packageName" to obj.optString("packageName"),
                        "appName" to obj.optString("appName"),
                        "sourceType" to obj.optString("sourceType"),
                        "platform" to obj.optString("platform", "android"),
                        "blocked" to obj.optBoolean("blocked", false),
                        "securityFlag" to obj.optString("securityFlag", ""),
                        "date" to obj.optString("date"),
                        "capturedAtMs" to obj.optLong("capturedAtMs")
                    )
                )
            }
            return list
        }

        @Synchronized
        fun removeSyncedRequests(context: Context, syncedIds: Set<String>) {
            if (syncedIds.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_QUEUE, null) ?: return
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return
            }
            val remaining = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (!syncedIds.contains(obj.optString("id"))) {
                    remaining.put(obj)
                }
            }
            prefs.edit().putString(KEY_QUEUE, remaining.toString()).apply()
        }

        @Synchronized
        private fun enqueueRecord(context: Context, record: JSONObject) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = try {
                JSONArray(prefs.getString(KEY_QUEUE, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }
            val next = JSONArray()
            val start = maxOf(0, existing.length() - (MAX_QUEUE_SIZE - 1))
            for (i in start until existing.length()) {
                next.put(existing.get(i))
            }
            next.put(record)
            prefs.edit().putString(KEY_QUEUE, next.toString()).apply()
        }

        fun classifySource(
            packageName: String,
            domain: String,
            path: String,
            contentType: String
        ): String {
            val lowerDomain = domain.lowercase(Locale.US)
            val lowerPath = path.lowercase(Locale.US)
            val lowerCt = contentType.lowercase(Locale.US)

            val looksLikeApi =
                lowerPath.contains("/api") ||
                    lowerPath.contains("/v1/") ||
                    lowerPath.contains("/v2/") ||
                    lowerPath.contains("/v3/") ||
                    lowerPath.contains("/graphql") ||
                    lowerPath.contains("/rest/") ||
                    lowerCt.contains("application/json") ||
                    lowerCt.contains("application/x-www-form-urlencoded") ||
                    lowerCt.contains("multipart/form-data") ||
                    lowerCt.contains("application/grpc") ||
                    lowerDomain.startsWith("api.") ||
                    lowerDomain.startsWith("graph.") ||
                    lowerDomain.startsWith("gateway.") ||
                    lowerDomain.contains(".api.")

            if (looksLikeApi) return "api"
            if (BROWSER_PACKAGES.contains(packageName)) return "web"
            return "app"
        }
    }

    private data class TcpKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int
    )

    private data class UdpKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int
    )

    private class TcpSession(
        val key: TcpKey,
        val srcBytes: ByteArray,
        val dstBytes: ByteArray,
        var clientSeq: Long,
        var serverSeq: Long,
        var socket: Socket? = null,
        @Volatile var closed: Boolean = false,
        @Volatile var inspected: Boolean = false,
        @Volatile var lastActivityMs: Long = System.currentTimeMillis()
    )

    private var vpnInterface: ParcelFileDescriptor? = null
    private var tunOutput: FileOutputStream? = null
    private val outputLock = Any()
    private val activeFlag = AtomicBoolean(false)
    private var executor: ExecutorService? = null
    private var readerThread: Thread? = null

    private val tcpSessions = ConcurrentHashMap<TcpKey, TcpSession>()
    private val udpSockets = ConcurrentHashMap<UdpKey, DatagramSocket>()
    private val uidAppCache = ConcurrentHashMap<Int, Pair<String, String>>()
    private val recentDedupe = ConcurrentHashMap<String, Long>()
    private val ipToDomain = ConcurrentHashMap<String, String>()
    private var lastCleanupMs: Long = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }
        startVpn()
        return START_STICKY
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    override fun onRevoke() {
        setEnabledPref(applicationContext, false)
        stopVpn()
        super.onRevoke()
    }

    private fun startVpn() {
        if (activeFlag.get()) return
        if (prepare(this) != null) {
            Log.w(TAG, "VPN permission not granted by user; cannot start.")
            setEnabledPref(applicationContext, false)
            stopSelf()
            return
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        loadFirewallRules(applicationContext)

        try {
            val builder = Builder()
                .setSession("Clock Network Monitor")
                .addAddress("10.0.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
                .setMtu(1500)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (e: Exception) {
                Log.w(TAG, "Could not disallow self package: ${e.message}")
            }

            vpnInterface = builder.establish()
            if (vpnInterface == null) {
                Log.e(TAG, "Failed to establish VPN interface.")
                stopSelf()
                return
            }

            val fd = vpnInterface!!.fileDescriptor
            tunOutput = FileOutputStream(fd)
            executor = Executors.newCachedThreadPool()
            activeFlag.set(true)
            isRunning = true

            readerThread = Thread({ runPacketLoop(FileInputStream(fd)) }, "dw-vpn-loop").apply {
                start()
            }
            Log.i(TAG, "NetworkApiVpnService started.")
        } catch (e: Exception) {
            Log.e(TAG, "Error starting VPN: ${e.message}")
            stopVpn()
        }
    }

    private fun stopVpn() {
        activeFlag.set(false)
        isRunning = false
        try {
            readerThread?.interrupt()
        } catch (_: Exception) {
        }
        readerThread = null

        tcpSessions.values.forEach { session ->
            session.closed = true
            try {
                session.socket?.close()
            } catch (_: Exception) {
            }
        }
        tcpSessions.clear()

        udpSockets.values.forEach { sock ->
            try {
                sock.close()
            } catch (_: Exception) {
            }
        }
        udpSockets.clear()

        try {
            tunOutput?.close()
        } catch (_: Exception) {
        }
        tunOutput = null

        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null

        try {
            executor?.shutdownNow()
        } catch (_: Exception) {
        }
        executor = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun runPacketLoop(tunInput: FileInputStream) {
        val buffer = ByteArray(32767)
        while (activeFlag.get()) {
            val length = try {
                tunInput.read(buffer)
            } catch (_: Exception) {
                break
            }
            if (length <= 0) continue
            if (length < 20) continue

            val version = (buffer[0].toInt() ushr 4) and 0x0F
            if (version != 4) continue

            val ihl = (buffer[0].toInt() and 0x0F) * 4
            if (length < ihl) continue

            val protocol = buffer[9].toInt() and 0xFF
            val packet = buffer.copyOf(length)

            val now = System.currentTimeMillis()
            if (now - lastCleanupMs > 30_000L) {
                lastCleanupMs = now
                cleanupIdleSessions(now)
            }

            when (protocol) {
                6 -> handleTcpPacket(packet, ihl)
                17 -> handleUdpPacket(packet, ihl)
            }
        }
    }

    private fun cleanupIdleSessions(now: Long) {
        val it = tcpSessions.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (now - entry.value.lastActivityMs > 60_000L) {
                entry.value.closed = true
                try {
                    entry.value.socket?.close()
                } catch (_: Exception) {
                }
                it.remove()
            }
        }
        if (recentDedupe.size > 500) {
            recentDedupe.entries.removeIf { now - it.value > 30_000L }
        }
        if (ipToDomain.size > 2000) {
            ipToDomain.clear()
        }
    }

    private fun handleUdpPacket(packet: ByteArray, ihl: Int) {
        if (packet.size < ihl + 8) return
        val srcBytes = packet.copyOfRange(12, 16)
        val dstBytes = packet.copyOfRange(16, 20)
        val srcIp = ByteBuffer.wrap(srcBytes).int
        val dstIp = ByteBuffer.wrap(dstBytes).int
        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)

        val payloadOffset = ihl + 8
        val payloadLen = packet.size - payloadOffset
        if (payloadLen <= 0) return
        val payload = packet.copyOfRange(payloadOffset, packet.size)

        val key = UdpKey(srcIp, srcPort, dstIp, dstPort)
        var socket = udpSockets[key]
        if (socket == null || socket.isClosed) {
            try {
                socket = DatagramSocket()
                protect(socket)
                socket.soTimeout = 30_000
                udpSockets[key] = socket
                val activeSocket = socket
                executor?.execute {
                    val replyBuf = ByteArray(16384)
                    val dp = DatagramPacket(replyBuf, replyBuf.size)
                    try {
                        while (activeFlag.get() && !activeSocket.isClosed) {
                            activeSocket.receive(dp)
                            val data = replyBuf.copyOf(dp.length)
                            if (dstPort == 53) {
                                parseDnsResponse(data)
                            }
                            val replyPacket = buildIpv4UdpPacket(
                                srcIp = dstBytes,
                                dstIp = srcBytes,
                                srcPort = dstPort,
                                dstPort = srcPort,
                                payload = data
                            )
                            writeToTun(replyPacket)
                        }
                    } catch (_: Exception) {
                    } finally {
                        udpSockets.remove(key)
                        try {
                            activeSocket.close()
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
                return
            }
        }

        executor?.execute {
            try {
                val addr = InetAddress.getByAddress(dstBytes)
                socket.send(DatagramPacket(payload, payload.size, addr, dstPort))
            } catch (_: Exception) {
            }
        }
    }

    private fun handleTcpPacket(packet: ByteArray, ihl: Int) {
        if (packet.size < ihl + 20) return
        val srcBytes = packet.copyOfRange(12, 16)
        val dstBytes = packet.copyOfRange(16, 20)
        val srcIp = ByteBuffer.wrap(srcBytes).int
        val dstIp = ByteBuffer.wrap(dstBytes).int

        val buf = ByteBuffer.wrap(packet, ihl, packet.size - ihl)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF
        val seqNum = buf.int.toLong() and 0xFFFFFFFFL
        buf.int // ackNum
        val dataOffsetAndFlags = buf.short.toInt() and 0xFFFF
        val tcpHeaderLen = ((dataOffsetAndFlags ushr 12) and 0x0F) * 4
        val flags = dataOffsetAndFlags and 0x3F

        val isSyn = (flags and 0x02) != 0
        val isAck = (flags and 0x10) != 0
        val isFin = (flags and 0x01) != 0
        val isRst = (flags and 0x04) != 0

        val key = TcpKey(srcIp, srcPort, dstIp, dstPort)
        val payloadOffset = ihl + tcpHeaderLen
        val payload = if (payloadOffset < packet.size) {
            packet.copyOfRange(payloadOffset, packet.size)
        } else {
            ByteArray(0)
        }

        if (isRst) {
            closeTcpSession(key)
            return
        }

        if (isSyn && !isAck) {
            closeTcpSession(key)
            val session = TcpSession(
                key = key,
                srcBytes = srcBytes,
                dstBytes = dstBytes,
                clientSeq = (seqNum + 1) and 0xFFFFFFFFL,
                serverSeq = Random.nextLong(10_000, 9_000_000)
            )
            tcpSessions[key] = session
            executor?.execute { connectAndRelayTcp(session, srcPort, dstPort) }
            return
        }

        val session = tcpSessions[key] ?: return
        session.lastActivityMs = System.currentTimeMillis()

        if (payload.isNotEmpty() && !session.closed) {
            // Only forward in-order or new data
            session.clientSeq = (seqNum + payload.size) and 0xFFFFFFFFL
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = session.dstBytes,
                    dstIp = session.srcBytes,
                    srcPort = dstPort,
                    dstPort = srcPort,
                    seq = session.serverSeq,
                    ack = session.clientSeq,
                    flags = 0x10 // ACK
                )
            )

            if (!session.inspected) {
                session.inspected = true
                val blocked = inspectOutboundPayload(
                    payload = payload,
                    srcBytes = srcBytes,
                    srcPort = srcPort,
                    dstBytes = dstBytes,
                    dstPort = dstPort
                )
                if (blocked) {
                    writeToTun(
                        buildIpv4TcpPacket(
                            srcIp = session.dstBytes,
                            dstIp = session.srcBytes,
                            srcPort = dstPort,
                            dstPort = srcPort,
                            seq = session.serverSeq,
                            ack = session.clientSeq,
                            flags = 0x14 // RST + ACK
                        )
                    )
                    closeTcpSession(key)
                    return
                }
            }

            executor?.execute {
                try {
                    val out = session.socket?.getOutputStream()
                    if (out != null && !session.closed) {
                        out.write(payload)
                        out.flush()
                    }
                } catch (_: Exception) {
                    closeTcpSession(key)
                }
            }
        }

        if (isFin) {
            session.clientSeq = (session.clientSeq + 1) and 0xFFFFFFFFL
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = session.dstBytes,
                    dstIp = session.srcBytes,
                    srcPort = dstPort,
                    dstPort = srcPort,
                    seq = session.serverSeq,
                    ack = session.clientSeq,
                    flags = 0x11 // FIN + ACK
                )
            )
            closeTcpSession(key)
        }
    }

    private fun connectAndRelayTcp(session: TcpSession, srcPort: Int, dstPort: Int) {
        try {
            val socket = Socket()
            protect(socket)
            socket.soTimeout = 30_000
            val dstAddr = InetAddress.getByAddress(session.dstBytes)
            socket.connect(InetSocketAddress(dstAddr, dstPort), 8_000)
            session.socket = socket

            // Send SYN+ACK to TUN
            writeToTun(
                buildIpv4TcpPacket(
                    srcIp = session.dstBytes,
                    dstIp = session.srcBytes,
                    srcPort = dstPort,
                    dstPort = srcPort,
                    seq = session.serverSeq,
                    ack = session.clientSeq,
                    flags = 0x12 // SYN + ACK
                )
            )
            session.serverSeq = (session.serverSeq + 1) and 0xFFFFFFFFL

            // Relay server -> TUN (NEVER log or store response bytes!)
            val input = socket.getInputStream()
            val buf = ByteArray(1400)
            while (activeFlag.get() && !session.closed && !socket.isClosed) {
                val read = try {
                    input.read(buf)
                } catch (_: Exception) {
                    break
                }
                if (read <= 0) break
                val chunk = buf.copyOf(read)
                writeToTun(
                    buildIpv4TcpPacket(
                        srcIp = session.dstBytes,
                        dstIp = session.srcBytes,
                        srcPort = dstPort,
                        dstPort = srcPort,
                        seq = session.serverSeq,
                        ack = session.clientSeq,
                        flags = 0x18, // PSH + ACK
                        payload = chunk
                    )
                )
                session.serverSeq = (session.serverSeq + read) and 0xFFFFFFFFL
            }

            if (!session.closed) {
                writeToTun(
                    buildIpv4TcpPacket(
                        srcIp = session.dstBytes,
                        dstIp = session.srcBytes,
                        srcPort = dstPort,
                        dstPort = srcPort,
                        seq = session.serverSeq,
                        ack = session.clientSeq,
                        flags = 0x11 // FIN + ACK
                    )
                )
            }
        } catch (_: Exception) {
            if (!session.closed) {
                writeToTun(
                    buildIpv4TcpPacket(
                        srcIp = session.dstBytes,
                        dstIp = session.srcBytes,
                        srcPort = dstPort,
                        dstPort = srcPort,
                        seq = session.serverSeq,
                        ack = session.clientSeq,
                        flags = 0x14 // RST + ACK
                    )
                )
            }
        } finally {
            closeTcpSession(session.key)
        }
    }

    private fun closeTcpSession(key: TcpKey) {
        val removed = tcpSessions.remove(key) ?: return
        removed.closed = true
        try {
            removed.socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun inspectOutboundPayload(
        payload: ByteArray,
        srcBytes: ByteArray,
        srcPort: Int,
        dstBytes: ByteArray,
        dstPort: Int
    ): Boolean {
        val (pkgName, appName) = resolveOwnerApp(srcBytes, srcPort, dstBytes, dstPort)
        // Never record our own package
        if (pkgName == packageName) return false

        // 1. Check plaintext HTTP
        val prefix = String(payload, 0, minOf(payload.size, 16), Charsets.ISO_8859_1)
        if (HTTP_METHODS.any { prefix.startsWith(it) }) {
            val rawText = String(payload, Charsets.UTF_8)
            val headerEnd = rawText.indexOf("\r\n\r\n")
            val headerBlock = if (headerEnd >= 0) rawText.substring(0, headerEnd) else rawText
            val body = if (headerEnd >= 0 && headerEnd + 4 < rawText.length) {
                rawText.substring(headerEnd + 4).take(MAX_PAYLOAD_CHARS)
            } else {
                ""
            }
            val lines = headerBlock.split("\r\n")
            val firstLineParts = lines.firstOrNull()?.split(" ")
                ?: return isConnectionBlocked(pkgName, "")
            if (firstLineParts.size < 2) return isConnectionBlocked(pkgName, "")
            val method = firstLineParts[0].trim()
            val path = firstLineParts[1].trim()

            var host = ""
            var contentType = ""
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                val key = line.substring(0, idx).trim().lowercase(Locale.US)
                val value = line.substring(idx + 1).trim()
                if (key == "host") host = value
                if (key == "content-type") contentType = value
            }
            if (host.isBlank()) {
                host = InetAddress.getByAddress(dstBytes).hostAddress ?: ""
            }
            val domain = host.substringBefore(':')
            val url = if (path.startsWith("http://") || path.startsWith("https://")) {
                path
            } else {
                "http://$host$path"
            }

            val blocked = isConnectionBlocked(pkgName, domain)
            recordApiEvent(
                url = url,
                domain = domain,
                path = path,
                method = method,
                protocol = "http",
                port = dstPort,
                contentType = contentType,
                requestPayload = body,
                packageName = pkgName,
                appName = appName,
                blocked = blocked
            )
            return blocked
        }

        // 2. Check TLS ClientHello for HTTPS SNI (fallback to DNS ipToDomain cache if SNI absent)
        val sni = extractTlsSni(payload)
        val dstIpStr = InetAddress.getByAddress(dstBytes).hostAddress ?: ""
        val resolvedDomain = sni?.takeIf { it.isNotBlank() } ?: ipToDomain[dstIpStr]
        if (!resolvedDomain.isNullOrBlank()) {
            val proto = if (dstPort == 80) "http" else "https"
            val blocked = isConnectionBlocked(pkgName, resolvedDomain)
            recordApiEvent(
                url = "$proto://$resolvedDomain",
                domain = resolvedDomain,
                path = "",
                method = if (sni != null) "HTTPS" else "TLS",
                protocol = proto,
                port = dstPort,
                contentType = "",
                requestPayload = "",
                packageName = pkgName,
                appName = appName,
                blocked = blocked
            )
            return blocked
        }
        return isConnectionBlocked(pkgName, "")
    }

    /**
     * Parses UDP DNS response packets (port 53) to map resolved IPv4 addresses
     * back to their queried domain names for connections without TLS SNI.
     */
    private fun parseDnsResponse(dns: ByteArray) {
        try {
            if (dns.size < 12) return
            val flags = ((dns[2].toInt() and 0xFF) shl 8) or (dns[3].toInt() and 0xFF)
            if ((flags and 0x8000) == 0) return // Not a response
            val qdCount = ((dns[4].toInt() and 0xFF) shl 8) or (dns[5].toInt() and 0xFF)
            val anCount = ((dns[6].toInt() and 0xFF) shl 8) or (dns[7].toInt() and 0xFF)
            if (qdCount <= 0 || anCount <= 0) return

            var pos = 12
            var queryDomain = ""
            for (q in 0 until qdCount) {
                val (name, nextPos) = readDnsName(dns, pos)
                if (q == 0) queryDomain = name
                pos = nextPos + 4 // QTYPE (2) + QCLASS (2)
                if (pos > dns.size) return
            }
            if (queryDomain.isBlank()) return

            for (a in 0 until anCount) {
                if (pos >= dns.size) break
                val (ansName, afterName) = readDnsName(dns, pos)
                pos = afterName
                if (pos + 10 > dns.size) break
                val type = ((dns[pos].toInt() and 0xFF) shl 8) or (dns[pos + 1].toInt() and 0xFF)
                val rdLength = ((dns[pos + 8].toInt() and 0xFF) shl 8) or (dns[pos + 9].toInt() and 0xFF)
                pos += 10
                if (pos + rdLength > dns.size) break
                if (type == 1 && rdLength == 4) { // A record (IPv4)
                    val ip = InetAddress.getByAddress(dns.copyOfRange(pos, pos + 4)).hostAddress
                    if (!ip.isNullOrBlank()) {
                        ipToDomain[ip] = ansName.ifBlank { queryDomain }
                    }
                }
                pos += rdLength
            }
        } catch (_: Exception) {
        }
    }

    private fun readDnsName(dns: ByteArray, startPos: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var pos = startPos
        var jumped = false
        var endPos = startPos
        var steps = 0
        while (pos < dns.size && steps < 64) {
            steps++
            val len = dns[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endPos = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= dns.size) break
                val ptr = ((len and 0x3F) shl 8) or (dns[pos + 1].toInt() and 0xFF)
                if (!jumped) endPos = pos + 2
                jumped = true
                pos = ptr
                continue
            }
            pos++
            if (pos + len > dns.size) break
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(dns, pos, len, Charsets.US_ASCII))
            pos += len
            if (!jumped) endPos = pos
        }
        return sb.toString() to endPos
    }

    private fun recordApiEvent(
        url: String,
        domain: String,
        path: String,
        method: String,
        protocol: String,
        port: Int,
        contentType: String,
        requestPayload: String,
        packageName: String,
        appName: String,
        blocked: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        // Deduplicate bursty HTTPS handshakes to the same domain+app within 5s (keep all HTTP payloads & blocked hits)
        if (!blocked && protocol == "https" && requestPayload.isEmpty()) {
            val dedupeKey = "$packageName|$domain"
            val prev = recentDedupe[dedupeKey]
            if (prev != null && now - prev < 5_000L) return
            recentDedupe[dedupeKey] = now
        }

        val securityFlag = if (protocol == "http" &&
            (SENSITIVE_CLEARTEXT_REGEX.containsMatchIn(requestPayload) ||
                SENSITIVE_CLEARTEXT_REGEX.containsMatchIn(url))
        ) {
            "cleartext_sensitive"
        } else {
            ""
        }

        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val sourceType = classifySource(packageName, domain, path, contentType)
        val id = "${now}_${Random.nextInt(1000, 9999)}"

        val json = JSONObject().apply {
            put("id", id)
            put("url", url)
            put("domain", domain)
            put("path", path)
            put("method", method)
            put("protocol", protocol)
            put("port", port)
            put("contentType", contentType)
            put("requestPayload", requestPayload)
            put("packageName", packageName)
            put("appName", appName)
            put("sourceType", sourceType)
            put("platform", "android")
            put("blocked", blocked)
            put("securityFlag", securityFlag)
            put("date", dateStr)
            put("capturedAtMs", now)
        }
        enqueueRecord(applicationContext, json)
    }

    private fun resolveOwnerApp(
        srcBytes: ByteArray,
        srcPort: Int,
        dstBytes: ByteArray,
        dstPort: Int
    ): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    val uid = cm.getConnectionOwnerUid(
                        OsConstants.IPPROTO_TCP,
                        InetSocketAddress(InetAddress.getByAddress(srcBytes), srcPort),
                        InetSocketAddress(InetAddress.getByAddress(dstBytes), dstPort)
                    )
                    if (uid > 0) {
                        return lookupUidApp(uid)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return "unknown" to "Unknown App"
    }

    private fun lookupUidApp(uid: Int): Pair<String, String> {
        uidAppCache[uid]?.let { return it }
        val pm = packageManager
        val pkgs = pm.getPackagesForUid(uid)
        val pkg = pkgs?.firstOrNull() ?: "uid:$uid"
        val label = try {
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        } catch (_: Exception) {
            pkg
        }
        val pair = pkg to label
        uidAppCache[uid] = pair
        return pair
    }

    /**
     * Parses the TLS ClientHello SNI (Server Name Indication) hostname if present.
     */
    private fun extractTlsSni(data: ByteArray): String? {
        if (data.size < 43) return null
        // Record layer: Handshake (0x16), TLS 1.x (0x03)
        if ((data[0].toInt() and 0xFF) != 0x16) return null
        if ((data[1].toInt() and 0xFF) != 0x03) return null
        // Handshake type: ClientHello (0x01)
        if ((data[5].toInt() and 0xFF) != 0x01) return null

        var pos = 5 + 4 // skip record header (5) + handshake header (4)
        pos += 2 + 32 // skip client version (2) + random (32)
        if (pos >= data.size) return null

        val sessionIdLen = data[pos].toInt() and 0xFF
        pos += 1 + sessionIdLen
        if (pos + 2 > data.size) return null

        val cipherSuitesLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
        pos += 2 + cipherSuitesLen
        if (pos + 1 > data.size) return null

        val compressionLen = data[pos].toInt() and 0xFF
        pos += 1 + compressionLen
        if (pos + 2 > data.size) return null

        val extensionsLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
        pos += 2
        val end = minOf(data.size, pos + extensionsLen)

        while (pos + 4 <= end) {
            val extType = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            val extLen = ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + extLen > end) break

            if (extType == 0x0000 && extLen >= 5) {
                // SNI list
                val nameType = data[pos + 2].toInt() and 0xFF
                val nameLen = ((data[pos + 3].toInt() and 0xFF) shl 8) or (data[pos + 4].toInt() and 0xFF)
                if (nameType == 0x00 && pos + 5 + nameLen <= end) {
                    return String(data, pos + 5, nameLen, Charsets.US_ASCII)
                }
            }
            pos += extLen
        }
        return null
    }

    private fun writeToTun(packet: ByteArray) {
        val out = tunOutput ?: return
        synchronized(outputLock) {
            try {
                out.write(packet)
            } catch (_: Exception) {
            }
        }
    }

    private fun buildIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val totalLen = 20 + 8 + payload.size
        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out)

        // IPv4 header
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort()) // DF
        buf.put(64.toByte()) // TTL
        buf.put(17.toByte()) // UDP
        buf.putShort(0) // checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // UDP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((8 + payload.size).toShort())
        buf.putShort(0) // optional UDP checksum = 0 for IPv4
        buf.put(payload)

        // IPv4 checksum
        val ipSum = ipChecksum(out, 0, 20)
        out[10] = (ipSum ushr 8).toByte()
        out[11] = (ipSum and 0xFF).toByte()
        return out
    }

    private fun buildIpv4TcpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val totalLen = 20 + 20 + payload.size
        val out = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(out)

        // IPv4 header
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort())
        buf.put(64.toByte())
        buf.put(6.toByte()) // TCP
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

        // TCP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt(seq.toInt())
        buf.putInt(ack.toInt())
        buf.putShort(((5 shl 12) or (flags and 0x3F)).toShort())
        buf.putShort(65535.toShort()) // window
        buf.putShort(0) // checksum placeholder
        buf.putShort(0) // urgent pointer
        if (payload.isNotEmpty()) {
            buf.put(payload)
        }

        val ipSum = ipChecksum(out, 0, 20)
        out[10] = (ipSum ushr 8).toByte()
        out[11] = (ipSum and 0xFF).toByte()

        val tcpSum = tcpChecksum(srcIp, dstIp, out, 20, 20 + payload.size)
        out[36] = (tcpSum ushr 8).toByte()
        out[37] = (tcpSum and 0xFF).toByte()
        return out
    }

    private fun ipChecksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + len) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or
                (if (i + 1 < offset + len) (buf[i + 1].toInt() and 0xFF) else 0)
            sum += word
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun tcpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        buf: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0
        for (i in 0 until 4 step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += 6 // TCP protocol
        sum += tcpLen

        var i = tcpOffset
        while (i < tcpOffset + tcpLen) {
            val hi = buf[i].toInt() and 0xFF
            val lo = if (i + 1 < tcpOffset + tcpLen) (buf[i + 1].toInt() and 0xFF) else 0
            sum += (hi shl 8) or lo
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Network API Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            nm?.createNotificationChannel(channel)
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Clock Network Monitor")
            .setContentText("Recording outbound HTTP/HTTPS API endpoints in background")
            .setSmallIcon(R.mipmap.ic_launcher_main)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}

