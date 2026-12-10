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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material.icons.rounded.Stop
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
    val mutedText = stringResource(R.string.voice_muted_toast)
    val unmutedText = stringResource(R.string.voice_unmuted_toast)
    val frontCameraText = stringResource(R.string.camera_front_switched)
    val backCameraText = stringResource(R.string.camera_back_switched)
    val rearUnavailableText = stringResource(R.string.camera_rear_unavailable)
    val frontUnavailableText = stringResource(R.string.camera_front_unavailable)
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
        onSingleTapReplay = viewModel::replayTranscript,
        onDoubleTapToggleMute = {
            viewModel.toggleVoiceMute(mutedText, unmutedText)
        },
        onToggleCameraFacing = {
            viewModel.toggleCameraFacing(frontCameraText, backCameraText)
        },
        onStartRecord = viewModel::startRecording,
        onStopRecord = viewModel::stopRecording,
        onOpenInbox = viewModel::openInbox,
        onCloseInbox = viewModel::closeInbox,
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
    onActualCameraFacing: (actualIsFront: Boolean, fellBackFromRequested: Boolean) -> Unit = { _, _ -> },
    onTapCopy: (String) -> Unit = {},
    onSwipeClear: () -> Unit = {},
    onSingleTapReplay: () -> Unit = {},
    onDoubleTapToggleMute: () -> Unit = {},
    onToggleCameraFacing: () -> Unit = {},
    onStartRecord: () -> Unit = {},
    onStopRecord: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    onCloseInbox: () -> Unit = {},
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

    val currentUiState by rememberUpdatedState(uiState)
    val isOverlaySheetOpen by remember {
        derivedStateOf { currentUiState.isReplySheetOpen || currentUiState.isInboxOpen }
    }
    val showHandTrackingHud by remember {
        derivedStateOf {
            currentUiState.candidateSign != null ||
                (currentUiState.activeSign == null && currentUiState.handsDetectedCount > 0)
        }
    }
    val inboxMessageCount by remember {
        derivedStateOf { currentUiState.inboxMessages.size }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackdrop)
            .testTag("sign_translator_root")
    ) {
        if (!hasCameraPermission) {
            CameraPermissionOverlay(
                permanentlyDeniedHint = permissionRequestedOnce,
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettings
            )
            return@Box
        }

        // Layer 0: Crisp Live Camera Viewfinder (with optional privacy blur support)
        CameraBackdropLayer(
            isFrontCamera = uiState.isFrontCamera,
            isFocusPeekActive = uiState.isFocusPeekActive,
            cameraUnavailable = uiState.cameraUnavailable,
            analysisExecutor = analysisExecutor,
            onAnalyzeFrame = onAnalyzeFrame,
            onFocusPeekChanged = onFocusPeekChanged,
            onCameraAvailabilityChanged = onCameraAvailabilityChanged,
            onActualCameraFacing = onActualCameraFacing,
            enableLiveCamera = enableLiveCamera,
            frostedPrivacyBlur = frostedPrivacyBlur,
            isCameraPaused = uiState.isReplySheetOpen,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 1 (Top Center): Active Recording Pill + Sign Capsule Popup + Hand-Tracking Pill
        if (!isOverlaySheetOpen) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 18.dp, start = 16.dp, end = 16.dp)
            ) {
                AnimatedVisibility(
                    visible = uiState.isRecording,
                    enter = fadeIn(animationSpec = tween(durationMillis = 150)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 150))
                ) {
                    ActiveRecordingHudPill(
                        elapsedSeconds = uiState.elapsedSeconds,
                        capturedSignCount = uiState.capturedSignCount,
                        liveCapturedGlosses = uiState.liveCapturedGlosses
                    )
                }

                SignMeaningCapsule(activeSign = uiState.activeSign)

                AnimatedVisibility(
                    visible = showHandTrackingHud,
                    enter = fadeIn(animationSpec = tween(durationMillis = 120)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 150))
                ) {
                    HandTrackingHudPill(
                        candidateGloss = uiState.candidateSign?.gloss,
                        lockInProgress = uiState.lockInProgress,
                        handsDetectedCount = uiState.handsDetectedCount
                    )
                }
            }
        }

        // Ephemeral non-intrusive feedback chip (copy, clear, mute, camera flip)
        AnimatedVisibility(
            visible = uiState.ephemeralToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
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

        // Layer 2 & Layer 3 (Bottom Center Stack): Translation Bubble + Record/Inbox Controls + AI Voice Orb
        if (!isOverlaySheetOpen) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 600.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp, start = 20.dp, end = 20.dp)
            ) {
                // Layer 2: Auto-Sizing Translation Message Box
                TranslationMessageBubble(
                    transcript = uiState.transcript,
                    confidence = uiState.lastConfidence,
                    onTapCopy = onTapCopy,
                    onSwipeClear = onSwipeClear
                )

                // Hold-to-Record & Local Room Message Inbox
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RecordHoldPill(
                        isRecording = uiState.isRecording,
                        elapsedSeconds = uiState.elapsedSeconds,
                        onStartRecord = onStartRecord,
                        onStopRecord = onStopRecord
                    )
                    InboxPillButton(
                        messageCount = inboxMessageCount,
                        onClick = onOpenInbox
                    )
                }

                // Layer 3: Reply-in-Sign Pill + Interactive AI Voice Orb + Rear/Front Camera Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        ReplyInSignPill(onClick = onOpenReplySheet)
                    }

                    AiVoiceOrb(
                        orbState = uiState.orbState,
                        onSingleTapReplay = onSingleTapReplay,
                        onDoubleTapToggleMute = onDoubleTapToggleMute,
                        onLongPressFlipCamera = onToggleCameraFacing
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
            }
        }

        if (!uiState.isReplySheetOpen) {
            InboxSheet(
                visible = uiState.isInboxOpen,
                messages = uiState.inboxMessages,
                onSpeakMessage = onSpeakInboxMessage,
                onCopyMessage = onTapCopy,
                onDeleteMessage = onDeleteInboxMessage,
                onClearInbox = onClearInbox,
                onClose = onCloseInbox,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Layer 4: Two-Way Upper ASL Stage + Speak/Type -> Sign Language Transcript Sheet
        if (uiState.isReplySheetOpen) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
            ) {
                AslSignStage(
                    replyTokens = uiState.replyTokens,
                    activePlaybackStep = uiState.activePlaybackStep,
                    isPlayingSequence = uiState.isPlayingReplySequence,
                    onSelectStep = onSelectReplyStep,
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
                    isPlayingSequence = uiState.isPlayingReplySequence,
                    onInputChange = onReplyInputChange,
                    onSubmitText = onSubmitReplyText,
                    onToggleListening = onToggleReplyListening,
                    onTogglePlayback = onToggleReplyPlayback,
                    onSelectStep = onSelectReplyStep,
                    onClearTranscript = onClearReplyTranscript,
                    onClose = onCloseReplySheet
                )
            }
        }
    }
}

