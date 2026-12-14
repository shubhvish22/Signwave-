package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.components.AiVoiceOrb
import com.example.ui.components.AslSignStage
import com.example.ui.components.CameraBackdropLayer
import com.example.ui.components.InboxSheet
import com.example.ui.components.SignMeaningCapsule
import com.example.ui.components.SignReplySheet
import com.example.ui.components.TranslationMessageBubble
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.GlassBubbleBackdrop
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary
import com.example.ui.theme.ObsidianBackdrop
import java.util.concurrent.Executor

@Composable
fun SignTranslatorScreen(
    viewModel: SignTranslatorViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setLifecycleActive(true)
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.setLifecycleActive(true)
                    hasCameraPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                }
                Lifecycle.Event.ON_STOP -> viewModel.setLifecycleActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val speechUnavailableText = stringResource(R.string.speech_unavailable_toast)
    val speechErrorText = stringResource(R.string.speech_error_toast)
    val speechListeningPrompt = stringResource(R.string.reply_listening_hint)
    val micDeniedText = stringResource(R.string.mic_permission_denied_toast)

    val systemVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                viewModel.submitReplyText(spoken)
            }
        }
    }

    LaunchedEffect(viewModel, context, speechListeningPrompt, speechUnavailableText) {
        viewModel.voicePromptRequests.collect { fallbackMessage ->
            val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PROMPT, speechListeningPrompt)
            }
            val canResolve = runCatching {
                voiceIntent.resolveActivity(context.packageManager) != null
            }.getOrDefault(false)
            if (canResolve) {
                runCatching { systemVoiceLauncher.launch(voiceIntent) }
                    .onFailure { viewModel.notifyVoiceInputUnavailable(fallbackMessage) }
            } else {
                viewModel.notifyVoiceInputUnavailable(fallbackMessage)
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleSpeechToSign(speechUnavailableText, speechErrorText)
        } else {
            viewModel.notifyMicPermissionDenied(micDeniedText)
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            runCatching { permissionLauncher.launch(Manifest.permission.CAMERA) }
        }
    }

    val copiedText = stringResource(R.string.copied_to_clipboard)
    val clearedText = stringResource(R.string.transcript_cleared)
    val frontCameraText = stringResource(R.string.camera_front_switched)
    val backCameraText = stringResource(R.string.camera_back_switched)
    val rearUnavailableText = stringResource(R.string.camera_rear_unavailable)
    val frontUnavailableText = stringResource(R.string.camera_front_unavailable)
    val flashToastOff = stringResource(R.string.flash_toast_off)
    val flashToastOn = stringResource(R.string.flash_toast_on)
    val flashToastAuto = stringResource(R.string.flash_toast_auto)
    val flashUnavailableText = stringResource(R.string.flash_unavailable_toast)
    val inboxClearedText = stringResource(R.string.inbox_cleared_toast)

    SignTranslatorContent(
        uiState = uiState,
        hasCameraPermission = hasCameraPermission,
        permissionRequestedOnce = permissionRequestedOnce,
        frostedPrivacyBlur = false,
        analysisExecutor = viewModel.handLandmarkerEngine.safeAnalysisExecutor,
        onAnalyzeFrame = viewModel::analyzeFrame,
        onFocusPeekChanged = viewModel::setFocusPeek,
        onCameraAvailabilityChanged = viewModel::setCameraUnavailable,
        onFlashAvailabilityChanged = viewModel::setHasFlashUnit,
        onActualCameraFacing = { actualIsFront, fellBackFromRequested ->
            val fallbackNotice = if (fellBackFromRequested) {
                if (actualIsFront) rearUnavailableText else frontUnavailableText
            } else {
                null
            }
            viewModel.syncActualCameraFacing(actualIsFront, fallbackNotice)
        },
        onTapCopy = { text ->
            copyToClipboard(context, text)
            viewModel.notifyCopied(copiedText)
        },
        onSwipeClear = {
            viewModel.clearTranscript(clearedText)
        },
        onToggleCameraFacing = {
            viewModel.toggleCameraFacing(frontCameraText, backCameraText)
        },
        onCycleFlashMode = {
            viewModel.cycleFlashMode(
                offLabel = flashToastOff,
                onLabel = flashToastOn,
                autoLabel = flashToastAuto,
                unavailableLabel = flashUnavailableText
            )
        },
        onStartRecord = viewModel::startRecording,
        onStopRecord = viewModel::stopRecording,
        onDismissPipelineWarning = { viewModel.setPipelineWarning(null) },
        onOpenInbox = viewModel::openInbox,
        onCloseInbox = viewModel::closeInbox,
        onLoadMoreInboxMessages = viewModel::loadMoreInboxMessages,
        onSpeakInboxMessage = viewModel::speakInboxMessage,
        onDeleteInboxMessage = viewModel::deleteInboxMessage,
        onClearInbox = { viewModel.clearInbox(inboxClearedText) },
        onOpenReplySheet = viewModel::openReplySheet,
        onCloseReplySheet = viewModel::closeReplySheet,
        onReplyInputChange = viewModel::updateReplyInput,
        onSubmitReplyText = viewModel::submitReplyText,
        onToggleReplyListening = {
            val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PROMPT, speechListeningPrompt)
            }
            val canUseSystemVoice = runCatching {
                voiceIntent.resolveActivity(context.packageManager) != null
            }.getOrDefault(false)

            if (canUseSystemVoice) {
                runCatching { systemVoiceLauncher.launch(voiceIntent) }
                    .onFailure { viewModel.notifyVoiceInputUnavailable(speechUnavailableText) }
            } else {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    viewModel.toggleSpeechToSign(speechUnavailableText, speechErrorText)
                } else {
                    runCatching {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }.onFailure {
                        viewModel.notifyMicPermissionDenied(micDeniedText)
                    }
                }
            }
        },
        onToggleReplyPlayback = viewModel::toggleReplyPlayback,
        onSelectReplyStep = viewModel::selectPlaybackStep,
        onSelectReplyLetter = viewModel::selectPlaybackLetter,
        onClearReplyTranscript = viewModel::clearReplyTranscript,
        onRequestPermission = {
            runCatching { permissionLauncher.launch(Manifest.permission.CAMERA) }
        },
        onOpenSettings = {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        }
    )
}

