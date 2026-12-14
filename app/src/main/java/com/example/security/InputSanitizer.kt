package com.example.security

import java.net.URI

/**
 * Sanitizes text, model outputs, JSON dictionary metadata, and external URLs
 * to prevent layout DoS, BiDi spoofing, NUL/control-char injection, and unsafe URI schemes.
 */
object InputSanitizer {

    const val MAX_TRANSCRIPT_LENGTH = 1_000
    const val MAX_GLOSS_LENGTH = 512
    const val MAX_REPLY_INPUT_LENGTH = 1_000
    const val MAX_DICTIONARY_ID_LENGTH = 64
    const val MAX_DICTIONARY_LABEL_LENGTH = 120
    const val MAX_URL_LENGTH = 512
    const val MAX_CRASH_REPORT_LENGTH = 3_500

    private val CONTROL_AND_BIDI_REGEX = Regex("[\\u0000-\\u001F\\u007F-\\u009F\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val MULTILINE_UNSAFE_REGEX = Regex("[\\u0000-\\u0008\\u000B-\\u001F\\u007F-\\u009F\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun sanitizePlainText(raw: String, maxLength: Int = MAX_TRANSCRIPT_LENGTH): String {
        if (raw.isEmpty() || maxLength <= 0) return ""
        val preTrimmed = if (raw.length > maxLength * 2) raw.substring(0, maxLength * 2) else raw
        val cleaned = preTrimmed
            .replace(CONTROL_AND_BIDI_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return if (cleaned.length > maxLength) cleaned.substring(0, maxLength).trimEnd() else cleaned
    }

    fun sanitizeMultilineText(raw: String, maxLength: Int = MAX_CRASH_REPORT_LENGTH): String {
        if (raw.isEmpty() || maxLength <= 0) return ""
        val preTrimmed = if (raw.length > maxLength * 2) raw.substring(0, maxLength * 2) else raw
        val normalized = preTrimmed
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(MULTILINE_UNSAFE_REGEX, "")
            .trim()
        return if (normalized.length > maxLength) normalized.substring(0, maxLength).trimEnd() else normalized
    }

    fun sanitizeReplyInput(raw: String): String = sanitizePlainText(raw, MAX_REPLY_INPUT_LENGTH)

    fun sanitizeConfidence(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    fun isSafeExternalWebUrl(rawUrl: String): Boolean {
        val candidate = rawUrl.trim()
        if (candidate.isEmpty() || candidate.length > MAX_URL_LENGTH) return false
        if (CONTROL_AND_BIDI_REGEX.containsMatchIn(candidate)) return false
        if (candidate.any { it.isWhitespace() }) return false

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = uri.host?.trim() ?: return false
        if (host.isEmpty() || !host.contains('.')) return false
        return true
    }
}
