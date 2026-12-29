package com.pranshulgg.clockmaster.features.tracker.shortform

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Confidence-based detector for YouTube Shorts.
 * Explicitly excludes normal video playback, home feed, search, comments, and channel pages,
 * while ensuring a minimized background watch_player or Shorts progress bar never overrides
 * an active Shorts feed surface.
 */
object YouTubeShortsDetector {
    const val PACKAGE_NAME = "com.google.android.youtube"
    const val DETECTOR_VERSION = "yt_shorts_v1.3"

    private data class TreeSignals(
        var hasShortsContainerId: Boolean = false,
        var hasNormalPlayerId: Boolean = false,
        var hasFullscreenBtn: Boolean = false,
        var hasSelectedShortsTab: Boolean = false,
        var hasShortsActionCluster: Boolean = false,
        var hasSearchOrCommentsOrChannel: Boolean = false,
        var hasFullScreenVerticalPager: Boolean = false,
        var actionHits: Int = 0,
        var fingerprintSeed: Int = 17
    )

    fun detect(root: AccessibilityNodeInfo?, screenWidth: Int, screenHeight: Int): DetectionResult {
        if (root == null) {
            return DetectionResult(
                packageName = PACKAGE_NAME,
                state = FeedState.UNKNOWN,
                confidence = 0f,
                evidenceLabels = listOf("NULL_ROOT"),
                layoutFingerprint = "yt_null",
                detectorVersion = DETECTOR_VERSION
            )
        }

        val signals = TreeSignals()
        traverse(root, 0, signals, screenWidth, screenHeight)

        val evidence = mutableListOf<String>()

        // Only treat as normal video if Shorts container/action cluster is NOT active
        if ((signals.hasNormalPlayerId || signals.hasFullscreenBtn) &&
            !signals.hasShortsContainerId &&
            !signals.hasShortsActionCluster
        ) {
            evidence.add("NORMAL_VIDEO_PLAYER")
            return DetectionResult(
                packageName = PACKAGE_NAME,
                state = FeedState.NORMAL_VIDEO,
                confidence = 0.92f,
                evidenceLabels = evidence,
                layoutFingerprint = "yt_normal_${signals.fingerprintSeed}",
                detectorVersion = DETECTOR_VERSION
            )
        }

        if (signals.hasSearchOrCommentsOrChannel &&
            !signals.hasShortsContainerId &&
            !signals.hasShortsActionCluster
        ) {
            evidence.add("OTHER_YOUTUBE_SURFACE")
            return DetectionResult(
                packageName = PACKAGE_NAME,
                state = FeedState.OTHER_APP_SCREEN,
                confidence = 0.85f,
                evidenceLabels = evidence,
                layoutFingerprint = "yt_other_${signals.fingerprintSeed}",
                detectorVersion = DETECTOR_VERSION
            )
        }

        var score = 0f
        if (signals.hasShortsContainerId) {
            score += 0.45f
            evidence.add("SHORTS_CONTAINER_STRUCTURE")
        }
        if (signals.hasSelectedShortsTab) {
            score += 0.25f
            evidence.add("SHORTS_NAV_SELECTED")
        }
        if (signals.hasFullScreenVerticalPager) {
            score += 0.20f
            evidence.add("VERTICAL_FEED_LAYOUT")
        }
        if (signals.hasShortsActionCluster) {
            score += 0.25f
            evidence.add("SHORTS_ACTION_CLUSTER")
        }

        val clamped = score.coerceIn(0f, 1f)
        val state = when {
            clamped >= 0.65f -> FeedState.SHORTS
            clamped >= 0.40f -> FeedState.UNKNOWN
            else -> FeedState.OTHER_APP_SCREEN
        }

        if (evidence.isEmpty()) {
            evidence.add("UNKNOWN_LAYOUT")
        }

        return DetectionResult(
            packageName = PACKAGE_NAME,
            state = state,
            confidence = clamped,
            evidenceLabels = evidence,
            layoutFingerprint = "yt_${signals.fingerprintSeed}",
            detectorVersion = DETECTOR_VERSION
        )
    }

    private fun traverse(
        node: AccessibilityNodeInfo,
        depth: Int,
        signals: TreeSignals,
        screenW: Int,
        screenH: Int
    ) {
        if (depth > 18) return

        val viewId = node.viewIdResourceName?.lowercase() ?: ""
        val cls = node.className?.toString()?.lowercase() ?: ""
        val desc = node.contentDescription?.toString()?.lowercase() ?: ""
        val text = node.text?.toString()?.lowercase() ?: ""

        // Exclusion signals: standard YouTube watch player, fullscreen button, comments, search
        if (viewId.contains("fullscreen_button")) {
            signals.hasFullscreenBtn = true
        }
        if (viewId.contains("watch_player") ||
            viewId.contains("player_control") ||
            viewId.contains("next_gen_watch")
        ) {
            signals.hasNormalPlayerId = true
        }

        if (viewId.contains("search_edit_text") ||
            viewId.contains("comment_composer")
        ) {
            signals.hasSearchOrCommentsOrChannel = true
        }

        // Positive Shorts signals
        if (viewId.contains("reel_recycler") ||
            viewId.contains("reel_player") ||
            viewId.contains("shorts_player") ||
            viewId.contains("reel_watch") ||
            viewId.contains("shorts_container") ||
            viewId.contains("reel_progress")
        ) {
            signals.hasShortsContainerId = true
        }

        if ((desc == "shorts" || text == "shorts") && node.isSelected) {
            signals.hasSelectedShortsTab = true
        }

        if (desc.contains("remix") ||
            desc.contains("dislike") ||
            desc.contains("like this video") ||
            desc.contains("comment") ||
            viewId.contains("reel_action_bar") ||
            viewId.contains("shorts_pivot_button") ||
            viewId.contains("reel_channel_bar") ||
            viewId.contains("reel_dyn_share") ||
            viewId.contains("reel_dyn_comment")
        ) {
            signals.actionHits++
            if (signals.actionHits >= 2 ||
                viewId.contains("reel_action_bar") ||
                desc.contains("remix")
            ) {
                signals.hasShortsActionCluster = true
            }
        }

        if (cls.contains("viewpager") || cls.contains("recyclerview")) {
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (screenW > 0 && screenH > 0 &&
                rect.width() >= screenW * 0.80 &&
                rect.height() >= screenH * 0.68
            ) {
                signals.hasFullScreenVerticalPager = true
                signals.fingerprintSeed = 31 * signals.fingerprintSeed + rect.top + node.childCount
            }
        }

        val count = node.childCount.coerceAtMost(28)
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            try {
                traverse(child, depth + 1, signals, screenW, screenH)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }
}

