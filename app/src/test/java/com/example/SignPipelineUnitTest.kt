package com.example

import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository
import com.example.ml.HandPoint3D
import com.example.ml.LandmarkGestureClassifier
import com.example.ml.LandmarkNormalizer
import com.example.ml.NormalizedHand
import com.example.ml.NormalizedHandFrame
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

    @Test
    fun landmarkGestureClassifier_recognizesHelloWaveWithinFourFrames() {
        val classifier = LandmarkGestureClassifier()
        val baseOpenPalm = MutableList(21) { HandPoint3D(0f, -0.3f, 0f) }.apply {
            this[0] = HandPoint3D(0f, 0f, 0f)
            this[2] = HandPoint3D(0.25f, -0.15f, 0f)
            this[3] = HandPoint3D(0.35f, -0.30f, 0f)
            this[4] = HandPoint3D(0.45f, -0.45f, 0f)
            this[5] = HandPoint3D(0.15f, -0.55f, 0f)
            this[6] = HandPoint3D(0.16f, -0.80f, 0f)
            this[8] = HandPoint3D(0.18f, -1.25f, 0f)
            this[9] = HandPoint3D(0.02f, -0.60f, 0f)
            this[10] = HandPoint3D(0.02f, -0.88f, 0f)
            this[12] = HandPoint3D(0.02f, -1.35f, 0f)
            this[14] = HandPoint3D(-0.12f, -0.82f, 0f)
            this[16] = HandPoint3D(-0.14f, -1.25f, 0f)
            this[17] = HandPoint3D(-0.22f, -0.55f, 0f)
            this[18] = HandPoint3D(-0.26f, -0.78f, 0f)
            this[20] = HandPoint3D(-0.30f, -1.15f, 0f)
        }

        val waveAnchorX = listOf(0.44f, 0.50f, 0.55f, 0.48f)
        var lastPrediction: RawSignPrediction? = null
        waveAnchorX.forEachIndexed { idx, anchorX ->
            val frame = NormalizedHandFrame(
                hands = listOf(
                    NormalizedHand(
                        landmarks = baseOpenPalm,
                        wristAnchorX = anchorX,
                        wristAnchorY = 0.52f,
                        palmScale = 0.22f
                    )
                ),
                timestampMs = (idx + 1) * 30L,
                isFrontCamera = true
            )
            lastPrediction = classifier.classify(frame)
        }

        assertNotNull(lastPrediction)
        assertEquals("sign_hello", lastPrediction?.signId)
        assertEquals(true, lastPrediction?.isDynamic)
    }

    @Test
    fun normalizedHandFrame_fillFeatureVector126_reusesAndZeroesPreAllocatedBuffer() {
        val handA = NormalizedHand(
            landmarks = List(21) { idx -> HandPoint3D(idx * 0.01f, idx * 0.02f, -0.05f) },
            wristAnchorX = 0.5f,
            wristAnchorY = 0.5f,
            palmScale = 0.2f
        )
        val handB = NormalizedHand(
            landmarks = List(21) { idx -> HandPoint3D(0.5f + idx * 0.01f, 0.3f, 0.05f) },
            wristAnchorX = 0.3f,
            wristAnchorY = 0.5f,
            palmScale = 0.2f
        )
        val reusableBuffer = FloatArray(126)

        val twoHandFrame = NormalizedHandFrame(
            hands = listOf(handA, handB),
            timestampMs = 100L,
            isFrontCamera = true
        )
        val resultTwo = twoHandFrame.fillFeatureVector126(reusableBuffer)
        assertTrue(resultTwo === reusableBuffer)
        assertEquals(0.01f, reusableBuffer[3], 1e-5f)
        assertEquals(0.5f, reusableBuffer[63], 1e-5f)
        assertEquals(0.05f, reusableBuffer[65], 1e-5f)

        // Reuse the same buffer for a single-hand frame and ensure hand 2 slots are zeroed
        val singleHandFrame = NormalizedHandFrame(
            hands = listOf(handA),
            timestampMs = 140L,
            isFrontCamera = true
        )
        singleHandFrame.fillFeatureVector126(reusableBuffer)
        assertEquals(0f, reusableBuffer[63], 1e-6f)
        assertEquals(0f, reusableBuffer[65], 1e-6f)
        assertEquals(0f, reusableBuffer[125], 1e-6f)
    }

    @Test
    fun landmarkGestureClassifier_recognizesThumbsDownBadAndLateralBathroomShake() {
        val classifier = LandmarkGestureClassifier()

        // Thumbs-down (BAD)
        val thumbsDownFist = MutableList(21) { HandPoint3D(0f, 0.1f, 0f) }.apply {
            this[0] = HandPoint3D(0f, 0f, 0f)
            this[2] = HandPoint3D(0.20f, 0.10f, 0f)
            this[3] = HandPoint3D(0.28f, 0.30f, 0f)
            this[4] = HandPoint3D(0.32f, 0.58f, 0f)
            this[5] = HandPoint3D(0.05f, -0.35f, 0f)
            this[6] = HandPoint3D(0.06f, -0.45f, 0f)
            this[8] = HandPoint3D(0.05f, -0.25f, 0f)
            this[10] = HandPoint3D(-0.05f, -0.45f, 0f)
            this[12] = HandPoint3D(-0.05f, -0.25f, 0f)
            this[14] = HandPoint3D(-0.15f, -0.42f, 0f)
            this[16] = HandPoint3D(-0.15f, -0.24f, 0f)
            this[17] = HandPoint3D(-0.22f, -0.32f, 0f)
            this[18] = HandPoint3D(-0.22f, -0.40f, 0f)
            this[20] = HandPoint3D(-0.22f, -0.22f, 0f)
        }
        val badPrediction = classifier.classify(
            NormalizedHandFrame(
                hands = listOf(NormalizedHand(thumbsDownFist, 0.5f, 0.5f, 0.2f)),
                timestampMs = 100L,
                isFrontCamera = true
            )
        )
        assertEquals("sign_bad", badPrediction?.signId)

        // Lateral closed-fist shake (BATHROOM)
        classifier.reset()
        val closedFist = MutableList(21) { HandPoint3D(0f, -0.2f, 0f) }.apply {
            this[0] = HandPoint3D(0f, 0f, 0f)
            this[2] = HandPoint3D(0.18f, -0.15f, 0f)
            this[3] = HandPoint3D(0.10f, -0.22f, 0f)
            this[4] = HandPoint3D(0.05f, -0.25f, 0f)
            this[5] = HandPoint3D(0.12f, -0.45f, 0f)
            this[6] = HandPoint3D(0.12f, -0.55f, 0f)
            this[8] = HandPoint3D(0.12f, -0.30f, 0f)
            this[10] = HandPoint3D(0.0f, -0.56f, 0f)
            this[12] = HandPoint3D(0.0f, -0.30f, 0f)
            this[14] = HandPoint3D(-0.12f, -0.52f, 0f)
            this[16] = HandPoint3D(-0.12f, -0.28f, 0f)
            this[17] = HandPoint3D(-0.22f, -0.42f, 0f)
            this[18] = HandPoint3D(-0.22f, -0.48f, 0f)
            this[20] = HandPoint3D(-0.22f, -0.26f, 0f)
        }
        val shakeX = listOf(0.42f, 0.50f, 0.43f, 0.51f)
        var bathroomPrediction: RawSignPrediction? = null
        shakeX.forEachIndexed { idx, x ->
            bathroomPrediction = classifier.classify(
                NormalizedHandFrame(
                    hands = listOf(NormalizedHand(closedFist, x, 0.5f, 0.2f)),
                    timestampMs = 200L + idx * 35L,
                    isFrontCamera = true
                )
            )
        }
        assertEquals("sign_bathroom", bathroomPrediction?.signId)
    }
}
