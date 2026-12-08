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

/**
 * Low-latency offline TextToSpeech pipeline with UtteranceProgressListener callbacks
 * driving the animated AI Voice Orb state directly.
 */
class SignVoiceSpeaker(context: Context) : Closeable {

    private var tts: TextToSpeech? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        val appContext = context.applicationContext
        tts = runCatching {
            TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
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
                                _isSpeaking.value = true
                            }

                            override fun onDone(utteranceId: String?) {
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
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "TextToSpeech unavailable on this device", err)
        }.getOrNull()
    }

    fun speakDetectedSign(phrase: String) {
        if (_isMuted.value || !_isReady.value) return
        val clean = phrase.trim()
        if (clean.isEmpty()) return
        val utteranceId = "sign_${UUID.randomUUID()}"
        tts?.speak(clean, TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    fun replayImmediately(fullTranscript: String) {
        if (_isMuted.value || !_isReady.value) return
        val clean = fullTranscript.trim()
        if (clean.isEmpty()) return
        val utteranceId = "replay_${UUID.randomUUID()}"
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun toggleMute(): Boolean {
        val nextMuted = !_isMuted.value
        _isMuted.value = nextMuted
        if (nextMuted) {
            tts?.stop()
            _isSpeaking.value = false
        }
        return nextMuted
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
    }

    override fun close() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        _isSpeaking.value = false
        _isReady.value = false
    }

    companion object {
        private const val TAG = "SignVoiceSpeaker"
    }
}
