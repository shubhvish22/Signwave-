package com.example.audio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

interface SpeechInputController : Closeable {
    val isListening: StateFlow<Boolean>
    val partialTranscript: StateFlow<String>

    fun startListening(
        onFinalTranscript: (String) -> Unit,
        onFailure: (SpeechFailureReason) -> Unit
    )

    fun stopListening()
}

enum class SpeechFailureReason {
    UNAVAILABLE,
    ERROR
}

/**
 * Lifecycle-safe wrapper around Android [SpeechRecognizer] that prefers on-device/offline
 * speech recognition and marshals all SpeechRecognizer calls onto the main Looper.
 */
class SpeechToSignListener(context: Context) : SpeechInputController {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isClosed = AtomicBoolean(false)

    private var recognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    override val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    override fun startListening(
        onFinalTranscript: (String) -> Unit,
        onFailure: (SpeechFailureReason) -> Unit
    ) {
        if (isClosed.get()) return
        runOnMain {
            if (isClosed.get()) return@runOnMain
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _isListening.value = false
                onFailure(SpeechFailureReason.UNAVAILABLE)
                return@runOnMain
            }

            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
                recognizer = null

                val created = SpeechRecognizer.createSpeechRecognizer(appContext)
                created.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                        _partialTranscript.value = ""
                    }

                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _isListening.value = false
                    }

                    override fun onError(error: Int) {
                        _isListening.value = false
                        _partialTranscript.value = ""
                        val reason = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                            error == SpeechRecognizer.ERROR_CLIENT
                        ) {
                            SpeechFailureReason.UNAVAILABLE
                        } else {
                            SpeechFailureReason.ERROR
                        }
                        if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                            error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ) {
                            onFailure(reason)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        _isListening.value = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        _partialTranscript.value = ""
                        if (spoken.isNotEmpty()) {
                            onFinalTranscript(spoken)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotEmpty()) {
                            _partialTranscript.value = partial
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }

                recognizer = created
                _isListening.value = true
                created.startListening(intent)
            }.onFailure { err ->
                Log.w(TAG, "Unable to start SpeechRecognizer", err)
                _isListening.value = false
                _partialTranscript.value = ""
                onFailure(SpeechFailureReason.UNAVAILABLE)
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            _isListening.value = false
            _partialTranscript.value = ""
            runCatching { recognizer?.stopListening() }
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        runOnMain {
            _isListening.value = false
            _partialTranscript.value = ""
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "SpeechToSignListener"
    }
}
