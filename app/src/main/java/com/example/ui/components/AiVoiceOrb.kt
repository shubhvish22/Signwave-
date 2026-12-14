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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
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

private val RecordingCrimsonBright = Color(0xFFEF4444)
private val RecordingCrimsonDeep = Color(0xFFDC2626)

private val RecordingHaloColors = listOf(
    RecordingCrimsonBright.copy(alpha = 0.58f),
    RecordingCrimsonDeep.copy(alpha = 0.24f),
    Color.Transparent
)
private val MutedHaloColors = listOf(MutedSlateRing.copy(alpha = 0.22f), Color.Transparent)
private val SpeakingHaloColors = listOf(
    AuroraCyan.copy(alpha = 0.52f),
    AuroraIndigo.copy(alpha = 0.24f),
    Color.Transparent
)
private val IdleHaloColors = listOf(
    AuroraCyan.copy(alpha = 0.34f),
    AuroraIndigo.copy(alpha = 0.14f),
    Color.Transparent
)
private val RecordingCoreColors = listOf(Color(0xFFFCA5A5), RecordingCrimsonBright, RecordingCrimsonDeep)
private val MutedCoreColors = listOf(MutedSlateCore, Color(0xFF334155))
private val SpeakingCoreColors = listOf(AuroraMint, AuroraCyan, AuroraIndigo, AuroraViolet)
private val IdleCoreColors = listOf(Color(0xFF99F6E4), AuroraCyan, AuroraIndigo)
private val LockSweepColors = listOf(AuroraCyan, AuroraMint, AuroraIndigo, AuroraCyan)

/**
 * Layer 3 (Bottom Center): Single Hold-to-Record & AI Voice Orb (76.dp core).
 * - Idle / Listening: Calm breathing glow (1.0f -> 1.05f) ready to hold & record
 * - Recording (held): Vibrant pulsing crimson core + halo + inner stop-square indicator
 * - Detecting / Locking: Crisp ring-fill lock-in progress indicator
 * - Speaking: Energetic reactive pulse driven by UtteranceProgressListener
 * - Muted: Desaturated slate ring with minimal slash indicator
 */
