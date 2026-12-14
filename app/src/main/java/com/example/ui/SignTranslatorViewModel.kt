package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.SignVoiceSpeaker
import com.example.audio.SpeechFailureReason
import com.example.audio.SpeechInputController
import com.example.audio.SpeechToSignListener
import com.example.audio.VoiceSpeaker
import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository
import com.example.data.local.ConversationEntity
import com.example.data.local.InMemoryMessageInboxStore
import com.example.data.local.MessageEntity
import com.example.data.local.MessageInboxStore
import com.example.data.local.RoomMessageInboxRepository
import com.example.data.local.SignWaveDatabase
import com.example.ml.CapturedSignEvent
import com.example.ml.HandLandmarkerEngine
import com.example.ml.NormalizedHandFrame
import com.example.ml.PhraseAssembler
import com.example.ml.RawSignPrediction
import com.example.ml.SignLanguageTranslator
import com.example.ml.SignRecognitionEngine
import com.example.ml.SignSessionAnalyzer
import com.example.ml.SignTranscriptToken
import com.example.ml.TemporalStabilityFilter
import com.example.security.InputSanitizer
import com.example.security.SecurityIntegrityGuard
import com.example.security.SecurityRiskLevel
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VoiceOrbState {
    data object Listening : VoiceOrbState
    data class Detecting(val progress: Float) : VoiceOrbState
    data object Speaking : VoiceOrbState
    data object Muted : VoiceOrbState
}

data class ActiveSignBanner(
    val sign: SignDefinition,
    val confidence: Float,
    val detectedAtMs: Long
)

enum class FlashMode {
    OFF,
    ON,
    AUTO
}

data class SignTranslatorUiState(
    val activeSign: ActiveSignBanner? = null,
    val candidateSign: SignDefinition? = null,
    val lockInProgress: Float = 0f,
    val transcript: String = "",
    val lastConfidence: Float = 0f,
    val orbState: VoiceOrbState = VoiceOrbState.Listening,
    val isFrontCamera: Boolean = true,
    val flashMode: FlashMode = FlashMode.OFF,
    val hasFlashUnit: Boolean = false,
    val isFocusPeekActive: Boolean = false,
    val isLifecycleActive: Boolean = true,
    val handsDetectedCount: Int = 0,
    val ephemeralToast: String? = null,
    val pipelineWarning: String? = null,
    val cameraUnavailable: Boolean = false,
    // Two-way communication: Speak or Type -> Sign Language Transcript
    val isReplySheetOpen: Boolean = false,
    val replyInputText: String = "",
    val replySourceText: String = "",
    val replyGlossSummary: String = "",
    val replyTokens: List<SignTranscriptToken> = emptyList(),
    val isListeningForReply: Boolean = false,
    val speechPartialText: String = "",
    val activePlaybackStep: Int? = null,
    val activePlaybackLetter: Int = 0,
    val isPlayingReplySequence: Boolean = false,
    // Record ON / OFF capture toggle & Room Message Inbox
    val isRecording: Boolean = false,
    val elapsedSeconds: Int = 0,
    val capturedSignCount: Int = 0,
    val liveCapturedGlosses: String = "",
    val isInboxOpen: Boolean = false,
    val inboxMessages: List<MessageEntity> = emptyList(),
    val inboxConversations: List<ConversationEntity> = emptyList(),
    val hasMoreInboxMessages: Boolean = false
)

