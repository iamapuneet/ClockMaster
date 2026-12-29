package com.pranshulgg.clockmaster.features.tracker.shortform

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ShortFormStorage(context: Context) {
    companion object {
        private const val PREF_NAME = "dw_shortform_wellbeing_prefs"
        private const val KEY_POLICY = "policy_json"
        private const val KEY_SESSIONS = "sessions_json"
        private const val KEY_RESTRICTIONS = "restrictions_json"
        private const val KEY_OVERRIDE_UNTIL = "override_until_ms"
        private const val KEY_DIAGNOSTICS = "diagnostics_json"
        private const val MAX_SESSIONS = 150
        private const val MAX_RESTRICTIONS = 60
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun todayKey(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
    }

    @Synchronized
    fun loadPolicy(): ShortFormPolicy {
        val raw = prefs.getString(KEY_POLICY, null) ?: return ShortFormPolicy()
        return try {
            val obj = JSONObject(raw)
            ShortFormPolicy(
                shortsDailyLimitMinutes = obj.optInt("shortsDailyLimitMinutes", 60),
                reelsDailyLimitMinutes = obj.optInt("reelsDailyLimitMinutes", 60),
                combinedDailyLimitMinutes = obj.optInt("combinedDailyLimitMinutes", 90),
                maxFeedTransitionsPerDay = obj.optInt("maxFeedTransitionsPerDay", 150),
                maxSessionMinutes = obj.optInt("maxSessionMinutes", 30),
                breakDurationMinutes = obj.optInt("breakDurationMinutes", 10),
                warningThresholdPercent = obj.optInt("warningThresholdPercent", 80),
                allowedStartMinute = obj.optInt("allowedStartMinute", 0),
                allowedEndMinute = obj.optInt("allowedEndMinute", 1439),
                blockingEnabled = obj.optBoolean("blockingEnabled", false),
                temporaryOverrideEnabled = obj.optBoolean("temporaryOverrideEnabled", true),
                overrideDurationMinutes = obj.optInt("overrideDurationMinutes", 5),
                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
            ).validated()
        } catch (_: Exception) {
            ShortFormPolicy()
        }
    }

    @Synchronized
    fun savePolicy(policy: ShortFormPolicy): ShortFormPolicy {
        val ts = if (policy.updatedAtMs > 0L) policy.updatedAtMs else System.currentTimeMillis()
        val clean = policy.validated().copy(updatedAtMs = ts)
        val obj = JSONObject().apply {
            put("shortsDailyLimitMinutes", clean.shortsDailyLimitMinutes)
            put("reelsDailyLimitMinutes", clean.reelsDailyLimitMinutes)
            put("combinedDailyLimitMinutes", clean.combinedDailyLimitMinutes)
            put("maxFeedTransitionsPerDay", clean.maxFeedTransitionsPerDay)
            put("maxSessionMinutes", clean.maxSessionMinutes)
            put("breakDurationMinutes", clean.breakDurationMinutes)
            put("warningThresholdPercent", clean.warningThresholdPercent)
            put("allowedStartMinute", clean.allowedStartMinute)
            put("allowedEndMinute", clean.allowedEndMinute)
            put("blockingEnabled", clean.blockingEnabled)
            put("temporaryOverrideEnabled", clean.temporaryOverrideEnabled)
            put("overrideDurationMinutes", clean.overrideDurationMinutes)
            put("updatedAtMs", clean.updatedAtMs)
        }
        prefs.edit().putString(KEY_POLICY, obj.toString()).apply()
        return clean
    }

    @Synchronized
    fun getOverrideUntilMs(): Long = prefs.getLong(KEY_OVERRIDE_UNTIL, 0L)

    @Synchronized
    fun setOverrideUntilMs(untilMs: Long) {
        prefs.edit().putLong(KEY_OVERRIDE_UNTIL, untilMs).apply()
    }

    @Synchronized
    fun saveOrUpdateSession(session: FeedSession) {
        val list = loadSessions().toMutableList()
        val idx = list.indexOfFirst { it.id == session.id }
        if (idx >= 0) {
            list[idx] = session
        } else {
            list.add(0, session)
        }
        val trimmed = list.take(MAX_SESSIONS)
        val arr = JSONArray()
        for (s in trimmed) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("packageName", s.packageName)
                put("feedType", s.feedType)
                put("dateKey", s.dateKey)
                put("startedAtMs", s.startedAtMs)
                put("endedAtMs", s.endedAtMs ?: JSONObject.NULL)
                put("durationMs", s.durationMs)
                put("maxConfidence", s.maxConfidence.toDouble())
                put("detectorVersion", s.detectorVersion)
                put("interrupted", s.interrupted)
                put("observedScrolls", s.observedScrolls)
                put("contentTransitions", s.contentTransitions)
                put("enforcementOutcome", s.enforcementOutcome)
            })
        }
        prefs.edit().putString(KEY_SESSIONS, arr.toString()).apply()
    }

    @Synchronized
    fun loadSessions(): List<FeedSession> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<FeedSession>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    FeedSession(
                        id = obj.optString("id"),
                        packageName = obj.optString("packageName"),
                        feedType = obj.optString("feedType"),
                        dateKey = obj.optString("dateKey"),
                        startedAtMs = obj.optLong("startedAtMs"),
                        endedAtMs = if (obj.isNull("endedAtMs")) null else obj.optLong("endedAtMs"),
                        durationMs = obj.optLong("durationMs"),
                        maxConfidence = obj.optDouble("maxConfidence", 0.0).toFloat(),
                        detectorVersion = obj.optString("detectorVersion"),
                        interrupted = obj.optBoolean("interrupted", false),
                        observedScrolls = obj.optInt("observedScrolls", 0),
                        contentTransitions = obj.optInt("contentTransitions", 0),
                        enforcementOutcome = obj.optString("enforcementOutcome", "NONE")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun appendRestriction(event: RestrictionEvent) {
        val list = loadRestrictions().toMutableList()
        list.add(0, event)
        val trimmed = list.take(MAX_RESTRICTIONS)
        val arr = JSONArray()
        for (r in trimmed) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("feedType", r.feedType)
                put("reason", r.reason)
                put("measuredText", r.measuredText)
                put("triggeredAtMs", r.triggeredAtMs)
                put("overrideUsed", r.overrideUsed)
            })
        }
        prefs.edit().putString(KEY_RESTRICTIONS, arr.toString()).apply()
    }

    @Synchronized
    fun loadRestrictions(): List<RestrictionEvent> {
        val raw = prefs.getString(KEY_RESTRICTIONS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<RestrictionEvent>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    RestrictionEvent(
                        id = obj.optString("id"),
                        feedType = obj.optString("feedType"),
                        reason = obj.optString("reason"),
                        measuredText = obj.optString("measuredText"),
                        triggeredAtMs = obj.optLong("triggeredAtMs"),
                        overrideUsed = obj.optBoolean("overrideUsed", false)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveDiagnostics(diag: Map<String, Any?>) {
        val obj = JSONObject(diag)
        prefs.edit().putString(KEY_DIAGNOSTICS, obj.toString()).apply()
    }

    @Synchronized
    fun loadDiagnostics(): Map<String, Any?> {
        val raw = prefs.getString(KEY_DIAGNOSTICS, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Any?>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.opt(k)
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    @Synchronized
    fun clearAllData() {
        prefs.edit()
            .remove(KEY_SESSIONS)
            .remove(KEY_RESTRICTIONS)
            .remove(KEY_DIAGNOSTICS)
            .remove(KEY_OVERRIDE_UNTIL)
            .apply()
    }
}

