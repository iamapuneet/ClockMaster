package com.pranshulgg.clockmaster

import com.pranshulgg.clockmaster.core.database.MIGRATION_9_10
import com.pranshulgg.clockmaster.features.tracker.shortform.ShortFormPolicy
import com.pranshulgg.clockmaster.features.tracker.shortform.ShortFormPolicyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerMigrationAndPolicyTest {

    @Test
    fun migration9To10HasExpectedVersionRange() {
        assertEquals(9, MIGRATION_9_10.startVersion)
        assertEquals(10, MIGRATION_9_10.endVersion)
    }

    @Test
    fun shortFormPolicyEngineTriggersBlockWhenDailyLimitReached() {
        val policy = ShortFormPolicy(
            shortsDailyLimitMinutes = 30,
            combinedDailyLimitMinutes = 60,
            blockingEnabled = true
        )
        val eval = ShortFormPolicyEngine.evaluate(
            policy = policy,
            feedType = "SHORTS",
            todayShortsMs = 31L * 60_000L,
            todayReelsMs = 0L,
            todayTransitions = 10,
            currentSessionMs = 5L * 60_000L,
            overrideUntilMs = 0L
        )
        assertTrue(eval.shouldWarn)
        assertTrue(eval.shouldBlock)
    }

    @Test
    fun shortFormPolicyEngineRespectsTemporaryOverride() {
        val now = 1_000_000L
        val policy = ShortFormPolicy(
            shortsDailyLimitMinutes = 30,
            blockingEnabled = true
        )
        val eval = ShortFormPolicyEngine.evaluate(
            policy = policy,
            feedType = "SHORTS",
            todayShortsMs = 40L * 60_000L,
            todayReelsMs = 0L,
            todayTransitions = 10,
            currentSessionMs = 5L * 60_000L,
            overrideUntilMs = now + 60_000L,
            nowMs = now
        )
        assertFalse(eval.shouldWarn)
        assertFalse(eval.shouldBlock)
    }
}