class SignTranslatorViewModel internal constructor(
    application: Application,
    private val dictionary: SignDictionaryRepository,
    private val speaker: VoiceSpeaker,
    private val speechInput: SpeechInputController,
    private val stabilityFilter: TemporalStabilityFilter,
    private val phraseAssembler: PhraseAssembler,
    private val clockMs: () -> Long,
    recognitionEngineProvider: (
        SignDictionaryRepository,
        (NormalizedHandFrame, RawSignPrediction?) -> Unit
    ) -> SignRecognitionEngine,
    private val inboxStore: MessageInboxStore = InMemoryMessageInboxStore(),
    private val wallClockMs: () -> Long = { System.currentTimeMillis() }
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        dictionary = SignDictionaryRepository.loadFromAssets(application),
        speaker = SignVoiceSpeaker(application),
        speechInput = SpeechToSignListener(application),
        stabilityFilter = TemporalStabilityFilter(),
        phraseAssembler = PhraseAssembler(),
        clockMs = { SystemClock.uptimeMillis() },
        recognitionEngineProvider = { dict, onRecognized ->
            HandLandmarkerEngine(
                context = application,
                classLabels = dict.getAll().map { it.id },
                dynamicSignIds = dict.getAll().asSequence().filter { it.isDynamic }.map { it.id }.toSet(),
                onFrameRecognized = onRecognized,
                onPipelineError = { /* handled via setPipelineWarning below once instance constructed */ }
            )
        },
        inboxStore = SignWaveDatabase.getInstance(application).let { db ->
            RoomMessageInboxRepository(
                dao = db.inboxDao(),
                onCompactStorage = db::runIncrementalVacuum
            )
        }
    )

    private val signLanguageTranslator = SignLanguageTranslator(dictionary)

    private val _lockInProgress = MutableStateFlow(0f)
    private val _uiState = MutableStateFlow(SignTranslatorUiState())
    val uiState: StateFlow<SignTranslatorUiState> = _uiState.asStateFlow()

    private val _voicePromptRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val voicePromptRequests: SharedFlow<String> = _voicePromptRequests.asSharedFlow()

    private var toastJob: Job? = null
    private var playbackJob: Job? = null
    private var recordingTimerJob: Job? = null
    private val capturedEvents = mutableListOf<CapturedSignEvent>()
    private val stateLock = Any()
    private val safeScopeHandler = CoroutineExceptionHandler { _, _ -> }

    val handLandmarkerEngine: SignRecognitionEngine = recognitionEngineProvider(
        dictionary,
        ::handleRecognizedFrame
    )

    init {
        handLandmarkerEngine.startAsync()

        viewModelScope.launch(safeScopeHandler) {
            val report = withContext(Dispatchers.IO) {
                SecurityIntegrityGuard.evaluateContext(getApplication())
            }
            if (report.riskLevel == SecurityRiskLevel.COMPROMISED) {
                _uiState.update { current ->
                    if (current.pipelineWarning.isNullOrBlank()) {
                        current.copy(pipelineWarning = "Runtime integrity check flagged tampering")
                    } else {
                        current
                    }
                }
            }
        }

        viewModelScope.launch(safeScopeHandler) {
            handLandmarkerEngine.pipelineError.collect { err ->
                _uiState.update { current ->
                    val cleaned = err?.takeIf { s -> s.isNotBlank() }
                    if (current.pipelineWarning == cleaned) current else current.copy(pipelineWarning = cleaned)
                }
            }
        }

        // Derive VoiceOrbState reactively from TTS speaking, mute, and stability lock-in progress
        viewModelScope.launch(safeScopeHandler) {
            combine(
                speaker.isMuted,
                speaker.isSpeaking,
                _lockInProgress
            ) { muted, speaking, progress ->
                when {
                    muted -> VoiceOrbState.Muted
                    speaking -> VoiceOrbState.Speaking
                    progress > 0.04f -> VoiceOrbState.Detecting(progress)
                    else -> VoiceOrbState.Listening
                }
            }.collect { nextOrbState ->
                _uiState.update { it.copy(orbState = nextOrbState) }
            }
        }

        // Observe speech-to-sign microphone state
        viewModelScope.launch(safeScopeHandler) {
            combine(
                speechInput.isListening,
                speechInput.partialTranscript
            ) { listening, partial ->
                listening to partial
            }.collect { (listening, partial) ->
                _uiState.update {
                    it.copy(
                        isListeningForReply = listening,
                        speechPartialText = partial
                    )
                }
            }
        }

        // Observe Room Message Inbox conversations and paginated messages reactively
        viewModelScope.launch(safeScopeHandler) {
            combine(
                inboxStore.conversations,
                inboxStore.messages,
                inboxStore.totalMessageCount
            ) { conversations, messages, totalCount ->
                Triple(conversations, messages, messages.size < totalCount)
            }.collect { (conversations, messages, hasMore) ->
                _uiState.update {
                    it.copy(
                        inboxConversations = conversations,
                        inboxMessages = messages,
                        hasMoreInboxMessages = hasMore
                    )
                }
            }
        }

        // Periodic inactivity ticker: auto-dismiss capsule (2.5s) & insert punctuation pause (3.5s)
        viewModelScope.launch(safeScopeHandler) {
            while (isActive) {
                delay(TICK_INTERVAL_MS)
                val now = clockMs()

                val currentBanner = _uiState.value.activeSign
                if (currentBanner != null && (now - currentBanner.detectedAtMs) >= CAPSULE_TIMEOUT_MS) {
                    _uiState.update { it.copy(activeSign = null) }
                }

                if (_uiState.value.handsDetectedCount == 0) {
                    val punctuated = synchronized(stateLock) {
                        phraseAssembler.onHandDropTick(now)
                    }
                    if (punctuated != null) {
                        _uiState.update { it.copy(transcript = punctuated) }
                    }
                }
            }
        }
    }

    fun analyzeFrame(imageProxy: ImageProxy) {
        handLandmarkerEngine.analyzeImageProxy(imageProxy)
    }

    fun setLifecycleActive(active: Boolean) {
        handLandmarkerEngine.isLifecyclePaused = !active
        if (!active) {
            recordingTimerJob?.cancel()
            recordingTimerJob = null
            speaker.stop()
            handLandmarkerEngine.resetMotionState()
            synchronized(stateLock) {
                capturedEvents.clear()
                stabilityFilter.reset()
            }
            _lockInProgress.value = 0f
            _uiState.update { current ->
                if (!current.isLifecycleActive &&
                    !current.isRecording &&
                    current.handsDetectedCount == 0 &&
                    current.candidateSign == null &&
                    current.lockInProgress == 0f
                ) {
                    current
                } else {
                    current.copy(
                        isLifecycleActive = false,
                        isRecording = false,
                        elapsedSeconds = 0,
                        capturedSignCount = 0,
                        liveCapturedGlosses = "",
                        handsDetectedCount = 0,
                        candidateSign = null,
                        lockInProgress = 0f
                    )
                }
            }
        } else {
            _uiState.update { current ->
                if (current.isLifecycleActive) current else current.copy(isLifecycleActive = true)
            }
        }
    }

    internal fun handleRecognizedFrame(frame: NormalizedHandFrame, prediction: RawSignPrediction?) {
        val handCount = frame.hands.size
        val stabilityUpdate = synchronized(stateLock) {
            stabilityFilter.process(prediction, frame.timestampMs)
        }

        _lockInProgress.value = if (stabilityUpdate.committedPrediction != null) {
            0f
        } else {
            stabilityUpdate.lockInProgress
        }

        val committed = stabilityUpdate.committedPrediction
        if (committed != null) {
            val definition = dictionary.getById(committed.signId)
            if (definition != null) {
                val recordingActive = _uiState.value.isRecording
                if (recordingActive) {
                    val (count, preview) = synchronized(stateLock) {
                        capturedEvents.add(
                            CapturedSignEvent.fromDefinition(
                                definition = definition,
                                confidence = committed.confidence,
                                timestampMs = frame.timestampMs
                            )
                        )
                        val recent = capturedEvents.takeLast(4).joinToString(" • ") { it.gloss }
                        capturedEvents.size to recent
                    }
                    _uiState.update { current ->
                        current.copy(
                            activeSign = ActiveSignBanner(
                                sign = definition,
                                confidence = committed.confidence,
                                detectedAtMs = frame.timestampMs
                            ),
                            candidateSign = null,
                            lockInProgress = 0f,
                            capturedSignCount = count,
                            liveCapturedGlosses = preview,
                            lastConfidence = committed.confidence,
                            handsDetectedCount = handCount
                        )
                    }
                } else {
                    val updatedTranscript = synchronized(stateLock) {
                        phraseAssembler.appendSign(definition, frame.timestampMs)
                    }
                    _uiState.update { current ->
                        current.copy(
                            activeSign = ActiveSignBanner(
                                sign = definition,
                                confidence = committed.confidence,
                                detectedAtMs = frame.timestampMs
                            ),
                            candidateSign = null,
                            lockInProgress = 0f,
                            transcript = updatedTranscript,
                            lastConfidence = committed.confidence,
                            handsDetectedCount = handCount
                        )
                    }
                    speaker.speakDetectedSign(definition.spokenPhrase)
                }
                return
            }
        }

        val candidateDefinition = if (stabilityUpdate.lockInProgress > 0f) {
            stabilityUpdate.candidateSignId?.let { dictionary.getById(it) }
        } else {
            null
        }
        val nextProgress = stabilityUpdate.lockInProgress

        _uiState.update { current ->
            if (current.handsDetectedCount == handCount &&
                current.candidateSign == candidateDefinition &&
                current.lockInProgress == nextProgress
            ) {
                current
            } else {
                current.copy(
                    handsDetectedCount = handCount,
                    candidateSign = candidateDefinition,
                    lockInProgress = nextProgress
                )
            }
        }
    }

    fun startRecording() {
        if (_uiState.value.isRecording) return
        startRecordingCapture()
    }

    fun stopRecording() {
        if (!_uiState.value.isRecording) return
        stopRecordingAndAnalyze()
    }

    fun onToggleRecord() {
        if (_uiState.value.isRecording) {
            stopRecording()
        } else {
            startRecording()
        }
    }

    private fun startRecordingCapture() {
        recordingTimerJob?.cancel()
        speaker.stop()
        handLandmarkerEngine.resetMotionState()
        synchronized(stateLock) {
            capturedEvents.clear()
            stabilityFilter.reset()
        }
        _lockInProgress.value = 0f
        _uiState.update {
            it.copy(
                isRecording = true,
                elapsedSeconds = 0,
                capturedSignCount = 0,
                liveCapturedGlosses = "",
                candidateSign = null,
                lockInProgress = 0f
            )
        }
        recordingTimerJob = viewModelScope.launch(safeScopeHandler) {
            while (isActive) {
                delay(RECORD_TIMER_TICK_MS)
                _uiState.update { state ->
                    if (!state.isRecording) state else state.copy(elapsedSeconds = state.elapsedSeconds + 1)
                }
            }
        }
    }

    private fun stopRecordingAndAnalyze() {
        recordingTimerJob?.cancel()
        recordingTimerJob = null

        val snapshot = synchronized(stateLock) {
            val copy = capturedEvents.toList()
            capturedEvents.clear()
            stabilityFilter.reset()
            copy
        }
        _lockInProgress.value = 0f

        val analysis = SignSessionAnalyzer.analyzeSequence(snapshot)
        _uiState.update {
            it.copy(
                isRecording = false,
                elapsedSeconds = 0,
                capturedSignCount = 0,
                liveCapturedGlosses = "",
                transcript = analysis.sentence,
                lastConfidence = if (analysis.capturedSignCount > 0) analysis.averageConfidence else 0f,
                candidateSign = null,
                lockInProgress = 0f
            )
        }

        if (analysis.capturedSignCount > 0) {
            speaker.replayImmediately(analysis.sentence)
            val savedAtMs = wallClockMs()
            viewModelScope.launch(safeScopeHandler) {
                inboxStore.saveCapturedMessage(
                    text = analysis.sentence,
                    glossSequence = analysis.glossSequence,
                    confidence = analysis.averageConfidence,
                    signCount = analysis.capturedSignCount,
                    timestampMs = savedAtMs
                )
            }
        }
    }

    fun openInbox() {
        _uiState.update { it.copy(isInboxOpen = true) }
    }

    fun closeInbox() {
        _uiState.update { it.copy(isInboxOpen = false) }
    }

    fun loadMoreInboxMessages() {
        inboxStore.loadNextPage()
    }

    fun speakInboxMessage(text: String) {
        if (text.isNotBlank()) {
            speaker.replayImmediately(text)
        }
    }

    fun deleteInboxMessage(messageId: Long) {
        viewModelScope.launch(safeScopeHandler) {
            inboxStore.deleteMessage(messageId)
        }
    }

    fun clearInbox(clearedLabel: String) {
        viewModelScope.launch(safeScopeHandler) {
            inboxStore.clearInbox()
        }
        showToast(clearedLabel)
    }

    fun setFocusPeek(active: Boolean) {
        _uiState.update { it.copy(isFocusPeekActive = active) }
    }

    fun replayTranscript() {
        val text = _uiState.value.transcript
        if (text.isNotBlank()) {
            speaker.replayImmediately(text)
        }
    }

    fun toggleVoiceMute(mutedLabel: String, unmutedLabel: String) {
        val nowMuted = speaker.toggleMute()
        showToast(if (nowMuted) mutedLabel else unmutedLabel)
    }

    fun toggleCameraFacing(frontLabel: String, backLabel: String) {
        val nextFront = !_uiState.value.isFrontCamera
        handLandmarkerEngine.isFrontCamera = nextFront
        handLandmarkerEngine.resetMotionState()
        synchronized(stateLock) {
            stabilityFilter.reset()
        }
        _lockInProgress.value = 0f
        _uiState.update {
            it.copy(
                isFrontCamera = nextFront,
                candidateSign = null,
                lockInProgress = 0f
            )
        }
        showToast(if (nextFront) frontLabel else backLabel)
    }

    fun setHasFlashUnit(hasFlash: Boolean) {
        _uiState.update { current ->
            val nextMode = if (hasFlash) current.flashMode else FlashMode.OFF
            if (current.hasFlashUnit == hasFlash && current.flashMode == nextMode) {
                current
            } else {
                current.copy(
                    hasFlashUnit = hasFlash,
                    flashMode = nextMode
                )
            }
        }
    }

    fun cycleFlashMode(
        offLabel: String,
        onLabel: String,
        autoLabel: String,
        unavailableLabel: String
    ) {
        val current = _uiState.value
        if (!current.hasFlashUnit) {
            showToast(unavailableLabel)
            return
        }
        val nextMode = when (current.flashMode) {
            FlashMode.OFF -> FlashMode.ON
            FlashMode.ON -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.OFF
        }
        _uiState.update { it.copy(flashMode = nextMode) }
        val label = when (nextMode) {
            FlashMode.OFF -> offLabel
            FlashMode.ON -> onLabel
            FlashMode.AUTO -> autoLabel
        }
        showToast(label)
    }

    fun clearTranscript(clearedLabel: String) {
        synchronized(stateLock) {
            phraseAssembler.clear()
            stabilityFilter.reset()
        }
        speaker.stop()
        _lockInProgress.value = 0f
        _uiState.update {
            it.copy(
                transcript = "",
                lastConfidence = 0f,
                activeSign = null,
                candidateSign = null,
                lockInProgress = 0f
            )
        }
        showToast(clearedLabel)
    }

    fun notifyCopied(copiedLabel: String) {
        showToast(copiedLabel)
    }

    fun setCameraUnavailable(unavailable: Boolean) {
        _uiState.update { it.copy(cameraUnavailable = unavailable) }
    }

    fun setPipelineWarning(warning: String?) {
        _uiState.update { it.copy(pipelineWarning = warning?.takeIf { s -> s.isNotBlank() }) }
    }

    fun syncActualCameraFacing(actualIsFront: Boolean, fallbackNotice: String? = null) {
        if (_uiState.value.isFrontCamera != actualIsFront) {
            handLandmarkerEngine.isFrontCamera = actualIsFront
            handLandmarkerEngine.resetMotionState()
            synchronized(stateLock) {
                stabilityFilter.reset()
            }
            _lockInProgress.value = 0f
            _uiState.update {
                it.copy(
                    isFrontCamera = actualIsFront,
                    candidateSign = null,
                    lockInProgress = 0f
                )
            }
            if (!fallbackNotice.isNullOrBlank()) {
                showToast(fallbackNotice)
            }
        }
    }

    // Two-way Reply in Sign Language actions

    fun openReplySheet() {
        if (_uiState.value.isRecording) {
            recordingTimerJob?.cancel()
            recordingTimerJob = null
        }
        speaker.stop()
        handLandmarkerEngine.isAnalysisPaused = true
        handLandmarkerEngine.resetMotionState()
        synchronized(stateLock) {
            capturedEvents.clear()
            stabilityFilter.reset()
        }
        _lockInProgress.value = 0f
        _uiState.update {
            it.copy(
                isRecording = false,
                elapsedSeconds = 0,
                capturedSignCount = 0,
                liveCapturedGlosses = "",
                isInboxOpen = false,
                isReplySheetOpen = true,
                candidateSign = null,
                lockInProgress = 0f
            )
        }
    }

    fun closeReplySheet() {
        stopPlayback()
        speechInput.stopListening()
        handLandmarkerEngine.isAnalysisPaused = false
        handLandmarkerEngine.resetMotionState()
        _uiState.update { it.copy(isReplySheetOpen = false) }
    }

    fun updateReplyInput(text: String) {
        val bounded = if (text.length > InputSanitizer.MAX_REPLY_INPUT_LENGTH) {
            text.substring(0, InputSanitizer.MAX_REPLY_INPUT_LENGTH)
        } else {
            text
        }
        _uiState.update { it.copy(replyInputText = bounded) }
    }

    fun submitReplyText(rawText: String = _uiState.value.replyInputText) {
        val clean = InputSanitizer.sanitizeReplyInput(rawText)
        if (clean.isEmpty()) return

        stopPlayback()
        val tokens = signLanguageTranslator.translate(clean)
        val summary = signLanguageTranslator.toAslGlossSummary(tokens)
        _uiState.update {
            it.copy(
                replyInputText = "",
                replySourceText = clean,
                replyGlossSummary = summary,
                replyTokens = tokens,
                activePlaybackStep = if (tokens.isNotEmpty()) 0 else null,
                activePlaybackLetter = 0
            )
        }
    }

    fun clearReplyTranscript() {
        stopPlayback()
        _uiState.update {
            it.copy(
                replyInputText = "",
                replySourceText = "",
                replyGlossSummary = "",
                replyTokens = emptyList(),
                activePlaybackStep = null,
                activePlaybackLetter = 0
            )
        }
    }

    fun selectPlaybackStep(index: Int) {
        selectPlaybackLetter(stepIndex = index, letterIndex = 0)
    }

    fun selectPlaybackLetter(stepIndex: Int, letterIndex: Int) {
        stopPlayback()
        val tokens = _uiState.value.replyTokens
        if (stepIndex in tokens.indices) {
            val safeLetter = when (val token = tokens[stepIndex]) {
                is SignTranscriptToken.WordSign -> 0
                is SignTranscriptToken.FingerspelledWord ->
                    letterIndex.coerceIn(0, (token.letters.size - 1).coerceAtLeast(0))
            }
            _uiState.update {
                it.copy(
                    activePlaybackStep = stepIndex,
                    activePlaybackLetter = safeLetter
                )
            }
        }
    }

    fun toggleReplyPlayback() {
        if (_uiState.value.isPlayingReplySequence) {
            stopPlayback()
            return
        }
        val tokens = _uiState.value.replyTokens
        if (tokens.isEmpty()) return

        val totalSteps = tokens.sumOf { token ->
            when (token) {
                is SignTranscriptToken.WordSign -> 1
                is SignTranscriptToken.FingerspelledWord -> token.letters.size.coerceAtLeast(1)
            }
        }
        if (totalSteps <= 1) return

        val startStep = (_uiState.value.activePlaybackStep ?: 0).coerceIn(tokens.indices)
        val startLetter = _uiState.value.activePlaybackLetter.coerceAtLeast(0)
        playbackJob?.cancel()
        _uiState.update {
            it.copy(
                isPlayingReplySequence = true,
                activePlaybackStep = startStep,
                activePlaybackLetter = startLetter
            )
        }
        playbackJob = viewModelScope.launch(safeScopeHandler) {
            var currentStep = startStep
            var initialLetter = startLetter
            while (isActive && currentStep < tokens.size) {
                when (val token = tokens[currentStep]) {
                    is SignTranscriptToken.WordSign -> {
                        _uiState.update {
                            it.copy(
                                activePlaybackStep = currentStep,
                                activePlaybackLetter = 0
                            )
                        }
                        delay(PLAYBACK_STEP_MS)
                    }

                    is SignTranscriptToken.FingerspelledWord -> {
                        val letterCount = token.letters.size
                        if (letterCount <= 1) {
                            _uiState.update {
                                it.copy(
                                    activePlaybackStep = currentStep,
                                    activePlaybackLetter = 0
                                )
                            }
                            delay(PLAYBACK_STEP_MS)
                        } else {
                            var currentLetter = initialLetter.coerceIn(0, letterCount - 1)
                            while (isActive && currentLetter < letterCount) {
                                _uiState.update {
                                    it.copy(
                                        activePlaybackStep = currentStep,
                                        activePlaybackLetter = currentLetter
                                    )
                                }
                                delay(LETTER_PLAYBACK_STEP_MS)
                                currentLetter++
                            }
                        }
                    }
                }
                currentStep++
                initialLetter = 0
            }
            _uiState.update {
                it.copy(
                    isPlayingReplySequence = false,
                    activePlaybackStep = 0,
                    activePlaybackLetter = 0
                )
            }
        }
    }

    fun toggleSpeechToSign(
        unavailableMessage: String,
        errorMessage: String = unavailableMessage
    ) {
        if (_uiState.value.isListeningForReply) {
            speechInput.stopListening()
            return
        }
        speaker.stop()
        handLandmarkerEngine.isAnalysisPaused = true
        speechInput.startListening(
            onFinalTranscript = { spoken ->
                submitReplyText(spoken)
            },
            onFailure = { reason ->
                when (reason) {
                    SpeechFailureReason.UNAVAILABLE -> _voicePromptRequests.tryEmit(unavailableMessage)
                    SpeechFailureReason.ERROR -> showToast(errorMessage)
                }
            }
        )
    }

    fun notifyVoiceInputUnavailable(message: String) {
        showToast(message)
    }

    fun notifyMicPermissionDenied(message: String) {
        showToast(message)
    }

    private fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update { it.copy(isPlayingReplySequence = false) }
    }

    private fun showToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(ephemeralToast = message) }
        toastJob = viewModelScope.launch(safeScopeHandler) {
            delay(TOAST_DURATION_MS)
            _uiState.update { it.copy(ephemeralToast = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recordingTimerJob?.cancel()
        stopPlayback()
        handLandmarkerEngine.close()
        speaker.close()
        speechInput.close()
    }

    companion object {
        const val CAPSULE_TIMEOUT_MS = 2_500L
        private const val TICK_INTERVAL_MS = 250L
        private const val RECORD_TIMER_TICK_MS = 1_000L
        private const val TOAST_DURATION_MS = 1_400L
        private const val PLAYBACK_STEP_MS = 1_150L
        private const val LETTER_PLAYBACK_STEP_MS = 520L
    }
}
