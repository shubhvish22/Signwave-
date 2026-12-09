package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.components.AiVoiceOrb
import com.example.ui.components.CameraBackdropLayer
import com.example.ui.components.SignMeaningCapsule
import com.example.ui.components.TranslationMessageBubble
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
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
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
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

    SignTranslatorContent(
        uiState = uiState,
        hasCameraPermission = hasCameraPermission,
        permissionRequestedOnce = permissionRequestedOnce,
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
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        onOpenSettings = {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            context.startActivity(intent)
        }
    )
}

@Composable
fun SignTranslatorContent(
    uiState: SignTranslatorUiState,
    hasCameraPermission: Boolean,
    permissionRequestedOnce: Boolean = false,
    enableLiveCamera: Boolean = true,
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
    onRequestPermission: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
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

        // Layer 0: Transparent Blurry Live Camera Backdrop with Focus Peek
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
            modifier = Modifier.fillMaxSize()
        )

        // Layer 1 (Top Center): Floating Sign + Meaning Capsule Popup
        SignMeaningCapsule(
            activeSign = uiState.activeSign,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp, start = 16.dp, end = 16.dp)
        )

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

        // Layer 2 & Layer 3 (Bottom Center Stack): Translation Bubble directly above AI Voice Orb + Camera Flip Pill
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

            // Layer 3: Interactive AI Voice Circle + Rear/Front Camera Mode Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Spacer(modifier = Modifier.weight(1f))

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

fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("SignWave Translation", text))
}