@Composable
fun SignTranslatorContent(
    uiState: SignTranslatorUiState,
    hasCameraPermission: Boolean,
    permissionRequestedOnce: Boolean = false,
    enableLiveCamera: Boolean = true,
    frostedPrivacyBlur: Boolean = false,
    analysisExecutor: Executor = Executor { it.run() },
    onAnalyzeFrame: (ImageProxy) -> Unit = { it.close() },
    onFocusPeekChanged: (Boolean) -> Unit = {},
    onCameraAvailabilityChanged: (Boolean) -> Unit = {},
    onFlashAvailabilityChanged: (Boolean) -> Unit = {},
    onActualCameraFacing: (actualIsFront: Boolean, fellBackFromRequested: Boolean) -> Unit = { _, _ -> },
    onTapCopy: (String) -> Unit = {},
    onSwipeClear: () -> Unit = {},
    onToggleCameraFacing: () -> Unit = {},
    onCycleFlashMode: () -> Unit = {},
    onStartRecord: () -> Unit = {},
    onStopRecord: () -> Unit = {},
    onDismissPipelineWarning: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    onCloseInbox: () -> Unit = {},
    onLoadMoreInboxMessages: () -> Unit = {},
    onSpeakInboxMessage: (String) -> Unit = {},
    onDeleteInboxMessage: (Long) -> Unit = {},
    onClearInbox: () -> Unit = {},
    onOpenReplySheet: () -> Unit = {},
    onCloseReplySheet: () -> Unit = {},
    onReplyInputChange: (String) -> Unit = {},
    onSubmitReplyText: (String) -> Unit = {},
    onToggleReplyListening: () -> Unit = {},
    onToggleReplyPlayback: () -> Unit = {},
    onSelectReplyStep: (Int) -> Unit = {},
    onSelectReplyLetter: (Int, Int) -> Unit = { _, _ -> },
    onClearReplyTranscript: () -> Unit = {},
    onRequestPermission: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = uiState.isReplySheetOpen) {
        onCloseReplySheet()
    }
    BackHandler(enabled = uiState.isInboxOpen && !uiState.isReplySheetOpen) {
        onCloseInbox()
    }

    val haptics = LocalHapticFeedback.current
    val swipeThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    val currentUiState by rememberUpdatedState(uiState)
    val currentOnOpenInbox by rememberUpdatedState(onOpenInbox)
    val currentOnCloseInbox by rememberUpdatedState(onCloseInbox)
    val currentOnOpenReplySheet by rememberUpdatedState(onOpenReplySheet)
    val currentOnCloseReplySheet by rememberUpdatedState(onCloseReplySheet)

    val isOverlaySheetOpen by remember {
        derivedStateOf { currentUiState.isReplySheetOpen || currentUiState.isInboxOpen }
    }
    val showHandTrackingHud by remember {
        derivedStateOf {
            currentUiState.candidateSign != null ||
                (currentUiState.activeSign == null && currentUiState.handsDetectedCount > 0)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackdrop)
            .testTag("sign_translator_root")
            .pointerInput(hasCameraPermission) {
                if (!hasCameraPermission) return@pointerInput
                var totalDragX = 0f
                var triggered = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        totalDragX = 0f
                        triggered = false
                    },
                    onDragEnd = {
                        totalDragX = 0f
                        triggered = false
                    },
                    onDragCancel = {
                        totalDragX = 0f
                        triggered = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (triggered || currentUiState.isRecording) return@detectHorizontalDragGestures
                        totalDragX += dragAmount
                        if (!currentUiState.isReplySheetOpen && !currentUiState.isInboxOpen) {
                            if (totalDragX <= -swipeThresholdPx) {
                                triggered = true
                                change.consume()
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnOpenReplySheet()
                            } else if (totalDragX >= swipeThresholdPx) {
                                triggered = true
                                change.consume()
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnOpenInbox()
                            }
                        } else if (currentUiState.isReplySheetOpen && totalDragX >= swipeThresholdPx) {
                            triggered = true
                            change.consume()
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnCloseReplySheet()
                        } else if (currentUiState.isInboxOpen && totalDragX <= -swipeThresholdPx) {
                            triggered = true
                            change.consume()
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnCloseInbox()
                        }
                    }
                )
            }
    ) {
        if (!hasCameraPermission) {
            CameraPermissionOverlay(
                permanentlyDeniedHint = permissionRequestedOnce,
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettings
            )
            return@Box
        }

        // Layer 0: Crisp Live Camera Viewfinder (pauses when sheet open or lifecycle < STARTED)
        CameraBackdropLayer(
            isFrontCamera = uiState.isFrontCamera,
            isFocusPeekActive = uiState.isFocusPeekActive,
            cameraUnavailable = uiState.cameraUnavailable,
            analysisExecutor = analysisExecutor,
            onAnalyzeFrame = onAnalyzeFrame,
            onFocusPeekChanged = onFocusPeekChanged,
            onCameraAvailabilityChanged = onCameraAvailabilityChanged,
            onActualCameraFacing = onActualCameraFacing,
            flashMode = uiState.flashMode,
            onFlashAvailabilityChanged = onFlashAvailabilityChanged,
            enableLiveCamera = enableLiveCamera,
            frostedPrivacyBlur = frostedPrivacyBlur,
            isCameraPaused = uiState.isReplySheetOpen || !uiState.isLifecycleActive,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 1 (Top Center): Isolated HUD scope so 30fps tracking skips camera & bottom controls
        if (!isOverlaySheetOpen) {
            TopHudLayer(
                isRecording = uiState.isRecording,
                elapsedSeconds = uiState.elapsedSeconds,
                capturedSignCount = uiState.capturedSignCount,
                liveCapturedGlosses = uiState.liveCapturedGlosses,
                activeSign = uiState.activeSign,
                showHandTrackingHud = showHandTrackingHud,
                candidateGloss = uiState.candidateSign?.gloss,
                lockInProgress = uiState.lockInProgress,
                handsDetectedCount = uiState.handsDetectedCount,
                cameraUnavailable = uiState.cameraUnavailable,
                pipelineWarning = uiState.pipelineWarning,
                onDismissPipelineWarning = onDismissPipelineWarning,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 18.dp, start = 16.dp, end = 16.dp)
            )
        }

        // Ephemeral non-intrusive feedback chip (copy, clear, mute, camera flip, flash)
        AnimatedVisibility(
            visible = uiState.ephemeralToast != null,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
        ) {
            uiState.ephemeralToast?.let { toastMessage ->
                Text(
                    text = toastMessage,
                    style = MaterialTheme.typography.labelLarge,
                    color = GlassTextPrimary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassBubbleBackdrop)
                        .background(GlassCapsuleFill)
                        .border(1.dp, GlassCapsuleBorder, CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("ephemeral_feedback_toast")
                )
            }
        }

        // Layer 2 & Layer 3 (Bottom Center Stack): Translation Bubble + Center Hold-to-Record Orb + Camera Switch
        if (!isOverlaySheetOpen) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 600.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp, start = 20.dp, end = 20.dp)
            ) {
                // Layer 2: Auto-Sizing Translation Message Box
                TranslationMessageBubble(
                    transcript = uiState.transcript,
                    confidence = uiState.lastConfidence,
                    onTapCopy = onTapCopy,
                    onSwipeClear = onSwipeClear
                )

                // Layer 3: Flash Pill + Center Hold-to-Record Orb + Rear/Front Camera Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        FlashModeTogglePill(
                            flashMode = uiState.flashMode,
                            hasFlashUnit = uiState.hasFlashUnit,
                            onToggle = onCycleFlashMode
                        )
                    }

                    AiVoiceOrb(
                        orbState = uiState.orbState,
                        isRecording = uiState.isRecording,
                        onStartRecord = onStartRecord,
                        onStopRecord = onStopRecord
                    )

                    Box(
                        contentAlignment = Alignment.CenterEnd,
                        modifier = Modifier.weight(1f)
                    ) {
                        CameraFacingTogglePill(
                            isFrontCamera = uiState.isFrontCamera,
                            onToggle = onToggleCameraFacing
                        )
                    }
                }

                // Subtle non-button swipe discovery hint (Swipe Right: Inbox • Swipe Left: To Sign)
                Text(
                    text = stringResource(R.string.swipe_navigation_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = GlassTextSecondary.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("swipe_navigation_hint")
                )
            }
        }

        if (!uiState.isReplySheetOpen) {
            InboxSheet(
                visible = uiState.isInboxOpen,
                messages = uiState.inboxMessages,
                hasMoreMessages = uiState.hasMoreInboxMessages,
                onLoadMoreMessages = onLoadMoreInboxMessages,
                onSpeakMessage = onSpeakInboxMessage,
                onCopyMessage = onTapCopy,
                onDeleteMessage = onDeleteInboxMessage,
                onClearInbox = onClearInbox,
                onClose = onCloseInbox,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Layer 4: Adaptive Two-Way Upper/Side ASL Stage + Speak/Type -> Sign Language Transcript Sheet
        if (uiState.isReplySheetOpen) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
            ) {
                val isWideLandscape = maxWidth >= 640.dp && maxHeight < 560.dp
                if (isWideLandscape) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        AslSignStage(
                            replyTokens = uiState.replyTokens,
                            activePlaybackStep = uiState.activePlaybackStep,
                            activePlaybackLetter = uiState.activePlaybackLetter,
                            isPlayingSequence = uiState.isPlayingReplySequence,
                            onSelectStep = onSelectReplyStep,
                            onSelectLetter = onSelectReplyLetter,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        )
                        SignReplySheet(
                            visible = true,
                            replyInputText = uiState.replyInputText,
                            replySourceText = uiState.replySourceText,
                            replyGlossSummary = uiState.replyGlossSummary,
                            replyTokens = uiState.replyTokens,
                            isListening = uiState.isListeningForReply,
                            speechPartialText = uiState.speechPartialText,
                            activePlaybackStep = uiState.activePlaybackStep,
                            activePlaybackLetter = uiState.activePlaybackLetter,
                            isPlayingSequence = uiState.isPlayingReplySequence,
                            onInputChange = onReplyInputChange,
                            onSubmitText = onSubmitReplyText,
                            onToggleListening = onToggleReplyListening,
                            onTogglePlayback = onToggleReplyPlayback,
                            onSelectStep = onSelectReplyStep,
                            onSelectLetter = onSelectReplyLetter,
                            onClearTranscript = onClearReplyTranscript,
                            onClose = onCloseReplySheet,
                            modifier = Modifier.weight(1.1f)
                        )
                    }
                } else {
                    val maxReplySheetHeight = (maxHeight * 0.56f).coerceAtLeast(220.dp)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AslSignStage(
                            replyTokens = uiState.replyTokens,
                            activePlaybackStep = uiState.activePlaybackStep,
                            activePlaybackLetter = uiState.activePlaybackLetter,
                            isPlayingSequence = uiState.isPlayingReplySequence,
                            onSelectStep = onSelectReplyStep,
                            onSelectLetter = onSelectReplyLetter,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .widthIn(max = 620.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        )

                        SignReplySheet(
                            visible = true,
                            replyInputText = uiState.replyInputText,
                            replySourceText = uiState.replySourceText,
                            replyGlossSummary = uiState.replyGlossSummary,
                            replyTokens = uiState.replyTokens,
                            isListening = uiState.isListeningForReply,
                            speechPartialText = uiState.speechPartialText,
                            activePlaybackStep = uiState.activePlaybackStep,
                            activePlaybackLetter = uiState.activePlaybackLetter,
                            isPlayingSequence = uiState.isPlayingReplySequence,
                            onInputChange = onReplyInputChange,
                            onSubmitText = onSubmitReplyText,
                            onToggleListening = onToggleReplyListening,
                            onTogglePlayback = onToggleReplyPlayback,
                            onSelectStep = onSelectReplyStep,
                            onSelectLetter = onSelectReplyLetter,
                            onClearTranscript = onClearReplyTranscript,
                            onClose = onCloseReplySheet,
                            modifier = Modifier.heightIn(max = maxReplySheetHeight)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopHudLayer(
    isRecording: Boolean,
    elapsedSeconds: Int,
    capturedSignCount: Int,
    liveCapturedGlosses: String,
    activeSign: ActiveSignBanner?,
    showHandTrackingHud: Boolean,
    candidateGloss: String?,
    lockInProgress: Float,
    handsDetectedCount: Int,
    cameraUnavailable: Boolean,
    pipelineWarning: String?,
    onDismissPipelineWarning: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        val statusMessage = when {
            cameraUnavailable -> stringResource(R.string.camera_unavailable_hint)
            !pipelineWarning.isNullOrBlank() -> stringResource(R.string.pipeline_warning_ml_unavailable)
            else -> null
        }
        AnimatedVisibility(
            visible = statusMessage != null,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150))
        ) {
            if (statusMessage != null) {
                val dismissCd = stringResource(R.string.pipeline_warning_dismiss_cd)
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = GlassTextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .clip(CircleShape)
                        .background(GlassBubbleBackdrop)
                        .background(GlassCapsuleFill)
                        .border(1.dp, Color(0x99F59E0B), CircleShape)
                        .clickable(enabled = !cameraUnavailable, onClick = onDismissPipelineWarning)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("pipeline_status_pill")
                        .semantics { contentDescription = "$statusMessage. $dismissCd" }
                )
            }
        }

        AnimatedVisibility(
            visible = isRecording,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150))
        ) {
            ActiveRecordingHudPill(
                elapsedSeconds = elapsedSeconds,
                capturedSignCount = capturedSignCount,
                liveCapturedGlosses = liveCapturedGlosses
            )
        }

        SignMeaningCapsule(activeSign = activeSign)

        AnimatedVisibility(
            visible = showHandTrackingHud,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150))
        ) {
            HandTrackingHudPill(
                candidateGloss = candidateGloss,
                lockInProgress = lockInProgress,
                handsDetectedCount = handsDetectedCount
            )
        }
    }
}

