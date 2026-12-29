package com.pranshulgg.clockmaster.features.tracker.shortform

enum class FeedState {
    SHORTS,
    REELS,
    NORMAL_VIDEO,
    OTHER_APP_SCREEN,
    UNKNOWN
}

data class DetectionResult(
    val packageName: String,
    val state: FeedState,
    val confidence: Float,
    val evidenceLabels: List<String>,
    val layoutFingerprint: String,
    val detectorVersion: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ShortFormPolicy(
    val shortsDailyLimitMinutes: Int = 60,
    val reelsDailyLimitMinutes: Int = 60,
    val combinedDailyLimitMinutes: Int = 90,
    val maxFeedTransitionsPerDay: Int = 150,
    val maxSessionMinutes: Int = 30,
    val breakDurationMinutes: Int = 10,
    val warningThresholdPercent: Int = 80,
    val allowedStartMinute: Int = 0, // 00:00
    val allowedEndMinute: Int = 1439, // 23:59
    val blockingEnabled: Boolean = false,
    val temporaryOverrideEnabled: Boolean = true,
    val overrideDurationMinutes: Int = 5,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun validated(): ShortFormPolicy {
        return copy(
            shortsDailyLimitMinutes = shortsDailyLimitMinutes.coerceIn(0, 1440),
            reelsDailyLimitMinutes = reelsDailyLimitMinutes.coerceIn(0, 1440),
            combinedDailyLimitMinutes = combinedDailyLimitMinutes.coerceIn(0, 1440),
            maxFeedTransitionsPerDay = maxFeedTransitionsPerDay.coerceIn(0, 5000),
            maxSessionMinutes = maxSessionMinutes.coerceIn(1, 480),
            breakDurationMinutes = breakDurationMinutes.coerceIn(1, 180),
            warningThresholdPercent = warningThresholdPercent.coerceIn(10, 99),
            allowedStartMinute = allowedStartMinute.coerceIn(0, 1439),
            allowedEndMinute = allowedEndMinute.coerceIn(0, 1439),
            overrideDurationMinutes = overrideDurationMinutes.coerceIn(1, 60)
        )
    }
}

data class FeedSession(
    val id: String,
    val packageName: String,
    val feedType: String,
    val dateKey: String,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val durationMs: Long,
    val maxConfidence: Float,
    val detectorVersion: String,
    val interrupted: Boolean,
    val observedScrolls: Int = 0,
    val contentTransitions: Int = 0,
    val enforcementOutcome: String = "NONE"
)

data class FeedActivityEvent(
    val id: String,
    val sessionId: String,
    val packageName: String,
    val feedType: String,
    val eventType: String, // OBSERVED_SCROLL or CONTENT_TRANSITION
    val timestampMs: Long,
    val confidence: Float
)

data class RestrictionEvent(
    val id: String,
    val feedType: String,
    val reason: String,
    val measuredText: String,
    val triggeredAtMs: Long,
    val overrideUsed: Boolean = false
)

