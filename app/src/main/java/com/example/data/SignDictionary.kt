package com.example.data

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.R
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SignDefinition(
    val id: String,
    val gloss: String,
    val meaning: String,
    val category: String,
    @SerialName("is_dynamic") val isDynamic: Boolean = false,
    @SerialName("is_fingerspelling") val isFingerspelling: Boolean = false,
    @SerialName("spoken_phrase") val spokenPhrase: String,
    @SerialName("icon_asset") val iconAsset: String
)

class SignDictionaryRepository(
    private val orderedEntries: List<SignDefinition>
) {
    private val signsById: Map<String, SignDefinition> = orderedEntries.associateBy { it.id }

    constructor(signsById: Map<String, SignDefinition>) : this(signsById.values.toList())

    fun getById(id: String): SignDefinition? = signsById[id]

    fun getByIndex(index: Int): SignDefinition? = orderedEntries.getOrNull(index)

    fun getAll(): List<SignDefinition> = orderedEntries

    companion object {
        private const val DICTIONARY_ASSET = "signs_dictionary.json"
        private const val MAX_DICTIONARY_ASSET_BYTES = 512 * 1024

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun loadFromAssets(context: Context): SignDictionaryRepository {
            val raw = runCatching {
                context.assets.open(DICTIONARY_ASSET).use { stream ->
                    val buffer = ByteArray(MAX_DICTIONARY_ASSET_BYTES)
                    var total = 0
                    while (total < buffer.size) {
                        val read = stream.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    String(buffer, 0, total, Charsets.UTF_8)
                }
            }.getOrDefault("[]")
            return fromJson(raw)
        }

        fun fromJson(rawJson: String): SignDictionaryRepository {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return SignDictionaryRepository(emptyList())

            val array = runCatching {
                json.decodeFromString<kotlinx.serialization.json.JsonArray>(trimmed)
            }.getOrNull() ?: return SignDictionaryRepository(emptyList())

            val seenIds = HashSet<String>(array.size)
            val validItems = ArrayList<SignDefinition>(array.size)
            for (element in array) {
                val decoded = runCatching {
                    json.decodeFromJsonElement(SignDefinition.serializer(), element)
                }.getOrNull() ?: continue

                val cleanId = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.id,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_ID_LENGTH
                )
                val cleanGloss = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.gloss,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_LABEL_LENGTH
                )
                val cleanMeaning = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.meaning,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_LABEL_LENGTH
                )
                val cleanCategory = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.category,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_ID_LENGTH
                ).ifEmpty { "General" }
                val cleanPhrase = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.spokenPhrase,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_LABEL_LENGTH
                )
                val cleanAsset = com.example.security.InputSanitizer.sanitizePlainText(
                    decoded.iconAsset,
                    com.example.security.InputSanitizer.MAX_DICTIONARY_ID_LENGTH
                ).ifEmpty { "ic_sign_default" }

                if (cleanId.isEmpty() || cleanGloss.isEmpty() || cleanPhrase.isEmpty()) continue
                if (!seenIds.add(cleanId)) continue

                validItems.add(
                    decoded.copy(
                        id = cleanId,
                        gloss = cleanGloss,
                        meaning = cleanMeaning.ifEmpty { cleanGloss },
                        category = cleanCategory,
                        spokenPhrase = cleanPhrase,
                        iconAsset = cleanAsset
                    )
                )
            }
            return SignDictionaryRepository(validItems)
        }

        @DrawableRes
        fun resolveHandshapeDrawable(assetName: String): Int = when (assetName) {
            "ic_sign_hello" -> R.drawable.ic_sign_hello
            "ic_sign_thank_you" -> R.drawable.ic_sign_thank_you
            "ic_sign_help" -> R.drawable.ic_sign_help
            "ic_sign_water" -> R.drawable.ic_sign_water
            "ic_sign_love" -> R.drawable.ic_sign_love
            "ic_sign_yes" -> R.drawable.ic_sign_yes
            "ic_sign_no" -> R.drawable.ic_sign_no
            "ic_sign_stop" -> R.drawable.ic_sign_stop
            "ic_sign_good" -> R.drawable.ic_sign_good
            "ic_sign_ok" -> R.drawable.ic_sign_ok
            "ic_sign_please" -> R.drawable.ic_sign_please
            "ic_sign_default" -> R.drawable.ic_sign_default
            else -> R.drawable.ic_sign_default
        }
    }
}
