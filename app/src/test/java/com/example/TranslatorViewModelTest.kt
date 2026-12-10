package com.example

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.example.audio.SpeechInputController
import com.example.audio.VoiceSpeaker
import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository
import com.example.data.local.InMemoryMessageInboxStore
import com.example.ml.HandPoint3D
import com.example.ml.NormalizedHand
import com.example.ml.NormalizedHandFrame
import com.example.ml.PhraseAssembler
import com.example.ml.RawSignPrediction
import com.example.ml.SignRecognitionEngine
import com.example.ml.SignTranscriptToken
import com.example.ml.TemporalStabilityFilter
import com.example.ui.FlashMode
import com.example.ui.SignTranslatorViewModel
import com.example.ui.components.AutoFlashEvaluator
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranslatorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val testDictionary = SignDictionaryRepository(
        listOf(
            SignDefinition("letter_h", "H", "Fingerspelled letter", "Fingerspelling", false, true, "H", "ic_sign_default"),
            SignDefinition("letter_i", "I", "Fingerspelled letter", "Fingerspelling", false, true, "I", "ic_sign_default"),
            SignDefinition("sign_thank_you", "THANK YOU", "Polite gratitude", "Greetings", true, false, "THANK YOU", "ic_sign_thank_you"),
            SignDefinition("sign_help", "HELP", "Urgent assistance", "Essentials", true, false, "HELP", "ic_sign_help")
        )
    )

    private lateinit var mockApplication: Application
    private lateinit var mockSpeaker: VoiceSpeaker
    private lateinit var mockSpeechInput: SpeechInputController
    private lateinit var mockEngine: SignRecognitionEngine

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockApplication = mockk(relaxed = true)
        mockSpeaker = mockk(relaxed = true) {
            every { isMuted } returns MutableStateFlow(false)
            every { isSpeaking } returns MutableStateFlow(false)
            every { isReady } returns MutableStateFlow(true)
            every { toggleMute() } returns true
        }
        mockSpeechInput = mockk(relaxed = true) {
            every { isListening } returns MutableStateFlow(false)
            every { partialTranscript } returns MutableStateFlow("")
        }
        mockEngine = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun runWithViewModel(
        clockProvider: () -> Long,
        inboxStore: InMemoryMessageInboxStore = InMemoryMessageInboxStore(),
        block: suspend (SignTranslatorViewModel) -> Unit
    ) {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SignTranslatorViewModel(
                    application = mockApplication,
                    dictionary = testDictionary,
                    speaker = mockSpeaker,
                    speechInput = mockSpeechInput,
                    stabilityFilter = TemporalStabilityFilter(
                        confidenceThreshold = 0.82f,
                        staticFramesRequired = 6,
                        dynamicWindowFrames = 18,
                        dynamicConsensusRatio = 0.65f,
                        cooldownMs = 2_000L
                    ),
                    phraseAssembler = PhraseAssembler(punctuationPauseMs = 3_500L),
                    clockMs = clockProvider,
                    recognitionEngineProvider = { _, _ -> mockEngine },
                    inboxStore = inboxStore,
                    wallClockMs = clockProvider
                ) as T
            }
        }
        val viewModel = ViewModelProvider(store, factory)[SignTranslatorViewModel::class.java]
        try {
            block(viewModel)
        } finally {
            store.clear()
        }
    }

    private fun dummyHandFrame(timestampMs: Long): NormalizedHandFrame {
        val dummyHand = NormalizedHand(
            landmarks = List(21) { HandPoint3D(0f, 0f, 0f) },
            wristAnchorX = 0.5f,
            wristAnchorY = 0.5f,
            palmScale = 0.2f
        )
        return NormalizedHandFrame(
            hands = listOf(dummyHand),
            timestampMs = timestampMs,
            isFrontCamera = true
        )
    }

    private fun emitStaticSign(viewModel: SignTranslatorViewModel, signId: String, commitTimeMs: Long) {
        for (i in 5 downTo 0) {
            val t = commitTimeMs - i * 33L
            viewModel.handleRecognizedFrame(
                dummyHandFrame(t),
                RawSignPrediction(signId = signId, confidence = 0.92f, isDynamic = false)
            )
        }
    }

    @Test
    fun fingerspellingConcatenatesWithoutSpacesAndWholeWordsAppendWithSpaces() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            viewModel.uiState
                .map { it.transcript }
                .distinctUntilChanged()
                .test {
                    assertEquals("", awaitItem())

                    // Fingerspell H + I -> "HI"
                    emitStaticSign(viewModel, "letter_h", 200L)
                    assertEquals("H", awaitItem())

                    emitStaticSign(viewModel, "letter_i", 500L)
                    assertEquals("HI", awaitItem())

                    // Whole-word THANK YOU + HELP append with spaces
                    emitStaticSign(viewModel, "sign_thank_you", 800L)
                    assertEquals("HI thank you", awaitItem())

                    emitStaticSign(viewModel, "sign_help", 1_100L)
                    assertEquals("HI thank you help", awaitItem())

                    verify(exactly = 1) { mockSpeaker.speakDetectedSign("H") }
                    verify(exactly = 1) { mockSpeaker.speakDetectedSign("I") }
                    verify(exactly = 1) { mockSpeaker.speakDetectedSign("THANK YOU") }
                    verify(exactly = 1) { mockSpeaker.speakDetectedSign("HELP") }

                    cancelAndIgnoreRemainingEvents()
                }
        }
    }

    @Test
    fun topCapsuleAutoDismissesAfter2500msWhilePreservingBottomTranscript() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            // Align virtual clock with the 250ms ticker boundary
            advanceTimeBy(250L)
            runCurrent()
            emitStaticSign(viewModel, "sign_help", commitTimeMs = testScheduler.currentTime)
            runCurrent()

            val activeState = viewModel.uiState.value
            assertNotNull(activeState.activeSign)
            assertEquals("HELP", activeState.activeSign?.sign?.gloss)
            assertEquals("HELP", activeState.transcript)

            // Advance virtual test clock by 2500ms so the inactivity ticker auto-dismisses capsule
            advanceTimeBy(2_500L)
            runCurrent()

            val dismissedState = viewModel.uiState.value
            assertNull("Top capsule must auto-dismiss after 2.5s", dismissedState.activeSign)
            assertEquals("Bottom transcript must remain preserved", "HELP", dismissedState.transcript)
        }
    }

    @Test
    fun clearTranscriptResetsTextActiveBannerAndPhraseSpacingState() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            emitStaticSign(viewModel, "letter_h", 200L)
            runCurrent()
            assertEquals("H", viewModel.uiState.value.transcript)

            viewModel.clearTranscript("Cleared")
            runCurrent()

            assertEquals("", viewModel.uiState.value.transcript)
            assertNull(viewModel.uiState.value.activeSign)
            verify { mockSpeaker.stop() }

            // Next word starts cleanly as a new sentence with no leftover spacing
            emitStaticSign(viewModel, "sign_help", 500L)
            runCurrent()
            assertEquals("HELP", viewModel.uiState.value.transcript)
        }
    }

    @Test
    fun replyTextConvertsToSignTranscriptTokensAndGlossSummary() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            viewModel.openReplySheet()
            viewModel.submitReplyText("Thank you Amy")
            runCurrent()

            val state = viewModel.uiState.value
            assertTrue(state.isReplySheetOpen)
            assertEquals("Thank you Amy", state.replySourceText)
            assertEquals("THANK YOU  •  A-M-Y", state.replyGlossSummary)
            assertEquals(2, state.replyTokens.size)
            assertTrue(state.replyTokens[0] is SignTranscriptToken.WordSign)
            assertTrue(state.replyTokens[1] is SignTranscriptToken.FingerspelledWord)

            viewModel.clearReplyTranscript()
            runCurrent()
            assertEquals("", viewModel.uiState.value.replySourceText)
            assertTrue(viewModel.uiState.value.replyTokens.isEmpty())
        }
    }

    @Test
    fun replySheetPausesMlAnalysisAndStopsSpeakerThenResumesOnClose() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            viewModel.openReplySheet()
            runCurrent()

            verify { mockSpeaker.stop() }
            verify { mockEngine.isAnalysisPaused = true }

            viewModel.closeReplySheet()
            runCurrent()

            verify { mockSpeechInput.stopListening() }
            verify { mockEngine.isAnalysisPaused = false }
        }
    }

    @Test
    fun initializesHandLandmarkerAtStartupAndTracksTwoHandsAndCandidateProgress() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            verify(exactly = 1) { mockEngine.startAsync() }

            val twoHandFrame = NormalizedHandFrame(
                hands = listOf(
                    dummyHandFrame(100L).hands.first(),
                    dummyHandFrame(100L).hands.first()
                ),
                timestampMs = 100L,
                isFrontCamera = true
            )

            // Two hands detected before a gesture locks in
            viewModel.handleRecognizedFrame(twoHandFrame, null)
            runCurrent()
            assertEquals(2, viewModel.uiState.value.handsDetectedCount)
            assertNull(viewModel.uiState.value.candidateSign)
            assertEquals(0f, viewModel.uiState.value.lockInProgress, 1e-4f)

            // Candidate HELP sign starts locking in across frames
            viewModel.handleRecognizedFrame(
                twoHandFrame.copy(timestampMs = 140L),
                RawSignPrediction(signId = "sign_help", confidence = 0.91f, isDynamic = false)
            )
            runCurrent()
            assertEquals(2, viewModel.uiState.value.handsDetectedCount)
            assertEquals("HELP", viewModel.uiState.value.candidateSign?.gloss)
            assertTrue(viewModel.uiState.value.lockInProgress > 0f)

            // Hands leave frame -> tracking state clears cleanly
            val emptyFrame = NormalizedHandFrame(
                hands = emptyList(),
                timestampMs = 200L,
                isFrontCamera = true
            )
            viewModel.handleRecognizedFrame(emptyFrame, null)
            viewModel.handleRecognizedFrame(emptyFrame.copy(timestampMs = 240L), null)
            runCurrent()
            assertEquals(0, viewModel.uiState.value.handsDetectedCount)
            assertNull(viewModel.uiState.value.candidateSign)
            assertEquals(0f, viewModel.uiState.value.lockInProgress, 1e-4f)
        }
    }

    @Test
    fun recordToggleCapturesOnAndAnalyzesSpeaksAndSavesToInboxOnOff() = runTest(testDispatcher) {
        val fakeInbox = InMemoryMessageInboxStore()
        runWithViewModel(clockProvider = { testScheduler.currentTime }, inboxStore = fakeInbox) { viewModel ->
            // Turn Record ON -> clears buffer & begins counting elapsed seconds
            viewModel.onToggleRecord()
            runCurrent()
            assertTrue(viewModel.uiState.value.isRecording)
            assertEquals(0, viewModel.uiState.value.elapsedSeconds)

            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(1, viewModel.uiState.value.elapsedSeconds)

            // Capture signs while recording ON -> buffered without premature TTS or inbox save
            emitStaticSign(viewModel, "sign_thank_you", 1_200L)
            emitStaticSign(viewModel, "sign_help", 1_600L)
            runCurrent()

            assertEquals(2, viewModel.uiState.value.capturedSignCount)
            assertTrue(viewModel.uiState.value.inboxMessages.isEmpty())
            verify(exactly = 0) { mockSpeaker.replayImmediately(any()) }

            // Turn Record OFF -> stops immediately, analyzes sequence, writes bubble, speaks & saves to inbox
            viewModel.onToggleRecord()
            runCurrent()

            val afterStop = viewModel.uiState.value
            assertEquals(false, afterStop.isRecording)
            assertEquals(0, afterStop.capturedSignCount)
            assertEquals("Thank you for your help.", afterStop.transcript)
            verify(exactly = 1) { mockSpeaker.replayImmediately("Thank you for your help.") }

            assertEquals(1, afterStop.inboxMessages.size)
            assertEquals("Thank you for your help.", afterStop.inboxMessages.first().text)
            assertEquals("THANK YOU • HELP", afterStop.inboxMessages.first().glossSequence)
        }
    }

    @Test
    fun holdToRecordStartAndStopAreIdempotentWithoutResettingMidHold() = runTest(testDispatcher) {
        val fakeInbox = InMemoryMessageInboxStore()
        runWithViewModel(clockProvider = { testScheduler.currentTime }, inboxStore = fakeInbox) { viewModel ->
            // Releasing when not holding is a safe no-op
            viewModel.stopRecording()
            runCurrent()
            assertEquals(false, viewModel.uiState.value.isRecording)
            assertEquals("", viewModel.uiState.value.transcript)

            // Press and hold starts recording
            viewModel.startRecording()
            runCurrent()
            emitStaticSign(viewModel, "sign_help", 300L)
            runCurrent()
            assertEquals(1, viewModel.uiState.value.capturedSignCount)

            // Duplicate start calls while held must not clear captured events
            viewModel.startRecording()
            runCurrent()
            assertEquals(1, viewModel.uiState.value.capturedSignCount)

            // Release stops, analyzes, and persists
            viewModel.stopRecording()
            runCurrent()
            assertEquals(false, viewModel.uiState.value.isRecording)
            assertEquals("I need help.", viewModel.uiState.value.transcript)
            assertEquals(1, viewModel.uiState.value.inboxMessages.size)
        }
    }

    @Test
    fun setLifecycleActive_pausesRecognitionClearsTransientStateAndResumes() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            viewModel.startRecording()
            runCurrent()
            assertTrue(viewModel.uiState.value.isRecording)

            viewModel.setLifecycleActive(false)
            runCurrent()

            verify { mockEngine.isLifecyclePaused = true }
            verify { mockEngine.resetMotionState() }
            verify { mockSpeaker.stop() }
            assertEquals(false, viewModel.uiState.value.isLifecycleActive)
            assertEquals(false, viewModel.uiState.value.isRecording)
            assertEquals(0, viewModel.uiState.value.handsDetectedCount)
            assertNull(viewModel.uiState.value.candidateSign)

            viewModel.setLifecycleActive(true)
            runCurrent()
            assertTrue(viewModel.uiState.value.isLifecycleActive)
            verify { mockEngine.isLifecyclePaused = false }
        }
    }

    @Test
    fun longFingerspelledWordPlaysEveryLetterAndResumesFromPausedLetter() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            viewModel.openReplySheet()
            viewModel.submitReplyText("Hippopotamus")
            runCurrent()

            val initial = viewModel.uiState.value
            assertEquals(1, initial.replyTokens.size)
            val wordToken = initial.replyTokens.first() as SignTranscriptToken.FingerspelledWord
            assertEquals("HIPPOPOTAMUS", wordToken.word)
            assertEquals(12, wordToken.letters.size)
            assertEquals(0, initial.activePlaybackStep)
            assertEquals(0, initial.activePlaybackLetter)

            // Play starts cleanly even for a single long fingerspelled word
            viewModel.toggleReplyPlayback()
            runCurrent()
            assertTrue(viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(0, viewModel.uiState.value.activePlaybackLetter)

            // Advance across 5 letters (5 * 520ms) -> sits at index 5 ('P') without resetting halfway
            advanceTimeBy(5L * 520L)
            runCurrent()
            assertTrue(viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(0, viewModel.uiState.value.activePlaybackStep)
            assertEquals(5, viewModel.uiState.value.activePlaybackLetter)

            // Pause halfway -> keeps exact paused letter index (5)
            viewModel.toggleReplyPlayback()
            runCurrent()
            assertEquals(false, viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(0, viewModel.uiState.value.activePlaybackStep)
            assertEquals(5, viewModel.uiState.value.activePlaybackLetter)

            // Resume -> continues from letter 5 through final letter 11 ('S')
            viewModel.toggleReplyPlayback()
            runCurrent()
            assertTrue(viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(5, viewModel.uiState.value.activePlaybackLetter)

            advanceTimeBy(6L * 520L)
            runCurrent()
            assertTrue(viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(11, viewModel.uiState.value.activePlaybackLetter)

            // Final letter finishes -> resets cleanly to (0, 0)
            advanceTimeBy(520L)
            runCurrent()
            assertEquals(false, viewModel.uiState.value.isPlayingReplySequence)
            assertEquals(0, viewModel.uiState.value.activePlaybackStep)
            assertEquals(0, viewModel.uiState.value.activePlaybackLetter)

            // Selecting a letter chip jumps directly to that letter
            viewModel.selectPlaybackLetter(0, 7)
            runCurrent()
            assertEquals(0, viewModel.uiState.value.activePlaybackStep)
            assertEquals(7, viewModel.uiState.value.activePlaybackLetter)
        }
    }

    @Test
    fun cycleFlashModeCyclesOffOnAutoOffAndResetsWhenFlashUnavailable() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { viewModel ->
            // Unavailable camera shows helpful toast and stays OFF
            assertEquals(FlashMode.OFF, viewModel.uiState.value.flashMode)
            viewModel.cycleFlashMode("Flash off", "Flash on", "Flash auto", "Flash unavailable")
            runCurrent()
            assertEquals(FlashMode.OFF, viewModel.uiState.value.flashMode)
            assertEquals("Flash unavailable", viewModel.uiState.value.ephemeralToast)

            // When camera reports flash hardware, cycles OFF -> ON -> AUTO -> OFF
            viewModel.setHasFlashUnit(true)
            viewModel.cycleFlashMode("Flash off", "Flash on", "Flash auto", "Flash unavailable")
            runCurrent()
            assertEquals(FlashMode.ON, viewModel.uiState.value.flashMode)
            assertEquals("Flash on", viewModel.uiState.value.ephemeralToast)

            viewModel.cycleFlashMode("Flash off", "Flash on", "Flash auto", "Flash unavailable")
            runCurrent()
            assertEquals(FlashMode.AUTO, viewModel.uiState.value.flashMode)
            assertEquals("Flash auto", viewModel.uiState.value.ephemeralToast)

            viewModel.cycleFlashMode("Flash off", "Flash on", "Flash auto", "Flash unavailable")
            runCurrent()
            assertEquals(FlashMode.OFF, viewModel.uiState.value.flashMode)
            assertEquals("Flash off", viewModel.uiState.value.ephemeralToast)

            // Switching to a camera without flash turns active mode safely back to OFF
            viewModel.cycleFlashMode("Flash off", "Flash on", "Flash auto", "Flash unavailable")
            runCurrent()
            assertEquals(FlashMode.ON, viewModel.uiState.value.flashMode)
            viewModel.setHasFlashUnit(false)
            runCurrent()
            assertEquals(false, viewModel.uiState.value.hasFlashUnit)
            assertEquals(FlashMode.OFF, viewModel.uiState.value.flashMode)
        }
    }

    @Test
    fun autoFlashEvaluatorUsesHysteresisAndCooldownToPreventFlicker() {
        val evaluator = AutoFlashEvaluator(
            darkThreshold = 55f,
            brightThreshold = 155f,
            sampleIntervalMs = 400L,
            minSwitchIntervalMs = 2_000L
        )

        // Bright room stays OFF
        assertTrue(evaluator.shouldEvaluate(1_000L))
        assertEquals(false, evaluator.updateFromLuma(180f, 1_000L))

        // Mid-brightness stays OFF (above dark threshold)
        assertEquals(false, evaluator.shouldEvaluate(1_200L))
        assertTrue(evaluator.shouldEvaluate(1_450L))
        assertEquals(false, evaluator.updateFromLuma(80f, 1_450L))

        // Dark scene flips torch ON
        assertEquals(true, evaluator.updateFromLuma(40f, 1_900L))

        // Immediate bright bounce from torch within cooldown stays ON
        assertEquals(true, evaluator.updateFromLuma(170f, 2_400L))

        // Sustained bright scene after cooldown flips torch OFF
        assertEquals(false, evaluator.updateFromLuma(170f, 4_000L))
    }

    @Test
    fun inboxPaginationLoadsNextPageAndUpdatesHasMoreFlag() = runTest(testDispatcher) {
        val fakeInbox = InMemoryMessageInboxStore()
        for (i in 1..30) {
            fakeInbox.saveCapturedMessage(
                text = "Message $i",
                glossSequence = "HELLO",
                confidence = 0.92f,
                signCount = 1,
                timestampMs = i * 1_000L
            )
        }

        runWithViewModel(clockProvider = { testScheduler.currentTime }, inboxStore = fakeInbox) { viewModel ->
            runCurrent()
            val firstPage = viewModel.uiState.value
            assertEquals(25, firstPage.inboxMessages.size)
            assertTrue(firstPage.hasMoreInboxMessages)

            viewModel.loadMoreInboxMessages()
            runCurrent()
            val secondPage = viewModel.uiState.value
            assertEquals(30, secondPage.inboxMessages.size)
            assertEquals(false, secondPage.hasMoreInboxMessages)
        }
    }
}
