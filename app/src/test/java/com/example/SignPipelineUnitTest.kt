package com.example

import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository
import com.example.ml.HandPoint3D
import com.example.ml.LandmarkNormalizer
import com.example.ml.PhraseAssembler
import com.example.ml.RawSignPrediction
import com.example.ml.TemporalStabilityFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignPipelineUnitTest {

    @Test
    fun landmarkNormalizer_centersAtWristAndMirrorsFrontCamera() {
        val raw = List(21) { idx ->
            when (idx) {
                0 -> HandPoint3D(0.40f, 0.70f, 0.0f)
                9 -> HandPoint3D(0.40f, 0.50f, 0.0f)
                8 -> HandPoint3D(0.30f, 0.30f, 0.0f)
                else -> HandPoint3D(0.40f, 0.60f, 0.0f)
            }
        }

        val backHand = LandmarkNormalizer.normalizeHand(raw, isFrontCamera = false)
        val frontHand = LandmarkNormalizer.normalizeHand(raw, isFrontCamera = true)

        assertNotNull(backHand)
        assertNotNull(frontHand)
        assertEquals(0f, backHand!!.landmarks[0].x, 1e-4f)
        assertEquals(0f, backHand.landmarks[0].y, 1e-4f)
        // Front camera mirrors X around 0.5f so relative X sign flips
        assertEquals(-backHand.landmarks[8].x, frontHand!!.landmarks[8].x, 1e-4f)
        assertEquals(backHand.landmarks[8].y, frontHand.landmarks[8].y, 1e-4f)
    }

    @Test
    fun temporalStabilityFilter_enforcesThresholdFramesAndCooldown() {
        val filter = TemporalStabilityFilter(
            confidenceThreshold = 0.82f,
            staticFramesRequired = 6,
            cooldownMs = 2_000L
        )

        // Low confidence frames never advance lock-in
        val lowRes = filter.process(RawSignPrediction("sign_water", 0.75f, false), 100L)
        assertEquals(0f, lowRes.lockInProgress, 1e-4f)
        assertNull(lowRes.committedPrediction)

        // 5 consecutive high-confidence frames build progress without committing
        for (i in 1..5) {
            val update = filter.process(RawSignPrediction("sign_water", 0.90f, false), 100L * i)
            assertNull(update.committedPrediction)
            assertTrue(update.lockInProgress > 0f)
        }

        // 6th frame commits
        val committed = filter.process(RawSignPrediction("sign_water", 0.90f, false), 600L)
        assertNotNull(committed.committedPrediction)
        assertEquals("sign_water", committed.committedPrediction?.signId)

        // Holding same sign within 2.0s cooldown must not re-commit
        for (i in 1..7) {
            val duringCooldown = filter.process(RawSignPrediction("sign_water", 0.92f, false), 700L + i * 100L)
            assertNull(duringCooldown.committedPrediction)
        }

        // After 2.0s cooldown expires, 6 consecutive frames can commit again
        var recommitted: RawSignPrediction? = null
        for (i in 1..6) {
            recommitted = filter.process(RawSignPrediction("sign_water", 0.92f, false), 2_700L + i * 50L).committedPrediction
        }
        assertNotNull(recommitted)
    }

    @Test
    fun phraseAssembler_concatenatesFingerspellingAndAddsSmartSpacingAndPausePunctuation() {
        val assembler = PhraseAssembler(punctuationPauseMs = 3_500L)
        val letterH = SignDefinition("letter_h", "H", "Letter", "Fingerspelling", false, true, "H", "ic_sign_default")
        val letterI = SignDefinition("letter_i", "I", "Letter", "Fingerspelling", false, true, "I", "ic_sign_default")
        val thankYou = SignDefinition("sign_thank_you", "THANK YOU", "Polite gratitude", "Greetings", true, false, "Thank you", "ic_sign_thank_you")

        assertEquals("H", assembler.appendSign(letterH, 1_000L))
        assertEquals("HI", assembler.appendSign(letterI, 1_500L))
        assertEquals("HI thank you", assembler.appendSign(thankYou, 2_200L))

        // Before 3.5s pause -> no period yet
        assertNull(assembler.onHandDropTick(5_000L))

        // After 3.5s hand drop -> inserts period
        val punctuated = assembler.onHandDropTick(5_800L)
        assertEquals("HI thank you.", punctuated)
    }

    @Test
    fun dictionaryRepository_parsesOfflineJsonFormat() {
        val json = """
            [
              {
                "id": "sign_thank_you",
                "gloss": "THANK YOU",
                "meaning": "Expressing gratitude or appreciation",
                "category": "Greetings & Politeness",
                "is_dynamic": true,
                "spoken_phrase": "Thank you",
                "icon_asset": "ic_sign_thank_you"
              }
            ]
        """.trimIndent()
        val repo = SignDictionaryRepository.fromJson(json)
        val sign = repo.getById("sign_thank_you")
        assertNotNull(sign)
        assertEquals("THANK YOU", sign?.gloss)
        assertEquals(true, sign?.isDynamic)
        assertEquals(false, sign?.isFingerspelling)
    }
}
