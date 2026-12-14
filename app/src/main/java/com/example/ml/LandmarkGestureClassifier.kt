package com.example.ml

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

data class RawSignPrediction(
    val signId: String,
    val confidence: Float,
    val isDynamic: Boolean
)

/**
 * Production on-device kinematic & geometric ASL sign classifier operating directly on
 * MediaPipe's normalized 21 3D keypoints (1-hand and 2-hand) plus an 18-frame motion sequence buffer.
 */
class LandmarkGestureClassifier {

    private val motionWristX = FloatArray(DYNAMIC_BUFFER_CAPACITY)
    private val motionWristY = FloatArray(DYNAMIC_BUFFER_CAPACITY)
    private var motionHead = 0
    private var motionSize = 0

    fun reset() {
        motionHead = 0
        motionSize = 0
    }

    private fun dropOldestMotion() {
        if (motionSize <= 0) return
        motionHead = (motionHead + 1) % DYNAMIC_BUFFER_CAPACITY
        motionSize--
    }

    private fun motionXAt(offset: Int): Float = motionWristX[(motionHead + offset) % DYNAMIC_BUFFER_CAPACITY]
    private fun motionYAt(offset: Int): Float = motionWristY[(motionHead + offset) % DYNAMIC_BUFFER_CAPACITY]

    fun classify(frame: NormalizedHandFrame): RawSignPrediction? {
        classifyMotionOrTwoHand(frame)?.let { return it }
        return classifyStatic(frame)
    }

    /**
     * Updates the temporal motion ring buffer and classifies two-hand and multi-frame dynamic signs.
     */
    fun classifyMotionOrTwoHand(frame: NormalizedHandFrame): RawSignPrediction? {
        val hands = frame.hands
        if (hands.isEmpty()) {
            dropOldestMotion()
            return null
        }

        val primary = hands[0]
        recordMotion(primary)

        // 1. Check 2-hand signs first (HELP, MORE, FRIEND, WAIT, FINISH)
        if (hands.size >= 2) {
            classifyTwoHandSign(hands[0], hands[1])?.let { return it }
        }

        // 2. Analyze canonical finger extension & curl geometry on primary hand
        val geom = extractHandGeometry(primary)

        // 3. Check dynamic 4-10 frame trajectory signs (HELLO, THANK YOU, PLEASE, YES, NO, SORRY)
        return classifyDynamicSign(primary, geom)
    }

    /**
     * Classifies static whole-word & fingerspelling handshapes when the hand is not mid-wave.
     */
    fun classifyStatic(frame: NormalizedHandFrame): RawSignPrediction? {
        val hands = frame.hands
        if (hands.isEmpty()) return null
        val primary = hands[0]
        val geom = extractHandGeometry(primary)

        // Avoid misfiring static STOP/B on the first couple frames of a wave or sweep gesture
        val isActivelyMovingPalm = isPalmInDynamicMotion() &&
            geom.indexExtended && geom.middleExtended && geom.ringExtended && geom.pinkyExtended
        if (isActivelyMovingPalm) {
            return null
        }

        return classifyStaticSign(primary, geom)
    }

