package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.io.Closeable
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

interface SignRecognitionEngine : Closeable {
    val safeAnalysisExecutor: Executor
    var isFrontCamera: Boolean
    var isAnalysisPaused: Boolean

    fun startAsync()
    fun analyzeImageProxy(imageProxy: ImageProxy)
    fun resetMotionState()
}

/**
 * Non-blocking MediaPipe Hand Landmarker running in LIVE_STREAM mode on a dedicated
 * single-thread ExecutorService. All LiteRT and kinematic classifier operations are
 * serialized onto [mlExecutor] so native buffers and motion history stay thread-safe.
 */
class HandLandmarkerEngine(
    private val context: Context,
    private val classLabels: List<String>,
    private val onFrameRecognized: (NormalizedHandFrame, RawSignPrediction?) -> Unit,
    private val onPipelineError: (String) -> Unit
) : SignRecognitionEngine {

    val mlExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SignWave-ML-Worker").apply { priority = Thread.NORM_PRIORITY }
    }

    /**
     * Shutdown-safe Executor for CameraX ImageAnalysis that never throws RejectedExecutionException.
     */
    override val safeAnalysisExecutor: Executor = Executor { command ->
        if (isClosed.get() || mlExecutor.isShutdown) return@Executor
        try {
            mlExecutor.execute(command)
        } catch (_: RejectedExecutionException) {
            // Safely drop late camera frames arriving during shutdown
        }
    }

    @Volatile
    private var handLandmarker: HandLandmarker? = null

    private val liteRtClassifier = LiteRtSignClassifier(context, classLabels)
    private val kinematicClassifier = LandmarkGestureClassifier()

    private val isClosed = AtomicBoolean(false)
    private val isInitialized = AtomicBoolean(false)
    private val inFlightDetection = AtomicBoolean(false)

    @Volatile
    override var isFrontCamera: Boolean = true

    @Volatile
    override var isAnalysisPaused: Boolean = false

    private var lastFrameTimeMs: Long = 0L
    private var lastAnalyzedUptimeMs: Long = 0L
    @Volatile
    private var lastDetectDispatchMs: Long = 0L

    override fun startAsync() {
        submitOnWorker {
            if (isClosed.get() || isInitialized.get()) return@submitOnWorker
            runCatching {
                liteRtClassifier.initializeOnWorkerThread()
                setupHandLandmarker()
            }.onFailure { err ->
                Log.w(TAG, "ML pipeline initialization unavailable on this device", err)
                onPipelineError(err.message ?: "Hand landmarker unavailable on this device")
            }
            isInitialized.set(true)
        }
    }

    private fun setupHandLandmarker() {
        val hasModelAsset = runCatching {
            context.assets.open(HAND_LANDMARKER_ASSET).use { true }
        }.getOrDefault(false)

        if (!hasModelAsset) {
            Log.w(TAG, "Bundled asset $HAND_LANDMARKER_ASSET not found; landmark stream inactive.")
            onPipelineError("Hand landmarker model missing from assets.")
            return
        }

        try {
            val baseOptions = BaseOptions.builder()
                .setDelegate(Delegate.CPU)
                .setModelAssetPath(HAND_LANDMARKER_ASSET)
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.45f)
                .setMinHandPresenceConfidence(0.45f)
                .setMinTrackingConfidence(0.45f)
                .setResultListener { result, _ ->
                    inFlightDetection.set(false)
                    // Marshal result processing onto mlExecutor to serialize LiteRT & kinematic state
                    submitOnWorker { handleMediaPipeResult(result) }
                }
                .setErrorListener { error ->
                    inFlightDetection.set(false)
                    Log.e(TAG, "MediaPipe live stream error", error)
                }
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
            Log.i(TAG, "MediaPipe HandLandmarker initialized in LIVE_STREAM mode (2 hands).")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create HandLandmarker", t)
            handLandmarker = null
            onPipelineError(t.message ?: "Unable to initialize hand landmarker")
        }
    }

    /**
     * CameraX ImageAnalysis consumer. Executed on [mlExecutor] with STRATEGY_KEEP_ONLY_LATEST.
     * Always closes [imageProxy] in a finally block to keep camera frames flowing smoothly.
     */
    override fun analyzeImageProxy(imageProxy: ImageProxy) {
        try {
            if (isClosed.get() || isAnalysisPaused) return
            val landmarker = handLandmarker ?: return

            val nowMs = SystemClock.uptimeMillis()
            if ((nowMs - lastAnalyzedUptimeMs) < MIN_ANALYSIS_INTERVAL_MS) return

            // Prevent MediaPipe native LIVE_STREAM buffer buildup when inference lags
            if (!inFlightDetection.compareAndSet(false, true)) {
                if ((nowMs - lastDetectDispatchMs) < IN_FLIGHT_TIMEOUT_MS) {
                    return
                }
                // Recover cleanly if a previous native callback was dropped
            }

            lastAnalyzedUptimeMs = nowMs
            lastDetectDispatchMs = nowMs

            val rawBitmap = imageProxy.toBitmap()
            if (rawBitmap.width <= 0 || rawBitmap.height <= 0) {
                inFlightDetection.set(false)
                return
            }
            val rotationDegrees = imageProxy.imageInfo.rotationDegrees

            val orientedBitmap = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(
                    rawBitmap,
                    0,
                    0,
                    rawBitmap.width,
                    rawBitmap.height,
                    matrix,
                    true
                ).also {
                    if (it !== rawBitmap) rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            val frameTimeMs = if (nowMs > lastFrameTimeMs) nowMs else lastFrameTimeMs + 1L
            lastFrameTimeMs = frameTimeMs

            val mpImage: MPImage = BitmapImageBuilder(orientedBitmap).build()
            landmarker.detectAsync(mpImage, frameTimeMs)
        } catch (t: Throwable) {
            inFlightDetection.set(false)
            Log.e(TAG, "Frame analysis error", t)
        } finally {
            runCatching { imageProxy.close() }
        }
    }

    private fun handleMediaPipeResult(result: HandLandmarkerResult) {
        if (isClosed.get()) return
        runCatching {
            val timestampMs = SystemClock.uptimeMillis()
            val frontCamera = isFrontCamera

            val rawHands = result.landmarks().map { handPoints ->
                handPoints.map { pt -> HandPoint3D(pt.x(), pt.y(), pt.z()) }
            }
            val handednessLabels = result.handedness().map { categories ->
                categories.firstOrNull()?.categoryName() ?: "Unknown"
            }

            val normalizedFrame = LandmarkNormalizer.normalizeFrame(
                rawHands = rawHands,
                handednessLabels = handednessLabels,
                isFrontCamera = frontCamera,
                timestampMs = timestampMs
            )

            val prediction = if (normalizedFrame.hands.isNotEmpty()) {
                val liteRtPrediction = if (liteRtClassifier.isLoaded) {
                    liteRtClassifier.classify(normalizedFrame.toFeatureVector126())
                } else {
                    null
                }
                liteRtPrediction ?: kinematicClassifier.classify(normalizedFrame)
            } else {
                kinematicClassifier.classify(normalizedFrame)
            }

            onFrameRecognized(normalizedFrame, prediction)
        }.onFailure { err ->
            Log.e(TAG, "Error processing hand landmarks", err)
        }
    }

    override fun resetMotionState() {
        submitOnWorker {
            kinematicClassifier.reset()
        }
    }

    private fun submitOnWorker(block: () -> Unit) {
        if (isClosed.get() || mlExecutor.isShutdown) return
        try {
            mlExecutor.execute(block)
        } catch (_: RejectedExecutionException) {
            // Engine is shutting down; safely drop work
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        try {
            if (!mlExecutor.isShutdown) {
                mlExecutor.execute {
                    runCatching { handLandmarker?.close() }
                    handLandmarker = null
                    runCatching { liteRtClassifier.close() }
                    kinematicClassifier.reset()
                }
            }
        } catch (_: RejectedExecutionException) {
            handLandmarker = null
        } finally {
            mlExecutor.shutdown()
        }
    }

    companion object {
        private const val TAG = "HandLandmarkerEngine"
        const val HAND_LANDMARKER_ASSET = "hand_landmarker.task"
        private const val MIN_ANALYSIS_INTERVAL_MS = 66L
        private const val IN_FLIGHT_TIMEOUT_MS = 1_500L
    }
}
