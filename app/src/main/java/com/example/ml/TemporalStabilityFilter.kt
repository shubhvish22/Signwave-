package com.example.ml

data class StabilityUpdate(
    val candidateSignId: String?,
    val lockInProgress: Float,
    val committedPrediction: RawSignPrediction? = null
)

/**
 * Sliding Window Consensus Filter & Cooldown Engine:
 * - Fast default lock-in: 3 static frames (~100ms) or 4 matching frames across an 8-frame dynamic window (~150ms)
 * - Tolerates a single transient null frame drop (motion blur) before resetting lock-in
 * - Enforces deduplication cooldown per sign to prevent speech stuttering
 */
class TemporalStabilityFilter(
    private val confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    private val staticFramesRequired: Int = DEFAULT_STATIC_FRAMES,
    private val dynamicWindowFrames: Int = DEFAULT_DYNAMIC_WINDOW_FRAMES,
    private val dynamicConsensusRatio: Float = DEFAULT_DYNAMIC_CONSENSUS_RATIO,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val nullGraceFrames: Int = DEFAULT_NULL_GRACE_FRAMES
) {
    private val ringCapacity = dynamicWindowFrames.coerceAtLeast(1)
    private var consecutiveSignId: String? = null
    private var consecutiveCount: Int = 0
    private var missedNullCount: Int = 0
    private val dynamicSignIds = arrayOfNulls<String>(ringCapacity)
    private val dynamicConfidences = FloatArray(ringCapacity)
    private var dynamicHead: Int = 0
    private var dynamicSize: Int = 0
    private var lastCommittedSignId: String? = null
    private var lastCommittedTimestampMs: Long = 0L

    private fun clearDynamicRing() {
        dynamicSignIds.fill(null)
        dynamicHead = 0
        dynamicSize = 0
    }

    private fun dropOldestDynamic() {
        if (dynamicSize <= 0) return
        dynamicSignIds[dynamicHead] = null
        dynamicHead = (dynamicHead + 1) % ringCapacity
        dynamicSize--
    }

    private fun appendDynamic(signId: String, confidence: Float) {
        if (dynamicSize >= ringCapacity) {
            dropOldestDynamic()
        }
        val tail = (dynamicHead + dynamicSize) % ringCapacity
        dynamicSignIds[tail] = signId
        dynamicConfidences[tail] = confidence
        dynamicSize++
    }

    private fun lastDynamicSignId(): String? {
        if (dynamicSize <= 0) return null
        val tail = (dynamicHead + dynamicSize - 1) % ringCapacity
        return dynamicSignIds[tail]
    }

    fun process(prediction: RawSignPrediction?, timestampMs: Long): StabilityUpdate {
        if (prediction == null) {
            missedNullCount++
            if (missedNullCount <= nullGraceFrames && consecutiveSignId != null && consecutiveCount > 0) {
                val preservedProgress = (consecutiveCount.toFloat() / staticFramesRequired.toFloat()).coerceIn(0f, 1f)
                return StabilityUpdate(
                    candidateSignId = consecutiveSignId,
                    lockInProgress = preservedProgress,
                    committedPrediction = null
                )
            }
            val recentSignId = if (missedNullCount <= nullGraceFrames) lastDynamicSignId() else null
            if (recentSignId != null) {
                var matchingCount = 0
                for (i in 0 until dynamicSize) {
                    val idx = (dynamicHead + i) % ringCapacity
                    if (dynamicSignIds[idx] == recentSignId) {
                        matchingCount++
                    }
                }
                val requiredCount = (dynamicWindowFrames * dynamicConsensusRatio).toInt().coerceAtLeast(1)
                val preservedProgress = (matchingCount.toFloat() / requiredCount.toFloat()).coerceIn(0f, 1f)
                return StabilityUpdate(
                    candidateSignId = recentSignId,
                    lockInProgress = preservedProgress,
                    committedPrediction = null
                )
            }
            consecutiveSignId = null
            consecutiveCount = 0
            dropOldestDynamic()
            return StabilityUpdate(candidateSignId = null, lockInProgress = 0f, committedPrediction = null)
        }

        missedNullCount = 0

        if (prediction.confidence < confidenceThreshold) {
            consecutiveSignId = null
            consecutiveCount = 0
            dropOldestDynamic()
            return StabilityUpdate(candidateSignId = null, lockInProgress = 0f, committedPrediction = null)
        }

        if (isInCooldown(prediction.signId, timestampMs)) {
            consecutiveSignId = null
            consecutiveCount = 0
            clearDynamicRing()
            return StabilityUpdate(
                candidateSignId = prediction.signId,
                lockInProgress = 0f,
                committedPrediction = null
            )
        }

        // Dynamic sign consensus across sliding sequence ring buffer
        if (prediction.isDynamic) {
            consecutiveSignId = null
            consecutiveCount = 0

            appendDynamic(prediction.signId, prediction.confidence)

            var matchingCount = 0
            var confidenceSum = 0f
            for (i in 0 until dynamicSize) {
                val idx = (dynamicHead + i) % ringCapacity
                if (dynamicSignIds[idx] == prediction.signId) {
                    matchingCount++
                    confidenceSum += dynamicConfidences[idx]
                }
            }
            val requiredCount = (dynamicWindowFrames * dynamicConsensusRatio).toInt().coerceAtLeast(1)
            val progress = (matchingCount.toFloat() / requiredCount.toFloat()).coerceIn(0f, 1f)

            if (dynamicSize >= requiredCount && matchingCount >= requiredCount) {
                val avgConfidence = (confidenceSum / matchingCount.toFloat()).coerceIn(0f, 1f)
                lastCommittedSignId = prediction.signId
                lastCommittedTimestampMs = timestampMs
                clearDynamicRing()
                return StabilityUpdate(
                    candidateSignId = prediction.signId,
                    lockInProgress = 1f,
                    committedPrediction = RawSignPrediction(
                        signId = prediction.signId,
                        confidence = avgConfidence,
                        isDynamic = true
                    )
                )
            }

            return StabilityUpdate(
                candidateSignId = prediction.signId,
                lockInProgress = progress,
                committedPrediction = null
            )
        }

        // Static sign: strict N consecutive agreeing frames
        clearDynamicRing()
        if (prediction.signId == consecutiveSignId) {
            consecutiveCount++
        } else {
            consecutiveSignId = prediction.signId
            consecutiveCount = 1
        }

        val progress = (consecutiveCount.toFloat() / staticFramesRequired.toFloat()).coerceIn(0f, 1f)
        if (consecutiveCount >= staticFramesRequired) {
            lastCommittedSignId = prediction.signId
            lastCommittedTimestampMs = timestampMs
            consecutiveCount = 0
            return StabilityUpdate(
                candidateSignId = prediction.signId,
                lockInProgress = 1f,
                committedPrediction = prediction
            )
        }

        return StabilityUpdate(
            candidateSignId = prediction.signId,
            lockInProgress = progress,
            committedPrediction = null
        )
    }

    private fun isInCooldown(signId: String, timestampMs: Long): Boolean {
        return signId == lastCommittedSignId && (timestampMs - lastCommittedTimestampMs) < cooldownMs
    }

    fun reset() {
        consecutiveSignId = null
        consecutiveCount = 0
        missedNullCount = 0
        clearDynamicRing()
        lastCommittedSignId = null
        lastCommittedTimestampMs = 0L
    }

    companion object {
        const val DEFAULT_CONFIDENCE_THRESHOLD = 0.78f
        const val DEFAULT_STATIC_FRAMES = 3
        const val DEFAULT_DYNAMIC_WINDOW_FRAMES = 8
        const val DEFAULT_DYNAMIC_CONSENSUS_RATIO = 0.50f
        const val DEFAULT_COOLDOWN_MS = 1_000L
        const val DEFAULT_NULL_GRACE_FRAMES = 1
    }
}
