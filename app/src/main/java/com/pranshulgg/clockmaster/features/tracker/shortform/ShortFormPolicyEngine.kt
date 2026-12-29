package com.pranshulgg.clockmaster.features.tracker.shortform

import java.util.Calendar

data class PolicyEvaluation(
    val shouldWarn: Boolean = false,
    val shouldBlock: Boolean = false,
    val reason: String = "",
    val measuredText: String = "",
    val remainingCombinedMinutes: Int = 0
)

object ShortFormPolicyEngine {

    fun isWithinSchedule(
        nowMs: Long,
        startMinute: Int,
        endMinute: Int
    ): Boolean {
        if (startMinute == 0 && endMinute >= 1439) return true
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (startMinute <= endMinute) {
            minuteOfDay in startMinute..endMinute
        } else {
            // Handles overnight schedule (e.g., 21:00 to 07:00)
            minuteOfDay >= startMinute || minuteOfDay <= endMinute
        }
    }

    fun evaluate(
        policy: ShortFormPolicy,
        feedType: String,
        todayShortsMs: Long,
        todayReelsMs: Long,
        todayTransitions: Int,
        currentSessionMs: Long,
        overrideUntilMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): PolicyEvaluation {
        val combinedMs = todayShortsMs + todayReelsMs
        val combinedLimitMs = policy.combinedDailyLimitMinutes * 60_000L
        val remainingCombined = if (policy.combinedDailyLimitMinutes <= 0) {
            0
        } else {
            ((combinedLimitMs - combinedMs).coerceAtLeast(0L) / 60_000L).toInt()
        }

        if (overrideUntilMs > nowMs) {
            return PolicyEvaluation(
                shouldWarn = false,
                shouldBlock = false,
                remainingCombinedMinutes = remainingCombined
            )
        }

        if (!isWithinSchedule(nowMs, policy.allowedStartMinute, policy.allowedEndMinute)) {
            return PolicyEvaluation(
                shouldWarn = true,
                shouldBlock = policy.blockingEnabled,
                reason = "Outside allowed schedule",
                measuredText = "Allowed window: ${formatMin(policy.allowedStartMinute)} - ${formatMin(policy.allowedEndMinute)}",
                remainingCombinedMinutes = remainingCombined
            )
        }

        if (feedType == "SHORTS" && policy.shortsDailyLimitMinutes > 0) {
            val limitMs = policy.shortsDailyLimitMinutes * 60_000L
            if (todayShortsMs >= limitMs) {
                return PolicyEvaluation(
                    shouldWarn = true,
                    shouldBlock = policy.blockingEnabled,
                    reason = "Daily YouTube Shorts limit reached",
                    measuredText = "${todayShortsMs / 60_000L}m / ${policy.shortsDailyLimitMinutes}m",
                    remainingCombinedMinutes = remainingCombined
                )
            }
        }

        if (feedType == "REELS" && policy.reelsDailyLimitMinutes > 0) {
            val limitMs = policy.reelsDailyLimitMinutes * 60_000L
            if (todayReelsMs >= limitMs) {
                return PolicyEvaluation(
                    shouldWarn = true,
                    shouldBlock = policy.blockingEnabled,
                    reason = "Daily Instagram Reels limit reached",
                    measuredText = "${todayReelsMs / 60_000L}m / ${policy.reelsDailyLimitMinutes}m",
                    remainingCombinedMinutes = remainingCombined
                )
            }
        }

        if (policy.combinedDailyLimitMinutes > 0 && combinedMs >= combinedLimitMs) {
            return PolicyEvaluation(
                shouldWarn = true,
                shouldBlock = policy.blockingEnabled,
                reason = "Combined daily short-video limit reached",
                measuredText = "${combinedMs / 60_000L}m / ${policy.combinedDailyLimitMinutes}m",
                remainingCombinedMinutes = 0
            )
        }

        if (policy.maxFeedTransitionsPerDay > 0 && todayTransitions >= policy.maxFeedTransitionsPerDay) {
            return PolicyEvaluation(
                shouldWarn = true,
                shouldBlock = policy.blockingEnabled,
                reason = "Daily feed transition limit reached",
                measuredText = "$todayTransitions / ${policy.maxFeedTransitionsPerDay} transitions",
                remainingCombinedMinutes = remainingCombined
            )
        }

        if (policy.maxSessionMinutes > 0 && currentSessionMs >= policy.maxSessionMinutes * 60_000L) {
            return PolicyEvaluation(
                shouldWarn = true,
                shouldBlock = policy.blockingEnabled,
                reason = "Maximum single session duration reached",
                measuredText = "${currentSessionMs / 60_000L}m / ${policy.maxSessionMinutes}m",
                remainingCombinedMinutes = remainingCombined
            )
        }

        val warnRatio = policy.warningThresholdPercent / 100.0
        val shouldWarn = policy.combinedDailyLimitMinutes > 0 &&
            combinedMs >= (combinedLimitMs * warnRatio).toLong()

        return PolicyEvaluation(
            shouldWarn = shouldWarn,
            shouldBlock = false,
            remainingCombinedMinutes = remainingCombined
        )
    }

    private fun formatMin(totalMin: Int): String {
        val h = (totalMin / 60) % 24
        val m = totalMin % 60
        return "%02d:%02d".format(h, m)
    }
}

