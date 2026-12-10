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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.data.SignDefinition
import com.example.ui.ActiveSignBanner
import com.example.ui.FlashMode
import com.example.ui.SignTranslatorContent
import com.example.ui.SignTranslatorUiState
import com.example.ui.VoiceOrbState
import com.example.ui.components.BlurRadiusDpKey
import com.example.ui.components.CreatorCreditSection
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
@Config(sdk = [36], qualifiers = "w360dp-h760dp")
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
    fun centerOrbActsAsSoleHoldToRecordButtonWithNoExtraButtons() {
        var startCount = 0
        var stopCount = 0
        var uiState by mutableStateOf(SignTranslatorUiState(orbState = VoiceOrbState.Listening))

        composeTestRule.setContent {
            SignVoiceTheme {
                SignTranslatorContent(
                    uiState = uiState,
                    hasCameraPermission = true,
                    enableLiveCamera = false,
                    onStartRecord = {
                        startCount++
                        uiState = uiState.copy(isRecording = true)
                    },
                    onStopRecord = {
                        stopCount++
                        uiState = uiState.copy(isRecording = false)
                    }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ai_voice_orb").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_toggle_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("inbox_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("reply_in_sign_pill").assertDoesNotExist()

        // Press and hold starts recording; releasing stops recording
        composeTestRule.onNodeWithTag("ai_voice_orb").performTouchInput { down(center) }
        composeTestRule.waitForIdle()
        assertEquals(1, startCount)
        assertEquals(0, stopCount)
        composeTestRule.onNodeWithTag("recording_status_pill").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ai_voice_orb").assert(
            SemanticsMatcher("ContentDescription contains Recording") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.any { it.contains("Recording", ignoreCase = true) } == true
            }
        )

        composeTestRule.onNodeWithTag("ai_voice_orb").performTouchInput { up() }
        composeTestRule.waitForIdle()
        assertEquals(1, stopCount)
        composeTestRule.onNodeWithTag("recording_status_pill").assertDoesNotExist()
    }

    @Test
    fun frontCameraIsClearByDefaultAndFocusPeekClearsOptionalPrivacyBlur() {
        var uiState by mutableStateOf(
            SignTranslatorUiState(isFrontCamera = true, isFocusPeekActive = false)
        )
        var frostedEnabled by mutableStateOf(false)

        composeTestRule.setContent {
            SignVoiceTheme {
                SignTranslatorContent(
                    uiState = uiState,
                    hasCameraPermission = true,
                    enableLiveCamera = false,
                    frostedPrivacyBlur = frostedEnabled,
                    onFocusPeekChanged = { active ->
                        uiState = uiState.copy(isFocusPeekActive = active)
                    }
                )
            }
        }

        // Default Front camera renders sharp (0.dp blur)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 0f))

        // When frosted privacy blur is active, press-and-hold clears blur to 0.dp and release restores 20.dp
        frostedEnabled = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 20f))

        composeTestRule.onNodeWithTag("camera_backdrop").performTouchInput {
            down(center)
            advanceEventTime(350L)
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 0f))

        composeTestRule.onNodeWithTag("camera_backdrop").performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("camera_backdrop")
            .assert(SemanticsMatcher.expectValue(BlurRadiusDpKey, 20f))
    }

    @Test
    fun swipeLeftOpensToSignSheetAndSwipeRightOpensInboxSheet() {
        var uiState by mutableStateOf(SignTranslatorUiState())

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false,
                        onOpenReplySheet = { uiState = uiState.copy(isReplySheetOpen = true) },
                        onCloseReplySheet = { uiState = uiState.copy(isReplySheetOpen = false) },
                        onOpenInbox = { uiState = uiState.copy(isInboxOpen = true) },
                        onCloseInbox = { uiState = uiState.copy(isInboxOpen = false) },
                        onReplyInputChange = { uiState = uiState.copy(replyInputText = it) },
                        onSubmitReplyText = { text ->
                            uiState = uiState.copy(
                                replySourceText = text,
                                replyGlossSummary = "THANK YOU  •  A-M-Y",
                                replyTokens = listOf(
                                    com.example.ml.SignTranscriptToken.WordSign(thankYouSign, "thank you"),
                                    com.example.ml.SignTranscriptToken.FingerspelledWord(
                                        word = "AMY",
                                        letters = listOf(
                                            SignDefinition("letter_a", "A", "Letter", "Fingerspelling", false, true, "A", "ic_sign_default"),
                                            SignDefinition("letter_m", "M", "Letter", "Fingerspelling", false, true, "M", "ic_sign_default"),
                                            SignDefinition("letter_y", "Y", "Letter", "Fingerspelling", false, true, "Y", "ic_sign_default")
                                        )
                                    )
                                )
                            )
                        }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // Swipe left opens "To Sign"
        composeTestRule.onNodeWithTag("sign_translator_root").performTouchInput {
            swipeLeft(startX = right - 30f, endX = left + 30f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("asl_sign_stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sign_reply_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reply_text_input").performClick()
        uiState = uiState.copy(replyInputText = "Thank you Amy")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reply_send_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("asl_sign_stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reply_sign_transcript_box").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sign_card_sign_thank_you").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fingerspelled_card_AMY").assertIsDisplayed()

        // Close To Sign and swipe right to open Inbox
        uiState = uiState.copy(isReplySheetOpen = false)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sign_translator_root").performTouchInput {
            swipeRight(startX = left + 30f, endX = right - 30f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("inbox_sheet").assertIsDisplayed()
    }

    @Test
    fun longFingerspelledWordDisplaysPlayButtonAndAutoScrollingLetters() {
        val longLetters = "HIPPOPOTAMUS".map { ch ->
            SignDefinition(
                id = "letter_${ch.lowercaseChar()}",
                gloss = ch.toString(),
                meaning = "Fingerspelled letter",
                category = "Fingerspelling",
                isDynamic = false,
                isFingerspelling = true,
                spokenPhrase = ch.toString(),
                iconAsset = "ic_sign_default"
            )
        }
        var uiState by mutableStateOf(
            SignTranslatorUiState(
                isReplySheetOpen = true,
                replySourceText = "Hippopotamus",
                replyGlossSummary = "H-I-P-P-O-P-O-T-A-M-U-S",
                replyTokens = listOf(
                    com.example.ml.SignTranscriptToken.FingerspelledWord(
                        word = "HIPPOPOTAMUS",
                        letters = longLetters
                    )
                ),
                activePlaybackStep = 0,
                activePlaybackLetter = 0,
                isPlayingReplySequence = true
            )
        )

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false,
                        onSelectReplyLetter = { step, letter ->
                            uiState = uiState.copy(
                                activePlaybackStep = step,
                                activePlaybackLetter = letter,
                                isPlayingReplySequence = false
                            )
                        }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reply_play_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("asl_sign_stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_letter_chips_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fingerspelled_card_HIPPOPOTAMUS").assertIsDisplayed()

        // Advancing toward the end of the long word auto-scrolls later letter chips into view
        uiState = uiState.copy(activePlaybackLetter = 10)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stage_fingerspell_label").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_letter_chip_10").assertIsDisplayed()
    }

    @Test
    fun creatorCreditSectionDisplaysOnlyInInboxSheetAtBottomWithOptionalGithubLink() {
        var openedUrl: String? = null
        var uiState by mutableStateOf(SignTranslatorUiState(isInboxOpen = false))
        var showStandaloneGithubCredit by mutableStateOf(false)

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    if (showStandaloneGithubCredit) {
                        CreatorCreditSection(
                            versionName = "1.0",
                            githubUrl = "https://github.com/example/signwave",
                            onOpenUrl = { openedUrl = it }
                        )
                    } else {
                        SignTranslatorContent(
                            uiState = uiState,
                            hasCameraPermission = true,
                            enableLiveCamera = false
                        )
                    }
                }
            }
        }

        // Main camera viewfinder remains clean without the credit card
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("creator_credit_section").assertDoesNotExist()

        // Displayed cleanly at the bottom inside the Inbox sheet
        uiState = uiState.copy(isInboxOpen = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("inbox_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("creator_credit_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("creator_app_version_text")
            .assertTextContains("Sign Language Translator")
        composeTestRule.onNodeWithTag("creator_version_pill")
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("creator_name_text")
            .assertTextContains("Created by Shubh Vishwakarma")
        composeTestRule.onNodeWithTag("creator_subtitle_text")
            .assertTextContains("Built for real-time sign language translation", substring = true)
        composeTestRule.onNodeWithTag("creator_github_chip").assertDoesNotExist()

        // Verify optional configured GitHub URL renders chip and opens safely on tap
        showStandaloneGithubCredit = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("creator_github_chip").assertIsDisplayed().performClick()
        assertEquals("https://github.com/example/signwave", openedUrl)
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

    @Test
    fun flashModeTogglePillCyclesOffOnAutoStates() {
        var uiState by mutableStateOf(
            SignTranslatorUiState(
                isFrontCamera = false,
                hasFlashUnit = true,
                flashMode = FlashMode.OFF
            )
        )

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = uiState,
                        hasCameraPermission = true,
                        enableLiveCamera = false,
                        onCycleFlashMode = {
                            val next = when (uiState.flashMode) {
                                FlashMode.OFF -> FlashMode.ON
                                FlashMode.ON -> FlashMode.AUTO
                                FlashMode.AUTO -> FlashMode.OFF
                            }
                            uiState = uiState.copy(flashMode = next)
                        }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("flash_mode_toggle_pill")
            .assertIsDisplayed()
            .assertTextContains("Off")
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("flash_mode_toggle_pill")
            .assertTextContains("On")
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("flash_mode_toggle_pill")
            .assertTextContains("Auto")
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("flash_mode_toggle_pill")
            .assertTextContains("Off")
    }
}
