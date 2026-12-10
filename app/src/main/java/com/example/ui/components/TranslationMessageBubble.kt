package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import com.example.ui.theme.ConfidenceAmber
import com.example.ui.theme.GlassBubbleBackdrop
import com.example.ui.theme.GlassBubbleBorder
import com.example.ui.theme.GlassBubbleFill
import com.example.ui.theme.GlassTextPrimary
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Layer 2 (Bottom Stack, Above Voice Orb): Auto-sizing compact translation message box.
 * - Strictly sized to translated text (wrapContentSize + widthIn(max = 300.dp))
 * - Smooth animateContentSize() as words/letters append
 * - 2.dp glowing accent confidence bar inset at bottom edge
 * - Tap copies translation with haptic tick; horizontal swipe clears cleanly
 */
@Composable
fun TranslationMessageBubble(
    transcript: String,
    confidence: Float,
    onTapCopy: (String) -> Unit,
    onSwipeClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 84.dp.toPx() }
    val dragOffsetX = remember { Animatable(0f) }
    val currentOnSwipeClear by rememberUpdatedState(onSwipeClear)

    val animatedConfidence by animateFloatAsState(
        targetValue = confidence.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "confidence_bar_fill"
    )

    val bubbleCd = stringResource(R.string.cd_translation_bubble)
    val bubbleShape = RoundedCornerShape(22.dp)

    AnimatedVisibility(
        visible = transcript.isNotBlank(),
        enter = fadeIn() + scaleIn(
            initialScale = 0.90f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        exit = fadeOut() + scaleOut(targetScale = 0.88f),
        modifier = modifier
    ) {
        val interactionSource = remember { MutableInteractionSource() }

        Box(
            modifier = Modifier
                .wrapContentSize()
                .widthIn(min = 64.dp, max = 300.dp)
                .graphicsLayer {
                    val dx = dragOffsetX.value
                    translationX = dx
                    alpha = (1f - (abs(dx) / (dismissThresholdPx * 1.9f))).coerceIn(0.25f, 1f)
                }
                .shadow(
                    elevation = 12.dp,
                    shape = bubbleShape,
                    ambientColor = Color.Black.copy(alpha = 0.42f),
                    spotColor = AuroraIndigo.copy(alpha = 0.24f)
                )
                .clip(bubbleShape)
                .background(GlassBubbleBackdrop)
                .background(GlassBubbleFill)
                .border(width = 1.dp, color = GlassBubbleBorder, shape = bubbleShape)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (abs(dragOffsetX.value) >= dismissThresholdPx) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnSwipeClear()
                                    dragOffsetX.snapTo(0f)
                                } else {
                                    dragOffsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffsetX.animateTo(0f) }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                dragOffsetX.snapTo(dragOffsetX.value + dragAmount)
                            }
                        }
                    )
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = AuroraCyan.copy(alpha = 0.28f)),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTapCopy(transcript)
                    }
                )
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .testTag("translation_message_bubble")
                .semantics { contentDescription = bubbleCd }
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 10.dp)
            ) {
                Text(
                    text = transcript,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GlassTextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .testTag("translation_message_text")
                )

                // Thin 2.dp glowing accent confidence bar inset cleanly inside bottom edge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    val accentBrush = if (animatedConfidence >= 0.88f) {
                        Brush.horizontalGradient(listOf(AuroraCyan, AuroraMint))
                    } else {
                        Brush.horizontalGradient(listOf(ConfidenceAmber, AuroraCyan))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction = animatedConfidence.coerceIn(0.08f, 1.0f))
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(accentBrush)
                    )
                }
            }
        }
    }
}
