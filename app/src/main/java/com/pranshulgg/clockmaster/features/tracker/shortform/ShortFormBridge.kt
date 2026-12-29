package com.pranshulgg.clockmaster.features.tracker.shortform

import android.content.Context
import android.content.Intent
import android.provider.Settings

class ShortFormBridge(private val context: Context) {

    private val storage = ShortFormStorage(context)

    fun isAccessibilityEnabled(): Boolean = ShortFormAccessibilityService.isEnabled(context)

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun getSummary(): Map<String, Any?> {
        val today = storage.todayKey()
        val sessions = storage.loadSessions()
        val todaySessions = sessions.filter { it.dateKey == today }
        val policy = storage.loadPolicy()
        val restrictions = storage.loadRestrictions()

        val shortsMs = todaySessions.filter { it.feedType == "SHORTS" }.sumOf { it.durationMs }
        val reelsMs = todaySessions.filter { it.feedType == "REELS" }.sumOf { it.durationMs }
        val combinedMs = shortsMs + reelsMs
        val transitions = todaySessions.sumOf { it.contentTransitions }
        val scrolls = todaySessions.sumOf { it.observedScrolls }

        val eval = ShortFormPolicyEngine.evaluate(
            policy = policy,
            feedType = "COMBINED",
            todayShortsMs = shortsMs,
            todayReelsMs = reelsMs,
            todayTransitions = transitions,
            currentSessionMs = 0L,
            overrideUntilMs = storage.getOverrideUntilMs()
        )

        return mapOf(
            "date" to today,
            "accessibilityEnabled" to isAccessibilityEnabled(),
            "shortsDurationMs" to shortsMs,
            "reelsDurationMs" to reelsMs,
            "combinedDurationMs" to combinedMs,
            "remainingCombinedMinutes" to eval.remainingCombinedMinutes,
            "observedScrolls" to scrolls,
            "contentTransitions" to transitions,
            "sessionsCount" to todaySessions.size,
            "blocksToday" to restrictions.count { storage.todayKey(it.triggeredAtMs) == today },
            "policy" to policyToMap(policy),
            "diagnostics" to storage.loadDiagnostics(),
            "recentSessions" to sessions.take(25).map { sessionToMap(it) },
            "recentRestrictions" to restrictions.take(20).map { restrictionToMap(it) }
        )
    }

    fun savePolicy(raw: Map<String, Any?>): Map<String, Any?> {
        val current = storage.loadPolicy()
        val next = ShortFormPolicy(
            shortsDailyLimitMinutes = (raw["shortsDailyLimitMinutes"] as? Number)?.toInt()
                ?: current.shortsDailyLimitMinutes,
            reelsDailyLimitMinutes = (raw["reelsDailyLimitMinutes"] as? Number)?.toInt()
                ?: current.reelsDailyLimitMinutes,
            combinedDailyLimitMinutes = (raw["combinedDailyLimitMinutes"] as? Number)?.toInt()
                ?: current.combinedDailyLimitMinutes,
            maxFeedTransitionsPerDay = (raw["maxFeedTransitionsPerDay"] as? Number)?.toInt()
                ?: current.maxFeedTransitionsPerDay,
            maxSessionMinutes = (raw["maxSessionMinutes"] as? Number)?.toInt()
                ?: current.maxSessionMinutes,
            breakDurationMinutes = (raw["breakDurationMinutes"] as? Number)?.toInt()
                ?: current.breakDurationMinutes,
            warningThresholdPercent = (raw["warningThresholdPercent"] as? Number)?.toInt()
                ?: current.warningThresholdPercent,
            allowedStartMinute = (raw["allowedStartMinute"] as? Number)?.toInt()
                ?: current.allowedStartMinute,
            allowedEndMinute = (raw["allowedEndMinute"] as? Number)?.toInt()
                ?: current.allowedEndMinute,
            blockingEnabled = (raw["blockingEnabled"] as? Boolean) ?: current.blockingEnabled,
            temporaryOverrideEnabled = (raw["temporaryOverrideEnabled"] as? Boolean)
                ?: current.temporaryOverrideEnabled,
            overrideDurationMinutes = (raw["overrideDurationMinutes"] as? Number)?.toInt()
                ?: current.overrideDurationMinutes,
            updatedAtMs = (raw["updatedAtMs"] as? Number)?.toLong()
                ?: System.currentTimeMillis()
        )
        val saved = storage.savePolicy(next)
        return policyToMap(saved)
    }

    fun grantTemporaryOverride(minutes: Int?): Long {
        val mins = minutes ?: storage.loadPolicy().overrideDurationMinutes
        val until = System.currentTimeMillis() + mins.coerceIn(1, 60) * 60_000L
        storage.setOverrideUntilMs(until)
        return until
    }

    fun clearData() {
        storage.clearAllData()
    }

    private fun policyToMap(p: ShortFormPolicy): Map<String, Any?> = mapOf(
        "shortsDailyLimitMinutes" to p.shortsDailyLimitMinutes,
        "reelsDailyLimitMinutes" to p.reelsDailyLimitMinutes,
        "combinedDailyLimitMinutes" to p.combinedDailyLimitMinutes,
        "maxFeedTransitionsPerDay" to p.maxFeedTransitionsPerDay,
        "maxSessionMinutes" to p.maxSessionMinutes,
        "breakDurationMinutes" to p.breakDurationMinutes,
        "warningThresholdPercent" to p.warningThresholdPercent,
        "allowedStartMinute" to p.allowedStartMinute,
        "allowedEndMinute" to p.allowedEndMinute,
        "blockingEnabled" to p.blockingEnabled,
        "temporaryOverrideEnabled" to p.temporaryOverrideEnabled,
        "overrideDurationMinutes" to p.overrideDurationMinutes,
        "updatedAtMs" to p.updatedAtMs
    )

    private fun sessionToMap(s: FeedSession): Map<String, Any?> = mapOf(
        "id" to s.id,
        "packageName" to s.packageName,
        "feedType" to s.feedType,
        "dateKey" to s.dateKey,
        "startedAtMs" to s.startedAtMs,
        "endedAtMs" to s.endedAtMs,
        "durationMs" to s.durationMs,
        "maxConfidence" to s.maxConfidence.toDouble(),
        "detectorVersion" to s.detectorVersion,
        "interrupted" to s.interrupted,
        "observedScrolls" to s.observedScrolls,
        "contentTransitions" to s.contentTransitions,
        "enforcementOutcome" to s.enforcementOutcome
    )

    private fun restrictionToMap(r: RestrictionEvent): Map<String, Any?> = mapOf(
        "id" to r.id,
        "feedType" to r.feedType,
        "reason" to r.reason,
        "measuredText" to r.measuredText,
        "triggeredAtMs" to r.triggeredAtMs,
        "overrideUsed" to r.overrideUsed
    )
}

