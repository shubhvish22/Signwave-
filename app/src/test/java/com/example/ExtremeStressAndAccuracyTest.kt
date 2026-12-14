package com.example

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.audio.SignVoiceSpeaker
import com.example.audio.SpeechInputController
import com.example.audio.TtsEngine
import com.example.audio.VoiceSpeaker
import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository
import com.example.data.local.InMemoryMessageInboxStore
import com.example.ml.CapturedSignEvent
import com.example.ml.HandPoint3D
import com.example.ml.LandmarkNormalizer
import com.example.ml.NormalizedHand
import com.example.ml.NormalizedHandFrame
import com.example.ml.PhraseAssembler
import com.example.ml.RawSignPrediction
import com.example.ml.SignLanguageTranslator
import com.example.ml.SignRecognitionEngine
import com.example.ml.SignSessionAnalyzer
import com.example.ml.TemporalStabilityFilter
import com.example.ui.FlashMode
import com.example.ui.SignTranslatorViewModel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class ExtremeStressAndAccuracyTest {

    private val testDispatcher = StandardTestDispatcher()

    private val stressDictionary = SignDictionaryRepository(
        listOf(
            SignDefinition("sign_hello", "HELLO", "Warm greeting", "Greetings", true, false, "Hello", "ic_sign_hello"),
            SignDefinition("sign_thank_you", "THANK YOU", "Polite gratitude", "Greetings", true, false, "Thank you", "ic_sign_thank_you"),
            SignDefinition("sign_help", "HELP", "Urgent assistance", "Essentials", true, false, "Help", "ic_sign_help"),
            SignDefinition("sign_water", "WATER", "Requesting drink", "Essentials", false, false, "Water", "ic_sign_water"),
            SignDefinition("letter_a", "A", "Letter", "Fingerspelling", false, true, "A", "ic_sign_default"),
            SignDefinition("letter_m", "M", "Letter", "Fingerspelling", false, true, "M", "ic_sign_default"),
            SignDefinition("letter_y", "Y", "Letter", "Fingerspelling", false, true, "Y", "ic_sign_default")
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
        speaker: VoiceSpeaker = mockSpeaker,
        inboxStore: InMemoryMessageInboxStore = InMemoryMessageInboxStore(),
        filter: TemporalStabilityFilter = TemporalStabilityFilter(
            confidenceThreshold = 0.82f,
            staticFramesRequired = 6,
            dynamicWindowFrames = 18,
            dynamicConsensusRatio = 0.65f,
            cooldownMs = 2_000L
        ),
        block: suspend (SignTranslatorViewModel) -> Unit
    ) {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SignTranslatorViewModel(
                    application = mockApplication,
                    dictionary = stressDictionary,
                    speaker = speaker,
                    speechInput = mockSpeechInput,
                    stabilityFilter = filter,
                    phraseAssembler = PhraseAssembler(punctuationPauseMs = 3_500L),
                    clockMs = clockProvider,
                    recognitionEngineProvider = { _, _ -> mockEngine },
                    inboxStore = inboxStore,
                    wallClockMs = clockProvider
                ) as T
            }
        }
        val vm = ViewModelProvider(store, factory)[SignTranslatorViewModel::class.java]
        try {
            block(vm)
        } finally {
            store.clear()
        }
    }

    private fun dummyFrame(timestampMs: Long, handCount: Int = 1): NormalizedHandFrame {
        val hand = NormalizedHand(
            landmarks = List(21) { idx -> HandPoint3D(idx * 0.01f, idx * 0.01f, 0f) },
            wristAnchorX = 0.5f,
            wristAnchorY = 0.5f,
            palmScale = 0.25f
        )
        return NormalizedHandFrame(
            hands = List(handCount) { hand },
            timestampMs = timestampMs,
            isFrontCamera = true
        )
    }

    private fun emitConsecutiveStatic(
        viewModel: SignTranslatorViewModel,
        signId: String,
        frames: Int,
        startTimeMs: Long,
        confidence: Float = 0.92f
    ) {
        for (i in 0 until frames) {
            viewModel.handleRecognizedFrame(
                dummyFrame(startTimeMs + i * 33L),
                RawSignPrediction(signId = signId, confidence = confidence, isDynamic = false)
            )
        }
    }

    @Test
    fun rapidFiftyRecordOnOffToggleBurstLeavesZeroStaleEventsAndZeroDuplicateTts() = runTest(testDispatcher) {
        val fakeInbox = InMemoryMessageInboxStore()
        var wallTime = 1_000L

        runWithViewModel(clockProvider = { wallTime }, inboxStore = fakeInbox) { vm ->
            // Flood 50 rapid ON/OFF toggles: odd empty toggles, interleaved partial frames, and valid captures
            for (cycle in 1..50) {
                vm.onToggleRecord()
                runCurrent()
                assertTrue("Cycle $cycle must enter recording", vm.uiState.value.isRecording)

                if (cycle % 5 == 0) {
                    // Valid full capture on every 5th cycle -> only 10 valid captures total
                    emitConsecutiveStatic(vm, "sign_water", frames = 6, startTimeMs = wallTime)
                    wallTime += 250L
                    runCurrent()
                    assertEquals(1, vm.uiState.value.capturedSignCount)
                } else {
                    // Sub-threshold noisy spikes (2 frames) must NOT leak across sessions
                    emitConsecutiveStatic(vm, "sign_water", frames = 2, startTimeMs = wallTime)
                    wallTime += 50L
                }

                vm.onToggleRecord()
                runCurrent()
                assertFalse("Cycle $cycle must exit recording", vm.uiState.value.isRecording)
                assertEquals(0, vm.uiState.value.capturedSignCount)
                assertEquals("", vm.uiState.value.liveCapturedGlosses)
                wallTime += 2_100L // past cooldown for next valid capture cycle
            }

            // Only the 10 cycles with real locked signs should have invoked TTS replay & inbox persistence
            verify(exactly = 10) { mockSpeaker.replayImmediately("I would like some water.") }
            assertEquals(10, vm.uiState.value.inboxMessages.size)
        }
    }

    @Test
    fun sustainedHighFrequencyStreamSustains1500FramesUnderBudgetWithoutDropsOrStalls() = runTest(testDispatcher) {
        runWithViewModel(clockProvider = { testScheduler.currentTime }) { vm ->
            val startNanos = System.nanoTime()
            var now = 0L

            for (frameIdx in 0 until 1_500) {
                now += 16L
                val prediction = when {
                    frameIdx in 100..105 -> RawSignPrediction("sign_water", 0.91f, isDynamic = false)
                    frameIdx in 500..505 -> RawSignPrediction("sign_help", 0.94f, isDynamic = false)
                    frameIdx % 4 == 0 -> null
                    else -> RawSignPrediction("sign_hello", 0.61f, isDynamic = true) // noisy motion below threshold
                }
                vm.handleRecognizedFrame(dummyFrame(now, handCount = 2), prediction)
            }
            runCurrent()
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

            assertTrue(
                "1,500 frames in JVM stability + ViewModel pipeline exceeded 1,500ms budget: ${elapsedMs}ms",
                elapsedMs < 1_500L
            )
            assertEquals("Water help", vm.uiState.value.transcript)
            verify(exactly = 1) { mockSpeaker.speakDetectedSign("Water") }
            verify(exactly = 1) { mockSpeaker.speakDetectedSign("Help") }
        }
    }

    @Test
    fun rapidOrbControlsCameraFlashLifecycleAndReplyInterleavingMaintainsInvariants() = runTest(testDispatcher) {
        var isSpeakingState = false
        var listener: UtteranceProgressListener? = null
        val engine = mockk<TtsEngine>(relaxed = true) {
            every { setLanguage(any<Locale>()) } returns TextToSpeech.LANG_AVAILABLE
            every { setOnUtteranceProgressListener(any()) } answers {
                listener = firstArg()
                TextToSpeech.SUCCESS
            }
            every { speak(any(), any(), any(), any()) } answers {
                isSpeakingState = true
                listener?.onStart("uttr")
                TextToSpeech.SUCCESS
            }
            every { stop() } answers {
                isSpeakingState = false
                listener?.onStop("uttr", true)
                TextToSpeech.SUCCESS
            }
        }
        var onInit: TextToSpeech.OnInitListener? = null
        val realSpeaker = SignVoiceSpeaker { cb ->
            onInit = cb
            engine
        }
        onInit?.onInit(TextToSpeech.SUCCESS)

        runWithViewModel(clockProvider = { testScheduler.currentTime }, speaker = realSpeaker) { vm ->
            vm.setHasFlashUnit(true)
            emitConsecutiveStatic(vm, "sign_water", frames = 6, startTimeMs = 100L)
            runCurrent()
            assertTrue(isSpeakingState)

            // Rapidly cycle orb replay, mute, camera toggle, flash, reply sheet & lifecycle pause
            repeat(12) { idx ->
                vm.replayTranscript()
                vm.toggleVoiceMute("Muted", "Active")
                vm.toggleCameraFacing("Front", "Back")
                vm.cycleFlashMode("Off", "On", "Auto", "Unavailable")
                if (idx % 3 == 0) {
                    vm.openReplySheet()
                    vm.submitReplyText("Water please")
                    vm.toggleReplyPlayback()
                    vm.closeReplySheet()
                }
            }
            runCurrent()

            // Lifecycle stop immediately halts recording, clears transient tracking, stops speaker
            vm.startRecording()
            runCurrent()
            assertTrue(vm.uiState.value.isRecording)

            vm.setLifecycleActive(false)
            runCurrent()
            assertFalse(vm.uiState.value.isLifecycleActive)
            assertFalse(vm.uiState.value.isRecording)
            assertFalse(vm.uiState.value.orbState == com.example.ui.VoiceOrbState.Speaking)
            assertEquals(FlashMode.OFF, vm.uiState.value.flashMode) // 12 cycles % 3 == 0 -> OFF
            realSpeaker.close()
        }
    }

    @Test
    fun nonSignChaoticMotionPartialCountsAndNearThresholdSpikesProduceZeroFalsePositives() {
        val filter = TemporalStabilityFilter(
            confidenceThreshold = 0.82f,
            staticFramesRequired = 6,
            dynamicWindowFrames = 18,
            dynamicConsensusRatio = 0.65f,
            cooldownMs = 2_000L,
            nullGraceFrames = 1
        )

        val rng = Random(42)
        val noisyIds = listOf("sign_hello", "sign_water", "sign_help", "sign_thank_you", "letter_a")

        // 1. Chaotic background motion: random labels & sub-threshold confidence spikes (0.40..0.819)
        for (i in 0 until 600) {
            val pred = if (i % 7 == 0) {
                null
            } else {
                val id = noisyIds[rng.nextInt(noisyIds.size)]
                val conf = if (i % 5 == 0) 0.819f else rng.nextFloat() * 0.81f
                RawSignPrediction(signId = id, confidence = conf, isDynamic = rng.nextBoolean())
            }
            val result = filter.process(pred, i * 33L)
            assertNull("Noisy chaotic motion must never commit at frame $i", result.committedPrediction)
        }

        // 2. Partial static burst: 5 high-confidence frames (below 6 required) followed by 2 null drops
        filter.reset()
        for (i in 1..5) {
            assertNull(filter.process(RawSignPrediction("sign_water", 0.99f, isDynamic = false), i * 33L).committedPrediction)
        }
        // Grace frame 1 preserves progress, grace frame 2 resets count to 0
        filter.process(null, 200L)
        val dropped = filter.process(null, 233L)
        assertNull(dropped.committedPrediction)
        assertEquals(0f, dropped.lockInProgress, 1e-4f)

        // 3. Exact 0.82 threshold over 6 frames commits cleanly
        var commit: RawSignPrediction? = null
        for (i in 1..6) {
            commit = filter.process(RawSignPrediction("sign_water", 0.82f, isDynamic = false), 300L + i * 33L).committedPrediction
        }
        assertNotNull(commit)
        assertEquals("sign_water", commit?.signId)
    }

    @Test
    fun sessionAnalyzerHandlesEmptyCaptureHeavyDuplicateJitterAndFingerspellingOrderCleanly() {
        // Empty capture
        val empty = SignSessionAnalyzer.analyzeSequence(emptyList())
        assertEquals(SignSessionAnalyzer.EMPTY_CAPTURE_FALLBACK, empty.sentence)
        assertEquals(0, empty.capturedSignCount)
        assertEquals(0f, empty.averageConfidence, 1e-5f)

        // Heavy duplicate jitter: repeated HELLO (within 1500ms) & WATER + NaN/Infinity resilience
        val jitterEvents = listOf(
            CapturedSignEvent("sign_hello", "HELLO", "Hello", true, 0.86f, 100L),
            CapturedSignEvent("sign_hello", "HELLO", "Hello", true, 0.94f, 450L),
            CapturedSignEvent("sign_hello", "HELLO", "Hello", true, Float.NaN, 800L),
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.88f, 1_100L),
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.96f, 1_900L)
        )
        val jitterResult = SignSessionAnalyzer.analyzeSequence(jitterEvents)
        assertEquals("Hello, I would like some water.", jitterResult.sentence)
        assertEquals("HELLO • WATER", jitterResult.glossSequence)
        assertEquals(2, jitterResult.capturedSignCount)
        assertTrue(jitterResult.averageConfidence.isFinite())

        // Mixed fingerspelling + unusual whole sign ordering
        val mixedEvents = listOf(
            CapturedSignEvent("letter_a", "A", "A", true, 0.90f, 100L),
            CapturedSignEvent("letter_m", "M", "M", true, 0.91f, 300L),
            CapturedSignEvent("letter_y", "Y", "Y", true, 0.92f, 500L),
            CapturedSignEvent("sign_help", "HELP", "Help", true, 0.93f, 800L),
            CapturedSignEvent("sign_please", "PLEASE", "Please", true, 0.94f, 1_100L)
        )
        val mixedResult = SignSessionAnalyzer.analyzeSequence(mixedEvents)
        assertEquals("AMY • HELP • PLEASE", mixedResult.glossSequence)
        assertEquals("Amy help, please.", mixedResult.sentence)
        assertEquals(5, mixedResult.capturedSignCount)
    }

    @Test
    fun malformedTruncatedOrPoisonedDictionaryJsonNeverCrashesAndPreservesValidEntries() {
        // Completely truncated / malformed JSON -> empty repository without exception
        assertTrue(SignDictionaryRepository.fromJson("{broken json [").getAll().isEmpty())
        assertTrue(SignDictionaryRepository.fromJson("""{"not":"an array"}""").getAll().isEmpty())

        // Partially malformed array: valid item + broken item + blank id + duplicate id
        val mixedJson = """
            [
              {"id":"sign_ok","gloss":"OK","meaning":"All clear","category":"Conv","is_dynamic":false,"is_fingerspelling":false,"spoken_phrase":"Okay","icon_asset":"ic_sign_ok"},
              {"id":"broken_missing_fields"},
              {"id":"   ","gloss":"BAD","meaning":"Blank ID","category":"Conv","spoken_phrase":"Bad","icon_asset":"ic_sign_no"},
              {"id":"sign_ok","gloss":"DUPLICATE","meaning":"Dup","category":"Conv","spoken_phrase":"Dup","icon_asset":"ic_sign_no"},
              {"id":"sign_water","gloss":"WATER\u0000\u202E","meaning":"Drink","category":"Safety","spoken_phrase":"Water","icon_asset":"unknown_asset"}
            ]
        """.trimIndent()
        val repo = SignDictionaryRepository.fromJson(mixedJson)

        assertEquals(2, repo.getAll().size)
        assertEquals("OK", repo.getById("sign_ok")?.gloss)
        assertEquals("WATER", repo.getById("sign_water")?.gloss)
        assertEquals(R.drawable.ic_sign_default, SignDictionaryRepository.resolveHandshapeDrawable("unknown_asset"))
        assertNull(repo.getByIndex(-1))
        assertNull(repo.getByIndex(99))
    }

    @Test
    fun landmarkNormalizerHandlesDegenerateZeroSpreadAndMirroringWithoutNaN() {
        // Collapsed zero-scale hand points (e.g., partial occlusion) must never divide by zero / produce NaN
        val collapsed = List(21) { HandPoint3D(0.5f, 0.5f, 0f) }
        val frame = LandmarkNormalizer.normalizeFrame(
            rawHands = listOf(collapsed),
            handednessLabels = listOf("Right"),
            isFrontCamera = true,
            timestampMs = 123L
        )
        assertEquals(1, frame.hands.size)
        val features = frame.toFeatureVector126()
        assertEquals(126, features.size)
        assertTrue(features.all { it.isFinite() })
    }

    @Test
    fun translatorBoundsOversizedPastePayloadsWithoutStall() {
        val translator = SignLanguageTranslator(stressDictionary)
        val pasteBomb = buildString {
            repeat(500) { append("water please unknownword\u0000\u202E ") }
        }
        val tokens = translator.translate(pasteBomb)
        assertTrue(tokens.isNotEmpty())
        assertTrue("Translator must cap processed token count", tokens.size <= 120)
    }

    @Test
    fun rapidSignSwitchWithinCooldownAllowsDistinctSignWithoutStall() {
        val filter = TemporalStabilityFilter(
            confidenceThreshold = 0.82f,
            staticFramesRequired = 6,
            cooldownMs = 2_000L
        )

        var committedA: RawSignPrediction? = null
        for (i in 1..6) {
            committedA = filter.process(RawSignPrediction("sign_water", 0.92f, false), i * 33L).committedPrediction
        }
        assertEquals("sign_water", committedA?.signId)

        // Immediately switch to a distinct sign within sign_water's 2s cooldown window
        var committedB: RawSignPrediction? = null
        for (i in 1..6) {
            committedB = filter.process(RawSignPrediction("sign_help", 0.91f, false), 220L + i * 33L).committedPrediction
        }
        assertNotNull("Distinct sign must not be blocked by previous sign's cooldown", committedB)
        assertEquals("sign_help", committedB?.signId)
    }

    @Test
    fun outOfRangeOrNonFiniteModelLogitsNeverThrowIndexOutOfBounds() {
        val labels = listOf("sign_water", "sign_help")
        // Score array larger than label list + highest logit out of label range (negative class)
        assertNull(
            com.example.ml.LiteRtSignClassifier.selectBestPrediction(
                scores = floatArrayOf(0.05f, 0.05f, 0.90f, 0.0f),
                classLabels = labels
            )
        )
        // NaN & Infinity poisoned logits safely discarded
        assertNull(
            com.example.ml.LiteRtSignClassifier.selectBestPrediction(
                scores = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY),
                classLabels = labels
            )
        )
        // Empty logits safely discarded
        assertNull(
            com.example.ml.LiteRtSignClassifier.selectBestPrediction(
                scores = FloatArray(0),
                classLabels = labels
            )
        )
    }
}