@Composable
private fun CameraFacingTogglePill(
    isFrontCamera: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(if (isFrontCamera) R.string.camera_mode_front else R.string.camera_mode_rear)
    val cd = stringResource(if (isFrontCamera) R.string.cd_switch_camera_front else R.string.cd_switch_camera_rear)
    val dotColor = if (isFrontCamera) AuroraIndigo else AuroraCyan

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(GlassBubbleBackdrop)
            .background(GlassCapsuleFill)
            .border(1.dp, GlassCapsuleBorder, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = AuroraCyan.copy(alpha = 0.28f)),
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("camera_facing_toggle_pill")
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                role = Role.Button
            }
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Icon(
            imageVector = Icons.Rounded.Cameraswitch,
            contentDescription = null,
            tint = GlassTextPrimary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = GlassTextPrimary
        )
    }
}

@Composable
private fun FlashModeTogglePill(
    flashMode: FlashMode,
    hasFlashUnit: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val activeMode = if (hasFlashUnit) flashMode else FlashMode.OFF

    val label = stringResource(
        when (activeMode) {
            FlashMode.OFF -> R.string.flash_mode_off
            FlashMode.ON -> R.string.flash_mode_on
            FlashMode.AUTO -> R.string.flash_mode_auto
        }
    )
    val cd = stringResource(
        when {
            !hasFlashUnit -> R.string.cd_flash_unavailable
            activeMode == FlashMode.OFF -> R.string.cd_flash_mode_off
            activeMode == FlashMode.ON -> R.string.cd_flash_mode_on
            else -> R.string.cd_flash_mode_auto
        }
    )
    val icon = when (activeMode) {
        FlashMode.OFF -> Icons.Rounded.FlashOff
        FlashMode.ON -> Icons.Rounded.FlashOn
        FlashMode.AUTO -> Icons.Rounded.FlashAuto
    }
    val accentColor = when (activeMode) {
        FlashMode.ON -> AuroraCyan
        FlashMode.AUTO -> AuroraMint
        FlashMode.OFF -> GlassTextSecondary.copy(alpha = if (hasFlashUnit) 0.55f else 0.35f)
    }
    val borderColor = when (activeMode) {
        FlashMode.ON -> AuroraCyan.copy(alpha = 0.72f)
        FlashMode.AUTO -> AuroraMint.copy(alpha = 0.65f)
        FlashMode.OFF -> GlassCapsuleBorder
    }
    val contentAlpha = if (hasFlashUnit || activeMode != FlashMode.OFF) 1f else 0.65f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(GlassBubbleBackdrop)
            .background(GlassCapsuleFill)
            .border(1.dp, borderColor, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = AuroraCyan.copy(alpha = 0.28f)),
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
            )
            .graphicsLayer { alpha = contentAlpha }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("flash_mode_toggle_pill")
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                role = Role.Button
            }
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accentColor)
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (activeMode == FlashMode.OFF) GlassTextPrimary else accentColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = GlassTextPrimary
        )
    }
}

