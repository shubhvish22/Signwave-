package com.example.ml

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

data class HandPoint3D(
    val x: Float,
    val y: Float,
    val z: Float
)

data class NormalizedHand(
    val landmarks: List<HandPoint3D>,
    val wristAnchorX: Float,
    val wristAnchorY: Float,
    val palmScale: Float,
    val handedness: String = "Unknown"
) {
    fun toFeatureVector63(): FloatArray {
        val out = FloatArray(LANDMARK_COUNT * 3)
        for (i in 0 until minOf(LANDMARK_COUNT, landmarks.size)) {
            val pt = landmarks[i]
            out[i * 3] = pt.x
            out[i * 3 + 1] = pt.y
            out[i * 3 + 2] = pt.z
        }
        return out
    }

    companion object {
        const val LANDMARK_COUNT = 21
    }
}

data class NormalizedHandFrame(
    val hands: List<NormalizedHand>,
    val timestampMs: Long,
    val isFrontCamera: Boolean
) {
    /**
     * Fills a pre-allocated 126-float buffer (2 * 21 * 3) in-place with zero heap allocations.
     */
    fun fillFeatureVector126(out: FloatArray): FloatArray {
        out.fill(0f)
        val handLimit = minOf(2, hands.size)
        for (handIdx in 0 until handLimit) {
            val landmarks = hands[handIdx].landmarks
            val lmLimit = minOf(NormalizedHand.LANDMARK_COUNT, landmarks.size)
            val baseOffset = handIdx * 63
            for (i in 0 until lmLimit) {
                val pt = landmarks[i]
                val idx = baseOffset + i * 3
                out[idx] = pt.x
                out[idx + 1] = pt.y
                out[idx + 2] = pt.z
            }
        }
        return out
    }

    /**
     * Flattens up to 2 hands into a 126-float vector (2 * 21 * 3) for LiteRT sequence/static models.
     */
    fun toFeatureVector126(): FloatArray =
        fillFeatureVector126(FloatArray(NormalizedHand.LANDMARK_COUNT * 3 * 2))
}

/**
 * Normalizes 21 MediaPipe 3D hand landmarks relative to wrist origin (landmark[0])
 * and scales by palm bounding size so downstream recognition is invariant to user
 * distance and screen position. Automatically mirrors X coordinates for front camera.
 */
object LandmarkNormalizer {

    private const val MIN_PALM_SCALE = 1e-3f
    private val PALM_INDICES = intArrayOf(0, 1, 5, 9, 13, 17)

    fun normalizeHand(
        rawLandmarks: List<HandPoint3D>,
        isFrontCamera: Boolean,
        handedness: String = "Unknown"
    ): NormalizedHand? {
        if (rawLandmarks.size < NormalizedHand.LANDMARK_COUNT) return null

        val rawWrist = rawLandmarks[0]
        val wristX = if (isFrontCamera) 1f - rawWrist.x else rawWrist.x
        val wristY = rawWrist.y
        val wristZ = rawWrist.z

        val rawMiddle = rawLandmarks[9]
        val middleX = if (isFrontCamera) 1f - rawMiddle.x else rawMiddle.x
        val dxMid = middleX - wristX
        val dyMid = rawMiddle.y - wristY
        val dzMid = rawMiddle.z - wristZ
        val wristToMiddleMcp = sqrt(dxMid * dxMid + dyMid * dyMid + dzMid * dzMid)

        // Secondary palm bounding box diagonal across palm anchors (0, 1, 5, 9, 13, 17)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (idx in PALM_INDICES) {
            val p = rawLandmarks[idx]
            val px = if (isFrontCamera) 1f - p.x else p.x
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val palmDiag = hypot(maxX - minX, maxY - minY)
        val palmScale = max(max(wristToMiddleMcp, palmDiag * 0.72f), MIN_PALM_SCALE)
        val invScale = 1f / palmScale

        val normalized = ArrayList<HandPoint3D>(NormalizedHand.LANDMARK_COUNT)
        for (i in 0 until NormalizedHand.LANDMARK_COUNT) {
            val pt = rawLandmarks[i]
            val mx = if (isFrontCamera) 1f - pt.x else pt.x
            normalized.add(
                HandPoint3D(
                    x = (mx - wristX) * invScale,
                    y = (pt.y - wristY) * invScale,
                    z = (pt.z - wristZ) * invScale
                )
            )
        }

        return NormalizedHand(
            landmarks = normalized,
            wristAnchorX = wristX,
            wristAnchorY = wristY,
            palmScale = palmScale,
            handedness = handedness
        )
    }

    fun normalizeFrame(
        rawHands: List<List<HandPoint3D>>,
        handednessLabels: List<String>,
        isFrontCamera: Boolean,
        timestampMs: Long
    ): NormalizedHandFrame {
        if (rawHands.isEmpty()) {
            return NormalizedHandFrame(
                hands = emptyList(),
                timestampMs = timestampMs,
                isFrontCamera = isFrontCamera
            )
        }
        val hands = ArrayList<NormalizedHand>(rawHands.size)
        for (idx in rawHands.indices) {
            val label = if (idx < handednessLabels.size) handednessLabels[idx] else "Unknown"
            val hand = normalizeHand(rawHands[idx], isFrontCamera, label)
            if (hand != null) {
                hands.add(hand)
            }
        }
        return NormalizedHandFrame(
            hands = hands,
            timestampMs = timestampMs,
            isFrontCamera = isFrontCamera
        )
    }
}
