package com.example

import com.example.data.SignDictionaryRepository
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SignDictionaryRepositoryTest {

    private fun loadProjectDictionaryJson(): String {
        val candidates = listOf(
            File("src/main/assets/signs_dictionary.json"),
            File("app/src/main/assets/signs_dictionary.json")
        )
        val jsonFile = candidates.firstOrNull { it.exists() }
            ?: error("Unable to locate signs_dictionary.json in test working directory")
        return jsonFile.readText()
    }

    @Test
    fun everyDictionaryIndexMapsToValidSignDefinitionAndDrawableResource() {
        val repo = SignDictionaryRepository.fromJson(loadProjectDictionaryJson())
        val entries = repo.getAll()

        assertTrue("Dictionary should contain at least 20 sign entries", entries.size >= 20)

        for (index in entries.indices) {
            val entry = repo.getByIndex(index)
            assertNotNull("Index $index must map to a valid SignDefinition", entry)
            entry!!

            assertTrue("Entry ${entry.id} gloss must not be blank", entry.gloss.isNotBlank())
            assertTrue("Entry ${entry.id} meaning must not be blank", entry.meaning.isNotBlank())
            assertTrue("Entry ${entry.id} spokenPhrase must not be blank", entry.spokenPhrase.isNotBlank())
            assertTrue("Entry ${entry.id} iconAsset must not be blank", entry.iconAsset.isNotBlank())

            val drawableId = SignDictionaryRepository.resolveHandshapeDrawable(entry.iconAsset)
            assertNotEquals("Drawable ID for ${entry.iconAsset} must be non-zero", 0, drawableId)
        }
    }

    @Test
    fun unknownClassIndexAndUnknownIdReturnNullGracefully() {
        val repo = SignDictionaryRepository.fromJson(loadProjectDictionaryJson())

        assertNull(repo.getByIndex(-1))
        assertNull(repo.getByIndex(repo.getAll().size))
        assertNull(repo.getByIndex(9999))
        assertNull(repo.getById("non_existent_sign_class"))
    }
}
