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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Non-blocking MediaPipe Hand Landmarker running in LIVE_STREAM mode on a dedicated
 * single-thread ExecutorService. Extracts up to 2 hands (21 3D keypoints each), normalizes
 * landmarks relative to wrist origin + palm scale, mirrors X coordinates for front camera,
 * and forwards frames to the LiteRT + kinematic sign recognition pipeline.
 */
class HandLandmarkerEngine(
    private val context: Context,
    private val classLabels: List<String>,
    private val onFrameRecognized: (NormalizedHandFrame, RawSignPrediction?) -> Unit,
    private val onPipelineError: (String) -> Unit
) : Closeable {

    val mlExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SignVoice-ML-Worker").apply { priority = Thread.NORM_PRIORITY }
    }

    private var handLandmarker: HandLandmarker? = null
    private val liteRtClassifier = LiteRtSignClassifier(context, classLabels)
    private val kinematicClassifier = LandmarkGestureClassifier()

    private val isClosed = AtomicBoolean(false)
    private val isInitialized = AtomicBoolean(false)

    @Volatile
    var isFrontCamera: Boolean = true

    fun startAsync() {
        mlExecutor.execute {
            if (isClosed.get() || isInitialized.get()) return@execute
            runCatching {
                liteRtClassifier.initializeOnWorkerThread()
                setupHandLandmarker()
            }.onFailure { err ->
                Log.w(TAG, "ML pipeline initialization deferred/unavailable on this ABI", err)
                onPipelineError(err.message ?: "Hand landmarker unavailable on this device ABI")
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
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.55f)
                .setMinTrackingConfidence(0.55f)
                .setResultListener { result, _ -> handleMediaPipeResult(result) }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe live stream error", error)
                }
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
            Log.i(TAG, "MediaPipe HandLandmarker initialized in LIVE_STREAM mode (2 hands).")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create HandLandmarker", t)
            onPipelineError(t.message ?: "Unable to initialize hand landmarker")
        }
    }

    /**
     * CameraX ImageAnalysis consumer. Executed on [mlExecutor] with STRATEGY_KEEP_ONLY_LATEST.
     * Always closes [imageProxy] in a finally block to keep camera frames flowing smoothly.
     */
    fun analyzeImageProxy(imageProxy: ImageProxy) {
        try {
            if (isClosed.get()) return
            val landmarker = handLandmarker ?: return

            val frameTimeMs = SystemClock.uptimeMillis()
            val rawBitmap = imageProxy.toBitmap()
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

            val mpImage: MPImage = BitmapImageBuilder(orientedBitmap).build()
            landmarker.detectAsync(mpImage, frameTimeMs)
        } catch (t: Throwable) {
            Log.e(TAG, "Frame analysis error", t)
        } finally {
            imageProxy.close()
        }
    }

    private fun handleMediaPipeResult(result: HandLandmarkerResult) {
        if (isClosed.get()) return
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
    }

    fun resetMotionState() {
        mlExecutor.execute {
            kinematicClassifier.reset()
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        mlExecutor.execute {
            runCatching { handLandmarker?.close() }
            handLandmarker = null
            runCatching { liteRtClassifier.close() }
            kinematicClassifier.reset()
        }
        mlExecutor.shutdown()
    }

    companion object {
        private const val TAG = "HandLandmarkerEngine"
        const val HAND_LANDMARKER_ASSET = "hand_landmarker.task"
    }
}
