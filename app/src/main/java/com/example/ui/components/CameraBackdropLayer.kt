package com.example.ui.components

import android.content.Context
import android.graphics.ImageFormat
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.FlashMode
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.ObsidianBackdrop
import com.example.ui.theme.ObsidianScrimFallback
import com.example.ui.theme.VignetteCenter
import com.example.ui.theme.VignetteEdge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val BlurRadiusDpKey = SemanticsPropertyKey<Float>("BlurRadiusDp")
var SemanticsPropertyReceiver.blurRadiusDp by BlurRadiusDpKey

/**
 * Layer 0: Full-screen live CameraX preview with frosted-glass blur (API 31+) or
 * semi-opaque obsidian scrim fallback (pre-API 31) on Front camera, crisp live viewfinder
 * on Rear camera for aiming at someone signing in front of you, radial lighting vignette,
 * and long-press "Focus Peek" gesture that temporarily clears blur to 0.dp.
 */
@Composable
fun CameraBackdropLayer(
    isFrontCamera: Boolean,
    isFocusPeekActive: Boolean,
    cameraUnavailable: Boolean,
    analysisExecutor: Executor,
    onAnalyzeFrame: (ImageProxy) -> Unit,
    onFocusPeekChanged: (Boolean) -> Unit,
    onCameraAvailabilityChanged: (Boolean) -> Unit,
    onActualCameraFacing: (actualIsFront: Boolean, fellBackFromRequested: Boolean) -> Unit = { _, _ -> },
    flashMode: FlashMode = FlashMode.OFF,
    onFlashAvailabilityChanged: (Boolean) -> Unit = {},
    enableLiveCamera: Boolean = true,
    frostedPrivacyBlur: Boolean = false,
    isCameraPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val backdropCd = stringResource(R.string.cd_camera_backdrop)
    val currentOnAnalyzeFrame by rememberUpdatedState(onAnalyzeFrame)
    val currentOnFocusPeekChanged by rememberUpdatedState(onFocusPeekChanged)
    val currentOnCameraAvailabilityChanged by rememberUpdatedState(onCameraAvailabilityChanged)
    val currentOnActualCameraFacing by rememberUpdatedState(onActualCameraFacing)
    val currentFlashMode by rememberUpdatedState(flashMode)
    val currentOnFlashAvailabilityChanged by rememberUpdatedState(onFlashAvailabilityChanged)

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val autoFlashEvaluator = remember { AutoFlashEvaluator() }
    val autoFlashNeededFlow = remember { MutableStateFlow(false) }
    val autoFlashNeeded by autoFlashNeededFlow.collectAsStateWithLifecycle()
    val autoFlashSamplingEnabled = remember { AtomicBoolean(false) }

    val previewView = remember {
        PreviewView(context).apply {
            // COMPATIBLE (TextureView) ensures Compose RenderEffect blur applies reliably
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val isClearView = isFocusPeekActive || !isFrontCamera || !frostedPrivacyBlur

    val blurRadius by animateDpAsState(
        targetValue = if (isClearView) 0.dp else 20.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "camera_frosted_blur"
    )

    val scrimAlpha by animateFloatAsState(
        targetValue = if (isClearView) 0.14f else 0.70f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "camera_scrim_fallback"
    )

    val vignetteAlpha by animateFloatAsState(
        targetValue = if (isClearView) 0.40f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "camera_vignette_alpha"
    )

    LaunchedEffect(flashMode, isCameraPaused, isFrontCamera) {
        if (flashMode != FlashMode.AUTO || isCameraPaused) {
            autoFlashEvaluator.reset()
            autoFlashNeededFlow.value = false
        }
    }

    LaunchedEffect(boundCamera, flashMode, autoFlashNeeded, isCameraPaused, enableLiveCamera) {
        val camera = boundCamera
        val hasFlash = camera?.let {
            runCatching { it.cameraInfo.hasFlashUnit() }.getOrDefault(false)
        } ?: false
        autoFlashSamplingEnabled.set(
            enableLiveCamera && !isCameraPaused && hasFlash && flashMode == FlashMode.AUTO
        )
        if (camera == null) return@LaunchedEffect
        val shouldEnableTorch = enableLiveCamera && !isCameraPaused && hasFlash && when (flashMode) {
            FlashMode.OFF -> false
            FlashMode.ON -> true
            FlashMode.AUTO -> autoFlashNeeded
        }
        runCatching { camera.cameraControl.enableTorch(shouldEnableTorch) }
    }

    LaunchedEffect(isFrontCamera, lifecycleOwner, enableLiveCamera, isCameraPaused) {
        if (!enableLiveCamera || isCameraPaused) {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            boundCamera = null
            return@LaunchedEffect
        }
        var boundProvider: ProcessCameraProvider? = null
        var boundPreview: Preview? = null
        var boundAnalysis: ImageAnalysis? = null

        try {
            val cameraProvider = awaitCameraProvider(context)
            // Unbind first and pause briefly so Camera2 closes the previous lens cleanly
            // before opening the opposite lens.
            runCatching { cameraProvider.unbindAll() }
            delay(60L)

            val resolved = resolveCameraSelection(cameraProvider, preferFront = isFrontCamera)
            if (resolved == null) {
                currentOnCameraAvailabilityChanged(true)
                currentOnFlashAvailabilityChanged(false)
                awaitCancellation()
            } else {
                val (activeSelector, actualIsFront, fellBackFromRequested) = resolved
                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val formatsToTry = listOf(
                    ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888,
                    ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
                )

                var boundSuccess = false
                var lastError: Throwable? = null

                for (attempt in 0..1) {
                    for (imageFormat in formatsToTry) {
                        try {
                            val preview = Preview.Builder().build()
                            val imageAnalysis = ImageAnalysis.Builder()
                                .setResolutionSelector(resolutionSelector)
                                .setOutputImageFormat(imageFormat)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { analysis ->
                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        if (autoFlashSamplingEnabled.get()) {
                                            val nowMs = SystemClock.uptimeMillis()
                                            if (autoFlashEvaluator.shouldEvaluate(nowMs)) {
                                                val luma = estimateFrameLuma(imageProxy)
                                                if (luma != null) {
                                                    autoFlashNeededFlow.value =
                                                        autoFlashEvaluator.updateFromLuma(luma, nowMs)
                                                }
                                            }
                                        }
                                        currentOnAnalyzeFrame(imageProxy)
                                    }
                                }

                            cameraProvider.unbindAll()
                            val camera = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                activeSelector,
                                preview,
                                imageAnalysis
                            )
                            preview.surfaceProvider = previewView.surfaceProvider

                            boundProvider = cameraProvider
                            boundPreview = preview
                            boundAnalysis = imageAnalysis
                            boundCamera = camera
                            boundSuccess = true
                            break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            lastError = t
                            Log.w(
                                "CameraBackdropLayer",
                                "CameraX bind failed (attempt=$attempt, format=$imageFormat, front=$actualIsFront)",
                                t
                            )
                            runCatching { cameraProvider.unbindAll() }
                        }
                    }
                    if (boundSuccess) break
                    delay(150L)
                }

                // Fallback: keep live Preview active even if ImageAnalysis stream combination fails
                if (!boundSuccess) {
                    try {
                        val preview = Preview.Builder().build()
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(lifecycleOwner, activeSelector, preview)
                        preview.surfaceProvider = previewView.surfaceProvider
                        boundProvider = cameraProvider
                        boundPreview = preview
                        boundCamera = camera
                        boundSuccess = true
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        lastError = t
                    }
                }

                if (boundSuccess) {
                    val hasFlash = runCatching {
                        boundCamera?.cameraInfo?.hasFlashUnit() == true
                    }.getOrDefault(false)
                    currentOnFlashAvailabilityChanged(hasFlash)
                    currentOnCameraAvailabilityChanged(false)
                    currentOnActualCameraFacing(actualIsFront, fellBackFromRequested)
                    awaitCancellation()
                } else {
                    Log.e("CameraBackdropLayer", "CameraX bind unavailable after retries", lastError)
                    currentOnFlashAvailabilityChanged(false)
                    currentOnCameraAvailabilityChanged(true)
                    awaitCancellation()
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("CameraBackdropLayer", "CameraProvider initialization failed", t)
            currentOnFlashAvailabilityChanged(false)
            currentOnCameraAvailabilityChanged(true)
        } finally {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            boundCamera = null
            runCatching { boundAnalysis?.clearAnalyzer() }
            runCatching { boundPreview?.surfaceProvider = null }
            runCatching { boundProvider?.unbindAll() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackdrop)
            .testTag("camera_backdrop")
            .semantics {
                contentDescription = backdropCd
                blurRadiusDp = blurRadius.value
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        coroutineScope {
                            var peekTriggered = false
                            val holdJob = launch {
                                delay(FOCUS_PEEK_HOLD_MS)
                                peekTriggered = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnFocusPeekChanged(true)
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                holdJob.cancel()
                                if (peekTriggered) {
                                    currentOnFocusPeekChanged(false)
                                }
                            }
                        }
                    }
                )
            }
    ) {
        val previewModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadius > 0.dp) {
            Modifier
                .fillMaxSize()
                .blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        } else {
            Modifier.fillMaxSize()
        }

        if (enableLiveCamera) {
            AndroidView(
                factory = { previewView },
                modifier = previewModifier
            )
            if (isCameraPaused || cameraUnavailable) {
                AmbientFallbackBackdrop(modifier = Modifier.fillMaxSize())
            }
        } else {
            AmbientFallbackBackdrop(modifier = previewModifier)
        }

        // Pre-API 31 graceful frosted scrim fallback, or ultra-light readability glaze on API 31+
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianScrimFallback.copy(alpha = scrimAlpha))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBackdrop.copy(alpha = if (isClearView) 0.06f else 0.24f))
            )
        }

        // Subtle radial lighting vignette so glass UI stays crisp under bright outdoor light
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.46f)
            val radius = maxOf(size.width, size.height) * 0.78f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        VignetteCenter.copy(alpha = VignetteCenter.alpha * vignetteAlpha),
                        VignetteEdge.copy(alpha = VignetteEdge.alpha * vignetteAlpha)
                    ),
                    center = center,
                    radius = radius
                )
            )
        }

        // Minimal translucent pill indicator strictly while Focus Peek is actively held
        AnimatedVisibility(
            visible = isFocusPeekActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp)
        ) {
            Text(
                text = stringResource(R.string.focus_peek_active_hint),
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextPrimary,
                modifier = Modifier
                    .background(GlassCapsuleFill, CircleShape)
                    .border(1.dp, GlassCapsuleBorder, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }
    }
}