@Composable
fun AiVoiceOrb(
    orbState: VoiceOrbState,
    isRecording: Boolean,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val currentOnStartRecord by rememberUpdatedState(onStartRecord)
    val currentOnStopRecord by rememberUpdatedState(onStopRecord)

    val isMuted = orbState is VoiceOrbState.Muted && !isRecording
    val isActiveSpeaking = orbState is VoiceOrbState.Speaking && !isRecording
    val isIdleListening = orbState is VoiceOrbState.Listening && !isRecording

    val staticOneState = remember { mutableFloatStateOf(1.0f) }
    val staticRecState = remember { mutableFloatStateOf(1.06f) }
    val staticZeroState = remember { mutableFloatStateOf(0f) }

    val idlePulseState: State<Float> = if (isIdleListening) {
        val transition = rememberInfiniteTransition(label = "voice_orb_idle")
        transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_idle_pulse"
        )
    } else {
        staticOneState
    }

    val recordingPulseState: State<Float> = if (isRecording) {
        val transition = rememberInfiniteTransition(label = "voice_orb_rec")
        transition.animateFloat(
            initialValue = 1.06f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_recording_pulse"
        )
    } else {
        staticRecState
    }

    val speakingPulseState: State<Float> = if (isActiveSpeaking) {
        val transition = rememberInfiniteTransition(label = "voice_orb_speak")
        transition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.26f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 450, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_speaking_pulse"
        )
    } else {
        staticOneState
    }

    val speakingWavePhaseState: State<Float> = if (isRecording || isActiveSpeaking) {
        val transition = rememberInfiniteTransition(label = "voice_orb_wave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_speaking_wave"
        )
    } else {
        staticZeroState
    }

    val targetLockProgress = (orbState as? VoiceOrbState.Detecting)?.progress ?: 0f
    val lockInProgressState = animateFloatAsState(
        targetValue = targetLockProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "orb_lock_in_progress"
    )

    val orbCd = when {
        isRecording -> stringResource(R.string.orb_cd_recording)
        orbState is VoiceOrbState.Listening -> stringResource(R.string.orb_cd_listening)
        orbState is VoiceOrbState.Detecting -> stringResource(R.string.orb_cd_detecting)
        orbState is VoiceOrbState.Speaking -> stringResource(R.string.orb_cd_speaking)
        orbState is VoiceOrbState.Muted -> stringResource(R.string.orb_cd_muted)
        else -> stringResource(R.string.orb_cd_listening)
    }

    // Outer container allows breathing/recording/speaking halo room while core orb remains 76.dp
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
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnStartRecord()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val stillPressed = event.changes.any { it.pressed }
                            for (i in event.changes.indices) {
                                event.changes[i].consume()
                            }
                            if (!stillPressed) break
                        }
                    } finally {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        currentOnStopRecord()
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.size(116.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseOrbRadius = 38.dp.toPx() // 76.dp diameter core orb
            val lockInProgress = lockInProgressState.value
            val speakingPulse = speakingPulseState.value
            val speakingWavePhase = speakingWavePhaseState.value

            val scale = when {
                isRecording -> recordingPulseState.value
                orbState is VoiceOrbState.Speaking -> speakingPulse
                orbState is VoiceOrbState.Listening -> idlePulseState.value
                orbState is VoiceOrbState.Detecting -> 1.0f + (lockInProgress * 0.06f)
                orbState is VoiceOrbState.Muted -> 0.96f
                else -> idlePulseState.value
            }

            val scaledRadius = baseOrbRadius * scale

            // 1. Expanding recording / speaking halo ring
            if (isRecording) {
                val ringRadius = baseOrbRadius * (1.08f + speakingWavePhase * 0.44f)
                val ringAlpha = (1f - speakingWavePhase) * 0.62f
                drawCircle(
                    color = RecordingCrimsonBright.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.4.dp.toPx())
                )
            } else if (orbState is VoiceOrbState.Speaking) {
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
            val haloColors = when {
                isRecording -> RecordingHaloColors
                isMuted -> MutedHaloColors
                orbState is VoiceOrbState.Speaking -> SpeakingHaloColors
                else -> IdleHaloColors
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
            val coreBrush = when {
                isRecording -> Brush.radialGradient(
                    colors = RecordingCoreColors,
                    center = Offset(center.x - scaledRadius * 0.22f, center.y - scaledRadius * 0.22f),
                    radius = scaledRadius * 1.35f
                )
                isMuted -> Brush.linearGradient(
                    colors = MutedCoreColors,
                    start = Offset(center.x - scaledRadius, center.y - scaledRadius),
                    end = Offset(center.x + scaledRadius, center.y + scaledRadius)
                )
                orbState is VoiceOrbState.Speaking -> Brush.radialGradient(
                    colors = SpeakingCoreColors,
                    center = Offset(center.x - scaledRadius * 0.22f, center.y - scaledRadius * 0.22f),
                    radius = scaledRadius * 1.4f
                )
                else -> Brush.radialGradient(
                    colors = IdleCoreColors,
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
                color = when {
                    isRecording -> Color.White.copy(alpha = 0.78f)
                    isMuted -> MutedSlateRing.copy(alpha = 0.65f)
                    else -> Color.White.copy(alpha = 0.55f)
                },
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
                        colors = LockSweepColors,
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

            // 6. Center emblem: stop square when Recording, slash when Muted, acoustic bars otherwise
            when {
                isRecording -> {
                    val sqSize = 18.dp.toPx()
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.96f),
                        topLeft = Offset(center.x - sqSize / 2f, center.y - sqSize / 2f),
                        size = Size(sqSize, sqSize),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                }
                isMuted -> {
                    val slashHalf = scaledRadius * 0.34f
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = Offset(center.x - slashHalf, center.y - slashHalf),
                        end = Offset(center.x + slashHalf, center.y + slashHalf),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                else -> {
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
}
