package com.pranshulgg.clockmaster.services

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Captures incoming device notifications when the user grants Notification Access,
 * queues them locally (surviving offline periods), and triggers sync when online.
 */
class DeviceWatchNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "DeviceWatchNotif"
        private const val PREFS_NAME = "devicewatch_notifications_queue"
        private const val KEY_PENDING = "pending_notifications_json"
        private const val MAX_QUEUE_SIZE = 500

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, DeviceWatchNotificationListenerService::class.java)
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(flat)
            while (splitter.hasNext()) {
                val cn = ComponentName.unflattenFromString(splitter.next())
                if (cn == expected) return true
            }
            return false
        }

        fun openSettings(context: Context): Boolean {
            return try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        @Synchronized
        fun enqueueNotification(context: Context, item: Map<String, Any?>) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val arr = try {
                JSONArray(prefs.getString(KEY_PENDING, "[]") ?: "[]")
            } catch (_: Exception) {
                JSONArray()
            }

            val id = item["id"]?.toString() ?: return
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("id") == id) {
                    return
                }
            }

            arr.put(JSONObject(item))
            val trimmed = if (arr.length() > MAX_QUEUE_SIZE) {
                val next = JSONArray()
                for (i in (arr.length() - MAX_QUEUE_SIZE) until arr.length()) {
                    next.put(arr.get(i))
                }
                next
            } else {
                arr
            }
            prefs.edit().putString(KEY_PENDING, trimmed.toString()).apply()
        }

        @Synchronized
        fun peekPending(context: Context): List<Map<String, Any?>> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PENDING, null) ?: return emptyList()
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return emptyList()
            }
            val list = mutableListOf<Map<String, Any?>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val map = mutableMapOf<String, Any?>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.opt(k)
                    map[k] = if (v == JSONObject.NULL) null else v
                }
                list.add(map)
            }
            return list
        }

        @Synchronized
        fun removeSyncedIds(context: Context, syncedIds: Set<String>) {
            if (syncedIds.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PENDING, null) ?: return
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return
            }
            val remaining = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (!syncedIds.contains(id)) {
                    remaining.put(obj)
                }
            }
            if (remaining.length() == 0) {
                prefs.edit().remove(KEY_PENDING).apply()
            } else {
                prefs.edit().putString(KEY_PENDING, remaining.toString()).apply()
            }
        }

        @Synchronized
        fun getPendingCount(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_PENDING, null) ?: return 0
            return try {
                JSONArray(raw).length()
            } catch (_: Exception) {
                0
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val active = activeNotifications ?: return
            var queuedAny = false
            for (sbn in active) {
                if (captureStatusBarNotification(sbn, triggerSync = false)) {
                    queuedAny = true
                }
            }
            if (queuedAny) {
                TrackerSyncService.triggerSyncIfRunning(applicationContext)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to capture pre-install active notifications: ${e.message}")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        captureStatusBarNotification(sbn, triggerSync = true)
    }

    private fun captureStatusBarNotification(
        sbn: StatusBarNotification?,
        triggerSync: Boolean
    ): Boolean {
        if (sbn == null) return false
        val pkg = sbn.packageName ?: return false
        if (pkg == applicationContext.packageName) return false

        val notification = sbn.notification ?: return false
        if (sbn.isOngoing || (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            return false
        }

        val extras = notification.extras ?: return false
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim() ?: ""

        val effectiveText = if (bigText.length > text.length) bigText else text
        if (title.isBlank() && effectiveText.isBlank()) return false

        val appName = try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            pkg
        }

        val postTime = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(postTime))
        val sanitizedPkg = pkg.replace(".", "_")
        val id = "${sanitizedPkg}_${postTime}_${(title + effectiveText).hashCode().toUInt()}"

        val item = mapOf<String, Any?>(
            "id" to id,
            "packageName" to pkg,
            "appName" to appName,
            "title" to title,
            "text" to effectiveText,
            "subText" to subText,
            "category" to (notification.category ?: "other"),
            "postedAtMs" to postTime,
            "date" to dateStr
        )

        return try {
            enqueueNotification(applicationContext, item)
            if (triggerSync) {
                TrackerSyncService.triggerSyncIfRunning(applicationContext)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to queue notification: ${e.message}")
            false
        }
    }
}

