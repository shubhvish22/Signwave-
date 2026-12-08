package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-latency offline TextToSpeech pipeline with UtteranceProgressListener callbacks
 * driving the animated AI Voice Orb state directly. All engine lifecycle operations
 * (init configuration, speak, stop, and shutdown) are serialized under [engineLock]
 * to eliminate races with synchronous or delayed OnInitListener callbacks.
 */
class SignVoiceSpeaker(context: Context) : Closeable {

    private val engineLock = Any()

    @Volatile
    private var tts: TextToSpeech? = null
    private val isClosed = AtomicBoolean(false)
    private val isConfigured = AtomicBoolean(false)
    private val initSucceededBeforeAssign = AtomicBoolean(false)

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        val appContext = context.applicationContext
        val created = runCatching {
            TextToSpeech(appContext) { status ->
                if (isClosed.get()) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    val engine = synchronized(engineLock) {
                        if (isClosed.get()) return@TextToSpeech
                        tts.also { current ->
                            if (current == null) {
                                initSucceededBeforeAssign.set(true)
                            }
                        }
                    }
                    if (engine != null) {
                        configureEngine(engine)
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "TextToSpeech unavailable on this device", err)
        }.getOrNull()

        val shouldConfigure = synchronized(engineLock) {
            if (isClosed.get()) {
                runCatching { created?.shutdown() }
                false
            } else {
                tts = created
                created != null && initSucceededBeforeAssign.compareAndSet(true, false)
            }
        }
        if (shouldConfigure && created != null) {
            configureEngine(created)
        }
    }

    private fun configureEngine(engine: TextToSpeech) {
        synchronized(engineLock) {
            if (isClosed.get() || tts !== engine || !isConfigured.compareAndSet(false, true)) return
            runCatching {
                val langResult = engine.setLanguage(Locale.US)
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.getDefault())
                }
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setSpeechRate(1.02f)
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
                Log.i(TAG, "Offline TextToSpeech ready.")
            }.onFailure { err ->
                Log.w(TAG, "Failed configuring TextToSpeech engine", err)
                isConfigured.set(false)
                _isReady.value = false
            }
        }
    }

    fun speakDetectedSign(phrase: String) {
        val clean = phrase.trim()
        if (clean.isEmpty()) return
        synchronized(engineLock) {
            if (isClosed.get() || _isMuted.value || !_isReady.value) return
            val utteranceId = "sign_${UUID.randomUUID()}"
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

    fun replayImmediately(fullTranscript: String) {
        val clean = fullTranscript.trim()
        if (clean.isEmpty()) return
        synchronized(engineLock) {
            if (isClosed.get() || _isMuted.value || !_isReady.value) return
            val utteranceId = "replay_${UUID.randomUUID()}"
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

    fun toggleMute(): Boolean {
        val nextMuted = !_isMuted.value
        _isMuted.value = nextMuted
        if (nextMuted) {
            stop()
        }
        return nextMuted
    }

    fun stop() {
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

    companion object {
        private const val TAG = "SignVoiceSpeaker"
    }
}