private data class ResolvedCameraSelection(
    val selector: CameraSelector,
    val actualIsFront: Boolean,
    val fellBackFromRequested: Boolean
)

private fun resolveCameraSelection(
    cameraProvider: ProcessCameraProvider,
    preferFront: Boolean
): ResolvedCameraSelection? {
    val available = runCatching { cameraProvider.availableCameraInfos }.getOrElse { emptyList() }

    if (preferFront) {
        if (runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)) {
            return ResolvedCameraSelection(
                selector = CameraSelector.DEFAULT_FRONT_CAMERA,
                actualIsFront = true,
                fellBackFromRequested = false
            )
        }
        val frontInfo = available.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_FRONT }
        if (frontInfo != null) {
            return ResolvedCameraSelection(
                selector = frontInfo.cameraSelector,
                actualIsFront = true,
                fellBackFromRequested = false
            )
        }
        if (runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)) {
            return ResolvedCameraSelection(
                selector = CameraSelector.DEFAULT_BACK_CAMERA,
                actualIsFront = false,
                fellBackFromRequested = true
            )
        }
        val anyCamera = available.firstOrNull()
        return anyCamera?.let {
            ResolvedCameraSelection(
                selector = it.cameraSelector,
                actualIsFront = it.lensFacing == CameraSelector.LENS_FACING_FRONT,
                fellBackFromRequested = it.lensFacing != CameraSelector.LENS_FACING_FRONT
            )
        }
    } else {
        if (runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)) {
            return ResolvedCameraSelection(
                selector = CameraSelector.DEFAULT_BACK_CAMERA,
                actualIsFront = false,
                fellBackFromRequested = false
            )
        }
        val rearOrExternalInfo = available.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            ?: available.firstOrNull { it.lensFacing != CameraSelector.LENS_FACING_FRONT }
        if (rearOrExternalInfo != null) {
            return ResolvedCameraSelection(
                selector = rearOrExternalInfo.cameraSelector,
                actualIsFront = false,
                fellBackFromRequested = false
            )
        }
        if (runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)) {
            return ResolvedCameraSelection(
                selector = CameraSelector.DEFAULT_FRONT_CAMERA,
                actualIsFront = true,
                fellBackFromRequested = true
            )
        }
        val anyCamera = available.firstOrNull()
        return anyCamera?.let {
            ResolvedCameraSelection(
                selector = it.cameraSelector,
                actualIsFront = it.lensFacing == CameraSelector.LENS_FACING_FRONT,
                fellBackFromRequested = true
            )
        }
    }
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (!continuation.isActive) return@addListener
                try {
                    continuation.resume(future.get())
                } catch (t: Throwable) {
                    continuation.resumeWithException(t)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

@Composable
private fun AmbientFallbackBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(color = ObsidianBackdrop)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AuroraCyan.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(size.width * 0.25f, size.height * 0.30f),
                radius = size.minDimension * 0.7f
            ),
            radius = size.minDimension * 0.7f,
            center = Offset(size.width * 0.25f, size.height * 0.30f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AuroraIndigo.copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * 0.78f, size.height * 0.68f),
                radius = size.minDimension * 0.75f
            ),
            radius = size.minDimension * 0.75f,
            center = Offset(size.width * 0.78f, size.height * 0.68f)
        )
    }
}

