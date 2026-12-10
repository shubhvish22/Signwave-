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
 * Synchronous single-worker MediaPipe Hand Landmarker running in IMAGE mode on a dedicated
 * single-thread ExecutorService. Running synchronously on [mlExecutor] ensures native MPImage
 * and Bitmap memory are immediately released after each frame with zero cross-thread live-stream
 * timestamp mismatches or native buffer queue buildup.
 */
class HandLandmarkerEngine(
    private val context: Context,
    private val classLabels: List<String>,
    private val onFrameRecognized: (NormalizedHandFrame, RawSignPrediction?) -> Unit,
    private val onPipelineError: (String) -> Unit
) : SignRecognitionEngine {

    val mlExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SignWave-ML-Worker").apply {
            priority = Thread.NORM_PRIORITY
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, throwable ->
                Log.e(TAG, "Recovered ML worker thread error", throwable)
            }
        }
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

    @Volatile
    override var isFrontCamera: Boolean = true

    @Volatile
    override var isAnalysisPaused: Boolean = false

    @Volatile
    private var hasVerifiedNativeDetect: Boolean = false

    private var lastAnalyzedUptimeMs: Long = 0L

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
        val prefs = runCatching {
            context.getSharedPreferences(
                com.example.SignWaveApplication.CRASH_PREFS,
                Context.MODE_PRIVATE
            )
        }.getOrNull()

        if (prefs?.getBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_DISABLED, false) == true) {
            Log.w(TAG, "MediaPipe native detection disabled after prior native abort.")
            onPipelineError("Hand landmarker disabled after prior native error.")
            return
        }

        if (prefs?.getBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false) == true) {
            prefs.edit()
                .putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_DISABLED, true)
                .putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                .commit()
            Log.w(TAG, "Detected prior native MediaPipe crash; skipping HandLandmarker to prevent crash loop.")
            onPipelineError("Hand landmarker disabled after native crash.")
            return
        }

        val hasModelAsset = runCatching {
            context.assets.open(HAND_LANDMARKER_ASSET).use { true }
        }.getOrDefault(false)

        if (!hasModelAsset) {
            Log.w(TAG, "Bundled asset $HAND_LANDMARKER_ASSET not found; landmark stream inactive.")
            onPipelineError("Hand landmarker model missing from assets.")
            return
        }

        try {
            prefs?.edit()
                ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, true)
                ?.commit()

            val baseOptions = BaseOptions.builder()
                .setDelegate(Delegate.CPU)
                .setModelAssetPath(HAND_LANDMARKER_ASSET)
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.38f)
                .setMinHandPresenceConfidence(0.38f)
                .setMinTrackingConfidence(0.38f)
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
            prefs?.edit()
                ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                ?.commit()
            Log.i(TAG, "MediaPipe HandLandmarker initialized in IMAGE mode (2 hands).")
        } catch (t: Throwable) {
            prefs?.edit()
                ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                ?.commit()
            Log.e(TAG, "Failed to create HandLandmarker", t)
            handLandmarker = null
            onPipelineError(t.message ?: "Unable to initialize hand landmarker")
        }
    }

    /**
     * CameraX ImageAnalysis consumer. Executed on [mlExecutor] with STRATEGY_KEEP_ONLY_LATEST.
     * Always closes [imageProxy], [MPImage], and recycled [Bitmap]s deterministically.
     */
    override fun analyzeImageProxy(imageProxy: ImageProxy) {
        var rawBitmap: Bitmap? = null
        var orientedBitmap: Bitmap? = null
        var mpImage: MPImage? = null
        try {
            if (isClosed.get() || isAnalysisPaused) return
            if (!isInitialized.get()) {
                liteRtClassifier.initializeOnWorkerThread()
                setupHandLandmarker()
                isInitialized.set(true)
            }
            val landmarker = handLandmarker ?: return

            val nowMs = SystemClock.uptimeMillis()
            if ((nowMs - lastAnalyzedUptimeMs) < MIN_ANALYSIS_INTERVAL_MS) return
            lastAnalyzedUptimeMs = nowMs

            val decoded = imageProxy.toBitmap()
            rawBitmap = decoded
            if (decoded.width <= 0 || decoded.height <= 0) {
                return
            }
            val rotationDegrees = imageProxy.imageInfo.rotationDegrees

            val rotated = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.width,
                    decoded.height,
                    matrix,
                    false
                )
            } else {
                decoded
            }

            orientedBitmap = if (rotated.config == Bitmap.Config.ARGB_8888) {
                rotated
            } else {
                rotated.copy(Bitmap.Config.ARGB_8888, false).also {
                    if (it !== rotated && !rotated.isRecycled) rotated.recycle()
                }
            }

            if (isClosed.get() || isAnalysisPaused) return

            val prefs = if (!hasVerifiedNativeDetect) {
                runCatching {
                    context.getSharedPreferences(
                        com.example.SignWaveApplication.CRASH_PREFS,
                        Context.MODE_PRIVATE
                    )
                }.getOrNull()
            } else {
                null
            }
            if (!hasVerifiedNativeDetect) {
                prefs?.edit()
                    ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, true)
                    ?.commit()
            }

            mpImage = BitmapImageBuilder(orientedBitmap).build()
            val result = landmarker.detect(mpImage)
            if (!hasVerifiedNativeDetect) {
                hasVerifiedNativeDetect = true
                prefs?.edit()
                    ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                    ?.commit()
            }
            if (!isClosed.get() && !isAnalysisPaused) {
                handleMediaPipeResult(result)
            }
        } catch (t: Throwable) {
            if (!hasVerifiedNativeDetect) {
                runCatching {
                    context.getSharedPreferences(
                        com.example.SignWaveApplication.CRASH_PREFS,
                        Context.MODE_PRIVATE
                    ).edit()
                        .putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                        .commit()
                }
            }
            Log.e(TAG, "Frame analysis error", t)
        } finally {
            runCatching { mpImage?.close() }
            runCatching {
                if (orientedBitmap != null && !orientedBitmap.isRecycled) {
                    orientedBitmap.recycle()
                }
            }
            runCatching {
                if (rawBitmap != null && rawBitmap !== orientedBitmap && !rawBitmap.isRecycled) {
                    rawBitmap.recycle()
                }
            }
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
            runCatching { kinematicClassifier.reset() }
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
        private const val MIN_ANALYSIS_INTERVAL_MS = 25L
    }
}
