package com.pranshulgg.clockmaster.core.native

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

class SensorTrackerBridge(private val context: Context) {

    companion object {
        private const val PREF_NAME = "dw_sensor_tracker_prefs"
        private const val KEY_STEP_DATE = "step_date"
        private const val KEY_STEP_BASELINE = "step_baseline"
        private const val KEY_STEP_LAST_RAW = "step_last_raw"
        private const val KEY_STEP_DAILY = "step_daily"
        private const val KEY_LAST_SIG_MOTION = "last_sig_motion_ms"
        private const val KEY_SIG_MOTION_COUNT = "sig_motion_count"
        private const val KEY_HISTORY = "sensor_history_json"
        private const val MAX_HISTORY = 60
    }

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val prefs =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var significantArmed = false

    fun hasActivityRecognitionPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun getAvailableSensors(): List<Map<String, Any>> {
        return sensorManager.getSensorList(Sensor.TYPE_ALL).map { s ->
            mapOf(
                "name" to s.name,
                "type" to s.stringType,
                "typeId" to s.type,
                "vendor" to s.vendor,
                "maxRange" to s.maximumRange.toDouble(),
                "resolution" to s.resolution.toDouble(),
                "powerMa" to s.power.toDouble(),
                "isWakeUp" to s.isWakeUpSensor,
                "isDynamic" to s.isDynamicSensor
            )
        }
    }

    fun armSignificantMotion(): Boolean {
        val sigSensor = sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
            ?: return false
        if (significantArmed) return true
        significantArmed = true
        val listener = object : TriggerEventListener() {
            override fun onTrigger(event: TriggerEvent?) {
                significantArmed = false
                val now = System.currentTimeMillis()
                val count = prefs.getInt(KEY_SIG_MOTION_COUNT, 0) + 1
                prefs.edit()
                    .putLong(KEY_LAST_SIG_MOTION, now)
                    .putInt(KEY_SIG_MOTION_COUNT, count)
                    .apply()
                // Re-arm automatically for continuous wakeup tracking
                mainHandler.postDelayed({ armSignificantMotion() }, 1000L)
            }
        }
        return try {
            sensorManager.requestTriggerSensor(listener, sigSensor)
        } catch (_: Exception) {
            significantArmed = false
            false
        }
    }

