package com.example.audio

import android.content.Context
import android.content.Intent
import android.os.Build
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

internal interface SpeechRecognizerHandle {
    fun setRecognitionListener(listener: RecognitionListener)
    fun startListening(preferOffline: Boolean, languageTag: String)
    fun stopListening()
    fun cancel()
    fun destroy()
}

internal interface SpeechBackend {
    fun isRecognitionAvailable(): Boolean
    fun isOnDeviceAvailable(): Boolean = false
    fun createRecognizer(): SpeechRecognizerHandle?
}

private class AndroidSpeechRecognizerHandle(
    private val delegate: SpeechRecognizer
) : SpeechRecognizerHandle {
    override fun setRecognitionListener(listener: RecognitionListener) {
        delegate.setRecognitionListener(listener)
    }

    override fun startListening(preferOffline: Boolean, languageTag: String) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        delegate.startListening(intent)
    }

    override fun stopListening() = delegate.stopListening()

    override fun cancel() = delegate.cancel()

    override fun destroy() = delegate.destroy()
}

private class AndroidSpeechBackend(context: Context) : SpeechBackend {
    private val appContext = context.applicationContext

    override fun isRecognitionAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    override fun isOnDeviceAvailable(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        } else {
            false
        }

    override fun createRecognizer(): SpeechRecognizerHandle? =
        runCatching {
            AndroidSpeechRecognizerHandle(SpeechRecognizer.createSpeechRecognizer(appContext))
        }.getOrNull()
}

/**
 * Lifecycle-safe wrapper around Android [SpeechRecognizer] that checks on-device support,
 * falls back cleanly to standard recognition if offline packs are missing, defers recognizer
 * teardown outside active [RecognitionListener] callbacks, and isolates stale sessions.
 */
