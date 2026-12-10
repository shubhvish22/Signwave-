package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.AuroraMint
import kotlin.math.cos
import kotlin.math.sin

private enum class FingerPosture {
    EXTENDED,
    SPREAD,
    BENT,
    CURLED,
    PINCHED
}

private enum class ThumbPosture {
    SIDE,
    ACROSS_PALM,
    OUT,
    PINCH_INDEX,
    UNDER_CURLED
}

private enum class MotionCue {
    NONE,
    WAVE,
    FORWARD_FROM_CHIN,
    CIRCLE_CHEST,
    NOD,
    SNAP_CLOSE,
    TAP_CHIN,
    LIFT_PALM,
    SLICE_PALM,
    TAP_TOGETHER,
    J_SWEEP,
    Z_ZIGZAG,
    POINT_INWARD,
    POINT_OUTWARD,
    CIRCLE_AROUND,
    SHAKE_BOTH,
    FOREHEAD_OUT,
    HEART_OUT,
    OPEN_FLOURISH
}

private enum class AnchorCue {
    NONE,
    CHIN_BAR,
    FOREHEAD_BAR,
    CHEST_DOT,
    BASE_PALM,
    SECOND_HAND_FIST
}

private data class AslPose(
    val index: FingerPosture,
    val middle: FingerPosture,
    val ring: FingerPosture,
    val pinky: FingerPosture,
    val thumb: ThumbPosture,
    val rotationDeg: Float = 0f,
    val crossedIndexMiddle: Boolean = false,
    val cCurve: Boolean = false,
    val oRing: Boolean = false,
    val thumbPeekGap: Int = 0, // 1=T, 2=N, 3=M
    val motion: MotionCue = MotionCue.NONE,
    val anchor: AnchorCue = AnchorCue.NONE
)

/**
 * Custom Compose Canvas renderer that draws an anatomical stylized ASL handshape
 * plus motion and body-anchor cues for every A–Z letter, 0–9 digit, and conversational ASL sign.
 */
@Composable
fun AslHandIllustration(
    signId: String,
    modifier: Modifier = Modifier,
    accentColor: Color = AuroraCyan,
    handColor: Color = Color(0xFFF6F9FF),
    showMotionCues: Boolean = true,
    animateMotion: Boolean = false
) {
    val pose = poseForSign(signId)
    val motionPhase: Float = if (animateMotion) {
        val transition = rememberInfiniteTransition(label = "asl_motion_$signId")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "asl_phase"
        )
        phase
    } else {
        0f
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width * 0.5f, size.height * 0.56f)

            if (showMotionCues) {
                drawAnchorCue(pose.anchor, minDim, center, accentColor)
            }

            val s = sin(motionPhase.toDouble()).toFloat()
            val c = cos(motionPhase.toDouble()).toFloat()
            val (dx, dy, extraRot) = if (!animateMotion) {
                Triple(0f, 0f, 0f)
            } else {
                when (pose.motion) {
                    MotionCue.WAVE -> Triple(s * minDim * 0.04f, 0f, s * 10f)
                    MotionCue.NOD, MotionCue.SNAP_CLOSE -> Triple(0f, s * minDim * 0.055f, s * 6f)
                    MotionCue.FORWARD_FROM_CHIN, MotionCue.HEART_OUT,
                    MotionCue.POINT_OUTWARD, MotionCue.FOREHEAD_OUT -> Triple(s * minDim * 0.055f, -s * minDim * 0.025f, 0f)
                    MotionCue.POINT_INWARD -> Triple(-s * minDim * 0.05f, s * minDim * 0.02f, 0f)
                    MotionCue.CIRCLE_CHEST, MotionCue.CIRCLE_AROUND -> Triple(c * minDim * 0.05f, s * minDim * 0.05f, 0f)
                    MotionCue.LIFT_PALM -> Triple(0f, -s * minDim * 0.06f, 0f)
                    MotionCue.SLICE_PALM -> Triple(0f, s * minDim * 0.065f, 0f)
                    MotionCue.TAP_CHIN -> Triple(-s * minDim * 0.03f, -s * minDim * 0.045f, 0f)
                    MotionCue.TAP_TOGETHER, MotionCue.SHAKE_BOTH -> Triple(s * minDim * 0.055f, 0f, 0f)
                    MotionCue.J_SWEEP -> Triple(c * minDim * 0.03f, s * minDim * 0.05f, s * 5f)
                    MotionCue.Z_ZIGZAG -> Triple(s * minDim * 0.06f, c * minDim * 0.035f, 0f)
                    MotionCue.OPEN_FLOURISH -> Triple(0f, 0f, s * 8f)
                    MotionCue.NONE -> Triple(0f, s * minDim * 0.015f, 0f)
                }
            }

            translate(left = dx, top = dy) {
                rotate(degrees = pose.rotationDeg + extraRot, pivot = center) {
                    drawHandAnatomy(
                        pose = pose,
                        minDim = minDim,
                        center = center,
                        handColor = handColor,
                        outlineColor = Color(0xFF1E2B44),
                        accentColor = accentColor
                    )
                }
            }

            if (showMotionCues) {
                drawMotionCue(pose.motion, minDim, accentColor, AuroraIndigo)
            }
        }
    }
}