internal class AutoFlashEvaluator(
    private val darkThreshold: Float = AUTO_FLASH_DARK_LUMA_THRESHOLD,
    private val brightThreshold: Float = AUTO_FLASH_BRIGHT_LUMA_THRESHOLD,
    private val sampleIntervalMs: Long = AUTO_FLASH_SAMPLE_INTERVAL_MS,
    private val minSwitchIntervalMs: Long = AUTO_FLASH_SWITCH_COOLDOWN_MS
) {
    var isTorchNeeded: Boolean = false
        private set

    private var lastCheckMs: Long = Long.MIN_VALUE
    private var lastSwitchMs: Long = Long.MIN_VALUE

    fun reset() {
        isTorchNeeded = false
        lastCheckMs = Long.MIN_VALUE
        lastSwitchMs = Long.MIN_VALUE
    }

    fun shouldEvaluate(nowMs: Long): Boolean {
        return lastCheckMs == Long.MIN_VALUE || (nowMs - lastCheckMs) >= sampleIntervalMs
    }

    fun updateFromLuma(luma: Float, nowMs: Long): Boolean {
        lastCheckMs = nowMs
        val canSwitch = lastSwitchMs == Long.MIN_VALUE || (nowMs - lastSwitchMs) >= minSwitchIntervalMs
        if (!canSwitch) return isTorchNeeded

        if (!isTorchNeeded && luma <= darkThreshold) {
            isTorchNeeded = true
            lastSwitchMs = nowMs
        } else if (isTorchNeeded && luma >= brightThreshold) {
            isTorchNeeded = false
            lastSwitchMs = nowMs
        }
        return isTorchNeeded
    }
}

