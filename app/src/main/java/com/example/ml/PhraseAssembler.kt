package com.example.ml

import com.example.data.SignDefinition

/**
 * Assembles recognized signs into readable natural phrases:
 * - Concatenates adjacent fingerspelling letters into cohesive words (H-I -> HI)
 * - Appends whole-word signs with automatic spacing and clean sentence capitalization
 * - Inserts sentence punctuation automatically after a 3.5s hand-drop pause
 */
class PhraseAssembler(
    private val punctuationPauseMs: Long = DEFAULT_PUNCTUATION_PAUSE_MS
) {
    private val builder = StringBuilder()
    private var lastWasFingerspelling: Boolean = false
    private var lastSignTimestampMs: Long = 0L
    private var punctuatedCurrentClause: Boolean = true

    val currentText: String
        get() = builder.toString().trim()

    fun appendSign(sign: SignDefinition, timestampMs: Long): String {
        val phrase = sign.spokenPhrase.trim()
        if (phrase.isEmpty()) return currentText

        if (sign.isFingerspelling) {
            val letter = phrase.uppercase()
            if (builder.isNotEmpty() && !lastWasFingerspelling && !builder.endsWith(" ")) {
                builder.append(' ')
            }
            builder.append(letter)
            lastWasFingerspelling = true
        } else {
            val formattedWord = if (builder.isEmpty() || punctuatedCurrentClause) {
                phrase.replaceFirstChar { it.uppercase() }
            } else {
                phrase.lowercase()
            }
            if (builder.isNotEmpty() && !builder.endsWith(" ")) {
                builder.append(' ')
            }
            builder.append(formattedWord)
            lastWasFingerspelling = false
        }

        lastSignTimestampMs = timestampMs
        punctuatedCurrentClause = false
        return currentText
    }

    /**
     * Checks whether hands have been dropped long enough (>= 3.5s) to close the clause with a period.
     * Returns the updated transcript if punctuation was inserted, or null if unchanged.
     */
    fun onHandDropTick(nowMs: Long): String? {
        if (builder.isEmpty() || punctuatedCurrentClause) return null
        if (lastSignTimestampMs == 0L) return null
        if (nowMs - lastSignTimestampMs >= punctuationPauseMs) {
            val trimmedEnd = builder.toString().trimEnd()
            if (trimmedEnd.isNotEmpty() && trimmedEnd.last() !in charArrayOf('.', '!', '?')) {
                builder.clear()
                builder.append(trimmedEnd).append('.')
            }
            punctuatedCurrentClause = true
            lastWasFingerspelling = false
            return currentText
        }
        return null
    }

    fun clear() {
        builder.clear()
        lastWasFingerspelling = false
        lastSignTimestampMs = 0L
        punctuatedCurrentClause = true
    }

    companion object {
        const val DEFAULT_PUNCTUATION_PAUSE_MS = 3_500L
    }
}