class SpeechToSignListener internal constructor(
    private val backend: SpeechBackend,
    private val mainPoster: ((() -> Unit) -> Unit)? = null,
    private val languageTagProvider: () -> String = { Locale.getDefault().toLanguageTag() }
) : SpeechInputController {

    constructor(context: Context) : this(
        backend = AndroidSpeechBackend(context)
    )

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val isClosed = AtomicBoolean(false)

    private var recognizer: SpeechRecognizerHandle? = null
    private var activeSessionId: Long = 0L
    private var userRequestedStop: Boolean = false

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
            val preferOfflineFirst = backend.isOnDeviceAvailable()
            startSession(
                preferOffline = preferOfflineFirst,
                allowFallbackToStandard = preferOfflineFirst,
                onFinalTranscript = onFinalTranscript,
                onFailure = onFailure
            )
        }
    }

    private fun startSession(
        preferOffline: Boolean,
        allowFallbackToStandard: Boolean,
        onFinalTranscript: (String) -> Unit,
        onFailure: (SpeechFailureReason) -> Unit
    ) {
        if (isClosed.get()) return
        if (!backend.isRecognitionAvailable()) {
            _isListening.value = false
            _partialTranscript.value = ""
            safeInvoke { onFailure(SpeechFailureReason.UNAVAILABLE) }
            return
        }

        val sessionId = ++activeSessionId
        userRequestedStop = false
        var receivedAnySpeechCallback = false

        destroyCurrentRecognizer(defer = false)

        val created = backend.createRecognizer()
        if (created == null) {
            _isListening.value = false
            _partialTranscript.value = ""
            safeInvoke { onFailure(SpeechFailureReason.UNAVAILABLE) }
            return
        }

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                runIfSessionActive(sessionId) {
                    _isListening.value = true
                    _partialTranscript.value = ""
                }
            }

            override fun onBeginningOfSpeech() {
                runIfSessionActive(sessionId) {
                    receivedAnySpeechCallback = true
                }
            }

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                runIfSessionActive(sessionId) {
                    _isListening.value = false
                }
            }

            override fun onError(error: Int) {
                runIfSessionActive(sessionId) {
                    _isListening.value = false
                    _partialTranscript.value = ""
                    destroyCurrentRecognizer(defer = true)

                    if (userRequestedStop) {
                        return@runIfSessionActive
                    }

                    if (preferOffline &&
                        allowFallbackToStandard &&
                        !receivedAnySpeechCallback &&
                        isOfflineFallbackRetryable(error)
                    ) {
                        postAsync {
                            if (!isClosed.get() && activeSessionId == sessionId && !userRequestedStop) {
                                startSession(
                                    preferOffline = false,
                                    allowFallbackToStandard = false,
                                    onFinalTranscript = onFinalTranscript,
                                    onFailure = onFailure
                                )
                            }
                        }
                        return@runIfSessionActive
                    }

                    val reason = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                        SpeechRecognizer.ERROR_CLIENT -> SpeechFailureReason.UNAVAILABLE
                        else -> SpeechFailureReason.ERROR
                    }

                    if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                        error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        safeInvoke { onFailure(reason) }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                runIfSessionActive(sessionId) {
                    _isListening.value = false
                    val matches = runCatching {
                        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    }.getOrNull()
                    val spoken = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = ""
                    destroyCurrentRecognizer(defer = true)
                    if (spoken.isNotEmpty()) {
                        safeInvoke { onFinalTranscript(spoken) }
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                runIfSessionActive(sessionId) {
                    receivedAnySpeechCallback = true
                    val partial = runCatching {
                        partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                    }.getOrDefault("")
                    if (partial.isNotEmpty()) {
                        _partialTranscript.value = partial
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

        val started = runCatching {
            created.setRecognitionListener(listener)
            recognizer = created
            _isListening.value = true
            created.startListening(
                preferOffline = preferOffline,
                languageTag = languageTagProvider()
            )
            true
        }.onFailure { err ->
            safeLogW("Unable to start SpeechRecognizer (preferOffline=$preferOffline)", err)
            if (recognizer === created) recognizer = null
            destroyHandleSafely(created)
            _isListening.value = false
            _partialTranscript.value = ""
        }.getOrDefault(false)

        if (!started) {
            if (preferOffline && allowFallbackToStandard && !userRequestedStop) {
                postAsync {
                    if (!isClosed.get() && activeSessionId == sessionId && !userRequestedStop) {
                        startSession(
                            preferOffline = false,
                            allowFallbackToStandard = false,
                            onFinalTranscript = onFinalTranscript,
                            onFailure = onFailure
                        )
                    }
                }
            } else {
                safeInvoke { onFailure(SpeechFailureReason.UNAVAILABLE) }
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            userRequestedStop = true
            _isListening.value = false
            _partialTranscript.value = ""
            runCatching { recognizer?.stopListening() }
        }
    }

    override fun close() {
        if (!isClosed.compareAndSet(false, true)) return
        runOnMain {
            activeSessionId++
            userRequestedStop = true
            _isListening.value = false
            _partialTranscript.value = ""
            destroyCurrentRecognizer(defer = false)
        }
    }

    private fun runIfSessionActive(sessionId: Long, block: () -> Unit) {
        if (isClosed.get() || sessionId != activeSessionId) return
        runCatching { block() }.onFailure { err ->
            safeLogW("SpeechRecognizer callback failed safely", err)
        }
    }

    private fun destroyCurrentRecognizer(defer: Boolean) {
        val current = recognizer ?: return
        recognizer = null
        if (defer && mainPoster == null) {
            mainHandler.post { destroyHandleSafely(current) }
        } else {
            destroyHandleSafely(current)
        }
    }

    private fun destroyHandleSafely(handle: SpeechRecognizerHandle) {
        runCatching { handle.cancel() }
        runCatching { handle.destroy() }
    }

    private fun isOfflineFallbackRetryable(error: Int): Boolean =
        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
            error == SpeechRecognizer.ERROR_NETWORK ||
            error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
            error == SpeechRecognizer.ERROR_SERVER ||
            error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
            error == SpeechRecognizer.ERROR_CLIENT

    private fun safeInvoke(block: () -> Unit) {
        runCatching { block() }.onFailure { err ->
            safeLogW("Speech callback threw safely", err)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        val poster = mainPoster
        if (poster != null) {
            poster(block)
            return
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun postAsync(block: () -> Unit) {
        val poster = mainPoster
        if (poster != null) {
            poster(block)
        } else {
            mainHandler.post(block)
        }
    }

    private fun safeLogW(message: String, error: Throwable) {
        runCatching { Log.w(TAG, message, error) }
    }

    companion object {
        private const val TAG = "SpeechToSignListener"
    }
}