@Composable
private fun ReplyInSignPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(R.string.reply_in_sign_pill)
    val cd = stringResource(R.string.cd_open_reply_sheet)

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
                    onClick()
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("reply_in_sign_pill")
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                role = Role.Button
            }
    ) {
        Icon(
            imageVector = Icons.Rounded.SignLanguage,
            contentDescription = null,
            tint = AuroraCyan,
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
    val dotAlpha by pulseTransition.animateFloat(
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
                    .clip(CircleShape)
                    .background(recordingCrimson.copy(alpha = dotAlpha))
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

@Composable
private fun RecordHoldPill(
    isRecording: Boolean,
    elapsedSeconds: Int,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val currentOnStartRecord by rememberUpdatedState(onStartRecord)
    val currentOnStopRecord by rememberUpdatedState(onStopRecord)
    val timerText = formatElapsedTimer(elapsedSeconds)
    val label = if (isRecording) {
        stringResource(R.string.record_toggle_on, timerText)
    } else {
        stringResource(R.string.record_toggle_off)
    }
    val cd = if (isRecording) {
        stringResource(R.string.cd_record_toggle_on, timerText)
    } else {
        stringResource(R.string.cd_record_toggle_off)
    }
    val recordingCrimson = Color(0xFFEF4444)
    val bgBrush = if (isRecording) {
        Brush.horizontalGradient(
            listOf(
                recordingCrimson.copy(alpha = 0.90f),
                Color(0xFFDC2626).copy(alpha = 0.90f)
            )
        )
    } else {
        Brush.horizontalGradient(
            listOf(
                GlassCapsuleFill,
                GlassCapsuleFill
            )
        )
    }
    val borderColor = if (isRecording) Color(0xFFFCA5A5) else GlassCapsuleBorder
    val pillScale by animateFloatAsState(
        targetValue = if (isRecording) 1.04f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "record_hold_scale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .graphicsLayer {
                scaleX = pillScale
                scaleY = pillScale
            }
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(GlassBubbleBackdrop)
            .background(bgBrush)
            .border(1.dp, borderColor, CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnStartRecord()
                        try {
                            tryAwaitRelease()
                        } finally {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnStopRecord()
                        }
                    }
                )
            }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("record_toggle_button")
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                role = Role.Button
            }
    ) {
        Icon(
            imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
            contentDescription = null,
            tint = if (isRecording) Color.White else recordingCrimson,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = GlassTextPrimary
        )
    }
}

@Composable
private fun InboxPillButton(
    messageCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(R.string.inbox_button_label)
    val cd = stringResource(R.string.cd_open_inbox, messageCount)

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
                    onClick()
                }
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("inbox_button")
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                role = Role.Button
            }
    ) {
        Icon(
            imageVector = Icons.Rounded.Forum,
            contentDescription = null,
            tint = AuroraCyan,
            modifier = Modifier.size(17.dp)
        )
        Text(
            text = if (messageCount > 0) "$label ($messageCount)" else label,
            style = MaterialTheme.typography.labelLarge,
            color = GlassTextPrimary
        )
    }
}

fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("SignWave Translation", text))
}