private fun DrawScope.drawHandAnatomy(
    pose: AslPose,
    minDim: Float,
    center: Offset,
    handColor: Color,
    outlineColor: Color,
    accentColor: Color
) {
    val palmW = minDim * 0.34f
    val palmH = minDim * 0.27f
    val palmLeft = center.x - palmW * 0.5f
    val palmTop = center.y - palmH * 0.35f
    val fingerWidth = minDim * 0.068f
    val knuckleY = palmTop + minDim * 0.02f

    // Subtle wrist cuff
    drawRoundRect(
        color = handColor.copy(alpha = 0.85f),
        topLeft = Offset(center.x - palmW * 0.30f, palmTop + palmH * 0.84f),
        size = Size(palmW * 0.60f, minDim * 0.14f),
        cornerRadius = CornerRadius(minDim * 0.05f, minDim * 0.05f)
    )

    if (pose.oRing) {
        val ringCenter = Offset(center.x, center.y - palmH * 0.14f)
        drawCircle(
            color = handColor,
            radius = minDim * 0.21f,
            center = ringCenter,
            style = Stroke(width = minDim * 0.11f)
        )
        drawCircle(
            color = outlineColor.copy(alpha = 0.45f),
            radius = minDim * 0.21f,
            center = ringCenter,
            style = Stroke(width = minDim * 0.02f)
        )
        return
    }

    if (pose.cCurve) {
        // Curved C open arc profile
        val arcPath = Path().apply {
            moveTo(center.x + palmW * 0.32f, center.y - palmH * 0.85f)
            cubicTo(
                center.x - palmW * 0.58f, center.y - palmH * 0.95f,
                center.x - palmW * 0.58f, center.y + palmH * 0.65f,
                center.x + palmW * 0.24f, center.y + palmH * 0.58f
            )
        }
        drawPath(
            path = arcPath,
            color = handColor,
            style = Stroke(width = minDim * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = arcPath,
            color = outlineColor.copy(alpha = 0.45f),
            style = Stroke(width = minDim * 0.02f, cap = StrokeCap.Round)
        )
        return
    }

    val fingerXOffsets = listOf(-0.34f, -0.11f, 0.12f, 0.34f)
    val baseLengths = listOf(0.32f, 0.36f, 0.33f, 0.26f)
    val postures = listOf(pose.index, pose.middle, pose.ring, pose.pinky)

    // Draw extended/spread/bent/pinched fingers behind palm top
    postures.forEachIndexed { idx, posture ->
        val fx = center.x + palmW * fingerXOffsets[idx]
        val length = minDim * baseLengths[idx]
        when (posture) {
            FingerPosture.EXTENDED -> {
                val crossShift = if (pose.crossedIndexMiddle) {
                    when (idx) {
                        0 -> minDim * 0.055f
                        1 -> -minDim * 0.045f
                        else -> 0f
                    }
                } else 0f
                drawFingerSegment(
                    start = Offset(fx, knuckleY),
                    end = Offset(fx + crossShift, knuckleY - length),
                    width = fingerWidth,
                    color = handColor,
                    outline = outlineColor
                )
            }

            FingerPosture.SPREAD -> {
                val angle = when (idx) {
                    0 -> -18f
                    1 -> -4f
                    2 -> 9f
                    else -> 22f
                }
                val rad = Math.toRadians(angle.toDouble())
                val ex = fx + (sin(rad) * length).toFloat()
                val ey = knuckleY - (cos(rad) * length).toFloat()
                drawFingerSegment(
                    start = Offset(fx, knuckleY),
                    end = Offset(ex, ey),
                    width = fingerWidth,
                    color = handColor,
                    outline = outlineColor
                )
            }

            FingerPosture.BENT -> {
                val mid = Offset(fx, knuckleY - length * 0.46f)
                val tip = Offset(fx + minDim * 0.05f, knuckleY - length * 0.24f)
                drawFingerSegment(Offset(fx, knuckleY), mid, fingerWidth, handColor, outlineColor)
                drawFingerSegment(mid, tip, fingerWidth * 0.92f, handColor, outlineColor)
            }

            FingerPosture.PINCHED -> {
                val mid = Offset(fx - minDim * 0.03f, knuckleY - length * 0.42f)
                val tip = Offset(center.x - palmW * 0.36f, knuckleY - minDim * 0.06f)
                drawFingerSegment(Offset(fx, knuckleY), mid, fingerWidth, handColor, outlineColor)
                drawFingerSegment(mid, tip, fingerWidth * 0.9f, handColor, outlineColor)
            }

            FingerPosture.CURLED -> Unit
        }
    }

    // Palm body
    drawRoundRect(
        color = handColor,
        topLeft = Offset(palmLeft, palmTop),
        size = Size(palmW, palmH),
        cornerRadius = CornerRadius(minDim * 0.11f, minDim * 0.11f)
    )
    drawRoundRect(
        color = outlineColor.copy(alpha = 0.38f),
        topLeft = Offset(palmLeft, palmTop),
        size = Size(palmW, palmH),
        cornerRadius = CornerRadius(minDim * 0.11f, minDim * 0.11f),
        style = Stroke(width = minDim * 0.016f)
    )

    // Curled fingers drawn on top of upper palm as distinct knuckle pads
    postures.forEachIndexed { idx, posture ->
        if (posture == FingerPosture.CURLED) {
            val fx = center.x + palmW * fingerXOffsets[idx]
            val padTop = knuckleY - minDim * 0.015f
            val padH = minDim * 0.125f
            drawRoundRect(
                color = handColor,
                topLeft = Offset(fx - fingerWidth * 0.48f, padTop),
                size = Size(fingerWidth * 0.96f, padH),
                cornerRadius = CornerRadius(fingerWidth * 0.45f, fingerWidth * 0.45f)
            )
            drawRoundRect(
                color = outlineColor.copy(alpha = 0.55f),
                topLeft = Offset(fx - fingerWidth * 0.48f, padTop),
                size = Size(fingerWidth * 0.96f, padH),
                cornerRadius = CornerRadius(fingerWidth * 0.45f, fingerWidth * 0.45f),
                style = Stroke(width = minDim * 0.015f)
            )
        }
    }

    // Thumb placement
    val thumbBase = Offset(palmLeft + palmW * 0.06f, palmTop + palmH * 0.62f)
    when (pose.thumb) {
        ThumbPosture.SIDE -> {
            drawFingerSegment(
                start = thumbBase,
                end = Offset(palmLeft - minDim * 0.055f, knuckleY + minDim * 0.02f),
                width = fingerWidth * 1.05f,
                color = handColor,
                outline = outlineColor
            )
        }

        ThumbPosture.OUT -> {
            drawFingerSegment(
                start = thumbBase,
                end = Offset(palmLeft - minDim * 0.21f, knuckleY + minDim * 0.03f),
                width = fingerWidth * 1.05f,
                color = handColor,
                outline = outlineColor
            )
        }

        ThumbPosture.ACROSS_PALM -> {
            drawFingerSegment(
                start = thumbBase,
                end = Offset(center.x + palmW * 0.22f, palmTop + palmH * 0.34f),
                width = fingerWidth * 1.05f,
                color = handColor,
                outline = outlineColor
            )
        }

        ThumbPosture.PINCH_INDEX -> {
            val pinchPoint = Offset(center.x - palmW * 0.32f, knuckleY - minDim * 0.05f)
            drawFingerSegment(
                start = thumbBase,
                end = pinchPoint,
                width = fingerWidth * 1.02f,
                color = handColor,
                outline = outlineColor
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.80f),
                radius = minDim * 0.032f,
                center = pinchPoint
            )
        }

        ThumbPosture.UNDER_CURLED -> {
            val gapOffset = when (pose.thumbPeekGap) {
                1 -> -0.22f // T: between index & middle
                2 -> 0.0f   // N: between middle & ring
                3 -> 0.23f  // M: between ring & pinky
                else -> 0.0f
            }
            drawFingerSegment(
                start = thumbBase,
                end = Offset(center.x + palmW * gapOffset, palmTop + palmH * 0.42f),
                width = fingerWidth * 0.94f,
                color = handColor.copy(alpha = 0.85f),
                outline = outlineColor
            )
            // Distinct thumb tip peeking between the curled fingers (T / N / M)
            drawCircle(
                color = accentColor,
                radius = minDim * 0.038f,
                center = Offset(center.x + palmW * gapOffset, knuckleY + minDim * 0.055f)
            )
        }
    }
}

