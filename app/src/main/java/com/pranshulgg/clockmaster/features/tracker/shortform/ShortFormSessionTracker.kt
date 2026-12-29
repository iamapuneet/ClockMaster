package com.pranshulgg.clockmaster.features.tracker.shortform

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.UUID

/**
 * Tracks monotonic elapsed time and debounced feed transitions for Shorts/Reels.
 * Automatically stops counting when leaving the feed, switching apps, or locking screen.
 */
class ShortFormSessionTracker(
    private val context: Context,
    private val storage: ShortFormStorage,
    private val activePackageProvider: () -> String? = { null }
) {
    companion object {
        private const val CONFIDENCE_THRESHOLD = 0.65f
        private const val SCROLL_DEBOUNCE_MS = 750L
        private const val TRANSITION_DEBOUNCE_MS = 1200L
        private const val RESTRICTION_COOLDOWN_MS = 15_000L
        private const val HEARTBEAT_MS = 1000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var heartbeatRunning = false
    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            if (!tickActiveSession()) {
                heartbeatRunning = false
                return
            }
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    private fun startHeartbeatIfNeeded() {
        if (heartbeatRunning) return
        heartbeatRunning = true
        handler.postDelayed(heartbeatRunnable, HEARTBEAT_MS)
    }

    @Synchronized
    private fun tickActiveSession(): Boolean {
        val current = activeSession ?: return false
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        val fgPkg = activePackageProvider()

        if (!interactive || locked || (fgPkg != null && fgPkg != current.packageName)) {
            closeActiveSession(interrupted = true, nowElapsed = SystemClock.elapsedRealtime(), nowWall = System.currentTimeMillis())
            return false
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val elapsedDuration = (nowElapsed - activeStartElapsedMs).coerceAtLeast(0L)
        activeSession = current.copy(durationMs = elapsedDuration)
        storage.saveOrUpdateSession(activeSession!!)
        evaluatePolicyAndEnforce(activeSession!!, nowElapsed, nowWall)
        return true
    }

    private var activeSession: FeedSession? = null
    private var activeStartElapsedMs: Long = 0L
    private var lastScrollElapsedMs: Long = 0L
    private var lastTransitionElapsedMs: Long = 0L
    private var lastFingerprint: String = ""
    private var lastRestrictionLaunchElapsedMs: Long = 0L
    private var lastEventTypeName: String = "NONE"

    @Synchronized
    fun onDetection(result: DetectionResult, eventTypeName: String) {
        lastEventTypeName = eventTypeName
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()

        val isHighConfidenceFeed = (result.state == FeedState.SHORTS || result.state == FeedState.REELS) &&
            result.confidence >= CONFIDENCE_THRESHOLD

        if (!isHighConfidenceFeed) {
            closeActiveSession(interrupted = false, nowElapsed = nowElapsed, nowWall = nowWall)
            saveDiag(result, activeSession = null)
            return
        }

        val feedType = result.state.name
        val current = activeSession

        if (current == null || current.feedType != feedType || current.dateKey != storage.todayKey(nowWall)) {
            if (current != null) {
                closeActiveSession(interrupted = false, nowElapsed = nowElapsed, nowWall = nowWall)
            }
            activeStartElapsedMs = nowElapsed
            lastFingerprint = result.layoutFingerprint
            activeSession = FeedSession(
                id = "sf_${UUID.randomUUID().toString().substring(0, 8)}",
                packageName = result.packageName,
                feedType = feedType,
                dateKey = storage.todayKey(nowWall),
                startedAtMs = nowWall,
                endedAtMs = null,
                durationMs = 0L,
                maxConfidence = result.confidence,
                detectorVersion = result.detectorVersion,
                interrupted = false
            )
            storage.saveOrUpdateSession(activeSession!!)
            startHeartbeatIfNeeded()
        } else {
            val elapsedDuration = (nowElapsed - activeStartElapsedMs).coerceAtLeast(0L)
            var nextScrolls = current.observedScrolls
            var nextTransitions = current.contentTransitions

            if (eventTypeName == "TYPE_VIEW_SCROLLED" && nowElapsed - lastScrollElapsedMs >= SCROLL_DEBOUNCE_MS) {
                lastScrollElapsedMs = nowElapsed
                nextScrolls += 1
            }

            if (result.layoutFingerprint.isNotEmpty() &&
                result.layoutFingerprint != lastFingerprint &&
                nowElapsed - lastTransitionElapsedMs >= TRANSITION_DEBOUNCE_MS
            ) {
                lastFingerprint = result.layoutFingerprint
                lastTransitionElapsedMs = nowElapsed
                nextTransitions += 1
            }

            activeSession = current.copy(
                durationMs = elapsedDuration,
                maxConfidence = maxOf(current.maxConfidence, result.confidence),
                observedScrolls = nextScrolls,
                contentTransitions = nextTransitions
            )
            storage.saveOrUpdateSession(activeSession!!)
        }

        val updated = activeSession!!
        saveDiag(result, updated)
        evaluatePolicyAndEnforce(updated, nowElapsed, nowWall)
    }

    @Synchronized
    fun onScreenOffOrLeftApp(interrupted: Boolean = true) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        closeActiveSession(interrupted = interrupted, nowElapsed = nowElapsed, nowWall = nowWall)
    }

    @Synchronized
    private fun closeActiveSession(interrupted: Boolean, nowElapsed: Long, nowWall: Long) {
        val current = activeSession ?: return
        val duration = (nowElapsed - activeStartElapsedMs).coerceAtLeast(0L)
        val closed = current.copy(
            endedAtMs = nowWall,
            durationMs = duration,
            interrupted = interrupted
        )
        storage.saveOrUpdateSession(closed)
        activeSession = null
        activeStartElapsedMs = 0L
        lastFingerprint = ""
    }

    private fun evaluatePolicyAndEnforce(session: FeedSession, nowElapsed: Long, nowWall: Long) {
        val policy = storage.loadPolicy()
        val today = storage.todayKey(nowWall)
        val sessionsToday = storage.loadSessions().filter { it.dateKey == today }

        val shortsMs = sessionsToday.filter { it.feedType == "SHORTS" }.sumOf { it.durationMs }
        val reelsMs = sessionsToday.filter { it.feedType == "REELS" }.sumOf { it.durationMs }
        val transitions = sessionsToday.sumOf { it.contentTransitions }

        val eval = ShortFormPolicyEngine.evaluate(
            policy = policy,
            feedType = session.feedType,
            todayShortsMs = shortsMs,
            todayReelsMs = reelsMs,
            todayTransitions = transitions,
            currentSessionMs = session.durationMs,
            overrideUntilMs = storage.getOverrideUntilMs(),
            nowMs = nowWall
        )

        if (eval.shouldBlock && nowElapsed - lastRestrictionLaunchElapsedMs >= RESTRICTION_COOLDOWN_MS) {
            lastRestrictionLaunchElapsedMs = nowElapsed
            storage.appendRestriction(
                RestrictionEvent(
                    id = "rst_${UUID.randomUUID().toString().substring(0, 8)}",
                    feedType = session.feedType,
                    reason = eval.reason,
                    measuredText = eval.measuredText,
                    triggeredAtMs = nowWall
                )
            )
            activeSession = session.copy(enforcementOutcome = "BLOCKED")
            storage.saveOrUpdateSession(activeSession!!)

            val intent = Intent(context, ShortFormRestrictionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra("feedType", session.feedType)
                putExtra("reason", eval.reason)
                putExtra("measuredText", eval.measuredText)
                putExtra("overrideEnabled", policy.temporaryOverrideEnabled)
                putExtra("overrideMinutes", policy.overrideDurationMinutes)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun saveDiag(result: DetectionResult, activeSession: FeedSession?) {
        storage.saveDiagnostics(
            mapOf(
                "foregroundPackage" to result.packageName,
                "detectorState" to result.state.name,
                "confidence" to result.confidence.toDouble(),
                "evidenceLabels" to result.evidenceLabels.joinToString(", "),
                "lastEventType" to lastEventTypeName,
                "lastDetectionMs" to result.timestampMs,
                "activeSessionId" to (activeSession?.id ?: ""),
                "activeSessionDurationMs" to (activeSession?.durationMs ?: 0L),
                "detectorVersion" to result.detectorVersion
            )
        )
    }
}

