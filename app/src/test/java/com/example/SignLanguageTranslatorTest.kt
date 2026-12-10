package com.example

import com.example.data.SignDictionaryRepository
import com.example.ml.SignLanguageTranslator
import com.example.ml.SignTranscriptToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SignLanguageTranslatorTest {

    private fun loadTranslator(): SignLanguageTranslator {
        val candidates = listOf(
            File("src/main/assets/signs_dictionary.json"),
            File("app/src/main/assets/signs_dictionary.json")
        )
        val raw = candidates.first { it.exists() }.readText()
        return SignLanguageTranslator(SignDictionaryRepository.fromJson(raw))
    }

    @Test
    fun matchesMultiWordPhrasesSynonymsAndFingerspellingFallback() {
        val translator = loadTranslator()

        val tokens = translator.translate("Hi! Thank you Priya, need water please.")
        assertEquals(6, tokens.size)

        assertTrue(tokens[0] is SignTranscriptToken.WordSign)
        assertEquals("HELLO", (tokens[0] as SignTranscriptToken.WordSign).definition.gloss)

        assertTrue(tokens[1] is SignTranscriptToken.WordSign)
        assertEquals("THANK YOU", (tokens[1] as SignTranscriptToken.WordSign).definition.gloss)

        assertTrue(tokens[2] is SignTranscriptToken.FingerspelledWord)
        val priya = tokens[2] as SignTranscriptToken.FingerspelledWord
        assertEquals("PRIYA", priya.word)
        assertEquals(listOf("P", "R", "I", "Y", "A"), priya.letters.map { it.gloss })

        assertTrue(tokens[3] is SignTranscriptToken.FingerspelledWord)
        assertEquals("NEED", (tokens[3] as SignTranscriptToken.FingerspelledWord).word)

        assertTrue(tokens[4] is SignTranscriptToken.WordSign)
        assertEquals("WATER", (tokens[4] as SignTranscriptToken.WordSign).definition.gloss)

        assertTrue(tokens[5] is SignTranscriptToken.WordSign)
        assertEquals("PLEASE", (tokens[5] as SignTranscriptToken.WordSign).definition.gloss)

        val summary = translator.toAslGlossSummary(tokens)
        assertEquals("HELLO  •  THANK YOU  •  P-R-I-Y-A  •  N-E-E-D  •  WATER  •  PLEASE", summary)
    }

    @Test
    fun greedyMatcherPrefersILoveYouOverSingleWordLove() {
        val translator = loadTranslator()
        val tokens = translator.translate("I love you")

        assertEquals(1, tokens.size)
        val word = tokens[0] as SignTranscriptToken.WordSign
        assertEquals("sign_love", word.definition.id)
        assertEquals("I LOVE YOU", word.definition.gloss)
    }

    @Test
    fun blankAndPunctuationOnlyInputReturnsEmptyList() {
        val translator = loadTranslator()
        assertTrue(translator.translate("   ...  !! ").isEmpty())
    }

    @Test
    fun gestureInstructionsAndSynonymsCoverDictionarySigns() {
        val translator = loadTranslator()
        val tokens = translator.translate("understand goodbye")
        assertEquals(2, tokens.size)
        assertEquals("OK", (tokens[0] as SignTranscriptToken.WordSign).definition.gloss)
        assertEquals("HELLO", (tokens[1] as SignTranscriptToken.WordSign).definition.gloss)

        val signIds = listOf(
            "sign_hello", "sign_thank_you", "sign_please", "sign_sorry",
            "sign_help", "sign_water", "sign_stop", "sign_yes",
            "sign_no", "sign_good", "sign_ok", "sign_love",
            "sign_more", "sign_peace"
        )
        signIds.forEach { id ->
            val instruction = SignLanguageTranslator.gestureInstruction(id)
            assertTrue("Expected instruction for $id", instruction.isNotBlank())
        }
    }

    @Test
    fun conversationalSentenceLikeTellMeAboutYourselfConvertsToWordSigns() {
        val translator = loadTranslator()
        val tokens = translator.translate("tell me about youself?")

        assertEquals(4, tokens.size)
        assertTrue(tokens.all { it is SignTranscriptToken.WordSign })
        val glosses = tokens.map { (it as SignTranscriptToken.WordSign).definition.gloss }
        assertEquals(listOf("TELL", "ME / I", "ABOUT", "YOURSELF"), glosses)

        tokens.forEach { token ->
            val signId = (token as SignTranscriptToken.WordSign).definition.id
            assertTrue(SignLanguageTranslator.gestureInstruction(signId).isNotBlank())
        }
    }

    @Test
    fun omitsEnglishCopulasAndTranslatesEverydayEssentialsToAsl() {
        val translator = loadTranslator()

        val bathroomTokens = translator.translate("Where is the bathroom?")
        assertEquals(listOf("WHERE", "BATHROOM"), bathroomTokens.map {
            (it as SignTranscriptToken.WordSign).definition.gloss
        })

        val iamGoodTokens = translator.translate("I am good")
        assertEquals(listOf("ME / I", "GOOD"), iamGoodTokens.map {
            (it as SignTranscriptToken.WordSign).definition.gloss
        })

        val morningTokens = translator.translate("Good morning, how are you?")
        assertEquals(listOf("MORNING", "HOW"), morningTokens.map {
            (it as SignTranscriptToken.WordSign).definition.gloss
        })
    }

    @Test
    fun expandedFoodFamilyTravelSafetyAndNumberVocabularyMatchesWordSigns() {
        val translator = loadTranslator()
        val tokens = translator.translate("My sister and brother want coffee, five bus ticket")
        val wordTokens = tokens.filterIsInstance<SignTranscriptToken.WordSign>()

        assertTrue(wordTokens.any { it.definition.gloss == "MY" })
        assertTrue(wordTokens.any { it.definition.gloss == "SISTER" })
        assertTrue(wordTokens.any { it.definition.gloss == "BROTHER" })
        assertTrue(wordTokens.any { it.definition.gloss == "WANT" })
        assertTrue(wordTokens.any { it.definition.gloss == "COFFEE" })
        assertTrue(wordTokens.any { it.definition.gloss == "5" })
        assertTrue(wordTokens.any { it.definition.gloss == "BUS" })

        wordTokens.forEach {
            assertTrue(SignLanguageTranslator.gestureInstruction(it.definition.id).isNotBlank())
        }
    }

    @Test
    fun expandedPhrasesDirectionsAndDailyWordsConvertWithoutFingerspelling() {
        val translator = loadTranslator()
        val tokens = translator.translate("Wait a minute, stay safe, turn left, see you soon")
        val wordTokens = tokens.filterIsInstance<SignTranscriptToken.WordSign>()

        assertEquals(listOf("WAIT", "SAFE", "LEFT", "SOON"), wordTokens.map { it.definition.gloss })
        wordTokens.forEach {
            assertTrue(SignLanguageTranslator.gestureInstruction(it.definition.id).isNotBlank())
        }

        val dailyTokens = translator.translate("Breakfast lunch dinner together, no worries")
        val dailyWords = dailyTokens.filterIsInstance<SignTranscriptToken.WordSign>()
        assertEquals(
            listOf("BREAKFAST", "LUNCH", "DINNER", "TOGETHER", "OK"),
            dailyWords.map { it.definition.gloss }
        )
    }
}