internal fun estimateFrameLuma(imageProxy: ImageProxy): Float? = runCatching {
    val width = imageProxy.width
    val height = imageProxy.height
    if (width <= 0 || height <= 0 || imageProxy.planes.isEmpty()) return@runCatching null

    val stepX = maxOf(1, width / 16)
    val stepY = maxOf(1, height / 16)
    val plane = imageProxy.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val limit = buffer.limit()

    var sum = 0.0
    var count = 0

    if (imageProxy.format == ImageFormat.YUV_420_888 || pixelStride < 3) {
        val safePixelStride = pixelStride.coerceAtLeast(1)
        for (y in 0 until height step stepY) {
            val rowOffset = y * rowStride
            for (x in 0 until width step stepX) {
                val idx = rowOffset + x * safePixelStride
                if (idx in 0 until limit) {
                    sum += (buffer.get(idx).toInt() and 0xFF)
                    count++
                }
            }
        }
    } else {
        val safePixelStride = pixelStride.coerceAtLeast(4)
        for (y in 0 until height step stepY) {
            val rowOffset = y * rowStride
            for (x in 0 until width step stepX) {
                val idx = rowOffset + x * safePixelStride
                if (idx >= 0 && idx + 2 < limit) {
                    val r = buffer.get(idx).toInt() and 0xFF
                    val g = buffer.get(idx + 1).toInt() and 0xFF
                    val b = buffer.get(idx + 2).toInt() and 0xFF
                    sum += (0.299 * r + 0.587 * g + 0.114 * b)
                    count++
                }
            }
        }
    }

    if (count == 0) null else (sum / count).toFloat()
}.getOrNull()

private const val FOCUS_PEEK_HOLD_MS = 260L
private const val AUTO_FLASH_DARK_LUMA_THRESHOLD = 55f
private const val AUTO_FLASH_BRIGHT_LUMA_THRESHOLD = 155f
private const val AUTO_FLASH_SAMPLE_INTERVAL_MS = 400L
private const val AUTO_FLASH_SWITCH_COOLDOWN_MS = 2_000L
