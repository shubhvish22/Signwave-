package com.example.ml

import com.example.data.SignDefinition
import com.example.data.SignDictionaryRepository

sealed interface SignTranscriptToken {
    data class WordSign(
        val definition: SignDefinition,
        val sourceText: String
    ) : SignTranscriptToken

    data class FingerspelledWord(
        val word: String,
        val letters: List<SignDefinition>
    ) : SignTranscriptToken
}

/**
 * Offline English text/speech -> ASL Sign Language Transcript converter.
 * Performs greedy multi-word phrase matching against [SignDictionaryRepository]
 * and falls back to letter-by-letter ASL fingerspelling for any other word.
 */
class SignLanguageTranslator(
    private val dictionary: SignDictionaryRepository
) {
    private val phraseToSignId: Map<List<String>, String> = mapOf(
        listOf("i", "love", "you") to "sign_love",
        listOf("love", "you") to "sign_love",
        listOf("thank", "you") to "sign_thank_you",
        listOf("all", "clear") to "sign_ok",
        listOf("excuse", "me") to "sign_sorry",
        listOf("hello") to "sign_hello",
        listOf("hi") to "sign_hello",
        listOf("hey") to "sign_hello",
        listOf("thanks") to "sign_thank_you",
        listOf("thank") to "sign_thank_you",
        listOf("please") to "sign_please",
        listOf("sorry") to "sign_sorry",
        listOf("help") to "sign_help",
        listOf("assist") to "sign_help",
        listOf("water") to "sign_water",
        listOf("drink") to "sign_water",
        listOf("stop") to "sign_stop",
        listOf("wait") to "sign_stop",
        listOf("yes") to "sign_yes",
        listOf("yeah") to "sign_yes",
        listOf("no") to "sign_no",
        listOf("nope") to "sign_no",
        listOf("good") to "sign_good",
        listOf("great") to "sign_good",
        listOf("fine") to "sign_good",
        listOf("ok") to "sign_ok",
        listOf("okay") to "sign_ok",
        listOf("love") to "sign_love",
        listOf("more") to "sign_more",
        listOf("again") to "sign_more",
        listOf("extra") to "sign_more",
        listOf("peace") to "sign_peace",
        listOf("calm") to "sign_peace",
        listOf("bye") to "sign_hello",
        listOf("goodbye") to "sign_hello",
        listOf("welcome") to "sign_hello",
        listOf("well") to "sign_good",
        listOf("understand") to "sign_ok",
        listOf("got", "it") to "sign_ok"
    )

    fun translate(input: String): List<SignTranscriptToken> {
        val cleanedWords = input
            .trim()
            .split(Regex("\\s+"))
            .map { it.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotEmpty() }

        if (cleanedWords.isEmpty()) return emptyList()

        val result = mutableListOf<SignTranscriptToken>()
        var index = 0
        while (index < cleanedWords.size) {
            var matched = false
            val maxSpan = minOf(3, cleanedWords.size - index)
            for (span in maxSpan downTo 1) {
                val slice = cleanedWords.subList(index, index + span)
                val signId = phraseToSignId[slice]
                val definition = signId?.let { dictionary.getById(it) }
                if (definition != null) {
                    result += SignTranscriptToken.WordSign(
                        definition = definition,
                        sourceText = slice.joinToString(" ")
                    )
                    index += span
                    matched = true
                    break
                }
            }
            if (!matched) {
                val word = cleanedWords[index]
                val letters = word.mapNotNull { ch -> buildFingerspelledSign(ch) }
                if (letters.isNotEmpty()) {
                    result += SignTranscriptToken.FingerspelledWord(
                        word = word.uppercase(),
                        letters = letters
                    )
                }
                index++
            }
        }
        return result
    }

    fun toAslGlossSummary(tokens: List<SignTranscriptToken>): String {
        return tokens.joinToString("  •  ") { token ->
            when (token) {
                is SignTranscriptToken.WordSign -> token.definition.gloss.uppercase()
                is SignTranscriptToken.FingerspelledWord -> token.letters.joinToString("-") { it.gloss }
            }
        }
    }

    private fun buildFingerspelledSign(ch: Char): SignDefinition? {
        if (!ch.isLetterOrDigit()) return null
        val lower = ch.lowercaseChar()
        val upper = ch.uppercaseChar().toString()
        dictionary.getById("letter_$lower")?.let { return it }

        return SignDefinition(
            id = "letter_$lower",
            gloss = upper,
            meaning = if (ch.isDigit()) "Number sign" else "Fingerspelled letter",
            category = "Fingerspelling",
            isDynamic = false,
            isFingerspelling = true,
            spokenPhrase = upper,
            iconAsset = "ic_sign_default"
        )
    }

    companion object {
        fun gestureInstruction(signId: String): String = when (signId) {
            "sign_hello" -> "Raise open hand near forehead or shoulder and wave"
            "sign_thank_you" -> "Touch chin with flat fingertips and move hand forward"
            "sign_please" -> "Place flat palm on chest and rub in a gentle circle"
            "sign_sorry" -> "Make a closed fist over chest and move in a circle"
            "sign_help" -> "Place thumbs-up fist on flat open palm and lift together"
            "sign_water" -> "Form a 'W' (3 fingers up) and tap chin twice with index"
            "sign_stop" -> "Slice flat hand edge sharply down onto opposite open palm"
            "sign_yes" -> "Make a closed 'S' fist and nod it forward twice"
            "sign_no" -> "Tap index and middle fingertips onto thumb tip together"
            "sign_good" -> "Touch chin with flat hand, then bring down onto open palm"
            "sign_ok" -> "Touch thumb and index into a circle with 3 fingers raised"
            "sign_love" -> "Extend thumb, index finger, and pinky together (ILY)"
            "sign_more" -> "Pinch fingertips of both hands and tap them together"
            "sign_peace" -> "Hold index and middle fingers upright in a 'V' shape"
            else -> "Show fingerspelled handshape clearly at chest height"
        }
    }
}
