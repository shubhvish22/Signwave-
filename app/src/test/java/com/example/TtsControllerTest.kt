package com.example

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.cash.turbine.test
import com.example.audio.SignVoiceSpeaker
import com.example.audio.TtsEngine
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TtsControllerTest {

    @Test
    fun isSpeakingTransitionsInSyncWithUtteranceProgressListenerCallbacks() = runTest {
        val initSlot = slot<TextToSpeech.OnInitListener>()
        val listenerSlot = slot<UtteranceProgressListener>()

        val mockEngine = mockk<TtsEngine>(relaxed = true) {
            every { setLanguage(any()) } returns TextToSpeech.LANG_COUNTRY_AVAILABLE
            every { setOnUtteranceProgressListener(capture(listenerSlot)) } returns TextToSpeech.SUCCESS
            every { speak(any(), any(), any(), any()) } returns TextToSpeech.SUCCESS
        }

        val speaker = SignVoiceSpeaker { listener ->
            initSlot.captured = listener
            mockEngine
        }

        initSlot.captured.onInit(TextToSpeech.SUCCESS)
        assertTrue(speaker.isReady.value)

        speaker.isSpeaking.test {
            assertFalse(awaitItem())

            speaker.speakDetectedSign("Thank you")
            listenerSlot.captured.onStart("utt_1")
            assertTrue(awaitItem())

            listenerSlot.captured.onDone("utt_1")
            assertFalse(awaitItem())

            // Also verify error resets isSpeaking back to false
            speaker.speakDetectedSign("Help")
            listenerSlot.captured.onStart("utt_2")
            assertTrue(awaitItem())

            listenerSlot.captured.onError("utt_2", TextToSpeech.ERROR_SYNTHESIS)
            assertFalse(awaitItem())

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun mutingMidUtteranceImmediatelyCallsStopAndResetsIsSpeaking() {
        val initSlot = slot<TextToSpeech.OnInitListener>()
        val listenerSlot = slot<UtteranceProgressListener>()

        val mockEngine = mockk<TtsEngine>(relaxed = true) {
            every { setLanguage(any()) } returns TextToSpeech.LANG_AVAILABLE
            every { setOnUtteranceProgressListener(capture(listenerSlot)) } returns TextToSpeech.SUCCESS
            every { speak(any(), any(), any(), any()) } returns TextToSpeech.SUCCESS
        }

        val speaker = SignVoiceSpeaker { listener ->
            initSlot.captured = listener
            mockEngine
        }
        initSlot.captured.onInit(TextToSpeech.SUCCESS)

        speaker.speakDetectedSign("Hello")
        listenerSlot.captured.onStart("utt_mid")
        assertTrue(speaker.isSpeaking.value)

        val nowMuted = speaker.toggleMute()
        assertTrue(nowMuted)
        assertTrue(speaker.isMuted.value)
        assertFalse(speaker.isSpeaking.value)
        verify(exactly = 1) { mockEngine.stop() }
    }

    @Test
    fun missingOfflineVoiceDataFallsBackGracefullyToVisualOnlyMode() {
        val initSlot = slot<TextToSpeech.OnInitListener>()

        val mockEngine = mockk<TtsEngine>(relaxed = true) {
            every { setLanguage(any<Locale>()) } returns TextToSpeech.LANG_MISSING_DATA
        }

        val speaker = SignVoiceSpeaker { listener ->
            initSlot.captured = listener
            mockEngine
        }

        // Must not throw uncaught exceptions when offline TTS language pack is missing
        initSlot.captured.onInit(TextToSpeech.SUCCESS)

        assertFalse("Speaker must enter visual-only mode when voice data is missing", speaker.isReady.value)
        assertFalse(speaker.isSpeaking.value)

        // Speaking in visual-only mode is a safe no-op
        speaker.speakDetectedSign("Water")
        speaker.replayImmediately("Water")
        verify(exactly = 0) { mockEngine.speak(any(), any(), any(), any()) }
        assertEquals(false, speaker.isSpeaking.value)
    }
}
