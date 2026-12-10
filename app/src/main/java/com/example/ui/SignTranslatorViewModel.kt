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
import com.example.ml.HandLandmarkerEngine
import com.example.ml.NormalizedHandFrame
import com.example.ml.PhraseAssembler
import com.example.ml.RawSignPrediction
import com.example.ml.SignLanguageTranslator
import com.example.ml.SignRecognitionEngine
import com.example.ml.SignTranscriptToken
import com.example.ml.TemporalStabilityFilter
import kotlinx.coroutines.CoroutineExceptionHandler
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

data class SignTranslatorUiState(
    val activeSign: ActiveSignBanner? = null,
    val candidateSign: SignDefinition? = null,
    val lockInProgress: Float = 0f,
    val transcript: String = "",
    val lastConfidence: Float = 0f,
    val orbState: VoiceOrbState = VoiceOrbState.Listening,
    val isFrontCamera: Boolean = true,
    val isFocusPeekActive: Boolean = false,
    val handsDetectedCount: Int = 0,
    val ephemeralToast: String? = null,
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
    val isPlayingReplySequence: Boolean = false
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
    ) -> SignRecognitionEngine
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
                onFrameRecognized = onRecognized,
                onPipelineError = { /* Gracefully allow camera preview to remain active */ }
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
    private val stateLock = Any()
    private val safeScopeHandler = CoroutineExceptionHandler { _, _ -> }

    val handLandmarkerEngine: SignRecognitionEngine = recognitionEngineProvider(
        dictionary,
        ::handleRecognizedFrame
    )

    init {
        handLandmarkerEngine.startAsync()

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
        speaker.stop()
        handLandmarkerEngine.isAnalysisPaused = true
        handLandmarkerEngine.resetMotionState()
        synchronized(stateLock) {
            stabilityFilter.reset()
        }
        _lockInProgress.value = 0f
        _uiState.update {
            it.copy(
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
        _uiState.update { it.copy(replyInputText = text) }
    }

    fun submitReplyText(rawText: String = _uiState.value.replyInputText) {
        val clean = rawText.trim()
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
                activePlaybackStep = if (tokens.isNotEmpty()) 0 else null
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
                activePlaybackStep = null
            )
        }
    }

    fun selectPlaybackStep(index: Int) {
        stopPlayback()
        if (index in _uiState.value.replyTokens.indices) {
            _uiState.update { it.copy(activePlaybackStep = index) }
        }
    }

    fun toggleReplyPlayback() {
        if (_uiState.value.isPlayingReplySequence) {
            stopPlayback()
            return
        }
        val tokens = _uiState.value.replyTokens
        if (tokens.isEmpty()) return

        val startIndex = (_uiState.value.activePlaybackStep ?: 0).coerceIn(tokens.indices)
        playbackJob?.cancel()
        _uiState.update {
            it.copy(
                isPlayingReplySequence = true,
                activePlaybackStep = startIndex
            )
        }
        playbackJob = viewModelScope.launch(safeScopeHandler) {
            var current = startIndex
            while (isActive && current < tokens.size) {
                _uiState.update { it.copy(activePlaybackStep = current) }
                delay(PLAYBACK_STEP_MS)
                current++
            }
            _uiState.update {
                it.copy(
                    isPlayingReplySequence = false,
                    activePlaybackStep = 0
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
        stopPlayback()
        handLandmarkerEngine.close()
        speaker.close()
        speechInput.close()
    }

    companion object {
        const val CAPSULE_TIMEOUT_MS = 2_500L
        private const val TICK_INTERVAL_MS = 250L
        private const val TOAST_DURATION_MS = 1_400L
        private const val PLAYBACK_STEP_MS = 1_150L
    }
}
