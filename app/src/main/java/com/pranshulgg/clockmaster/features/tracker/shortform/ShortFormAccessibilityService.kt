package com.pranshulgg.clockmaster.features.tracker.shortform

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Transparent AccessibilityService scoped strictly to YouTube and Instagram
 * to detect Shorts/Reels feed surfaces locally in memory.
 */
class ShortFormAccessibilityService : AccessibilityService() {

    companion object {
        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, ShortFormAccessibilityService::class.java)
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
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (ComponentName.unflattenFromString(splitter.next()) == expected) {
                    return true
                }
            }
            return false
        }
    }

    private lateinit var storage: ShortFormStorage
    private lateinit var tracker: ShortFormSessionTracker

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF || intent?.action == Intent.ACTION_USER_PRESENT) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    tracker.onScreenOffOrLeftApp(interrupted = true)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        storage = ShortFormStorage(applicationContext)
        tracker = ShortFormSessionTracker(applicationContext, storage) {
            try {
                rootInActiveWindow?.packageName?.toString()
            } catch (_: Exception) {
                null
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
        } catch (_: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != YouTubeShortsDetector.PACKAGE_NAME && pkg != InstagramReelsDetector.PACKAGE_NAME) {
            tracker.onScreenOffOrLeftApp(interrupted = false)
            return
        }

        val eventName = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "TYPE_WINDOW_STATE_CHANGED"
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "TYPE_WINDOW_CONTENT_CHANGED"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "TYPE_VIEW_SCROLLED"
            AccessibilityEvent.TYPE_VIEW_SELECTED -> "TYPE_VIEW_SELECTED"
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "TYPE_VIEW_CLICKED"
            else -> "OTHER"
        }

        val dm = resources.displayMetrics
        val root = rootInActiveWindow
        val result = try {
            when (pkg) {
                YouTubeShortsDetector.PACKAGE_NAME ->
                    YouTubeShortsDetector.detect(root, dm.widthPixels, dm.heightPixels)
                InstagramReelsDetector.PACKAGE_NAME ->
                    InstagramReelsDetector.detect(root, dm.widthPixels, dm.heightPixels)
                else -> return
            }
        } finally {
            try {
                @Suppress("DEPRECATION")
                root?.recycle()
            } catch (_: Exception) {
            }
        }

        tracker.onDetection(result, eventName)
    }

    override fun onInterrupt() {
        if (::tracker.isInitialized) {
            tracker.onScreenOffOrLeftApp(interrupted = true)
        }
    }

    override fun onDestroy() {
        if (::tracker.isInitialized) {
            tracker.onScreenOffOrLeftApp(interrupted = true)
        }
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}

