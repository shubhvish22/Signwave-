package com.example

import com.example.ml.RawSignPrediction
import com.example.ml.TemporalStabilityFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsensusFilterTest {

    private fun createFilter() = TemporalStabilityFilter(
        confidenceThreshold = 0.82f,
        staticFramesRequired = 6,
        dynamicWindowFrames = 18,
        dynamicConsensusRatio = 0.65f,
        cooldownMs = 2_000L
    )

    @Test
    fun rejectsSingleAndShortFrameSpikesBelowRequiredConsecutiveCount() {
        val filter = createFilter()

        // Single high-confidence spike must not emit
        val singleSpike = filter.process(RawSignPrediction("sign_water", 0.95f, isDynamic = false), 100L)
        assertNull(singleSpike.committedPrediction)
        assertTrue(singleSpike.lockInProgress > 0f)

        // Frames 2 through 5 remain un-committed
        for (frame in 2..5) {
            val update = filter.process(
                RawSignPrediction("sign_water", 0.91f, isDynamic = false),
                frame * 100L
            )
            assertNull("Frame $frame must not commit before 6 consecutive frames", update.committedPrediction)
        }
    }

    @Test
    fun commitsStaticSignOnlyOnSixthConsecutiveMatchingFrame() {
        val filter = createFilter()

        for (frame in 1..5) {
            val update = filter.process(
                RawSignPrediction("sign_good", 0.88f, isDynamic = false),
                frame * 33L
            )
            assertNull(update.committedPrediction)
            assertEquals(frame / 6f, update.lockInProgress, 1e-4f)
        }

        val sixth = filter.process(RawSignPrediction("sign_good", 0.88f, isDynamic = false), 6 * 33L)
        assertNotNull(sixth.committedPrediction)
        assertEquals("sign_good", sixth.committedPrediction?.signId)
        assertEquals(1f, sixth.lockInProgress, 1e-4f)
    }

    @Test
    fun resetsCounterImmediatelyOnLowConfidenceOrDifferentSign() {
        val filter = createFilter()

        // Build 4 frames toward sign_ok
        for (i in 1..4) {
            filter.process(RawSignPrediction("sign_ok", 0.90f, isDynamic = false), i * 50L)
        }

        // Intervening frame below 0.82 threshold resets progress to 0
        val drop = filter.process(RawSignPrediction("sign_ok", 0.79f, isDynamic = false), 250L)
        assertNull(drop.committedPrediction)
        assertEquals(0f, drop.lockInProgress, 1e-4f)

        // Requires full 6 frames again after reset (2 frames is not enough)
        filter.process(RawSignPrediction("sign_ok", 0.90f, isDynamic = false), 300L)
        val afterTwo = filter.process(RawSignPrediction("sign_ok", 0.90f, isDynamic = false), 350L)
        assertNull(afterTwo.committedPrediction)
        assertEquals(2f / 6f, afterTwo.lockInProgress, 1e-4f)

        // Switching to a different sign resets count to 1/6
        val switched = filter.process(RawSignPrediction("sign_stop", 0.92f, isDynamic = false), 400L)
        assertNull(switched.committedPrediction)
        assertEquals(1f / 6f, switched.lockInProgress, 1e-4f)
    }

    @Test
    fun enforcesTwoSecondDeduplicationCooldownWhenHoldingSameSign() {
        val filter = createFilter()

        for (i in 1..6) {
            filter.process(RawSignPrediction("sign_love", 0.93f, isDynamic = false), i * 50L)
        }
        // Committed at t = 300ms; cooldown holds until t = 2300ms

        // Holding same sign continuously within 2.0s must not trigger duplicate emission
        for (t in 400L..2_200L step 100L) {
            val held = filter.process(RawSignPrediction("sign_love", 0.95f, isDynamic = false), t)
            assertNull("Must suppress duplicate at t=$t during cooldown", held.committedPrediction)
            assertEquals(0f, held.lockInProgress, 1e-4f)
        }

        // After 2.0s cooldown expires, 6 consecutive frames allow clean re-emission
        var reCommitted: RawSignPrediction? = null
        for (i in 0 until 6) {
            reCommitted = filter.process(
                RawSignPrediction("sign_love", 0.95f, isDynamic = false),
                2_350L + i * 50L
            ).committedPrediction
        }
        assertNotNull(reCommitted)
        assertEquals("sign_love", reCommitted?.signId)
    }

    @Test
    fun allowsImmediateEmissionOfDifferentSignDuringPreviousSignCooldown() {
        val filter = createFilter()

        for (i in 1..6) {
            filter.process(RawSignPrediction("sign_water", 0.90f, isDynamic = false), i * 40L)
        }
        // Committed sign_water at t = 240ms

        // Immediately switch to sign_stop at t = 300ms (still well inside sign_water's 2.0s cooldown)
        var nextCommit: RawSignPrediction? = null
        for (i in 0 until 6) {
            nextCommit = filter.process(
                RawSignPrediction("sign_stop", 0.91f, isDynamic = false),
                300L + i * 40L
            ).committedPrediction
        }
        assertNotNull(nextCommit)
        assertEquals("sign_stop", nextCommit?.signId)
    }

    @Test
    fun defaultFastFilterCommitsStaticInThreeFramesDynamicInFourAndSurvivesSingleNullFrame() {
        val fastFilter = TemporalStabilityFilter()

        // 2 static frames + 1 transient null frame drop + 3rd matching frame commits cleanly
        val first = fastFilter.process(RawSignPrediction("sign_water", 0.85f, isDynamic = false), 30L)
        assertNull(first.committedPrediction)

        val second = fastFilter.process(RawSignPrediction("sign_water", 0.85f, isDynamic = false), 60L)
        assertNull(second.committedPrediction)
        assertEquals(2f / 3f, second.lockInProgress, 1e-4f)

        val singleDrop = fastFilter.process(null, 90L)
        assertNull(singleDrop.committedPrediction)
        assertEquals("sign_water", singleDrop.candidateSignId)
        assertEquals(2f / 3f, singleDrop.lockInProgress, 1e-4f)

        val third = fastFilter.process(RawSignPrediction("sign_water", 0.85f, isDynamic = false), 120L)
        assertNotNull(third.committedPrediction)
        assertEquals("sign_water", third.committedPrediction?.signId)

        // Dynamic signs commit in 4 matching frames instead of 11
        var dynamicCommit: RawSignPrediction? = null
        for (i in 1..3) {
            val step = fastFilter.process(RawSignPrediction("sign_hello", 0.90f, isDynamic = true), 200L + i * 30L)
            assertNull(step.committedPrediction)
        }
        dynamicCommit = fastFilter.process(RawSignPrediction("sign_hello", 0.90f, isDynamic = true), 320L).committedPrediction
        assertNotNull(dynamicCommit)
        assertEquals("sign_hello", dynamicCommit?.signId)
    }

    @Test
    fun dynamicRingBufferWrapsAroundCleanlyAndDropsOldestEntriesOverMultipleCycles() {
        val fastFilter = TemporalStabilityFilter()

        // Fill and wrap the 8-slot ring buffer with 4 rotating signs; slots 4..11 keep two sign_thank_you entries (indices 7 & 11)
        for (i in 0 until 12) {
            val signId = when (i % 4) {
                0 -> "sign_hello"
                1 -> "sign_please"
                2 -> "sign_water"
                else -> "sign_thank_you"
            }
            val update = fastFilter.process(
                RawSignPrediction(signId, 0.88f, isDynamic = true),
                100L + i * 33L
            )
            assertNull("Mixed dynamic frames must not falsely commit at index $i", update.committedPrediction)
        }

        // First subsequent sign_thank_you brings count to 3/4 (not committed); second brings count to 4/4 -> commits
        val thirdMatch = fastFilter.process(RawSignPrediction("sign_thank_you", 0.92f, isDynamic = true), 600L)
        assertNull(thirdMatch.committedPrediction)
        assertEquals(0.75f, thirdMatch.lockInProgress, 1e-4f)

        val fourthMatch = fastFilter.process(RawSignPrediction("sign_thank_you", 0.92f, isDynamic = true), 633L)
        assertNotNull("Wrapped ring buffer should commit once 4 matching frames fill window", fourthMatch.committedPrediction)
        assertEquals("sign_thank_you", fourthMatch.committedPrediction?.signId)

        // Immediate repeat inside 1s cooldown stays suppressed
        val cooldownSuppressed = fastFilter.process(RawSignPrediction("sign_thank_you", 0.95f, isDynamic = true), 700L)
        assertNull(cooldownSuppressed.committedPrediction)
    }
}
