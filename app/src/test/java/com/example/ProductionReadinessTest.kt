package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.SignDictionaryRepository
import com.example.ml.HandLandmarkerEngine
import com.example.ml.HandPoint3D
import com.example.ml.LandmarkNormalizer
import com.example.ml.LiteRtSignClassifier
import com.example.ml.RawSignPrediction
import com.example.security.SecurityIntegrityGuard
import com.example.ui.SignTranslatorContent
import com.example.ui.SignTranslatorUiState
import com.example.ui.theme.SignVoiceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h760dp")
class ProductionReadinessTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun bundledTfliteAssetPassesIntegrityDigestAndForwardPassInference() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dictionary = SignDictionaryRepository.loadFromAssets(context)
        val labels = dictionary.getAll().map { it.id } + LiteRtSignClassifier.BACKGROUND_CLASS_LABEL
        assertEquals(41, labels.size)

        assertTrue(
            "Bundled sign_classifier.tflite must pass SHA-256 integrity check",
            SecurityIntegrityGuard.verifyAssetDigest(
                context = context,
                assetName = LiteRtSignClassifier.DEFAULT_MODEL_ASSET,
                expectedSha256 = LiteRtSignClassifier.BUNDLED_MODEL_SHA256
            )
        )

        val modelBytes = context.assets.open(LiteRtSignClassifier.DEFAULT_MODEL_ASSET).use { it.readBytes() }
        assertTrue(modelBytes.size > 16_000)
        assertEquals("TFL3", String(modelBytes, 4, 4, Charsets.US_ASCII))

        // Extract exact weight buffers from FlatBuffer & execute MLP forward pass directly in JVM
        val buffers = extractFlatBufferPayloads(modelBytes)
        assertEquals("Expected 5 TFLite buffers (0=empty, 1=W1, 2=b1, 3=W2, 4=b2)", 5, buffers.size)
        val w1 = bytesToFloats(buffers[1])
        val b1 = bytesToFloats(buffers[2])
        val w2 = bytesToFloats(buffers[3])
        val b2 = bytesToFloats(buffers[4])
        assertEquals(48 * 126, w1.size)
        assertEquals(48, b1.size)
        assertEquals(41 * 48, w2.size)
        assertEquals(41, b2.size)

        // All-zero background / blank frame must NOT misfire a sign
        val zeroProbs = runMlpForward(FloatArray(126), w1, b1, w2, b2)
        val zeroPrediction = LiteRtSignClassifier.selectBestPrediction(zeroProbs, labels)
        assertNull("Empty/background input must be rejected", zeroPrediction)

        // Thumbs-up canonical hand must classify cleanly as sign_good
        val thumbsUpRaw = MutableList(21) { HandPoint3D(0.5f, 0.5f, 0f) }.apply {
            this[0] = HandPoint3D(0.50f, 0.65f, 0f)
            this[1] = HandPoint3D(0.55f, 0.60f, 0f)
            this[2] = HandPoint3D(0.57f, 0.56f, 0f)
            this[3] = HandPoint3D(0.58f, 0.48f, 0f)
            this[4] = HandPoint3D(0.59f, 0.40f, 0f)
            this[5] = HandPoint3D(0.54f, 0.48f, 0f)
            this[6] = HandPoint3D(0.54f, 0.45f, 0f)
            this[8] = HandPoint3D(0.53f, 0.53f, 0f)
            this[9] = HandPoint3D(0.50f, 0.47f, 0f)
            this[10] = HandPoint3D(0.50f, 0.44f, 0f)
            this[12] = HandPoint3D(0.50f, 0.52f, 0f)
            this[13] = HandPoint3D(0.46f, 0.48f, 0f)
            this[14] = HandPoint3D(0.46f, 0.45f, 0f)
            this[16] = HandPoint3D(0.46f, 0.52f, 0f)
            this[17] = HandPoint3D(0.42f, 0.50f, 0f)
            this[18] = HandPoint3D(0.42f, 0.47f, 0f)
            this[20] = HandPoint3D(0.42f, 0.54f, 0f)
        }
        val goodFeatures = LandmarkNormalizer.normalizeFrame(
            rawHands = listOf(thumbsUpRaw),
            handednessLabels = listOf("Right"),
            isFrontCamera = false,
            timestampMs = 10L
        ).toFeatureVector126()

        val goodProbs = runMlpForward(goodFeatures, w1, b1, w2, b2)
        val goodPrediction = LiteRtSignClassifier.selectBestPrediction(goodProbs, labels)
        assertNotNull(goodPrediction)
        assertEquals("sign_good", goodPrediction?.signId)
        assertTrue((goodPrediction?.confidence ?: 0f) >= 0.70f)
    }

    @Test
    fun liteRtScoreSelectorRejectsLowConfidenceAmbiguousMarginAndBackground() {
        val labels = listOf("sign_water", "sign_good", "_background")

        // Background dominates -> null
        assertNull(
            LiteRtSignClassifier.selectBestPrediction(
                floatArrayOf(0.05f, 0.05f, 0.90f),
                labels
            )
        )

        // Too close to runner-up (margin 0.04 < 0.14) -> null
        assertNull(
            LiteRtSignClassifier.selectBestPrediction(
                floatArrayOf(0.48f, 0.44f, 0.08f),
                labels
            )
        )

        // Sub-threshold confidence (0.62 < 0.68) -> null
        assertNull(
            LiteRtSignClassifier.selectBestPrediction(
                floatArrayOf(0.62f, 0.25f, 0.13f),
                labels
            )
        )

        // Clean high confidence + margin -> valid prediction
        val valid = LiteRtSignClassifier.selectBestPrediction(
            floatArrayOf(0.86f, 0.08f, 0.06f),
            labels
        )
        assertEquals("sign_water", valid?.signId)
        assertEquals(0.86f, valid?.confidence ?: 0f, 1e-4f)
    }

    @Test
    fun ensembleFusionBoostsAgreedStaticPredictionsAndPrefersStrongerDisagreement() {
        val fusedSame = HandLandmarkerEngine.fuseStaticPredictions(
            liteRt = RawSignPrediction("sign_good", 0.89f, isDynamic = false),
            kinematic = RawSignPrediction("sign_good", 0.92f, isDynamic = false)
        )
        assertEquals("sign_good", fusedSame?.signId)
        assertEquals(0.96f, fusedSame?.confidence ?: 0f, 1e-4f)

        val fusedDisagree = HandLandmarkerEngine.fuseStaticPredictions(
            liteRt = RawSignPrediction("letter_v", 0.78f, isDynamic = false),
            kinematic = RawSignPrediction("sign_peace", 0.90f, isDynamic = false)
        )
        assertEquals("sign_peace", fusedDisagree?.signId)
    }

    @Test
    fun pipelineStatusPillSurfacesUnavailableWarningAndDismissesCleanly() {
        var uiState by mutableStateOf(
            SignTranslatorUiState(pipelineWarning = "Hand landmarker missing")
        )

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false,
                        onDismissPipelineWarning = { uiState = uiState.copy(pipelineWarning = null) }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pipeline_status_pill").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pipeline_status_pill").assertDoesNotExist()
    }

    @Test
    fun wideLandscapeDisplaysAdaptiveSideBySideSignStageAndReplySheetWithoutClipping() {
        val uiState = SignTranslatorUiState(isReplySheetOpen = true)

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(800.dp).height(420.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("asl_sign_stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sign_reply_sheet").assertIsDisplayed()
    }

    private fun runMlpForward(
        x: FloatArray,
        w1: FloatArray,
        b1: FloatArray,
        w2: FloatArray,
        b2: FloatArray
    ): FloatArray {
        val h1 = FloatArray(48)
        for (h in 0 until 48) {
            var acc = b1[h]
            val rowOff = h * 126
            for (j in 0 until 126) {
                acc += w1[rowOff + j] * x[j]
            }
            h1[h] = if (acc > 0f) acc else 0f
        }
        val logits = FloatArray(41)
        var maxLogit = -Float.MAX_VALUE
        for (c in 0 until 41) {
            var acc = b2[c]
            val rowOff = c * 48
            for (h in 0 until 48) {
                acc += w2[rowOff + h] * h1[h]
            }
            logits[c] = acc
            if (acc > maxLogit) maxLogit = acc
        }
        val probs = FloatArray(41)
        var sumExp = 0.0
        for (c in 0 until 41) {
            val e = exp((logits[c] - maxLogit).toDouble())
            probs[c] = e.toFloat()
            sumExp += e
        }
        for (c in 0 until 41) {
            probs[c] = (probs[c] / sumExp).toFloat()
        }
        return probs
    }

    private fun bytesToFloats(bytes: ByteArray): FloatArray {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) {
            out[i] = bb.float
        }
        return out
    }

    private fun extractFlatBufferPayloads(raw: ByteArray): List<ByteArray> {
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val rootOffset = bb.getInt(0)
        fun vtableSlot(tablePos: Int, slot: Int): Int {
            val vtPos = tablePos - bb.getInt(tablePos)
            val vlen = bb.getShort(vtPos).toInt() and 0xFFFF
            val entryByteOff = 4 + slot * 2
            if (entryByteOff >= vlen) return 0
            return bb.getShort(vtPos + entryByteOff).toInt() and 0xFFFF
        }
        val buffersSlot = vtableSlot(rootOffset, 4)
        val buffersVec = rootOffset + buffersSlot + bb.getInt(rootOffset + buffersSlot)
        val count = bb.getInt(buffersVec)
        val out = ArrayList<ByteArray>(count)
        for (i in 0 until count) {
            val elemOffPos = buffersVec + 4 + i * 4
            val bufTable = elemOffPos + bb.getInt(elemOffPos)
            val dataSlot = vtableSlot(bufTable, 0)
            if (dataSlot == 0) {
                out.add(ByteArray(0))
            } else {
                val dataVec = bufTable + dataSlot + bb.getInt(bufTable + dataSlot)
                val len = bb.getInt(dataVec)
                val copy = ByteArray(len)
                System.arraycopy(raw, dataVec + 4, copy, 0, len)
                out.add(copy)
            }
        }
        return out
    }
}
