package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.data.SignDefinition
import com.example.ui.ActiveSignBanner
import com.example.ui.SignTranslatorContent
import com.example.ui.SignTranslatorUiState
import com.example.ui.VoiceOrbState
import com.example.ui.components.BlurRadiusDpKey
import com.example.ui.copyToClipboard
import com.example.ui.theme.SignVoiceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TranslatorScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val thankYouSign = SignDefinition(
        id = "sign_thank_you",
        gloss = "THANK YOU",
        meaning = "Polite gratitude",
        category = "Greetings & Politeness",
        isDynamic = true,
        isFingerspelling = false,
        spokenPhrase = "Thank you",
        iconAsset = "ic_sign_thank_you"
    )

    @Test
    fun capsulePopupHiddenWhenNullAndRendersWithoutClippingOnCompactScreen() {
        var uiState by mutableStateOf(SignTranslatorUiState(activeSign = null))

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sign_meaning_capsule").assertDoesNotExist()

        uiState = uiState.copy(
            activeSign = ActiveSignBanner(
                sign = thankYouSign,
                confidence = 0.92f,
                detectedAtMs = 1_000L
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sign_meaning_capsule").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sign_capsule_gloss").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sign_capsule_meaning").assertIsDisplayed()

        val capsuleBounds = composeTestRule.onNodeWithTag("sign_meaning_capsule").getUnclippedBoundsInRoot()
        assertTrue("Capsule must fit compact 360dp width without clipping", capsuleBounds.width <= 360.dp)
    }

    @Test
    fun translationBubbleAutoSizesFromTightShortTextToMax300dpAndSupportsCopyAndSwipeClear() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var uiState by mutableStateOf(SignTranslatorUiState(transcript = ""))
        var clearedCount = 0

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false,
                        onTapCopy = { text -> copyToClipboard(context, text) },
                        onSwipeClear = {
                            clearedCount++
                            uiState = uiState.copy(transcript = "")
                        }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("translation_message_bubble").assertDoesNotExist()

        // Short text wraps tightly rather than stretching full width
        uiState = uiState.copy(transcript = "Hi", lastConfidence = 0.91f)
        composeTestRule.waitForIdle()
        val shortBubbleBounds = composeTestRule.onNodeWithTag("translation_message_bubble")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Short text bubble (${shortBubbleBounds.width}) should wrap tightly well under 220dp",
            shortBubbleBounds.width < 220.dp
        )

        // Multi-word phrase expands while honoring max = 300.dp
        val longPhrase = "Thank you very much for helping me find water today"
        uiState = uiState.copy(transcript = longPhrase, lastConfidence = 0.95f)
        composeTestRule.waitForIdle()
        val expandedBounds = composeTestRule.onNodeWithTag("translation_message_bubble")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Expanded bubble must exceed short bubble width", expandedBounds.width > shortBubbleBounds.width)
        assertTrue("Expanded bubble must not exceed 300.dp", expandedBounds.width <= 300.dp)

        // Tap copies to ClipboardManager
        composeTestRule.onNodeWithTag("translation_message_bubble").performClick()
        composeTestRule.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(longPhrase, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Horizontal swipe triggers onClearTranscript
        composeTestRule.onNodeWithTag("translation_message_bubble").performTouchInput {
            swipeRight(startX = left + 20f, endX = right + 260f, durationMillis = 200)
        }
        composeTestRule.waitForIdle()
        assertEquals(1, clearedCount)
        composeTestRule.onNodeWithTag("translation_message_bubble").assertDoesNotExist()
    }

    @Test
    fun aiVoiceOrbSupportsSingleTapReplayDoubleTapMuteAndLongPressCameraSwitch() {
        var replayCount = 0
        var switchCameraCount = 0
        var uiState by mutableStateOf(SignTranslatorUiState(orbState = VoiceOrbState.Listening))

        composeTestRule.setContent {
            SignVoiceTheme {
                SignTranslatorContent(
                    uiState = uiState,
                    hasCameraPermission = true,
                    enableLiveCamera = false,
                    onSingleTapReplay = { replayCount++ },
                    onDoubleTapToggleMute = {
                        val nextState = if (uiState.orbState is VoiceOrbState.Muted) {
                            VoiceOrbState.Listening
                        } else {
                            VoiceOrbState.Muted
                        }
                        uiState = uiState.copy(orbState = nextState)
                    },
                    onToggleCameraFacing = { switchCameraCount++ }
                )
            }
        }

        composeTestRule.waitForIdle()

        // Single tap -> replay (advance past double-tap disambiguation timeout)
        composeTestRule.onNodeWithTag("ai_voice_orb").performTouchInput { click() }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        assertEquals(1, replayCount)

        // Double tap -> mute & TalkBack semantics update
        composeTestRule.onNodeWithTag("ai_voice_orb").performTouchInput { doubleClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ai_voice_orb")
            .assertContentDescriptionContains("muted", ignoreCase = true)

        // Long press -> switch camera
        composeTestRule.onNodeWithTag("ai_voice_orb").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        assertEquals(1, switchCameraCount)
    }

    @Test
    fun focusPeekBackgroundGestureClearsBlurWhileHeldAndRestoresOnRelease() {
        var uiState by mutableStateOf(
            SignTranslatorUiState(isFrontCamera = true, isFocusPeekActive = false)
        )

        composeTestRule.setContent {
            SignVoiceTheme {
                SignTranslatorContent(
                    uiState = uiState,
                    hasCameraPermission = true,
                    enableLiveCamera = false,
                    onFocusPeekChanged = { active ->
                        uiState = uiState.copy(isFocusPeekActive = active)
                    }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 20f))

        // Press and hold past FOCUS_PEEK_HOLD_MS (260ms)
        composeTestRule.onNodeWithTag("camera_backdrop").performTouchInput {
            down(center)
            advanceEventTime(350L)
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 0f))

        // Release -> blur restores to 20.dp
        composeTestRule.onNodeWithTag("camera_backdrop").performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 20f))
    }

    @Test
    fun cameraPermissionDeniedDisplaysFrostedPromptOverlayWithoutCrash() {
        composeTestRule.setContent {
            SignVoiceTheme {
                SignTranslatorContent(
                    uiState = SignTranslatorUiState(),
                    hasCameraPermission = false,
                    permissionRequestedOnce = false,
                    enableLiveCamera = false
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_permission_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_permission_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_backdrop").assertDoesNotExist()
    }
}
