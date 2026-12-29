package com.pranshulgg.clockmaster.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * User-enabled AccessibilityService with dynamic browser discovery & configurable URL bar view IDs.
 * Never reads passwords, messages, or non-browser apps.
 */
class BrowserUrlAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ClockMasterUrl"
        private const val PREFS_NAME = "devicewatch_browser_urls"
        private const val KEY_QUEUE = "url_events_json"
        private const val KEY_DYNAMIC_RULES = "dynamic_browser_rules_json"
        private const val MAX_QUEUE_SIZE = 100

        private val DEFAULT_URL_VIEW_IDS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/url_bar_title"
            ),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
            "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
            "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
            "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar")
        )

        private val DEFAULT_DISPLAY_NAMES = mapOf(
            "com.android.chrome" to "Chrome",
            "com.chrome.beta" to "Chrome Beta",
            "com.chrome.dev" to "Chrome Dev",
            "com.brave.browser" to "Brave",
            "com.microsoft.emmx" to "Edge",
            "org.mozilla.firefox" to "Firefox",
            "com.opera.browser" to "Opera",
            "com.opera.mini.native" to "Opera Mini",
            "com.sec.android.app.sbrowser" to "Samsung Internet",
            "com.duckduckgo.mobile.android" to "DuckDuckGo",
            "com.vivaldi.browser" to "Vivaldi",
            "com.kiwibrowser.browser" to "Kiwi Browser"
        )

        private val FALLBACK_VIEW_ID_SUFFIXES = listOf(
            "url_bar",
            "location_bar_edit_text",
            "url_field",
            "omnibarTextInput",
            "mozac_browser_toolbar_url_view",
            "url_bar_title",
            "search_box_text"
        )

        /**
         * Saves dynamically fetched browser rules (e.g. from Firestore app_config/browser_rules).
         */
        fun saveDynamicRules(context: Context, rulesJson: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DYNAMIC_RULES, rulesJson)
                .apply()
        }

        private fun loadDynamicRules(context: Context): Pair<Map<String, List<String>>, Map<String, String>> {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_DYNAMIC_RULES, null)
                ?: return emptyMap<String, List<String>>() to emptyMap()
            return runCatching {
                val root = JSONObject(raw)
                val viewIdsObj = root.optJSONObject("viewIds")
                val namesObj = root.optJSONObject("displayNames")
                val viewMap = mutableMapOf<String, List<String>>()
                if (viewIdsObj != null) {
                    val keys = viewIdsObj.keys()
                    while (keys.hasNext()) {
                        val pkg = keys.next()
                        val arr = viewIdsObj.optJSONArray(pkg) ?: continue
                        viewMap[pkg] = List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
                    }
                }
                val nameMap = mutableMapOf<String, String>()
                if (namesObj != null) {
                    val keys = namesObj.keys()
                    while (keys.hasNext()) {
                        val pkg = keys.next()
                        val label = namesObj.optString(pkg)
                        if (label.isNotBlank()) nameMap[pkg] = label
                    }
                }
                viewMap to nameMap
            }.getOrDefault(emptyMap<String, List<String>>() to emptyMap())
        }

        /**
         * Discovers all installed browsers via PackageManager and merges them with built-in + remote rules.
         */
        fun resolveInstalledBrowsers(context: Context): Map<String, Pair<String, List<String>>> {
            val (remoteViewIds, remoteNames) = loadDynamicRules(context)
            val result = linkedMapOf<String, Pair<String, List<String>>>()

            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PackageManager.MATCH_ALL
            } else {
                PackageManager.MATCH_DEFAULT_ONLY
            }
            val resolved = runCatching { pm.queryIntentActivities(intent, flags) }.getOrDefault(emptyList())
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                val appLabel = runCatching { ri.loadLabel(pm).toString() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: remoteNames[pkg]
                    ?: DEFAULT_DISPLAY_NAMES[pkg]
                    ?: pkg
                val viewIds = remoteViewIds[pkg]
                    ?: DEFAULT_URL_VIEW_IDS[pkg]
                    ?: FALLBACK_VIEW_ID_SUFFIXES.map { "$pkg:id/$it" }
                result[pkg] = appLabel to viewIds
            }

            // Include any explicitly configured packages not returned by queryIntentActivities
            (DEFAULT_URL_VIEW_IDS.keys + remoteViewIds.keys).forEach { pkg ->
                if (!result.containsKey(pkg)) {
                    val label = remoteNames[pkg] ?: DEFAULT_DISPLAY_NAMES[pkg] ?: pkg
                    val viewIds = remoteViewIds[pkg] ?: DEFAULT_URL_VIEW_IDS[pkg].orEmpty()
                    if (viewIds.isNotEmpty()) {
                        result[pkg] = label to viewIds
                    }
                }
            }
            return result
        }

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, BrowserUrlAccessibilityService::class.java)
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            if (am != null) {
                val active = am.getEnabledAccessibilityServiceList(
                    AccessibilityServiceInfo.FEEDBACK_ALL_MASK
                )
                if (active.any { info ->
                        val si = info.resolveInfo?.serviceInfo ?: return@any false
                        si.packageName == expected.packageName && si.name == expected.className
                    }
                ) {
                    return true
                }
            }

            val accessibilityEnabled = try {
                Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED
                ) == 1
            } catch (_: Exception) {
                false
            }
            if (!accessibilityEnabled) return false

            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expected) return true
            }
            return false
        }

        fun consumeQueuedUrls(context: Context): List<Map<String, Any>> {
            val list = peekQueuedUrls(context)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_QUEUE)
                .apply()
            return list
        }

        @Synchronized
        fun peekQueuedUrls(context: Context): List<Map<String, Any>> {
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
                        "url" to obj.optString("url"),
                        "domain" to obj.optString("domain"),
                        "pageTitle" to obj.optString("pageTitle"),
                        "packageName" to obj.optString("packageName"),
                        "browserName" to obj.optString("browserName"),
                        "date" to obj.optString("date"),
                        "visitedAtMs" to obj.optLong("visitedAtMs")
                    )
                )
            }
            return list
        }
    }

    private var browserMap: Map<String, Pair<String, List<String>>> = emptyMap()
    private var lastUrl: String? = null
    private var lastRecordedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        refreshDynamicBrowserScope()
    }

    private fun refreshDynamicBrowserScope() {
        browserMap = resolveInstalledBrowsers(applicationContext)
        runCatching {
            val info = serviceInfo ?: return
            info.packageNames = browserMap.keys.toTypedArray()
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (browserMap.isEmpty()) {
            refreshDynamicBrowserScope()
        }
        val entry = browserMap[pkg] ?: return
        val viewIds = entry.second
        val root = rootInActiveWindow ?: return

        try {
            for (viewId in viewIds) {
                val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
                if (nodes.isNullOrEmpty()) continue
                for (node in nodes) {
                    try {
                        if (node.isPassword || node.isFocused) {
                            continue
                        }
                        val text = node.text?.toString()?.trim() ?: continue
                        val normalized = normalizeUrl(text) ?: continue
                        val windowTitle = root.window?.title?.toString()?.trim() ?: ""
                        recordUrl(pkg, entry.first, normalized, windowTitle)
                        return
                    } finally {
                        @Suppress("DEPRECATION")
                        node.recycle()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error inspecting browser URL bar: ${e.message}")
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    private fun normalizeUrl(raw: String): String? {
        if (raw.isEmpty() || raw.contains(' ')) return null
        val lower = raw.lowercase()
        if (lower.startsWith("chrome://") ||
            lower.startsWith("about:") ||
            lower.startsWith("edge://") ||
            lower.startsWith("brave://") ||
            lower == "search or type web address" ||
            lower == "search or type url"
        ) {
            return null
        }
        if (!lower.contains('.')) return null
        return if (lower.startsWith("http://") || lower.startsWith("https://")) {
            raw
        } else {
            "https://$raw"
        }
    }

    private fun recordUrl(pkg: String, browserName: String, url: String, pageTitle: String = "") {
        val now = System.currentTimeMillis()
        if (url == lastUrl && (now - lastRecordedAtMs) < 5000) return
        lastUrl = url
        lastRecordedAtMs = now

        val domain = try {
            Uri.parse(url).host ?: ""
        } catch (_: Exception) {
            ""
        }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_QUEUE, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
        while (arr.length() >= MAX_QUEUE_SIZE) {
            arr.remove(0)
        }
        val obj = JSONObject().apply {
            put("url", url)
            put("domain", domain)
            put("pageTitle", pageTitle)
            put("packageName", pkg)
            put("browserName", browserName)
            put("date", dateStr)
            put("visitedAtMs", now)
        }
        arr.put(obj)
        prefs.edit().putString(KEY_QUEUE, arr.toString()).apply()
        TrackerSyncService.triggerSyncIfRunning(applicationContext)
        Log.d(TAG, "Recorded URL [$pkg]: $url ($domain)")
    }

    override fun onInterrupt() {
        // No persistent state to interrupt.
    }
}
