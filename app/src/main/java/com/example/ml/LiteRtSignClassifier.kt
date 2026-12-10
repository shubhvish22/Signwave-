package com.example.ml

import android.content.Context
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import java.io.Closeable

/**
 * On-device LiteRT (CompiledModel) sign classifier runner.
 * Must be initialized, invoked, and closed exclusively on the dedicated single-thread ML executor.
 * Reuses pre-allocated TensorBuffers across frames and closes partial allocations on init failure.
 */
class LiteRtSignClassifier(
    private val context: Context,
    private val classLabels: List<String>,
    private val modelAssetPath: String = DEFAULT_MODEL_ASSET
) : Closeable {

    private var compiledModel: CompiledModel? = null
    private var inputBuffers: List<TensorBuffer> = emptyList()
    private var outputBuffers: List<TensorBuffer> = emptyList()

    @Volatile
    var isLoaded: Boolean = false
        private set

    fun initializeOnWorkerThread() {
        if (isLoaded) return
        val hasAsset = runCatching {
            context.assets.open(modelAssetPath).use { true }
        }.getOrDefault(false)

        if (!hasAsset) {
            Log.i(TAG, "Optional LiteRT model $modelAssetPath not bundled; using kinematic landmark classifier.")
            return
        }

        var localModel: CompiledModel? = null
        var localInputs: List<TensorBuffer> = emptyList()
        var localOutputs: List<TensorBuffer> = emptyList()

        try {
            localModel = CompiledModel.create(
                context.assets,
                modelAssetPath,
                CompiledModel.Options(Accelerator.CPU)
            )
            localInputs = localModel.createInputBuffers()
            localOutputs = localModel.createOutputBuffers()

            // Warm-up pass on worker thread to validate shapes and native kernels
            if (localInputs.isNotEmpty() && localOutputs.isNotEmpty()) {
                localInputs[0].writeFloat(FloatArray(FEATURE_VECTOR_SIZE))
                localModel.run(localInputs, localOutputs)
                localOutputs[0].readFloat()
            }

            compiledModel = localModel
            inputBuffers = localInputs
            outputBuffers = localOutputs
            isLoaded = true
            Log.i(TAG, "LiteRT CompiledModel initialized on CPU accelerator.")
        } catch (t: Throwable) {
            Log.w(TAG, "LiteRT CompiledModel initialization skipped; falling back to kinematic classifier.", t)
            localInputs.forEach { runCatching { it.close() } }
            localOutputs.forEach { runCatching { it.close() } }
            runCatching { localModel?.close() }
            close()
        }
    }

    fun classify(features: FloatArray): RawSignPrediction? {
        val model = compiledModel ?: return null
        if (!isLoaded || inputBuffers.isEmpty() || outputBuffers.isEmpty()) return null
        if (features.size != FEATURE_VECTOR_SIZE) return null
        for (value in features) {
            if (!value.isFinite()) return null
        }

        return try {
            inputBuffers[0].writeFloat(features)
            model.run(inputBuffers, outputBuffers)
            val scores = outputBuffers[0].readFloat()
            selectBestPrediction(scores = scores, classLabels = classLabels)
        } catch (t: Throwable) {
            Log.e(TAG, "LiteRT inference error", t)
            null
        }
    }

    override fun close() {
        isLoaded = false
        inputBuffers.forEach { runCatching { it.close() } }
        outputBuffers.forEach { runCatching { it.close() } }
        inputBuffers = emptyList()
        outputBuffers = emptyList()
        runCatching { compiledModel?.close() }
        compiledModel = null
    }

    companion object {
        private const val TAG = "LiteRtSignClassifier"
        const val DEFAULT_MODEL_ASSET = "sign_classifier.tflite"
        const val BACKGROUND_CLASS_LABEL = "_background"
        const val FEATURE_VECTOR_SIZE = 126
        const val MIN_CONFIDENCE = 0.68f
        const val MIN_MARGIN = 0.14f
        const val BUNDLED_MODEL_SHA256 =
            "32ae6388a10ac4ec494b145523036aed017738fc872c8bd3466c3aade0e42e60"

        internal fun selectBestPrediction(
            scores: FloatArray,
            classLabels: List<String>,
            minConfidence: Float = MIN_CONFIDENCE,
            minMargin: Float = MIN_MARGIN
        ): RawSignPrediction? {
            if (scores.isEmpty() || classLabels.isEmpty()) return null

            var bestIdx = -1
            var bestScore = -Float.MAX_VALUE
            var secondScore = -Float.MAX_VALUE

            for (i in scores.indices) {
                val s = scores[i]
                if (!s.isFinite()) continue
                if (s > bestScore) {
                    secondScore = bestScore
                    bestScore = s
                    bestIdx = i
                } else if (s > secondScore) {
                    secondScore = s
                }
            }

            if (bestIdx < 0 || bestIdx >= classLabels.size) {
                // Reject explicit background class (index >= classLabels.size) or empty logits
                return null
            }
            val label = classLabels[bestIdx]
            if (label.isBlank() || label == BACKGROUND_CLASS_LABEL) {
                return null
            }

            val margin = if (secondScore == -Float.MAX_VALUE) bestScore else (bestScore - secondScore)
            if (bestScore < minConfidence || margin < minMargin) {
                return null
            }

            return RawSignPrediction(
                signId = label,
                confidence = bestScore.coerceIn(0f, 1f),
                isDynamic = false
            )
        }
    }
}
