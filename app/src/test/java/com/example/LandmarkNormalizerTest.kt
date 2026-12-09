package com.example

import com.example.ml.HandPoint3D
import com.example.ml.LandmarkNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class LandmarkNormalizerTest {

    private fun canonicalHand(): List<HandPoint3D> = List(21) { index ->
        when (index) {
            0 -> HandPoint3D(0.45f, 0.75f, 0.00f)   // Wrist
            1 -> HandPoint3D(0.41f, 0.70f, -0.02f)  // Thumb CMC
            4 -> HandPoint3D(0.32f, 0.56f, -0.05f)  // Thumb tip
            5 -> HandPoint3D(0.40f, 0.55f, -0.01f)  // Index MCP
            8 -> HandPoint3D(0.38f, 0.34f, -0.03f)  // Index tip
            9 -> HandPoint3D(0.45f, 0.54f, 0.00f)   // Middle MCP
            12 -> HandPoint3D(0.45f, 0.31f, -0.02f) // Middle tip
            13 -> HandPoint3D(0.50f, 0.56f, 0.01f)  // Ring MCP
            17 -> HandPoint3D(0.54f, 0.59f, 0.02f)  // Pinky MCP
            else -> HandPoint3D(0.46f, 0.60f, 0.00f)
        }
    }

    @Test
    fun translationInvarianceProducesIdenticalNormalizedCoordinates() {
        val original = canonicalHand()
        val shifted = original.map { HandPoint3D(it.x + 0.18f, it.y - 0.22f, it.z + 0.09f) }

        val normOriginal = LandmarkNormalizer.normalizeHand(original, isFrontCamera = false)
        val normShifted = LandmarkNormalizer.normalizeHand(shifted, isFrontCamera = false)

        assertNotNull(normOriginal)
        assertNotNull(normShifted)

        for (i in 0 until 21) {
            assertEquals(normOriginal!!.landmarks[i].x, normShifted!!.landmarks[i].x, 1e-4f)
            assertEquals(normOriginal.landmarks[i].y, normShifted.landmarks[i].y, 1e-4f)
            assertEquals(normOriginal.landmarks[i].z, normShifted.landmarks[i].z, 1e-4f)
        }
    }

    @Test
    fun scaleInvarianceProducesIdenticalNormalizedVectorsForHalfAndDoubleScale() {
        val base = canonicalHand()
        val wrist = base[0]

        fun scaleAroundWrist(factor: Float): List<HandPoint3D> = base.map { pt ->
            HandPoint3D(
                x = wrist.x + (pt.x - wrist.x) * factor,
                y = wrist.y + (pt.y - wrist.y) * factor,
                z = wrist.z + (pt.z - wrist.z) * factor
            )
        }

        val normBase = LandmarkNormalizer.normalizeHand(base, isFrontCamera = false)!!
        val normHalf = LandmarkNormalizer.normalizeHand(scaleAroundWrist(0.5f), isFrontCamera = false)!!
        val normDouble = LandmarkNormalizer.normalizeHand(scaleAroundWrist(2.0f), isFrontCamera = false)!!

        val vecBase = normBase.toFeatureVector63()
        val vecHalf = normHalf.toFeatureVector63()
        val vecDouble = normDouble.toFeatureVector63()

        for (i in vecBase.indices) {
            assertEquals(vecBase[i], vecHalf[i], 1e-4f)
            assertEquals(vecBase[i], vecDouble[i], 1e-4f)
        }
    }

    @Test
    fun frontCameraMirrorsXCoordinatesAroundFrameCenterToMatchCanonicalHandedness() {
        val raw = canonicalHand()
        val rearNormalized = LandmarkNormalizer.normalizeHand(raw, isFrontCamera = false, handedness = "Right")!!
        val frontNormalized = LandmarkNormalizer.normalizeHand(raw, isFrontCamera = true, handedness = "Right")!!

        // Wrist anchor is mirrored across x = 0.5 -> 1.0f - x
        assertEquals(1f - rearNormalized.wristAnchorX, frontNormalized.wristAnchorX, 1e-5f)
        assertEquals(rearNormalized.wristAnchorY, frontNormalized.wristAnchorY, 1e-5f)

        // All relative X coordinates invert sign while Y and Z remain unchanged
        for (i in 0 until 21) {
            assertEquals(-rearNormalized.landmarks[i].x, frontNormalized.landmarks[i].x, 1e-4f)
            assertEquals(rearNormalized.landmarks[i].y, frontNormalized.landmarks[i].y, 1e-4f)
            assertEquals(rearNormalized.landmarks[i].z, frontNormalized.landmarks[i].z, 1e-4f)
        }
    }

    @Test
    fun collapsedZeroLandmarksNeverProduceNaNOrInfinity() {
        val collapsed = List(21) { HandPoint3D(0f, 0f, 0f) }

        val normalized = LandmarkNormalizer.normalizeHand(collapsed, isFrontCamera = true)
        assertNotNull(normalized)

        val vector = normalized!!.toFeatureVector63()
        for (value in vector) {
            assertFalse("Coordinate must not be NaN", value.isNaN())
            assertFalse("Coordinate must not be Infinite", value.isInfinite())
            assertEquals(0f, value, 1e-6f)
        }
    }
}