    private fun isPalmInDynamicMotion(): Boolean {
        if (motionSize < 2) return false
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in 0 until motionSize) {
            val wx = motionXAt(i)
            val wy = motionYAt(i)
            if (wx < minX) minX = wx
            if (wx > maxX) maxX = wx
            if (wy < minY) minY = wy
            if (wy > maxY) maxY = wy
        }
        return (maxX - minX) > 0.042f || (maxY - minY) > 0.042f
    }

    private fun recordMotion(hand: NormalizedHand) {
        if (motionSize >= DYNAMIC_BUFFER_CAPACITY) {
            dropOldestMotion()
        }
        val tail = (motionHead + motionSize) % DYNAMIC_BUFFER_CAPACITY
        motionWristX[tail] = hand.wristAnchorX
        motionWristY[tail] = hand.wristAnchorY
        motionSize++
    }

    private data class HandGeometry(
        val thumbExtended: Boolean,
        val indexExtended: Boolean,
        val middleExtended: Boolean,
        val ringExtended: Boolean,
        val pinkyExtended: Boolean,
        val thumbIndexPinch: Float,
        val thumbMiddlePinch: Float,
        val indexMiddleSpread: Float,
        val middleRingSpread: Float,
        val thumbUp: Boolean,
        val thumbDown: Boolean,
        val fingersUp: Boolean,
        val indexHorizontal: Boolean,
        val handCurvedC: Boolean,
        val avgCurlRatio: Float
    )

    private fun extractHandGeometry(hand: NormalizedHand): HandGeometry {
        val lm = hand.landmarks

        // Finger extension: tip distance from wrist vs PIP distance from wrist
        val indexExt = dist3D(lm[8], lm[0]) / (dist3D(lm[6], lm[0]) + EPS) > 1.24f
        val middleExt = dist3D(lm[12], lm[0]) / (dist3D(lm[10], lm[0]) + EPS) > 1.24f
        val ringExt = dist3D(lm[16], lm[0]) / (dist3D(lm[14], lm[0]) + EPS) > 1.22f
        val pinkyExt = dist3D(lm[20], lm[0]) / (dist3D(lm[18], lm[0]) + EPS) > 1.20f

        // Thumb extension: thumb tip far from index MCP & pinky MCP
        val thumbToPinkyMcp = dist3D(lm[4], lm[17])
        val thumbIpToPinkyMcp = dist3D(lm[3], lm[17])
        val thumbExt = thumbToPinkyMcp > thumbIpToPinkyMcp * 1.12f && dist3D(lm[4], lm[5]) > 0.42f

        val thumbIndexPinch = dist3D(lm[4], lm[8])
        val thumbMiddlePinch = dist3D(lm[4], lm[12])
        val indexMiddleSpread = dist2D(lm[8], lm[12])
        val middleRingSpread = dist2D(lm[12], lm[16])

        // Thumb pointing upward or downward (y negative = up, positive = down in normalized image space)
        val thumbUp = thumbExt && (lm[4].y < lm[2].y - 0.18f) && abs(lm[4].y - lm[2].y) > abs(lm[4].x - lm[2].x)
        val thumbDown = thumbExt && (lm[4].y > lm[2].y + 0.18f) && abs(lm[4].y - lm[2].y) > abs(lm[4].x - lm[2].x)
        val fingersUp = lm[8].y < lm[5].y - 0.18f
        val indexHorizontal = indexExt && abs(lm[8].x - lm[5].x) > abs(lm[8].y - lm[5].y) * 1.20f

        // C-shape curve: fingers partially curled with open aperture between thumb and fingertips
        val avgCurl = (
            dist3D(lm[8], lm[0]) / (dist3D(lm[6], lm[0]) + EPS) +
                dist3D(lm[12], lm[0]) / (dist3D(lm[10], lm[0]) + EPS) +
                dist3D(lm[16], lm[0]) / (dist3D(lm[14], lm[0]) + EPS)
            ) / 3f
        val handCurvedC = !indexExt && !middleExt && avgCurl in 0.92f..1.20f && thumbIndexPinch in 0.45f..1.15f

        return HandGeometry(
            thumbExtended = thumbExt,
            indexExtended = indexExt,
            middleExtended = middleExt,
            ringExtended = ringExt,
            pinkyExtended = pinkyExt,
            thumbIndexPinch = thumbIndexPinch,
            thumbMiddlePinch = thumbMiddlePinch,
            indexMiddleSpread = indexMiddleSpread,
            middleRingSpread = middleRingSpread,
            thumbUp = thumbUp,
            thumbDown = thumbDown,
            fingersUp = fingersUp,
            indexHorizontal = indexHorizontal,
            handCurvedC = handCurvedC,
            avgCurlRatio = avgCurl
        )
    }

    private fun classifyTwoHandSign(handA: NormalizedHand, handB: NormalizedHand): RawSignPrediction? {
        val gA = extractHandGeometry(handA)
        val gB = extractHandGeometry(handB)
        val wristDist = hypot(handA.wristAnchorX - handB.wristAnchorX, handA.wristAnchorY - handB.wristAnchorY)

        // HELP: One thumbs-up fist resting on/rising above an open palm
        val aIsThumbsUp = gA.thumbUp && !gA.indexExtended && !gA.middleExtended && !gA.ringExtended && !gA.pinkyExtended
        val bIsThumbsUp = gB.thumbUp && !gB.indexExtended && !gB.middleExtended && !gB.ringExtended && !gB.pinkyExtended
        val aIsOpen = gA.indexExtended && gA.middleExtended && gA.ringExtended && gA.pinkyExtended
        val bIsOpen = gB.indexExtended && gB.middleExtended && gB.ringExtended && gB.pinkyExtended

        if (((aIsThumbsUp && bIsOpen) || (bIsThumbsUp && aIsOpen)) && wristDist < 0.38f) {
            return RawSignPrediction("sign_help", 0.92f, isDynamic = true)
        }

        // MORE: Both hands pinched (O-bunch) brought close together in front of chest
        val aPinched = gA.thumbIndexPinch < 0.36f && gA.thumbMiddlePinch < 0.44f
        val bPinched = gB.thumbIndexPinch < 0.36f && gB.thumbMiddlePinch < 0.44f
        if (aPinched && bPinched && wristDist < 0.34f) {
            return RawSignPrediction("sign_more", 0.89f, isDynamic = true)
        }

        // FRIEND: Two closed fists linked close together
        val aClosed = !gA.indexExtended && !gA.middleExtended && !gA.ringExtended && !gA.pinkyExtended && !gA.thumbUp && !gA.thumbDown
        val bClosed = !gB.indexExtended && !gB.middleExtended && !gB.ringExtended && !gB.pinkyExtended && !gB.thumbUp && !gB.thumbDown
        if (aClosed && bClosed && wristDist < 0.24f) {
            return RawSignPrediction("sign_friend", 0.88f, isDynamic = true)
        }

        // WAIT vs FINISH with two open palms
        if (aIsOpen && bIsOpen) {
            if (wristDist > 0.56f) {
                return RawSignPrediction("sign_finish", 0.88f, isDynamic = true)
            }
            if (wristDist >= 0.16f && gA.fingersUp && gB.fingersUp) {
                return RawSignPrediction("sign_wait", 0.87f, isDynamic = false)
            }
        }

        return null
    }

    private fun classifyDynamicSign(hand: NormalizedHand, geom: HandGeometry): RawSignPrediction? {
        val sampleCount = motionSize
        if (sampleCount < DYNAMIC_MIN_FRAMES) return null
        val firstY = motionYAt(0)
        val lastY = motionYAt(sampleCount - 1)

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var xDirectionChanges = 0
        var prevDx = 0f
        var prevWx = 0f

        for (i in 0 until sampleCount) {
            val wx = motionXAt(i)
            val wy = motionYAt(i)
            if (wx < minX) minX = wx
            if (wx > maxX) maxX = wx
            if (wy < minY) minY = wy
            if (wy > maxY) maxY = wy

            if (i > 0) {
                val dx = wx - prevWx
                if (abs(dx) > 0.006f) {
                    if (prevDx != 0f && (dx * prevDx < 0f)) {
                        xDirectionChanges++
                    }
                    prevDx = dx
                }
            }
            prevWx = wx
        }

        val spanX = maxX - minX
        val spanY = maxY - minY
        val netDy = lastY - firstY

        val isOpenPalm = geom.indexExtended && geom.middleExtended && geom.ringExtended && geom.pinkyExtended
        val isClosedFist = !geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended
        val isPinchedO = isClosedFist && geom.thumbIndexPinch < 0.36f && geom.thumbMiddlePinch < 0.44f

        // HELLO: Open palm with lateral wave oscillation
        if (isOpenPalm && spanX > 0.048f && (xDirectionChanges >= 1 || spanX > 0.095f)) {
            return RawSignPrediction("sign_hello", 0.91f, isDynamic = true)
        }

        // THANK YOU: Flat palm sweeping downward & forward from upper-mid frame (chin area)
        if (isOpenPalm && firstY < 0.66f && netDy > 0.042f && spanX < 0.16f) {
            return RawSignPrediction("sign_thank_you", 0.90f, isDynamic = true)
        }

        // WELCOME: Flat open palm sweeping smoothly inward in lower/mid chest zone without waving
        if (isOpenPalm && hand.wristAnchorY >= 0.50f && spanX in 0.045f..0.095f && xDirectionChanges == 0 && spanY < 0.04f) {
            return RawSignPrediction("sign_welcome", 0.87f, isDynamic = true)
        }

        // PLEASE: Open palm making circular rubbing motion in mid-lower frame (chest)
        if (isOpenPalm && hand.wristAnchorY > 0.40f && spanX > 0.04f && spanY > 0.04f) {
            return RawSignPrediction("sign_please", 0.87f, isDynamic = true)
        }

        // EAT: Pinched flat-O raised toward mouth area
        if (isPinchedO && (netDy < -0.032f || hand.wristAnchorY < 0.42f)) {
            return RawSignPrediction("sign_eat", 0.88f, isDynamic = true)
        }

        // BATHROOM: Closed fist shaking laterally side-to-side
        if (isClosedFist && !geom.thumbUp && !geom.thumbDown && spanX > 0.055f && spanX > spanY * 1.25f && xDirectionChanges >= 1) {
            return RawSignPrediction("sign_bathroom", 0.88f, isDynamic = true)
        }

        // YES: Closed S-fist nodding vertically
        if (isClosedFist && !geom.thumbUp && !geom.thumbDown && spanY > 0.042f && spanY > spanX * 1.18f) {
            return RawSignPrediction("sign_yes", 0.89f, isDynamic = true)
        }

        // SORRY: Closed fist making circular motion over chest
        if (isClosedFist && !geom.thumbUp && !geom.thumbDown && spanX > 0.04f && spanY > 0.04f && hand.wristAnchorY > 0.40f) {
            return RawSignPrediction("sign_sorry", 0.86f, isDynamic = true)
        }

        // NO: Index + middle tapping thumb repeatedly (pinch close while ring & pinky curled)
        if (!geom.ringExtended && !geom.pinkyExtended && geom.thumbIndexPinch < 0.36f && geom.thumbMiddlePinch < 0.40f) {
            return RawSignPrediction("sign_no", 0.88f, isDynamic = true)
        }

        // COME: Single index finger beckoning vertically
        if (!geom.thumbExtended && geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended && spanY > 0.045f) {
            return RawSignPrediction("sign_come", 0.86f, isDynamic = true)
        }

        return null
    }

    private fun classifyStaticSign(hand: NormalizedHand, geom: HandGeometry): RawSignPrediction? {
        // I LOVE YOU: Thumb, index, and pinky extended; middle & ring curled
        if (geom.thumbExtended && geom.indexExtended && !geom.middleExtended && !geom.ringExtended && geom.pinkyExtended) {
            return RawSignPrediction("sign_love", 0.94f, isDynamic = false)
        }

        // OK / Letter F: Thumb & index form circle, middle/ring/pinky extended
        if (geom.thumbIndexPinch < 0.34f && geom.middleExtended && geom.ringExtended && geom.pinkyExtended) {
            return RawSignPrediction("sign_ok", 0.92f, isDynamic = false)
        }

        // WATER / W: Index, middle, ring extended & spread; thumb and pinky closed
        if (geom.indexExtended && geom.middleExtended && geom.ringExtended && !geom.pinkyExtended && !geom.thumbExtended) {
            return RawSignPrediction("sign_water", 0.90f, isDynamic = false)
        }

        // GOOD: Thumbs-up approval gesture
        if (geom.thumbUp && !geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended) {
            return RawSignPrediction("sign_good", 0.92f, isDynamic = false)
        }

        // BAD: Thumbs-down gesture
        if (geom.thumbDown && !geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended) {
            return RawSignPrediction("sign_bad", 0.91f, isDynamic = false)
        }

        // STOP: All 5 digits extended upright & splayed
        if (geom.thumbExtended && geom.indexExtended && geom.middleExtended && geom.ringExtended && geom.pinkyExtended && geom.fingersUp) {
            return RawSignPrediction("sign_stop", 0.89f, isDynamic = false)
        }

        // Letter B: 4 fingers straight up together, thumb tucked across palm
        if (!geom.thumbExtended && geom.indexExtended && geom.middleExtended && geom.ringExtended && geom.pinkyExtended && geom.indexMiddleSpread < 0.36f) {
            return RawSignPrediction("letter_b", 0.87f, isDynamic = false)
        }

        // Letter K: Thumb, index, and middle extended upright
        if (geom.thumbExtended && geom.indexExtended && geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended && !geom.indexHorizontal) {
            return RawSignPrediction("letter_k", 0.88f, isDynamic = false)
        }

        // PEACE / V / U / H: Index & middle extended, others closed
        if (geom.indexExtended && geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended && !geom.thumbExtended) {
            return when {
                geom.indexHorizontal -> RawSignPrediction("letter_h", 0.88f, isDynamic = false)
                geom.indexMiddleSpread > 0.28f -> RawSignPrediction("sign_peace", 0.90f, isDynamic = false)
                geom.indexMiddleSpread <= 0.17f -> RawSignPrediction("letter_u", 0.87f, isDynamic = false)
                else -> RawSignPrediction("letter_v", 0.86f, isDynamic = false)
            }
        }

        // Letter G (horizontal) vs Letter L (vertical): Thumb and index extended
        if (geom.thumbExtended && geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended) {
            return if (geom.indexHorizontal) {
                RawSignPrediction("letter_g", 0.88f, isDynamic = false)
            } else {
                RawSignPrediction("letter_l", 0.90f, isDynamic = false)
            }
        }

        // ME (index pointing horizontally near chest) vs Letter D (index straight up)
        if (!geom.thumbExtended && geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended) {
            return if (!geom.fingersUp && hand.wristAnchorY > 0.48f) {
                RawSignPrediction("sign_me", 0.87f, isDynamic = false)
            } else {
                RawSignPrediction("letter_d", 0.88f, isDynamic = false)
            }
        }

        // PHONE (Y-hand held up near ear/cheek) vs Letter Y
        if (geom.thumbExtended && !geom.indexExtended && !geom.middleExtended && !geom.ringExtended && geom.pinkyExtended) {
            return if (hand.wristAnchorY < 0.44f) {
                RawSignPrediction("sign_phone", 0.89f, isDynamic = false)
            } else {
                RawSignPrediction("letter_y", 0.90f, isDynamic = false)
            }
        }

        // Letter I: Only pinky extended
        if (!geom.thumbExtended && !geom.indexExtended && !geom.middleExtended && !geom.ringExtended && geom.pinkyExtended) {
            return RawSignPrediction("letter_i", 0.89f, isDynamic = false)
        }

        // Letter O: All fingers curved touching thumb tip
        if (!geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended &&
            geom.thumbIndexPinch < 0.34f && geom.thumbMiddlePinch < 0.42f
        ) {
            return RawSignPrediction("letter_o", 0.86f, isDynamic = false)
        }

        // Letter C: Curved aperture handshape
        if (geom.handCurvedC) {
            return RawSignPrediction("letter_c", 0.85f, isDynamic = false)
        }

        // Letter A (thumb resting alongside fist) vs Letter S (thumb tucked tightly across fist)
        if (!geom.indexExtended && !geom.middleExtended && !geom.ringExtended && !geom.pinkyExtended && !geom.thumbUp && !geom.thumbDown) {
            return if (geom.thumbExtended) {
                RawSignPrediction("letter_a", 0.84f, isDynamic = false)
            } else {
                RawSignPrediction("letter_s", 0.84f, isDynamic = false)
            }
        }

        return null
    }

    private fun dist3D(a: HandPoint3D, b: HandPoint3D): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun dist2D(a: HandPoint3D, b: HandPoint3D): Float = hypot(a.x - b.x, a.y - b.y)

    companion object {
        private const val DYNAMIC_MIN_FRAMES = 4
        private const val DYNAMIC_BUFFER_CAPACITY = 10
        private const val EPS = 1e-4f
    }
}
