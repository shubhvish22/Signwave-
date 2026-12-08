package com.example.data

import android.content.Context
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
    private val signsById: Map<String, SignDefinition>
) {
    fun getById(id: String): SignDefinition? = signsById[id]

    fun getAll(): List<SignDefinition> = signsById.values.toList()

    companion object {
        private const val DICTIONARY_ASSET = "signs_dictionary.json"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun loadFromAssets(context: Context): SignDictionaryRepository {
            val raw = runCatching {
                context.assets.open(DICTIONARY_ASSET).bufferedReader().use { it.readText() }
            }.getOrDefault("[]")
            return fromJson(raw)
        }

        fun fromJson(rawJson: String): SignDictionaryRepository {
            val items = runCatching {
                json.decodeFromString<List<SignDefinition>>(rawJson)
            }.getOrDefault(emptyList())
            return SignDictionaryRepository(items.associateBy { it.id })
        }
    }
}
