package com.pranshulgg.clockmaster.services

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.pranshulgg.clockmaster.core.native.DeviceInfoBridge

class DeviceWatchMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "ClockMasterFCM"
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        runCatching {
            getSharedPreferences("tracker_fcm_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("fcm_token", token)
                .apply()

            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val deviceId = DeviceInfoBridge(applicationContext).getStableDeviceId()
            val db = FirebaseFirestore.getInstance()
            db.collection("users").document(uid).set(
                mapOf("fcmToken" to token, "updatedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge()
            )
            db.collection("users").document(uid)
                .collection("devices").document(deviceId)
                .set(
                    mapOf("fcmToken" to token, "lastSyncAt" to FieldValue.serverTimestamp()),
                    SetOptions.merge()
                )
        }.onFailure {
            Log.w(TAG, "onNewToken error: ${it.message}")
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val cmd = message.data["command"] ?: return
        Log.d(TAG, "Received FCM command: $cmd")
        when (cmd) {
            "sync_now", "capture_location" -> {
                if (TrackerSyncService.isRunning) {
                    TrackerSyncService.triggerSyncIfRunning(applicationContext)
                } else if (TrackerSyncService.isEnabledPref(applicationContext)) {
                    runCatching { TrackerSyncService.start(applicationContext) }
                }
            }
        }
    }
}
