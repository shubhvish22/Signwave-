package com.example

import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import com.example.audio.SpeechBackend
import com.example.audio.SpeechFailureReason
import com.example.audio.SpeechRecognizerHandle
import com.example.audio.SpeechToSignListener
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechToSignListenerTest {

    private class FakeRecognizerHandle : SpeechRecognizerHandle {
        var listener: RecognitionListener? = null
        var startedOfflineFlags = mutableListOf<Boolean>()
        var stopCount = 0
        var cancelCount = 0
        var destroyCount = 0
        var throwOnStart: Throwable? = null

        override fun setRecognitionListener(listener: RecognitionListener) {
            this.listener = listener
        }

        override fun startListening(preferOffline: Boolean, languageTag: String) {
            startedOfflineFlags += preferOffline
            throwOnStart?.let { throw it }
        }

        override fun stopListening() {
            stopCount++
        }

        override fun cancel() {
            cancelCount++
        }

        override fun destroy() {
            destroyCount++
        }
    }

    private fun resultsBundle(text: String): Bundle = mockk {
        every { getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) } returns arrayListOf(text)
    }

    @Test
    fun offlineLanguageUnavailableAutomaticallyFallsBackToStandardRecognition() {
        val handles = mutableListOf<FakeRecognizerHandle>()
        val queuedPosts = mutableListOf<() -> Unit>()
        val backend = object : SpeechBackend {
            override fun isRecognitionAvailable(): Boolean = true
            override fun isOnDeviceAvailable(): Boolean = true
            override fun createRecognizer(): SpeechRecognizerHandle {
                return FakeRecognizerHandle().also { handles += it }
            }
        }

        val controller = SpeechToSignListener(
            backend = backend,
            mainPoster = { action -> queuedPosts += action },
            languageTagProvider = { "en-US" }
        )

        val transcripts = mutableListOf<String>()
        val failures = mutableListOf<SpeechFailureReason>()

        controller.startListening(
            onFinalTranscript = { transcripts += it },
            onFailure = { failures += it }
        )

        // Execute initial start on "main"
        queuedPosts.removeAt(0).invoke()
        assertEquals(1, handles.size)
        assertEquals(listOf(true), handles[0].startedOfflineFlags)
        assertTrue(controller.isListening.value)

        // Simulate missing offline language pack error
        handles[0].listener?.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        assertTrue(failures.isEmpty())

        // Execute queued standard fallback retry
        assertEquals(1, queuedPosts.size)
        queuedPosts.removeAt(0).invoke()
        assertEquals(2, handles.size)
        assertEquals(listOf(false), handles[1].startedOfflineFlags)
        assertTrue(controller.isListening.value)

        // Deliver spoken transcript from fallback session
        handles[1].listener?.onResults(resultsBundle("Hello nice to meet you"))
        assertEquals(listOf("Hello nice to meet you"), transcripts)
        assertFalse(controller.isListening.value)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun staleCallbacksFromDestroyedSessionAreIgnoredSafely() {
        val handles = mutableListOf<FakeRecognizerHandle>()
        val backend = object : SpeechBackend {
            override fun isRecognitionAvailable(): Boolean = true
            override fun createRecognizer(): SpeechRecognizerHandle {
                return FakeRecognizerHandle().also { handles += it }
            }
        }

        val controller = SpeechToSignListener(
            backend = backend,
            mainPoster = { it.invoke() },
            languageTagProvider = { "en-US" }
        )

        val transcripts = mutableListOf<String>()
        val failures = mutableListOf<SpeechFailureReason>()

        controller.startListening(
            onFinalTranscript = { transcripts += it },
            onFailure = { failures += it }
        )
        val firstHandle = handles[0]

        // Start a brand-new listening session
        controller.startListening(
            onFinalTranscript = { transcripts += it },
            onFailure = { failures += it }
        )
        val secondHandle = handles[1]
        assertEquals(1, firstHandle.destroyCount)

        // Old recognizer delivers late error & late transcript — must NOT interfere with active session!
        firstHandle.listener?.onError(SpeechRecognizer.ERROR_AUDIO)
        firstHandle.listener?.onResults(resultsBundle("Stale utterance"))

        assertTrue(controller.isListening.value)
        assertTrue(transcripts.isEmpty())
        assertTrue(failures.isEmpty())

        // Active session delivers real transcript
        secondHandle.listener?.onResults(resultsBundle("Water please"))
        assertEquals(listOf("Water please"), transcripts)
        assertFalse(controller.isListening.value)
    }

    @Test
    fun recognizerExceptionDuringStartOrCallbackNeverEscapes() {
        val handle = FakeRecognizerHandle().apply {
            throwOnStart = IllegalStateException("Simulated OEM recognizer crash")
        }
        val backend = object : SpeechBackend {
            override fun isRecognitionAvailable(): Boolean = true
            override fun createRecognizer(): SpeechRecognizerHandle = handle
        }

        val controller = SpeechToSignListener(
            backend = backend,
            mainPoster = { it.invoke() },
            languageTagProvider = { "en-US" }
        )

        val failures = mutableListOf<SpeechFailureReason>()
        controller.startListening(
            onFinalTranscript = { error("Should not deliver") },
            onFailure = { failures += it }
        )

        assertFalse(controller.isListening.value)
        assertEquals(listOf(SpeechFailureReason.UNAVAILABLE), failures)
    }
}
