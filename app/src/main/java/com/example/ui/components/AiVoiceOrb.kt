package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.VoiceOrbState
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.MutedSlateCore
import com.example.ui.theme.MutedSlateRing

/**
 * Layer 3 (Bottom Center): Interactive 76.dp AI Voice Orb.
 * - Idle / Listening: Calm breathing pulse (1.0f -> 1.05f, 1800ms)
 * - Detecting / Holding: Crisp ring-fill lock-in progress indicator
 * - Speaking: Energetic reactive pulse (1.0f -> 1.26f, 450ms) driven by UtteranceProgressListener
 * - Muted: Desaturated slate ring with minimal slash indicator
 *
 * Zero-clutter gesture controls directly on the orb:
 * - Single Tap: Replay current translated message aloud immediately
 * - Double Tap: Toggle Voice Mute / Unmute with haptic confirmation
 * - Long Press: Flip Front / Back camera
 */
@Composable
fun AiVoiceOrb(
    orbState: VoiceOrbState,
    onSingleTapReplay: () -> Unit,
    onDoubleTapToggleMute: () -> Unit,
    onLongPressFlipCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val currentOnSingleTapReplay by rememberUpdatedState(onSingleTapReplay)
    val currentOnDoubleTapToggleMute by rememberUpdatedState(onDoubleTapToggleMute)
    val currentOnLongPressFlipCamera by rememberUpdatedState(onLongPressFlipCamera)
    val infiniteTransition = rememberInfiniteTransition(label = "voice_orb_motion")

    val idlePulse by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_idle_pulse"
    )

    val speakingPulse by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.26f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 450, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_speaking_pulse"
    )

    val speakingWavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_speaking_wave"
    )

    val targetLockProgress = (orbState as? VoiceOrbState.Detecting)?.progress ?: 0f
    val lockInProgress by animateFloatAsState(
        targetValue = targetLockProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "orb_lock_in_progress"
    )

    val orbCd = when (orbState) {
        is VoiceOrbState.Listening -> stringResource(R.string.orb_cd_listening)
        is VoiceOrbState.Detecting -> stringResource(R.string.orb_cd_detecting)
        is VoiceOrbState.Speaking -> stringResource(R.string.orb_cd_speaking)
        is VoiceOrbState.Muted -> stringResource(R.string.orb_cd_muted)
    }

    // Outer container allows breathing/speaking halo room while core orb remains strictly 76.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(116.dp)
            .testTag("ai_voice_orb")
            .semantics {
                contentDescription = orbCd
                role = Role.Button
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnSingleTapReplay()
                    },
                    onDoubleTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnDoubleTapToggleMute()
                    },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnLongPressFlipCamera()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.size(116.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseOrbRadius = 38.dp.toPx() // 76.dp diameter core orb

            val scale = when (orbState) {
                is VoiceOrbState.Speaking -> speakingPulse
                is VoiceOrbState.Listening -> idlePulse
                is VoiceOrbState.Detecting -> 1.0f + (lockInProgress * 0.06f)
                is VoiceOrbState.Muted -> 0.96f
            }

            val scaledRadius = baseOrbRadius * scale
            val isMuted = orbState is VoiceOrbState.Muted

            // 1. Expanding speaking acoustic halo rings
            if (orbState is VoiceOrbState.Speaking) {
                val ringRadius = baseOrbRadius * (1.05f + speakingWavePhase * 0.50f)
                val ringAlpha = (1f - speakingWavePhase) * 0.48f
                drawCircle(
                    color = AuroraCyan.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // 2. Soft outer radial halo
            val haloRadius = scaledRadius * 1.48f
            val haloColors = if (isMuted) {
                listOf(MutedSlateRing.copy(alpha = 0.22f), Color.Transparent)
            } else if (orbState is VoiceOrbState.Speaking) {
                listOf(
                    AuroraCyan.copy(alpha = 0.52f),
                    AuroraIndigo.copy(alpha = 0.24f),
                    Color.Transparent
                )
            } else {
                listOf(
                    AuroraCyan.copy(alpha = 0.34f),
                    AuroraIndigo.copy(alpha = 0.14f),
                    Color.Transparent
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = haloColors,
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            // 3. Inner luminous gradient core
            val coreBrush = if (isMuted) {
                Brush.linearGradient(
                    colors = listOf(MutedSlateCore, Color(0xFF334155)),
                    start = Offset(center.x - scaledRadius, center.y - scaledRadius),
                    end = Offset(center.x + scaledRadius, center.y + scaledRadius)
                )
            } else if (orbState is VoiceOrbState.Speaking) {
                Brush.radialGradient(
                    colors = listOf(AuroraMint, AuroraCyan, AuroraIndigo, AuroraViolet),
                    center = Offset(center.x - scaledRadius * 0.22f, center.y - scaledRadius * 0.22f),
                    radius = scaledRadius * 1.4f
                )
            } else {
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF99F6E4),
                        AuroraCyan,
                        AuroraIndigo
                    ),
                    center = Offset(center.x - scaledRadius * 0.25f, center.y - scaledRadius * 0.25f),
                    radius = scaledRadius * 1.35f
                )
            }

            drawCircle(
                brush = coreBrush,
                radius = scaledRadius,
                center = center
            )

            // 4. Crisp specular glass rim
            drawCircle(
                color = if (isMuted) MutedSlateRing.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f),
                radius = scaledRadius - 0.75.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // 5. Frame-stability lock-in progress ring (Detecting state)
            if (lockInProgress > 0.02f && !isMuted) {
                val arcRadius = scaledRadius + 5.dp.toPx()
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

                drawArc(
                    color = Color.White.copy(alpha = 0.18f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(AuroraCyan, AuroraMint, AuroraIndigo, AuroraCyan),
                        center = center
                    ),
                    startAngle = -90f,
                    sweepAngle = 360f * lockInProgress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 6. Minimal center emblem: subtle slash when Muted, soft acoustic waveform bars otherwise
            if (isMuted) {
                val slashHalf = scaledRadius * 0.34f
                drawLine(
                    color = Color.White.copy(alpha = 0.85f),
                    start = Offset(center.x - slashHalf, center.y - slashHalf),
                    end = Offset(center.x + slashHalf, center.y + slashHalf),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                val barSpacing = 6.5.dp.toPx()
                val heights = if (orbState is VoiceOrbState.Speaking) {
                    val dynamicBoost = (speakingPulse - 1.0f) / 0.26f
                    floatArrayOf(
                        8.dp.toPx() + dynamicBoost * 8.dp.toPx(),
                        16.dp.toPx() + dynamicBoost * 10.dp.toPx(),
                        10.dp.toPx() + dynamicBoost * 9.dp.toPx()
                    )
                } else {
                    floatArrayOf(7.dp.toPx(), 13.dp.toPx(), 7.dp.toPx())
                }
                for (i in -1..1) {
                    val x = center.x + i * barSpacing
                    val halfH = heights[i + 1] / 2f
                    drawLine(
                        color = Color.White.copy(alpha = 0.92f),
                        start = Offset(x, center.y - halfH),
                        end = Offset(x, center.y + halfH),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