@Composable
private fun CameraPermissionOverlay(
    permanentlyDeniedHint: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        ObsidianBackdrop,
                        Color(0xFF10192D),
                        ObsidianBackdrop
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("camera_permission_overlay")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(GlassCapsuleFill)
                .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(28.dp))
                .padding(28.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                AuroraCyan.copy(alpha = 0.28f),
                                AuroraIndigo.copy(alpha = 0.34f)
                            )
                        )
                    )
                    .border(1.dp, GlassCapsuleBorder, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = AuroraCyan,
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = GlassTextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.camera_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = GlassTextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = if (permanentlyDeniedHint) onOpenSettings else onRequestPermission,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuroraCyan,
                    contentColor = ObsidianBackdrop
                ),
                modifier = Modifier
                    .height(50.dp)
                    .testTag("camera_permission_button")
            ) {
                Text(
                    text = stringResource(
                        if (permanentlyDeniedHint) {
                            R.string.camera_permission_settings_cta
                        } else {
                            R.string.camera_permission_cta
                        }
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun HandTrackingHudPill(
    candidateGloss: String?,
    lockInProgress: Float,
    handsDetectedCount: Int,
    modifier: Modifier = Modifier
) {
    val trackingLabel = when {
        candidateGloss != null -> stringResource(R.string.live_locking_sign, candidateGloss)
        handsDetectedCount >= 2 -> stringResource(R.string.live_tracking_two_hands)
        else -> stringResource(R.string.live_tracking_hand)
    }

    val pulseTransition = rememberInfiniteTransition(label = "hud_tracking_pulse")
    val dotScale by pulseTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hud_dot_scale"
    )
    val dotColor by animateColorAsState(
        targetValue = if (candidateGloss != null) AuroraMint else AuroraCyan,
        animationSpec = tween(durationMillis = 160),
        label = "hud_dot_color"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = lockInProgress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "hud_lock_progress"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(GlassBubbleBackdrop)
            .background(GlassCapsuleFill)
            .border(1.dp, GlassCapsuleBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag("hand_tracking_indicator")
            .semantics(mergeDescendants = true) {
                contentDescription = trackingLabel
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                    }
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = trackingLabel,
                style = MaterialTheme.typography.labelLarge,
                color = GlassTextPrimary
            )
        }

        if (candidateGloss != null && animatedProgress > 0.02f) {
            Box(
                modifier = Modifier
                    .width(128.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedProgress.coerceIn(0.10f, 1f))
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(listOf(AuroraCyan, AuroraMint))
                        )
                )
            }
        }
    }
}