private fun DrawScope.drawFingerSegment(
    start: Offset,
    end: Offset,
    width: Float,
    color: Color,
    outline: Color
) {
    drawLine(
        color = outline.copy(alpha = 0.45f),
        start = start,
        end = end,
        strokeWidth = width + outlineStroke(width),
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = width,
        cap = StrokeCap.Round
    )
}

private fun outlineStroke(width: Float): Float = (width * 0.18f).coerceAtLeast(1.2f)

private fun DrawScope.drawAnchorCue(
    anchor: AnchorCue,
    minDim: Float,
    center: Offset,
    accentColor: Color
) {
    when (anchor) {
        AnchorCue.NONE -> Unit
        AnchorCue.CHIN_BAR -> {
            drawArc(
                color = accentColor.copy(alpha = 0.55f),
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(center.x - minDim * 0.30f, minDim * 0.08f),
                size = Size(minDim * 0.60f, minDim * 0.18f),
                style = Stroke(width = minDim * 0.025f, cap = StrokeCap.Round)
            )
        }

        AnchorCue.FOREHEAD_BAR -> {
            drawLine(
                color = accentColor.copy(alpha = 0.55f),
                start = Offset(center.x - minDim * 0.25f, minDim * 0.13f),
                end = Offset(center.x + minDim * 0.25f, minDim * 0.13f),
                strokeWidth = minDim * 0.028f,
                cap = StrokeCap.Round
            )
        }

        AnchorCue.CHEST_DOT -> {
            drawCircle(
                color = accentColor.copy(alpha = 0.22f),
                radius = minDim * 0.24f,
                center = Offset(center.x, center.y + minDim * 0.02f),
                style = Stroke(width = minDim * 0.02f)
            )
        }

        AnchorCue.BASE_PALM -> {
            drawLine(
                color = accentColor.copy(alpha = 0.80f),
                start = Offset(minDim * 0.20f, minDim * 0.84f),
                end = Offset(minDim * 0.80f, minDim * 0.84f),
                strokeWidth = minDim * 0.055f,
                cap = StrokeCap.Round
            )
        }

        AnchorCue.SECOND_HAND_FIST -> {
            drawRoundRect(
                color = accentColor.copy(alpha = 0.30f),
                topLeft = Offset(minDim * 0.16f, minDim * 0.68f),
                size = Size(minDim * 0.28f, minDim * 0.18f),
                cornerRadius = CornerRadius(minDim * 0.07f, minDim * 0.07f),
                style = Stroke(width = minDim * 0.028f)
            )
        }
    }
}

