package com.example.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.os.Process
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    var isLifecyclePaused: Boolean
    val pipelineError: StateFlow<String?>
        get() = EMPTY_PIPELINE_ERROR

    fun startAsync()
    fun analyzeImageProxy(imageProxy: ImageProxy)
    fun resetMotionState()

    companion object {
        private val EMPTY_PIPELINE_ERROR: StateFlow<String?> = MutableStateFlow(null)
    }
}

/**
 * Synchronous single-worker MediaPipe Hand Landmarker running in IMAGE mode on a dedicated
 * single-thread ExecutorService. Reuses pre-allocated feature buffers and rotation Matrix,
 * adapts frame cadence under thermal/power-saver pressure, and releases native memory deterministically.
 */
class HandLandmarkerEngine(
    private val context: Context,
    private val classLabels: List<String>,
    private val dynamicSignIds: Set<String> = emptySet(),
    private val onFrameRecognized: (NormalizedHandFrame, RawSignPrediction?) -> Unit,
    private val onPipelineError: (String) -> Unit
) : SignRecognitionEngine {

    val mlExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE) }
            runnable.run()
        }, "SignWave-ML-Worker").apply {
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
    private val powerManager: PowerManager? =
        runCatching { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()

    // Pre-allocated worker-thread buffers to eliminate per-frame heap churn
    private val rotationMatrix = Matrix()
    private val rotationCanvas = Canvas()
    private var reusableRawBitmap: Bitmap? = null
    private var reusableRotatedBitmap: Bitmap? = null
    private val featureVectorBuffer126 = FloatArray(LiteRtSignClassifier.FEATURE_VECTOR_SIZE)
    private val reusableRawHands = ArrayList<List<HandPoint3D>>(2)
    private val reusableHandPointScratch = Array(2) { ArrayList<HandPoint3D>(NormalizedHand.LANDMARK_COUNT) }
    private val reusableHandedness = ArrayList<String>(2)

    private val isClosed = AtomicBoolean(false)
    private val isInitialized = AtomicBoolean(false)
    private val _pipelineError = MutableStateFlow<String?>(null)
    override val pipelineError: StateFlow<String?> = _pipelineError.asStateFlow()

    @Volatile
    override var isFrontCamera: Boolean = true

    @Volatile
    override var isAnalysisPaused: Boolean = false

    @Volatile
    override var isLifecyclePaused: Boolean = false

    @Volatile
    private var hasVerifiedNativeDetect: Boolean = false

    private var lastAnalyzedUptimeMs: Long = 0L
    private var lastThermalCheckMs: Long = 0L
    private var cachedAnalysisIntervalMs: Long = BASE_ANALYSIS_INTERVAL_MS

    override fun startAsync() {
        submitOnWorker {
            if (isClosed.get() || isInitialized.get()) return@submitOnWorker
            initModelsOnWorkerThread()
        }
    }

    private fun initModelsOnWorkerThread() {
        runCatching {
            val modelVerified = com.example.security.SecurityIntegrityGuard.verifyAssetDigest(
                context = context,
                assetName = LiteRtSignClassifier.DEFAULT_MODEL_ASSET,
                expectedSha256 = LiteRtSignClassifier.BUNDLED_MODEL_SHA256
            )
            if (modelVerified) {
                liteRtClassifier.initializeOnWorkerThread()
            } else {
                Log.w(TAG, "LiteRT asset SHA-256 verification mismatch or missing; kinematic fallback active.")
            }
            setupHandLandmarker()
        }.onFailure { err ->
            Log.w(TAG, "ML pipeline initialization unavailable on this device", err)
            val msg = err.message ?: "Hand landmarker unavailable on this device"
            _pipelineError.value = msg
            onPipelineError(msg)
        }
        isInitialized.set(true)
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
            emitPipelineError("Hand landmarker disabled after prior native error.")
            return
        }

        if (prefs?.getBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false) == true) {
            prefs.edit()
                .putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_DISABLED, true)
                .putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                .commit()
            Log.w(TAG, "Detected prior native MediaPipe crash; skipping HandLandmarker to prevent crash loop.")
            emitPipelineError("Hand landmarker disabled after native crash.")
            return
        }

        val hasModelAsset = runCatching {
            context.assets.open(HAND_LANDMARKER_ASSET).use { true }
        }.getOrDefault(false)

        if (!hasModelAsset) {
            Log.w(TAG, "Bundled asset $HAND_LANDMARKER_ASSET not found; landmark stream inactive.")
            emitPipelineError("Hand landmarker model missing from assets.")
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
            _pipelineError.value = null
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
            emitPipelineError(t.message ?: "Unable to initialize hand landmarker")
        }
    }

    private fun emitPipelineError(message: String) {
        _pipelineError.value = message
        onPipelineError(message)
    }

    /**
     * CameraX ImageAnalysis consumer. Executed on [mlExecutor] with STRATEGY_KEEP_ONLY_LATEST.
     * Always closes [imageProxy], [MPImage], and recycled [Bitmap]s deterministically.
     */
    override fun analyzeImageProxy(imageProxy: ImageProxy) {
        var tempDecodedBitmap: Bitmap? = null
        var tempOrientedBitmap: Bitmap? = null
        var mpImage: MPImage? = null
        try {
            if (isClosed.get() || isAnalysisPaused || isLifecyclePaused) return
            if (!isInitialized.get()) {
                initModelsOnWorkerThread()
            }
            val landmarker = handLandmarker ?: return

            val nowMs = SystemClock.uptimeMillis()
            val effectiveIntervalMs = resolveAdaptiveIntervalMs(nowMs)
            if (effectiveIntervalMs == Long.MAX_VALUE || (nowMs - lastAnalyzedUptimeMs) < effectiveIntervalMs) {
                return
            }
            lastAnalyzedUptimeMs = nowMs

            val width = imageProxy.width
            val height = imageProxy.height
            if (width <= 0 || height <= 0) return

            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
            val packedRgba = acquirePackedRgbaBitmapOrNull(imageProxy, width, height)
            val sourceBitmap = packedRgba ?: imageProxy.toBitmap().also { tempDecodedBitmap = it }

            val inputBitmap = if (rotationDegrees != 0) {
                if (packedRgba != null) {
                    rotateIntoReusableBitmap(packedRgba, rotationDegrees)
                } else {
                    rotationMatrix.reset()
                    rotationMatrix.postRotate(rotationDegrees.toFloat())
                    Bitmap.createBitmap(
                        sourceBitmap,
                        0,
                        0,
                        sourceBitmap.width,
                        sourceBitmap.height,
                        rotationMatrix,
                        false
                    ).also { tempOrientedBitmap = it }
                }
            } else {
                sourceBitmap
            }

            val argbBitmap = if (inputBitmap.config == Bitmap.Config.ARGB_8888) {
                inputBitmap
            } else {
                inputBitmap.copy(Bitmap.Config.ARGB_8888, false).also { copied ->
                    if (tempOrientedBitmap === inputBitmap && !inputBitmap.isRecycled) {
                        inputBitmap.recycle()
                    }
                    tempOrientedBitmap = copied
                }
            }

            if (isClosed.get() || isAnalysisPaused || isLifecyclePaused) return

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

            mpImage = BitmapImageBuilder(argbBitmap).build()
            val result = landmarker.detect(mpImage)
            if (!hasVerifiedNativeDetect) {
                hasVerifiedNativeDetect = true
                prefs?.edit()
                    ?.putBoolean(com.example.SignWaveApplication.KEY_MEDIAPIPE_PENDING, false)
                    ?.commit()
            }
            if (!isClosed.get() && !isAnalysisPaused && !isLifecyclePaused) {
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
                if (tempOrientedBitmap != null && !tempOrientedBitmap.isRecycled) {
                    tempOrientedBitmap.recycle()
                }
            }
            runCatching {
                if (tempDecodedBitmap != null &&
                    tempDecodedBitmap !== tempOrientedBitmap &&
                    !tempDecodedBitmap.isRecycled
                ) {
                    tempDecodedBitmap.recycle()
                }
            }
            runCatching { imageProxy.close() }
        }
    }

    private fun acquirePackedRgbaBitmapOrNull(
        imageProxy: ImageProxy,
        width: Int,
        height: Int
    ): Bitmap? {
        if (imageProxy.format != PixelFormat.RGBA_8888 || imageProxy.planes.size != 1) {
            return null
        }
        val plane = imageProxy.planes[0]
        if (plane.rowStride != width * 4) return null

        val existing = reusableRawBitmap
        val target = if (existing != null &&
            !existing.isRecycled &&
            existing.width == width &&
            existing.height == height
        ) {
            existing
        } else {
            runCatching { existing?.recycle() }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                reusableRawBitmap = it
            }
        }
        val buffer = plane.buffer
        buffer.rewind()
        target.copyPixelsFromBuffer(buffer)
        return target
    }

    private fun rotateIntoReusableBitmap(src: Bitmap, rotationDegrees: Int): Bitmap {
        val swapDimensions = rotationDegrees == 90 || rotationDegrees == 270
        val outWidth = if (swapDimensions) src.height else src.width
        val outHeight = if (swapDimensions) src.width else src.height
        val existing = reusableRotatedBitmap
        val dst = if (existing != null &&
            !existing.isRecycled &&
            existing.width == outWidth &&
            existing.height == outHeight
        ) {
            existing
        } else {
            runCatching { existing?.recycle() }
            Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888).also {
                reusableRotatedBitmap = it
            }
        }
        rotationMatrix.reset()
        rotationMatrix.postTranslate(-src.width / 2f, -src.height / 2f)
        rotationMatrix.postRotate(rotationDegrees.toFloat())
        rotationMatrix.postTranslate(outWidth / 2f, outHeight / 2f)
        rotationCanvas.setBitmap(dst)
        rotationCanvas.drawBitmap(src, rotationMatrix, null)
        return dst
    }

    private fun resolveAdaptiveIntervalMs(nowMs: Long): Long {
        if ((nowMs - lastThermalCheckMs) < THERMAL_POLL_INTERVAL_MS) {
            return cachedAnalysisIntervalMs
        }
        lastThermalCheckMs = nowMs
        val pm = powerManager ?: return BASE_ANALYSIS_INTERVAL_MS
        val thermalInterval = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (runCatching { pm.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)) {
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> Long.MAX_VALUE
                PowerManager.THERMAL_STATUS_CRITICAL -> CRITICAL_THERMAL_INTERVAL_MS
                PowerManager.THERMAL_STATUS_SEVERE -> SEVERE_THERMAL_INTERVAL_MS
                else -> BASE_ANALYSIS_INTERVAL_MS
            }
        } else {
            BASE_ANALYSIS_INTERVAL_MS
        }
        if (thermalInterval == Long.MAX_VALUE) {
            cachedAnalysisIntervalMs = Long.MAX_VALUE
            return Long.MAX_VALUE
        }
        val powerSaveInterval = if (runCatching { pm.isPowerSaveMode }.getOrDefault(false)) {
            POWER_SAVE_INTERVAL_MS
        } else {
            BASE_ANALYSIS_INTERVAL_MS
        }
        cachedAnalysisIntervalMs = maxOf(thermalInterval, powerSaveInterval)
        return cachedAnalysisIntervalMs
    }

    private fun handleMediaPipeResult(result: HandLandmarkerResult) {
        if (isClosed.get()) return
        runCatching {
            val timestampMs = SystemClock.uptimeMillis()
            val frontCamera = isFrontCamera

            reusableRawHands.clear()
            reusableHandedness.clear()
            val detectedLandmarks = result.landmarks()
            val detectedHandedness = result.handedness()
            val handCount = minOf(detectedLandmarks.size, reusableHandPointScratch.size)
            for (i in 0 until handCount) {
                val handPoints = detectedLandmarks[i]
                val scratchList = reusableHandPointScratch[i]
                scratchList.clear()
                for (j in handPoints.indices) {
                    val pt = handPoints[j]
                    scratchList.add(HandPoint3D(pt.x(), pt.y(), pt.z()))
                }
                reusableRawHands.add(scratchList)
                val label = if (i < detectedHandedness.size) {
                    detectedHandedness[i].firstOrNull()?.categoryName() ?: "Unknown"
                } else {
                    "Unknown"
                }
                reusableHandedness.add(label)
            }

            val normalizedFrame = LandmarkNormalizer.normalizeFrame(
                rawHands = reusableRawHands,
                handednessLabels = reusableHandedness,
                isFrontCamera = frontCamera,
                timestampMs = timestampMs
            )

            val prediction = if (normalizedFrame.hands.isNotEmpty()) {
                val dynamicOrTwoHand = kinematicClassifier.classifyMotionOrTwoHand(normalizedFrame)
                if (dynamicOrTwoHand != null) {
                    dynamicOrTwoHand
                } else {
                    val rawLiteRt = if (liteRtClassifier.isLoaded) {
                        normalizedFrame.fillFeatureVector126(featureVectorBuffer126)
                        liteRtClassifier.classify(featureVectorBuffer126)
                    } else {
                        null
                    }
                    val staticLiteRt = rawLiteRt?.takeUnless { it.signId in dynamicSignIds }
                    val staticKinematic = kinematicClassifier.classifyStatic(normalizedFrame)
                    fuseStaticPredictions(staticLiteRt, staticKinematic)
                }
            } else {
                kinematicClassifier.classifyMotionOrTwoHand(normalizedFrame)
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
                    runCatching {
                        reusableRotatedBitmap?.let { if (!it.isRecycled) it.recycle() }
                        reusableRawBitmap?.let { if (!it.isRecycled) it.recycle() }
                    }
                    reusableRotatedBitmap = null
                    reusableRawBitmap = null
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
        private const val BASE_ANALYSIS_INTERVAL_MS = 25L
        private const val POWER_SAVE_INTERVAL_MS = 55L
        private const val SEVERE_THERMAL_INTERVAL_MS = 65L
        private const val CRITICAL_THERMAL_INTERVAL_MS = 120L
        private const val THERMAL_POLL_INTERVAL_MS = 2_000L

        internal fun fuseStaticPredictions(
            liteRt: RawSignPrediction?,
            kinematic: RawSignPrediction?
        ): RawSignPrediction? {
            if (liteRt == null) return kinematic
            if (kinematic == null) return liteRt
            if (liteRt.signId == kinematic.signId) {
                return RawSignPrediction(
                    signId = liteRt.signId,
                    confidence = (maxOf(liteRt.confidence, kinematic.confidence) + 0.04f).coerceAtMost(0.99f),
                    isDynamic = false
                )
            }
            return if (kinematic.confidence >= liteRt.confidence) kinematic else liteRt
        }
    }
}
