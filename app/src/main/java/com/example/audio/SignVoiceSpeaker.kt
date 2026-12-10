package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface VoiceSpeaker : Closeable {
    val isSpeaking: StateFlow<Boolean>
    val isMuted: StateFlow<Boolean>
    val isReady: StateFlow<Boolean>

    fun speakDetectedSign(phrase: String)
    fun replayImmediately(fullTranscript: String)
    fun toggleMute(): Boolean
    fun stop()
}

interface TtsEngine {
    fun setLanguage(locale: Locale): Int
    fun setAudioAttributes(audioAttributes: AudioAttributes): Int
    fun setSpeechRate(speechRate: Float): Int
    fun setPitch(pitch: Float): Int
    fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int
    fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String): Int
    fun stop(): Int
    fun shutdown()
}

private class AndroidTtsEngine(
    context: Context,
    onInitListener: TextToSpeech.OnInitListener
) : TtsEngine {
    private val delegate = TextToSpeech(context, onInitListener)

    override fun setLanguage(locale: Locale): Int = delegate.setLanguage(locale)

    override fun setAudioAttributes(audioAttributes: AudioAttributes): Int =
        delegate.setAudioAttributes(audioAttributes)

    override fun setSpeechRate(speechRate: Float): Int = delegate.setSpeechRate(speechRate)

    override fun setPitch(pitch: Float): Int = delegate.setPitch(pitch)

    override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener): Int =
        delegate.setOnUtteranceProgressListener(listener)

    override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String): Int =
        delegate.speak(text, queueMode, params, utteranceId)

    override fun stop(): Int = delegate.stop()

    override fun shutdown() = delegate.shutdown()
}

/**
 * Low-latency offline TextToSpeech pipeline with UtteranceProgressListener callbacks
 * driving the animated AI Voice Orb state directly. All engine lifecycle operations
 * (init configuration, speak, stop, and shutdown) are serialized under [engineLock]
 * to eliminate races with synchronous or delayed OnInitListener callbacks.
 */
class SignVoiceSpeaker internal constructor(
    engineFactory: (TextToSpeech.OnInitListener) -> TtsEngine?
) : VoiceSpeaker {

    constructor(context: Context) : this(
        engineFactory = { listener ->
            runCatching {
                AndroidTtsEngine(context.applicationContext, listener)
            }.onFailure { err ->
                Log.w(TAG, "TextToSpeech unavailable on this device", err)
            }.getOrNull()
        }
    )

    private val engineLock = Any()

    @Volatile
    private var tts: TtsEngine? = null
    private val isClosed = AtomicBoolean(false)
    private val isConfigured = AtomicBoolean(false)
    private val initSucceededBeforeAssign = AtomicBoolean(false)
    private val utteranceCounter = AtomicLong(0L)

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    override val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        val created = runCatching {
            engineFactory(
                TextToSpeech.OnInitListener { status ->
                    if (status != TextToSpeech.SUCCESS) {
                        safeLogW("TextToSpeech init failed with status=$status; continuing in visual-only mode.")
                        _isReady.value = false
                        return@OnInitListener
                    }
                    synchronized(engineLock) {
                        if (isClosed.get()) return@synchronized
                        val engine = tts
                        if (engine != null) {
                            configureEngineLocked(engine)
                        } else {
                            initSucceededBeforeAssign.set(true)
                        }
                    }
                }
            )
        }.onFailure { err ->
            safeLogW("TextToSpeech engine creation failed; continuing in visual-only mode.", err)
        }.getOrNull()

        synchronized(engineLock) {
            if (isClosed.get()) {
                runCatching { created?.shutdown() }
            } else {
                tts = created
                if (created != null && initSucceededBeforeAssign.compareAndSet(true, false)) {
                    configureEngineLocked(created)
                }
            }
        }
    }

    private fun configureEngineLocked(engine: TtsEngine) {
        if (isClosed.get() || tts !== engine || !isConfigured.compareAndSet(false, true)) return
        runCatching {
            var langResult = engine.setLanguage(Locale.US)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val defaultLocale = Locale.getDefault()
                langResult = if (defaultLocale != Locale.US) {
                    engine.setLanguage(defaultLocale)
                } else {
                    langResult
                }
            }
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                safeLogW("Offline TTS voice data missing/unsupported (code=$langResult); running in visual-only mode.")
                _isReady.value = false
                _isSpeaking.value = false
                return
            }

            speechAudioAttributes?.let { attrs ->
                engine.setAudioAttributes(attrs)
            }
            engine.setSpeechRate(1.15f)
            engine.setPitch(1.0f)
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (!isClosed.get() && !_isMuted.value) {
                            _isSpeaking.value = true
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                    }
                }
            )
            _isReady.value = true
            safeLogI("Offline TextToSpeech ready.")
        }.onFailure { err ->
            safeLogW("Failed configuring TextToSpeech engine", err)
            isConfigured.set(false)
            _isReady.value = false
            _isSpeaking.value = false
        }
    }

    override fun speakDetectedSign(phrase: String) {
        val clean = phrase.trim()
        if (clean.isEmpty()) return
        synchronized(engineLock) {
            if (isClosed.get() || _isMuted.value || !_isReady.value) return
            val slot = (utteranceCounter.getAndIncrement() % UTTERANCE_POOL_SIZE).toInt()
            val utteranceId = SIGN_UTTERANCE_IDS[slot]
            runCatching {
                val result = tts?.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    _isSpeaking.value = false
                }
            }.onFailure { err ->
                Log.w(TAG, "TTS speakDetectedSign failed", err)
                _isSpeaking.value = false
            }
        }
    }

    override fun replayImmediately(fullTranscript: String) {
        val clean = fullTranscript.trim()
        if (clean.isEmpty()) return
        synchronized(engineLock) {
            if (isClosed.get() || _isMuted.value || !_isReady.value) return
            val slot = (utteranceCounter.getAndIncrement() % UTTERANCE_POOL_SIZE).toInt()
            val utteranceId = REPLAY_UTTERANCE_IDS[slot]
            runCatching {
                val result = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    _isSpeaking.value = false
                }
            }.onFailure { err ->
                Log.w(TAG, "TTS replayImmediately failed", err)
                _isSpeaking.value = false
            }
        }
    }

    override fun toggleMute(): Boolean {
        return synchronized(engineLock) {
            val nextMuted = !_isMuted.value
            _isMuted.value = nextMuted
            if (nextMuted) {
                runCatching { tts?.stop() }
                _isSpeaking.value = false
            }
            nextMuted
        }
    }

    override fun stop() {
        synchronized(engineLock) {
            runCatching { tts?.stop() }
            _isSpeaking.value = false
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        synchronized(engineLock) {
            val engine = tts
            tts = null
            _isSpeaking.value = false
            _isReady.value = false
            runCatching { engine?.stop() }
            runCatching { engine?.shutdown() }
        }
    }

    private fun safeLogW(message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }

    private fun safeLogI(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    companion object {
        private const val TAG = "SignVoiceSpeaker"
        private const val UTTERANCE_POOL_SIZE = 32
        private val SIGN_UTTERANCE_IDS = Array(UTTERANCE_POOL_SIZE) { "sign_$it" }
        private val REPLAY_UTTERANCE_IDS = Array(UTTERANCE_POOL_SIZE) { "replay_$it" }
        private val speechAudioAttributes: AudioAttributes? by lazy {
            runCatching {
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            }.getOrNull()
        }
    }
}
