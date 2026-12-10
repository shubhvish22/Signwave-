package com.example.ml

import com.example.data.SignDefinition

data class CapturedSignEvent(
    val signId: String,
    val gloss: String,
    val spokenPhrase: String,
    val isFingerspelling: Boolean,
    val confidence: Float,
    val timestampMs: Long
) {
    companion object {
        fun fromDefinition(
            definition: SignDefinition,
            confidence: Float,
            timestampMs: Long
        ): CapturedSignEvent = CapturedSignEvent(
            signId = definition.id,
            gloss = definition.gloss,
            spokenPhrase = definition.spokenPhrase,
            isFingerspelling = definition.isFingerspelling,
            confidence = confidence,
            timestampMs = timestampMs
        )
    }
}

data class SignSessionAnalysisResult(
    val sentence: String,
    val glossSequence: String,
    val averageConfidence: Float,
    val capturedSignCount: Int
)

/**
 * Analyzes an explicit Record ON -> OFF capture buffer of sign events:
 * 1. Collapses rapid duplicate glosses within 1500ms.
 * 2. Merges consecutive single-letter fingerspelling tokens into words.
 * 3. Formats recognized sign combinations into natural, readable sentences.
 */
object SignSessionAnalyzer {

    const val DUPLICATE_COLLAPSE_WINDOW_MS = 1_500L
    const val EMPTY_CAPTURE_FALLBACK = "No clear signs were captured."

    private sealed interface MergedToken {
        data class WholeSign(
            val glossUpper: String,
            val spokenPhrase: String
        ) : MergedToken

        data class FingerspelledWord(
            val text: String
        ) : MergedToken
    }

    fun analyzeSequence(capturedEvents: List<CapturedSignEvent>): SignSessionAnalysisResult {
        if (capturedEvents.isEmpty()) {
            return SignSessionAnalysisResult(
                sentence = EMPTY_CAPTURE_FALLBACK,
                glossSequence = "",
                averageConfidence = 0f,
                capturedSignCount = 0
            )
        }

        val sorted = capturedEvents.sortedBy { it.timestampMs }
        val deduplicated = collapseQuickDuplicates(sorted)
        if (deduplicated.isEmpty()) {
            return SignSessionAnalysisResult(
                sentence = EMPTY_CAPTURE_FALLBACK,
                glossSequence = "",
                averageConfidence = 0f,
                capturedSignCount = 0
            )
        }

        val mergedTokens = mergeFingerspellingTokens(deduplicated)
        val glossSummary = mergedTokens.joinToString(separator = " • ") { token ->
            when (token) {
                is MergedToken.WholeSign -> token.glossUpper
                is MergedToken.FingerspelledWord -> token.text
            }
        }
        val sentence = formatNaturalSentence(mergedTokens)
        val avgConfidence = deduplicated.map { it.confidence }.average().toFloat().coerceIn(0f, 1f)

        return SignSessionAnalysisResult(
            sentence = sentence,
            glossSequence = glossSummary,
            averageConfidence = avgConfidence,
            capturedSignCount = deduplicated.size
        )
    }

    private fun collapseQuickDuplicates(events: List<CapturedSignEvent>): List<CapturedSignEvent> {
        val result = ArrayList<CapturedSignEvent>(events.size)
        for (event in events) {
            val cleanGloss = event.gloss.trim()
            if (cleanGloss.isEmpty()) continue

            val previous = result.lastOrNull()
            if (previous != null &&
                previous.gloss.equals(cleanGloss, ignoreCase = true) &&
                (event.timestampMs - previous.timestampMs) <= DUPLICATE_COLLAPSE_WINDOW_MS
            ) {
                if (event.confidence > previous.confidence) {
                    result[result.lastIndex] = event.copy(gloss = cleanGloss)
                }
            } else {
                result.add(event.copy(gloss = cleanGloss))
            }
        }
        return result
    }

    private fun mergeFingerspellingTokens(events: List<CapturedSignEvent>): List<MergedToken> {
        val tokens = mutableListOf<MergedToken>()
        val letterBuffer = StringBuilder()

        fun flushLetters() {
            if (letterBuffer.isNotEmpty()) {
                tokens.add(MergedToken.FingerspelledWord(letterBuffer.toString()))
                letterBuffer.clear()
            }
        }

        for (event in events) {
            val isSingleLetter = event.isFingerspelling && event.gloss.trim().length == 1
            if (isSingleLetter) {
                letterBuffer.append(event.gloss.trim().uppercase())
            } else {
                flushLetters()
                tokens.add(
                    MergedToken.WholeSign(
                        glossUpper = event.gloss.trim().uppercase(),
                        spokenPhrase = event.spokenPhrase.trim().ifEmpty { event.gloss.trim() }
                    )
                )
            }
        }
        flushLetters()
        return tokens
    }

