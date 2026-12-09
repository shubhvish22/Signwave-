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
        listOf("peace") to "sign_peace"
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
}
