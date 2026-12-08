package com.example.ml

data class StabilityUpdate(
    val candidateSignId: String?,
    val lockInProgress: Float,
    val committedPrediction: RawSignPrediction? = null
)

/**
 * Sliding Window Consensus Filter & Cooldown Engine:
 * - Requires confidence >= 0.82
 * - Requires 6 consecutive agreeing frames for static signs
 * - Uses an 18-frame sliding sequence buffer for dynamic motion signs
 * - Enforces a 2.0s deduplication cooldown per sign to prevent speech stuttering
 */
class TemporalStabilityFilter(
    private val confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    private val staticFramesRequired: Int = DEFAULT_STATIC_FRAMES,
    private val dynamicWindowFrames: Int = DEFAULT_DYNAMIC_WINDOW_FRAMES,
    private val dynamicConsensusRatio: Float = DEFAULT_DYNAMIC_CONSENSUS_RATIO,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    private var consecutiveSignId: String? = null
    private var consecutiveCount: Int = 0
    private val dynamicBuffer = ArrayDeque<RawSignPrediction>(dynamicWindowFrames)
    private var lastCommittedSignId: String? = null
    private var lastCommittedTimestampMs: Long = 0L

    fun process(prediction: RawSignPrediction?, timestampMs: Long): StabilityUpdate {
        if (prediction == null || prediction.confidence < confidenceThreshold) {
            consecutiveSignId = null
            consecutiveCount = 0
            if (dynamicBuffer.isNotEmpty()) {
                dynamicBuffer.removeFirst()
            }
            return StabilityUpdate(candidateSignId = null, lockInProgress = 0f, committedPrediction = null)
        }

        if (isInCooldown(prediction.signId, timestampMs)) {
            consecutiveSignId = null
            consecutiveCount = 0
            dynamicBuffer.clear()
            return StabilityUpdate(
                candidateSignId = prediction.signId,
                lockInProgress = 0f,
                committedPrediction = null
            )
        }

        // Dynamic sign consensus across 18-frame sequence window
        if (prediction.isDynamic) {
            consecutiveSignId = null
            consecutiveCount = 0

            if (dynamicBuffer.size >= dynamicWindowFrames) {
                dynamicBuffer.removeFirst()
            }
            dynamicBuffer.addLast(prediction)

            val matching = dynamicBuffer.filter { it.signId == prediction.signId }
            val requiredCount = (dynamicWindowFrames * dynamicConsensusRatio).toInt().coerceAtLeast(1)
            val progress = (matching.size.toFloat() / requiredCount.toFloat()).coerceIn(0f, 1f)

            if (dynamicBuffer.size >= requiredCount && matching.size >= requiredCount) {
                val avgConfidence = matching.map { it.confidence }.average().toFloat()
                lastCommittedSignId = prediction.signId
                lastCommittedTimestampMs = timestampMs
                dynamicBuffer.clear()
                return StabilityUpdate(
                    candidateSignId = prediction.signId,
                    lockInProgress = 1f,
                    committedPrediction = prediction.copy(confidence = avgConfidence)
                )
            }

            return StabilityUpdate(
                candidateSignId = prediction.signId,
                lockInProgress = progress,
                committedPrediction = null
            )
        }

        // Static sign: strict N consecutive agreeing frames
        dynamicBuffer.clear()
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
        dynamicBuffer.clear()
        lastCommittedSignId = null
        lastCommittedTimestampMs = 0L
    }

    companion object {
        const val DEFAULT_CONFIDENCE_THRESHOLD = 0.82f
        const val DEFAULT_STATIC_FRAMES = 6
        const val DEFAULT_DYNAMIC_WINDOW_FRAMES = 18
        const val DEFAULT_DYNAMIC_CONSENSUS_RATIO = 0.65f
        const val DEFAULT_COOLDOWN_MS = 2_000L
    }
}
