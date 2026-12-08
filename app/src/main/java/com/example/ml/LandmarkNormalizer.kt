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
     * Flattens up to 2 hands into a 126-float vector (2 * 21 * 3) for LiteRT sequence/static models.
     */
    fun toFeatureVector126(): FloatArray {
        val out = FloatArray(NormalizedHand.LANDMARK_COUNT * 3 * 2)
        hands.take(2).forEachIndexed { handIdx, hand ->
            val vec = hand.toFeatureVector63()
            vec.copyInto(out, destinationOffset = handIdx * 63)
        }
        return out
    }
}

/**
 * Normalizes 21 MediaPipe 3D hand landmarks relative to wrist origin (landmark[0])
 * and scales by palm bounding size so downstream recognition is invariant to user
 * distance and screen position. Automatically mirrors X coordinates for front camera.
 */
object LandmarkNormalizer {

    private const val MIN_PALM_SCALE = 1e-3f

    fun normalizeHand(
        rawLandmarks: List<HandPoint3D>,
        isFrontCamera: Boolean,
        handedness: String = "Unknown"
    ): NormalizedHand? {
        if (rawLandmarks.size < NormalizedHand.LANDMARK_COUNT) return null

        val mirrored = rawLandmarks.map { pt ->
            HandPoint3D(
                x = if (isFrontCamera) 1f - pt.x else pt.x,
                y = pt.y,
                z = pt.z
            )
        }

        val wrist = mirrored[0]
        val middleMcp = mirrored[9]

        // Primary palm reference: wrist -> middle MCP distance
        val wristToMiddleMcp = sqrt(
            (middleMcp.x - wrist.x) * (middleMcp.x - wrist.x) +
                (middleMcp.y - wrist.y) * (middleMcp.y - wrist.y) +
                (middleMcp.z - wrist.z) * (middleMcp.z - wrist.z)
        )

        // Secondary palm bounding box diagonal across palm anchors (0, 1, 5, 9, 13, 17)
        val palmIndices = intArrayOf(0, 1, 5, 9, 13, 17)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (idx in palmIndices) {
            val p = mirrored[idx]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val palmDiag = hypot(maxX - minX, maxY - minY)
        val palmScale = max(max(wristToMiddleMcp, palmDiag * 0.72f), MIN_PALM_SCALE)

        val normalized = mirrored.map { pt ->
            HandPoint3D(
                x = (pt.x - wrist.x) / palmScale,
                y = (pt.y - wrist.y) / palmScale,
                z = (pt.z - wrist.z) / palmScale
            )
        }

        return NormalizedHand(
            landmarks = normalized,
            wristAnchorX = wrist.x,
            wristAnchorY = wrist.y,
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
        val hands = rawHands.mapIndexedNotNull { idx, raw ->
            val label = handednessLabels.getOrElse(idx) { "Unknown" }
            normalizeHand(raw, isFrontCamera, label)
        }
        return NormalizedHandFrame(
            hands = hands,
            timestampMs = timestampMs,
            isFrontCamera = isFrontCamera
        )
    }
}