    private fun formatNaturalSentence(tokens: List<MergedToken>): String {
        if (tokens.isEmpty()) return EMPTY_CAPTURE_FALLBACK

        // Direct natural phrase mapping when all tokens are whole signs matching common combinations
        if (tokens.all { it is MergedToken.WholeSign }) {
            val key = tokens.joinToString("|") { (it as MergedToken.WholeSign).glossUpper }
            NATURAL_COMBO_MAP[key]?.let { return it }
        }

        // Single fingerspelled token
        if (tokens.size == 1 && tokens.first() is MergedToken.FingerspelledWord) {
            val word = (tokens.first() as MergedToken.FingerspelledWord).text
            return "${formatSpelledWord(word, isSentenceStart = true)}."
        }

        val builder = StringBuilder()
        tokens.forEachIndexed { index, token ->
            val prev = tokens.getOrNull(index - 1)
            val isStart = index == 0

            val fragment = when (token) {
                is MergedToken.FingerspelledWord -> formatSpelledWord(token.text, isSentenceStart = isStart)
                is MergedToken.WholeSign -> formatWholeWord(token, isSentenceStart = isStart, prev = prev)
            }

            if (index > 0) {
                if (prev is MergedToken.WholeSign && prev.glossUpper in COMMA_LEAD_GLOSSES && tokens.size >= 2) {
                    builder.append(", ")
                } else if (token is MergedToken.WholeSign && token.glossUpper == "PLEASE" && index == tokens.lastIndex) {
                    builder.append(", ")
                } else {
                    builder.append(' ')
                }
            }
            builder.append(fragment)
        }

        val assembled = builder.toString().trim()
        if (assembled.isEmpty()) return EMPTY_CAPTURE_FALLBACK
        val capitalized = assembled.replaceFirstChar { it.uppercase() }
        return if (capitalized.last() in charArrayOf('.', '!', '?')) {
            capitalized
        } else {
            "$capitalized."
        }
    }

    private fun formatWholeWord(
        token: MergedToken.WholeSign,
        isSentenceStart: Boolean,
        prev: MergedToken?
    ): String {
        if (token.glossUpper == "I LOVE YOU") {
            return if (isSentenceStart) "I love you" else "I love you"
        }
        val phrase = token.spokenPhrase
        val startsClause = isSentenceStart ||
            (prev is MergedToken.WholeSign && prev.glossUpper in CLAUSE_STARTERS)
        return if (startsClause) {
            phrase.replaceFirstChar { it.uppercase() }
        } else {
            phrase.lowercase()
        }
    }

    private fun formatSpelledWord(rawUpper: String, isSentenceStart: Boolean): String {
        if (rawUpper == "I") return "I"
        if (rawUpper.length <= 2) return rawUpper
        val lower = rawUpper.lowercase()
        return if (isSentenceStart) lower.replaceFirstChar { it.uppercase() } else lower
    }

    private val COMMA_LEAD_GLOSSES = setOf("HELLO", "YES", "NO", "SORRY")
    private val CLAUSE_STARTERS = setOf("HELLO")

    private val NATURAL_COMBO_MAP = mapOf(
        "HELLO" to "Hello.",
        "THANK YOU" to "Thank you.",
        "PLEASE" to "Please.",
        "SORRY" to "I am sorry.",
        "HELP" to "I need help.",
        "WATER" to "I would like some water.",
        "STOP" to "Please stop.",
        "YES" to "Yes.",
        "NO" to "No.",
        "GOOD" to "Good.",
        "OK" to "Okay.",
        "I LOVE YOU" to "I love you.",
        "MORE" to "More, please.",
        "PEACE" to "Peace.",
        "HELLO|HELP" to "Hello, I need help.",
        "HELLO|WATER" to "Hello, I would like some water.",
        "HELLO|WATER|PLEASE" to "Hello, may I have some water, please?",
        "HELLO|GOOD" to "Hello, I am doing good.",
        "HELLO|THANK YOU" to "Hello, thank you.",
        "HELLO|I LOVE YOU" to "Hello, I love you.",
        "HELP|PLEASE" to "Please help me.",
        "PLEASE|HELP" to "Please help me.",
        "HELP|WATER" to "I need help and water.",
        "WATER|PLEASE" to "Water, please.",
        "MORE|WATER" to "More water, please.",
        "MORE|WATER|PLEASE" to "More water, please.",
        "MORE|PLEASE" to "More, please.",
        "PLEASE|STOP" to "Please stop.",
        "STOP|PLEASE" to "Please stop.",
        "YES|THANK YOU" to "Yes, thank you.",
        "NO|THANK YOU" to "No, thank you.",
        "YES|PLEASE" to "Yes, please.",
        "THANK YOU|HELP" to "Thank you for your help.",
        "THANK YOU|WATER" to "Thank you for the water.",
        "SORRY|HELP" to "Sorry, I need help.",
        "SORRY|STOP" to "Sorry, please stop.",
        "GOOD|THANK YOU" to "Good, thank you.",
        "OK|THANK YOU" to "Okay, thank you."
    )
}
