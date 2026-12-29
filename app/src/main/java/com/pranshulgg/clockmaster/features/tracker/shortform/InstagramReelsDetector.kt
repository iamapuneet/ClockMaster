package com.pranshulgg.clockmaster.features.tracker.shortform

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Confidence-based detector for Instagram Reels.
 * Explicitly excludes Stories, Direct Messages, Home Feed, Explore, Profile, and standard posts.
 */
object InstagramReelsDetector {
    const val PACKAGE_NAME = "com.instagram.android"
    const val DETECTOR_VERSION = "ig_reels_v1.3"

    private data class TreeSignals(
        var hasReelsContainerId: Boolean = false,
        var hasStoriesOrDmOrProfile: Boolean = false,
        var hasSelectedReelsTab: Boolean = false,
        var hasReelsActionCluster: Boolean = false,
        var hasFullScreenVerticalPager: Boolean = false,
        var actionHits: Int = 0,
        var fingerprintSeed: Int = 23
    )

    fun detect(root: AccessibilityNodeInfo?, screenWidth: Int, screenHeight: Int): DetectionResult {
        if (root == null) {
            return DetectionResult(
                packageName = PACKAGE_NAME,
                state = FeedState.UNKNOWN,
                confidence = 0f,
                evidenceLabels = listOf("NULL_ROOT"),
                layoutFingerprint = "ig_null",
                detectorVersion = DETECTOR_VERSION
            )
        }

        val signals = TreeSignals()
        traverse(root, 0, signals, screenWidth, screenHeight)

        val evidence = mutableListOf<String>()

        if (signals.hasStoriesOrDmOrProfile &&
            !signals.hasReelsContainerId &&
            !signals.hasReelsActionCluster
        ) {
            evidence.add("OTHER_INSTAGRAM_SURFACE")
            return DetectionResult(
                packageName = PACKAGE_NAME,
                state = FeedState.OTHER_APP_SCREEN,
                confidence = 0.88f,
                evidenceLabels = evidence,
                layoutFingerprint = "ig_other_${signals.fingerprintSeed}",
                detectorVersion = DETECTOR_VERSION
            )
        }

        var score = 0f
        if (signals.hasReelsContainerId) {
            score += 0.45f
            evidence.add("REELS_VIEW_STRUCTURE")
        }
        if (signals.hasSelectedReelsTab) {
            score += 0.25f
            evidence.add("REELS_NAV_SELECTED")
        }
        if (signals.hasFullScreenVerticalPager) {
            score += 0.20f
            evidence.add("VERTICAL_FEED_LAYOUT")
        }
        if (signals.hasReelsActionCluster) {
            score += 0.25f
            evidence.add("REELS_ACTION_CLUSTER")
        }

        val clamped = score.coerceIn(0f, 1f)
        val state = when {
            clamped >= 0.65f -> FeedState.REELS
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
            layoutFingerprint = "ig_${signals.fingerprintSeed}",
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

        // Stories, Direct Messages, Profile, Feed exclusion
        if (viewId.contains("reel_viewer_progress_bar") ||
            viewId.contains("stories_progress") ||
            viewId.contains("direct_thread") ||
            viewId.contains("message_list") ||
            viewId.contains("profile_header") ||
            viewId.contains("row_feed_photo")
        ) {
            signals.hasStoriesOrDmOrProfile = true
        }

        // Reels-specific container IDs (Instagram refers to Reels internally as "clips")
        if (viewId.contains("clips_viewer") ||
            viewId.contains("clips_swipe_refresh") ||
            viewId.contains("clips_video") ||
            viewId.contains("clips_ufi") ||
            viewId.contains("clips_media")
        ) {
            signals.hasReelsContainerId = true
        }

        if ((desc == "reels" || text == "reels") && node.isSelected) {
            signals.hasSelectedReelsTab = true
        }

        if (viewId.contains("clips_audio") ||
            desc.contains("original audio") ||
            desc.contains("audio page") ||
            viewId.contains("clips_author") ||
            viewId.contains("clips_like") ||
            viewId.contains("clips_comment")
        ) {
            signals.actionHits++
            if (signals.actionHits >= 1) {
                signals.hasReelsActionCluster = true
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