    fun isSignificantMotionAvailable(): Boolean {
        return sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) != null
    }

    fun captureSnapshot(callback: (Map<String, Any?>) -> Unit) {
        var accValues: FloatArray? = null
        var linearAccValues: FloatArray? = null
        var gravityValues: FloatArray? = null
        var magValues: FloatArray? = null
        var gyroValues: FloatArray? = null
        var rotVecValues: FloatArray? = null
        var lightLux: Float? = null
        var proximityCm: Float? = null
        var proximityMaxRange = 5f
        var stepCounterRaw: Float? = null
        var devOrientRaw: Float? = null

        val registered = mutableListOf<Sensor>()
        var finished = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER -> accValues = event.values.clone()
                    Sensor.TYPE_LINEAR_ACCELERATION -> linearAccValues = event.values.clone()
                    Sensor.TYPE_GRAVITY -> gravityValues = event.values.clone()
                    Sensor.TYPE_MAGNETIC_FIELD -> magValues = event.values.clone()
                    Sensor.TYPE_GYROSCOPE -> gyroValues = event.values.clone()
                    Sensor.TYPE_ROTATION_VECTOR,
                    Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                        if (rotVecValues == null || event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                            rotVecValues = event.values.clone()
                        }
                    }
                    Sensor.TYPE_LIGHT -> lightLux = event.values[0]
                    Sensor.TYPE_PROXIMITY -> {
                        proximityCm = event.values[0]
                        proximityMaxRange = event.sensor.maximumRange
                    }
                    Sensor.TYPE_STEP_COUNTER -> stepCounterRaw = event.values[0]
                    27 -> devOrientRaw = event.values[0] // TYPE_DEVICE_ORIENTATION (API 24+)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        val sensorTypes = listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_LINEAR_ACCELERATION,
            Sensor.TYPE_GRAVITY,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_STEP_COUNTER,
            27 // TYPE_DEVICE_ORIENTATION
        )

        for (t in sensorTypes) {
            val s = sensorManager.getDefaultSensor(t) ?: continue
            if (sensorManager.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI)) {
                registered.add(s)
            }
        }

        fun complete() {
            if (finished) return
            finished = true
            try {
                sensorManager.unregisterListener(listener)
            } catch (_: Exception) {
            }

            val now = System.currentTimeMillis()
            val dailySteps = updateAndGetDailySteps(stepCounterRaw)

            val g = gravityValues ?: accValues
            val gx = g?.getOrNull(0) ?: 0f
            val gy = g?.getOrNull(1) ?: 0f
            val gz = g?.getOrNull(2) ?: 9.8f

            val posture = when {
                gz >= 8.2f -> "Flat (Face Up)"
                gz <= -8.2f -> "Flat (Face Down)"
                kotlin.math.abs(gx) > kotlin.math.abs(gy) -> "In Hand (Landscape)"
                else -> "In Hand (Portrait)"
            }

            val lin = linearAccValues
            val linMag = if (lin != null) {
                sqrt(lin[0] * lin[0] + lin[1] * lin[1] + lin[2] * lin[2])
            } else if (accValues != null) {
                val a = accValues!!
                val total = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
                kotlin.math.abs(total - 9.81f)
            } else {
                0f
            }

            val activityState = when {
                linMag >= 8.0f -> "Shake / Impact"
                linMag >= 2.2f -> "Moving / Travel"
                linMag >= 0.65f -> "Walking / Active"
                else -> "Still"
            }

            val lux = lightLux ?: -1f
            val environment = when {
                lux < 0f -> "Unknown"
                lux < 5f -> "Dark / Covered"
                lux < 250f -> "Indoor"
                else -> "Bright / Outdoor"
            }

            val proxNear = proximityCm != null && proximityCm!! < proximityMaxRange
            val inPocket = proxNear && (lux in 0f..15f)

            val mag = magValues
            val magUt = if (mag != null) {
                sqrt(mag[0] * mag[0] + mag[1] * mag[1] + mag[2] * mag[2])
            } else {
                0f
            }

            val headingDeg = computeHeadingDegrees(rotVecValues, accValues, magValues)
            val compassDir = headingToCompass(headingDeg)

            val devOrientLabel = when (devOrientRaw?.roundToInt()) {
                0 -> "Portrait (0Â°)"
                1 -> "Landscape (90Â°)"
                2 -> "Reverse Portrait (180Â°)"
                3 -> "Reverse Landscape (270Â°)"
                else -> posture
            }

            val snapshot = mapOf<String, Any?>(
                "timestampMs" to now,
                "dailySteps" to dailySteps,
                "rawStepsSinceBoot" to (stepCounterRaw?.toInt() ?: prefs.getInt(KEY_STEP_LAST_RAW, 0)),
                "activityState" to activityState,
                "linearAccelMs2" to ((linMag * 100).roundToInt() / 100.0),
                "posture" to posture,
                "deviceOrientation" to devOrientLabel,
                "lightLux" to ((lux * 10).roundToInt() / 10.0),
                "environment" to environment,
                "proximityNear" to proxNear,
                "inPocket" to inPocket,
                "headingDegrees" to headingDeg,
                "compassDirection" to compassDir,
                "magneticUt" to ((magUt * 10).roundToInt() / 10.0),
                "highMagneticInterference" to (magUt > 85f),
                "gyroActive" to (gyroValues != null),
                "significantMotionAvailable" to isSignificantMotionAvailable(),
                "significantMotionArmed" to significantArmed,
                "lastSignificantMotionMs" to prefs.getLong(KEY_LAST_SIG_MOTION, 0L),
                "significantMotionCount" to prefs.getInt(KEY_SIG_MOTION_COUNT, 0),
                "gravityX" to ((gx * 100).roundToInt() / 100.0),
                "gravityY" to ((gy * 100).roundToInt() / 100.0),
                "gravityZ" to ((gz * 100).roundToInt() / 100.0)
            )

            appendHistory(snapshot)
            callback(snapshot)
        }

        mainHandler.postDelayed({ complete() }, 450L)
    }

    private fun updateAndGetDailySteps(rawFloat: Float?): Int {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val savedDate = prefs.getString(KEY_STEP_DATE, null)
        val raw = rawFloat?.toInt() ?: return if (savedDate == today) prefs.getInt(KEY_STEP_DAILY, 0) else 0

        if (savedDate != today) {
            prefs.edit()
                .putString(KEY_STEP_DATE, today)
                .putInt(KEY_STEP_BASELINE, raw)
                .putInt(KEY_STEP_LAST_RAW, raw)
                .putInt(KEY_STEP_DAILY, 0)
                .apply()
            return 0
        }

        var baseline = prefs.getInt(KEY_STEP_BASELINE, raw)
        if (raw < baseline) {
            // Device rebooted; reset baseline cleanly
            baseline = 0
        }
        val daily = (raw - baseline).coerceAtLeast(0)
        prefs.edit()
            .putInt(KEY_STEP_BASELINE, baseline)
            .putInt(KEY_STEP_LAST_RAW, raw)
            .putInt(KEY_STEP_DAILY, daily)
            .apply()
        return daily
    }

    private fun computeHeadingDegrees(
        rotVec: FloatArray?,
        acc: FloatArray?,
        mag: FloatArray?
    ): Int {
        val rMat = FloatArray(9)
        val orient = FloatArray(3)
        if (rotVec != null) {
            SensorManager.getRotationMatrixFromVector(rMat, rotVec)
            SensorManager.getOrientation(rMat, orient)
            val deg = Math.toDegrees(orient[0].toDouble()).toFloat()
            return ((deg + 360f) % 360f).roundToInt()
        }
        if (acc != null && mag != null && SensorManager.getRotationMatrix(rMat, null, acc, mag)) {
            SensorManager.getOrientation(rMat, orient)
            val deg = Math.toDegrees(orient[0].toDouble()).toFloat()
            return ((deg + 360f) % 360f).roundToInt()
        }
        if (mag != null) {
            val deg = Math.toDegrees(atan2(mag[1].toDouble(), mag[0].toDouble())).toFloat()
            return ((deg + 360f) % 360f).roundToInt()
        }
        return 0
    }

    private fun headingToCompass(deg: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg + 22.5) / 45.0).toInt()) % 8
        return dirs[idx]
    }

    private fun appendHistory(snapshot: Map<String, Any?>) {
        try {
            val raw = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
            val arr = JSONArray(raw)
            val item = JSONObject()
            for ((k, v) in snapshot) {
                item.put(k, v ?: JSONObject.NULL)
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
                val map = mutableMapOf<String, Any?>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.opt(k)
                    map[k] = if (v == JSONObject.NULL) null else v
                }
                list.add(map)
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }
}

