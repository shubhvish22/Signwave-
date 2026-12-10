package com.example

import com.example.ml.CapturedSignEvent
import com.example.ml.SignSessionAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Test

class SignSessionAnalyzerTest {

    @Test
    fun collapsesQuickDuplicateGlossesWithin1500msAndKeepsSeparateOccurrences() {
        val events = listOf(
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.85f, 1_000L),
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.93f, 2_100L), // <= 1500ms -> collapsed
            CapturedSignEvent("sign_please", "PLEASE", "Please", false, 0.90f, 2_900L),
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.91f, 5_000L) // > 1500ms later
        )

        val result = SignSessionAnalyzer.analyzeSequence(events)
        assertEquals(3, result.capturedSignCount)
        assertEquals("WATER • PLEASE • WATER", result.glossSequence)
    }

    @Test
    fun mergesConsecutiveFingerspellingLettersIntoWordsAndFormatsSentence() {
        val events = listOf(
            CapturedSignEvent("sign_hello", "HELLO", "Hello", false, 0.92f, 200L),
            CapturedSignEvent("letter_h", "H", "H", true, 0.89f, 1_000L),
            CapturedSignEvent("letter_i", "I", "I", true, 0.90f, 1_400L)
        )

        val result = SignSessionAnalyzer.analyzeSequence(events)
        assertEquals(3, result.capturedSignCount)
        assertEquals("HELLO • HI", result.glossSequence)
        assertEquals("Hello, HI.", result.sentence)
    }

    @Test
    fun formatsCommonSignCombinationsIntoNaturalReadableSentences() {
        val events = listOf(
            CapturedSignEvent("sign_hello", "HELLO", "Hello", false, 0.91f, 100L),
            CapturedSignEvent("sign_water", "WATER", "Water", false, 0.92f, 900L),
            CapturedSignEvent("sign_please", "PLEASE", "Please", false, 0.90f, 1_800L)
        )

        val result = SignSessionAnalyzer.analyzeSequence(events)
        assertEquals("Hello, may I have some water, please?", result.sentence)
        assertEquals("HELLO • WATER • PLEASE", result.glossSequence)
        assertEquals(0.91f, result.averageConfidence, 1e-3f)
    }

    @Test
    fun returnsCleanFallbackWhenNoSignsCaptured() {
        val result = SignSessionAnalyzer.analyzeSequence(emptyList())
        assertEquals(SignSessionAnalyzer.EMPTY_CAPTURE_FALLBACK, result.sentence)
        assertEquals(0, result.capturedSignCount)
        assertEquals("", result.glossSequence)
    }
}