private fun DrawScope.drawMotionCue(
    motion: MotionCue,
    minDim: Float,
    primary: Color,
    secondary: Color
) {
    val stroke = (minDim * 0.032f).coerceAtLeast(1.8f)
    when (motion) {
        MotionCue.NONE -> Unit

        MotionCue.WAVE -> {
            drawArc(
                color = primary,
                startAngle = 215f,
                sweepAngle = 45f,
                useCenter = false,
                topLeft = Offset(minDim * 0.08f, minDim * 0.08f),
                size = Size(minDim * 0.36f, minDim * 0.36f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = secondary,
                startAngle = 280f,
                sweepAngle = 45f,
                useCenter = false,
                topLeft = Offset(minDim * 0.56f, minDim * 0.08f),
                size = Size(minDim * 0.36f, minDim * 0.36f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        MotionCue.FORWARD_FROM_CHIN, MotionCue.HEART_OUT -> {
            drawArrow(
                start = Offset(minDim * 0.62f, minDim * 0.72f),
                end = Offset(minDim * 0.88f, minDim * 0.72f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.FOREHEAD_OUT -> {
            drawArrow(
                start = Offset(minDim * 0.60f, minDim * 0.24f),
                end = Offset(minDim * 0.88f, minDim * 0.18f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.CIRCLE_CHEST, MotionCue.CIRCLE_AROUND -> {
            drawArc(
                color = primary,
                startAngle = -35f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(minDim * 0.14f, minDim * 0.14f),
                size = Size(minDim * 0.72f, minDim * 0.72f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        MotionCue.NOD -> {
            drawArrow(
                start = Offset(minDim * 0.82f, minDim * 0.32f),
                end = Offset(minDim * 0.82f, minDim * 0.66f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.SNAP_CLOSE -> {
            drawArrow(
                start = Offset(minDim * 0.72f, minDim * 0.22f),
                end = Offset(minDim * 0.52f, minDim * 0.38f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.TAP_CHIN -> {
            drawArrow(
                start = Offset(minDim * 0.76f, minDim * 0.32f),
                end = Offset(minDim * 0.56f, minDim * 0.22f),
                color = AuroraMint,
                stroke = stroke
            )
        }

        MotionCue.LIFT_PALM -> {
            drawArrow(
                start = Offset(minDim * 0.80f, minDim * 0.72f),
                end = Offset(minDim * 0.80f, minDim * 0.30f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.SLICE_PALM -> {
            drawArrow(
                start = Offset(minDim * 0.80f, minDim * 0.26f),
                end = Offset(minDim * 0.80f, minDim * 0.72f),
                color = Color(0xFFFF7A90),
                stroke = stroke
            )
        }

        MotionCue.TAP_TOGETHER -> {
            drawArrow(
                start = Offset(minDim * 0.12f, minDim * 0.44f),
                end = Offset(minDim * 0.32f, minDim * 0.44f),
                color = primary,
                stroke = stroke
            )
            drawArrow(
                start = Offset(minDim * 0.88f, minDim * 0.44f),
                end = Offset(minDim * 0.68f, minDim * 0.44f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.J_SWEEP -> {
            val jPath = Path().apply {
                moveTo(minDim * 0.78f, minDim * 0.22f)
                lineTo(minDim * 0.78f, minDim * 0.62f)
                quadraticTo(minDim * 0.78f, minDim * 0.82f, minDim * 0.52f, minDim * 0.80f)
            }
            drawPath(
                path = jPath,
                color = primary,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        MotionCue.Z_ZIGZAG -> {
            val zPath = Path().apply {
                moveTo(minDim * 0.56f, minDim * 0.18f)
                lineTo(minDim * 0.86f, minDim * 0.18f)
                lineTo(minDim * 0.56f, minDim * 0.44f)
                lineTo(minDim * 0.86f, minDim * 0.44f)
            }
            drawPath(
                path = zPath,
                color = primary,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        MotionCue.POINT_INWARD -> {
            drawArrow(
                start = Offset(minDim * 0.82f, minDim * 0.34f),
                end = Offset(minDim * 0.54f, minDim * 0.48f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.POINT_OUTWARD -> {
            drawArrow(
                start = Offset(minDim * 0.56f, minDim * 0.28f),
                end = Offset(minDim * 0.86f, minDim * 0.16f),
                color = primary,
                stroke = stroke
            )
        }

        MotionCue.SHAKE_BOTH -> {
            drawArrow(
                start = Offset(minDim * 0.14f, minDim * 0.22f),
                end = Offset(minDim * 0.34f, minDim * 0.22f),
                color = primary,
                stroke = stroke
            )
            drawArrow(
                start = Offset(minDim * 0.86f, minDim * 0.22f),
                end = Offset(minDim * 0.66f, minDim * 0.22f),
                color = secondary,
                stroke = stroke
            )
        }

        MotionCue.OPEN_FLOURISH -> {
            drawArrow(
                start = Offset(minDim * 0.30f, minDim * 0.22f),
                end = Offset(minDim * 0.12f, minDim * 0.14f),
                color = primary,
                stroke = stroke
            )
            drawArrow(
                start = Offset(minDim * 0.70f, minDim * 0.22f),
                end = Offset(minDim * 0.88f, minDim * 0.14f),
                color = primary,
                stroke = stroke
            )
        }
    }
}

private fun DrawScope.drawArrow(
    start: Offset,
    end: Offset,
    color: Color,
    stroke: Float
) {
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = stroke,
        cap = StrokeCap.Round
    )
    val dx = end.x - start.x
    val dy = end.y - start.y
    val angle = kotlin.math.atan2(dy.toDouble(), dx.toDouble())
    val headLen = stroke * 2.8f
    val left = Offset(
        end.x - (headLen * cos(angle - Math.PI / 6)).toFloat(),
        end.y - (headLen * sin(angle - Math.PI / 6)).toFloat()
    )
    val right = Offset(
        end.x - (headLen * cos(angle + Math.PI / 6)).toFloat(),
        end.y - (headLen * sin(angle + Math.PI / 6)).toFloat()
    )
    drawLine(color = color, start = end, end = left, strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color = color, start = end, end = right, strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun poseForSign(signId: String): AslPose = when (signId.lowercase()) {
    // 26 ASL Fingerspelling Alphabet Handshapes
    "letter_a" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE)
    "letter_b" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM)
    "letter_c" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, cCurve = true)
    "letter_d" -> AslPose(FingerPosture.EXTENDED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX)
    "letter_e" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.ACROSS_PALM)
    "letter_f" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "letter_g" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = -85f)
    "letter_h" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -85f)
    "letter_i" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM)
    "letter_j" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM, motion = MotionCue.J_SWEEP)
    "letter_k" -> AslPose(FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX)
    "letter_l" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT)
    "letter_m" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 3)
    "letter_n" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 2)
    "letter_o" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, oRing = true)
    "letter_p" -> AslPose(FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, rotationDeg = 148f)
    "letter_q" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = 152f)
    "letter_r" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, crossedIndexMiddle = true)
    "letter_s" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_t" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 1)
    "letter_u" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_v" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_w" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_x" -> AslPose(FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_y" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT)
    "letter_z" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.Z_ZIGZAG)

    // Numeric handshapes 0–9
    "letter_0" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, oRing = true)
    "letter_1" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_2" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "letter_3" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT)
    "letter_4" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.ACROSS_PALM)
    "letter_5" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT)
    "letter_6" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX)
    "letter_7" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.PINCHED, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "letter_8" -> AslPose(FingerPosture.SPREAD, FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "letter_9" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)

    // Core Camera & Conversational ASL Word Signs
    "sign_hello" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.WAVE, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_welcome" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 18f, motion = MotionCue.POINT_INWARD)
    "sign_thank_you" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 28f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_please" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHEST_DOT)
    "sign_sorry" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHEST_DOT)
    "sign_help" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_water" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_stop" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM, rotationDeg = -18f, motion = MotionCue.SLICE_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_yes" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.NOD)
    "sign_no" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, motion = MotionCue.SNAP_CLOSE)
    "sign_good" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, rotationDeg = 18f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.BASE_PALM)
    "sign_bad" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 148f, motion = MotionCue.NOD, anchor = AnchorCue.CHIN_BAR)
    "sign_ok" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "sign_love" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.HEART_OUT)
    "sign_more" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_TOGETHER)
    "sign_peace" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)

    // Expanded Conversational ASL Vocabulary
    "sign_tell" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 22f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_me" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -40f, motion = MotionCue.POINT_INWARD, anchor = AnchorCue.CHEST_DOT)
    "sign_you" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 35f, motion = MotionCue.POINT_OUTWARD)
    "sign_yourself" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = 20f, motion = MotionCue.POINT_OUTWARD)
    "sign_my" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.POINT_INWARD, anchor = AnchorCue.CHEST_DOT)
    "sign_your" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.POINT_OUTWARD)
    "sign_about" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 25f, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_what" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.SHAKE_BOTH)
    "sign_who" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHIN_BAR)
    "sign_where" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.WAVE)
    "sign_when" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_why" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.FOREHEAD_OUT, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_how" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, motion = MotionCue.OPEN_FLOURISH)
    "sign_name" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -65f, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_nice_meet_you" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.BASE_PALM)
    "sign_like" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.PINCHED, FingerPosture.EXTENDED, ThumbPosture.PINCH_INDEX, motion = MotionCue.HEART_OUT, anchor = AnchorCue.CHEST_DOT)
    "sign_want" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, motion = MotionCue.POINT_INWARD)
    "sign_know" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.FOREHEAD_OUT, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_learn" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_work" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_home" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_family" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.CIRCLE_AROUND)
    "sign_friend" -> AslPose(FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_TOGETHER)
    "sign_eat" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_happy" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.CHEST_DOT)
    "sign_sad" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.NOD)
    "sign_come" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 20f, motion = MotionCue.POINT_INWARD)
    "sign_go" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 35f, motion = MotionCue.POINT_OUTWARD)
    "sign_see" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 18f, motion = MotionCue.POINT_OUTWARD)
    "sign_hear" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_CHIN)
    "sign_sign" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND)
    "sign_finish" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.OPEN_FLOURISH)
    "sign_time" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -35f, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_today" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_tomorrow" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = 12f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_we" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHEST_DOT)
    "sign_they" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 45f, motion = MotionCue.WAVE)
    "sign_can" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.NOD)
    "sign_school" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.BASE_PALM)
    "sign_live" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.CHEST_DOT)
    "sign_from" -> AslPose(FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.POINT_INWARD, anchor = AnchorCue.SECOND_HAND_FIST)

    // Everyday Needs, Health, People, Food, Travel & Numbers
    "sign_wait" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, motion = MotionCue.WAVE)
    "sign_room" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER)
    "sign_later" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = 20f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHEST_DOT)
    "sign_bathroom" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 1, motion = MotionCue.SHAKE_BOTH)
    "sign_tired" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, rotationDeg = 22f, motion = MotionCue.NOD, anchor = AnchorCue.CHEST_DOT)
    "sign_sick" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_doctor" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 2, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.BASE_PALM)
    "sign_hospital" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -60f, motion = MotionCue.Z_ZIGZAG)
    "sign_medicine" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.BASE_PALM)
    "sign_police" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, cCurve = true, anchor = AnchorCue.CHEST_DOT)
    "sign_danger" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_safe" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.OPEN_FLOURISH, anchor = AnchorCue.CHEST_DOT)
    "sign_careful" -> AslPose(FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, motion = MotionCue.NOD, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_car" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SHAKE_BOTH)
    "sign_bus" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM, rotationDeg = -20f, motion = MotionCue.POINT_INWARD)
    "sign_train" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -70f, motion = MotionCue.SHAKE_BOTH, anchor = AnchorCue.BASE_PALM)
    "sign_phone" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, rotationDeg = 20f, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_money" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.BASE_PALM)
    "sign_buy" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.BASE_PALM)
    "sign_read" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 148f, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_write" -> AslPose(FingerPosture.PINCHED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, motion = MotionCue.Z_ZIGZAG, anchor = AnchorCue.BASE_PALM)
    "sign_book" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.OPEN_FLOURISH, anchor = AnchorCue.BASE_PALM)
    "sign_hungry" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, cCurve = true, motion = MotionCue.NOD, anchor = AnchorCue.CHEST_DOT)
    "sign_coffee" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_tea" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_milk" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SNAP_CLOSE)
    "sign_bread" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.SLICE_PALM, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_fruit" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_sweet" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_sleep" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.SNAP_CLOSE, anchor = AnchorCue.CHIN_BAR)
    "sign_feel" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.CHEST_DOT)
    "sign_angry" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.CHEST_DOT)
    "sign_scared" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.OPEN_FLOURISH, anchor = AnchorCue.CHEST_DOT)
    "sign_excited" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHEST_DOT)
    "sign_beautiful" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.CHIN_BAR)
    "sign_problem" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_right" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.NOD)
    "sign_wrong" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_hot" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_cold" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SHAKE_BOTH)
    "sign_big" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.OPEN_FLOURISH)
    "sign_small" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER)
    "sign_fast" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.SNAP_CLOSE)
    "sign_slow" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_easy" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_hard" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SLICE_PALM, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_new" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_old" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, cCurve = true, motion = MotionCue.NOD, anchor = AnchorCue.CHIN_BAR)
    "sign_clean" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.BASE_PALM)
    "sign_dirty" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, rotationDeg = 18f, motion = MotionCue.SHAKE_BOTH, anchor = AnchorCue.CHIN_BAR)
    "sign_morning" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_night" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, rotationDeg = 35f, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_mother" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_father" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_brother" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.NOD, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_sister" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.NOD, anchor = AnchorCue.CHIN_BAR)
    "sign_baby" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.SHAKE_BOTH, anchor = AnchorCue.BASE_PALM)
    "sign_child" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 20f, motion = MotionCue.NOD)
    "sign_boy" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.SNAP_CLOSE, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_girl" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_man" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.NOD, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_woman" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.NOD, anchor = AnchorCue.CHIN_BAR)
    "sign_husband" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_wife" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER, anchor = AnchorCue.CHIN_BAR)
    "sign_teacher" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.FOREHEAD_OUT, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_student" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.BASE_PALM)
    "sign_question" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.J_SWEEP)
    "sign_answer" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 22f, motion = MotionCue.FORWARD_FROM_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_remember" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.FOREHEAD_OUT, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_forget" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.FOREHEAD_OUT, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_give" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.POINT_OUTWARD)
    "sign_take" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.SNAP_CLOSE)
    "sign_open" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.OPEN_FLOURISH)
    "sign_close" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER)
    "sign_walk" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 20f, motion = MotionCue.SHAKE_BOTH)
    "sign_run" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = -45f, motion = MotionCue.POINT_OUTWARD)
    "sign_sit" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -65f, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_stand" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = 180f, anchor = AnchorCue.BASE_PALM)
    "sign_same" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.TAP_TOGETHER)
    "sign_different" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.OPEN_FLOURISH)
    "sign_birthday" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHEST_DOT)
    "sign_congrats" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.SHAKE_BOTH)
    "sign_num_0" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, oRing = true)
    "sign_num_1" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "sign_num_2" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM)
    "sign_num_3" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT)
    "sign_num_4" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.ACROSS_PALM)
    "sign_num_5" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT)
    "sign_num_6" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX)
    "sign_num_7" -> AslPose(FingerPosture.SPREAD, FingerPosture.EXTENDED, FingerPosture.PINCHED, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "sign_num_8" -> AslPose(FingerPosture.SPREAD, FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "sign_num_9" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX)
    "sign_num_10" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.SHAKE_BOTH)
    "sign_soon" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_yesterday" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_day" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_week" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, rotationDeg = -65f, motion = MotionCue.POINT_OUTWARD, anchor = AnchorCue.BASE_PALM)
    "sign_together" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_alone" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND)
    "sign_busy" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SHAKE_BOTH, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_free" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.OPEN_FLOURISH, anchor = AnchorCue.CHEST_DOT)
    "sign_late" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, rotationDeg = 25f, motion = MotionCue.WAVE)
    "sign_early" -> AslPose(FingerPosture.EXTENDED, FingerPosture.BENT, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.OUT, motion = MotionCue.POINT_OUTWARD, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_inside" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.NOD, anchor = AnchorCue.BASE_PALM)
    "sign_outside" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.OPEN_FLOURISH, anchor = AnchorCue.BASE_PALM)
    "sign_left" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, rotationDeg = -25f, motion = MotionCue.POINT_INWARD)
    "sign_straight" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.ACROSS_PALM, rotationDeg = 18f, motion = MotionCue.POINT_OUTWARD)
    "sign_near" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, motion = MotionCue.POINT_INWARD, anchor = AnchorCue.BASE_PALM)
    "sign_far" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.SIDE, motion = MotionCue.POINT_OUTWARD, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_breakfast" -> AslPose(FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.PINCHED, ThumbPosture.PINCH_INDEX, motion = MotionCue.LIFT_PALM, anchor = AnchorCue.CHIN_BAR)
    "sign_lunch" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_dinner" -> AslPose(FingerPosture.EXTENDED, FingerPosture.PINCHED, FingerPosture.PINCHED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, motion = MotionCue.TAP_CHIN, anchor = AnchorCue.CHIN_BAR)
    "sign_rain" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.OUT, motion = MotionCue.NOD)
    "sign_sun" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_hope" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.TAP_TOGETHER)
    "sign_try" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.UNDER_CURLED, thumbPeekGap = 1, motion = MotionCue.POINT_OUTWARD)
    "sign_find" -> AslPose(FingerPosture.PINCHED, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.PINCH_INDEX, motion = MotionCue.LIFT_PALM)
    "sign_start" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND, anchor = AnchorCue.BASE_PALM)
    "sign_bring" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.POINT_INWARD)
    "sign_keep" -> AslPose(FingerPosture.EXTENDED, FingerPosture.SPREAD, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.PINCH_INDEX, motion = MotionCue.NOD, anchor = AnchorCue.SECOND_HAND_FIST)
    "sign_use" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.CIRCLE_AROUND)
    "sign_play" -> AslPose(FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.OUT, motion = MotionCue.SHAKE_BOTH)
    "sign_rest" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.CIRCLE_CHEST, anchor = AnchorCue.CHEST_DOT)
    "sign_share" -> AslPose(FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, FingerPosture.EXTENDED, ThumbPosture.SIDE, motion = MotionCue.SHAKE_BOTH, anchor = AnchorCue.BASE_PALM)
    "sign_send" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, FingerPosture.BENT, ThumbPosture.SIDE, motion = MotionCue.POINT_OUTWARD, anchor = AnchorCue.BASE_PALM)
    "sign_agree" -> AslPose(FingerPosture.EXTENDED, FingerPosture.CURLED, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.NOD, anchor = AnchorCue.FOREHEAD_BAR)
    "sign_lost" -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT, motion = MotionCue.OPEN_FLOURISH)
    "sign_ticket" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.SNAP_CLOSE, anchor = AnchorCue.BASE_PALM)
    "sign_travel" -> AslPose(FingerPosture.BENT, FingerPosture.BENT, FingerPosture.CURLED, FingerPosture.CURLED, ThumbPosture.ACROSS_PALM, motion = MotionCue.POINT_OUTWARD)

    else -> AslPose(FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, FingerPosture.SPREAD, ThumbPosture.OUT)
}