fun formatElapsedTimer(elapsedSeconds: Int): String {
    val safe = elapsedSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}

@Composable
private fun ActiveRecordingHudPill(
    elapsedSeconds: Int,
    capturedSignCount: Int,
    liveCapturedGlosses: String,
    modifier: Modifier = Modifier
) {
    val timerText = formatElapsedTimer(elapsedSeconds)
    val statusText = stringResource(R.string.recording_hud_status, timerText)
    val countText = stringResource(R.string.recording_hud_signs_count, capturedSignCount)
    val pulseTransition = rememberInfiniteTransition(label = "rec_dot_pulse")
    val dotAlphaState = pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )
    val recordingCrimson = Color(0xFFEF4444)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xD92B0B14))
            .border(1.dp, recordingCrimson.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag("recording_status_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer { alpha = dotAlphaState.value }
                    .clip(CircleShape)
                    .background(recordingCrimson)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                color = GlassTextPrimary
            )
            Text(
                text = "• $countText",
                style = MaterialTheme.typography.labelMedium,
                color = GlassTextSecondary
            )
        }
        if (liveCapturedGlosses.isNotBlank()) {
            Text(
                text = liveCapturedGlosses,
                style = MaterialTheme.typography.labelSmall,
                color = AuroraCyan,
                maxLines = 1
            )
        }
    }
}

fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("SignWave Translation", text))
}
