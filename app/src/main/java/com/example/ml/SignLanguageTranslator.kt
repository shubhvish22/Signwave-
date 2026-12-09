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
 * Performs greedy multi-word phrase matching against [SignDictionaryRepository] plus
 * an expanded conversational ASL lexicon, falling back to ASL fingerspelling handshapes
 * for names and uncommon words.
 */
class SignLanguageTranslator(
    private val dictionary: SignDictionaryRepository
) {
    private val phraseToSignId: Map<List<String>, String> = mapOf(
        // Multi-word phrases (longest span matched first)
        listOf("nice", "to", "meet") to "sign_nice_meet_you",
        listOf("how", "are", "you") to "sign_how",
        listOf("what", "is", "your") to "sign_what",
        listOf("i", "love", "you") to "sign_love",
        listOf("love", "you") to "sign_love",
        listOf("thank", "you") to "sign_thank_you",
        listOf("all", "clear") to "sign_ok",
        listOf("excuse", "me") to "sign_sorry",
        listOf("got", "it") to "sign_ok",
        listOf("meet", "you") to "sign_nice_meet_you",

        // Core dictionary signs & synonyms
        listOf("hello") to "sign_hello",
        listOf("hi") to "sign_hello",
        listOf("hey") to "sign_hello",
        listOf("bye") to "sign_hello",
        listOf("goodbye") to "sign_hello",
        listOf("welcome") to "sign_hello",
        listOf("thanks") to "sign_thank_you",
        listOf("thank") to "sign_thank_you",
        listOf("thx") to "sign_thank_you",
        listOf("please") to "sign_please",
        listOf("plz") to "sign_please",
        listOf("pls") to "sign_please",
        listOf("sorry") to "sign_sorry",
        listOf("apologize") to "sign_sorry",
        listOf("help") to "sign_help",
        listOf("assist") to "sign_help",
        listOf("water") to "sign_water",
        listOf("drink") to "sign_water",
        listOf("thirsty") to "sign_water",
        listOf("stop") to "sign_stop",
        listOf("wait") to "sign_stop",
        listOf("yes") to "sign_yes",
        listOf("yeah") to "sign_yes",
        listOf("yup") to "sign_yes",
        listOf("no") to "sign_no",
        listOf("nope") to "sign_no",
        listOf("not") to "sign_no",
        listOf("good") to "sign_good",
        listOf("great") to "sign_good",
        listOf("fine") to "sign_good",
        listOf("well") to "sign_good",
        listOf("nice") to "sign_good",
        listOf("ok") to "sign_ok",
        listOf("okay") to "sign_ok",
        listOf("understand") to "sign_ok",
        listOf("love") to "sign_love",
        listOf("more") to "sign_more",
        listOf("again") to "sign_more",
        listOf("extra") to "sign_more",
        listOf("peace") to "sign_peace",
        listOf("calm") to "sign_peace",

        // Expanded everyday conversational ASL vocabulary
        listOf("tell") to "sign_tell",
        listOf("say") to "sign_tell",
        listOf("speak") to "sign_tell",
        listOf("talk") to "sign_tell",
        listOf("explain") to "sign_tell",
        listOf("me") to "sign_me",
        listOf("i") to "sign_me",
        listOf("im") to "sign_me",
        listOf("myself") to "sign_me",
        listOf("you") to "sign_you",
        listOf("u") to "sign_you",
        listOf("yourself") to "sign_yourself",
        listOf("youself") to "sign_yourself",
        listOf("urs") to "sign_yourself",
        listOf("my") to "sign_my",
        listOf("mine") to "sign_my",
        listOf("your") to "sign_your",
        listOf("ur") to "sign_your",
        listOf("about") to "sign_about",
        listOf("regarding") to "sign_about",
        listOf("what") to "sign_what",
        listOf("whats") to "sign_what",
        listOf("who") to "sign_who",
        listOf("where") to "sign_where",
        listOf("when") to "sign_when",
        listOf("why") to "sign_why",
        listOf("how") to "sign_how",
        listOf("name") to "sign_name",
        listOf("called") to "sign_name",
        listOf("like") to "sign_like",
        listOf("enjoy") to "sign_like",
        listOf("prefer") to "sign_like",
        listOf("want") to "sign_want",
        listOf("wish") to "sign_want",
        listOf("know") to "sign_know",
        listOf("think") to "sign_know",
        listOf("learn") to "sign_learn",
        listOf("study") to "sign_learn",
        listOf("work") to "sign_work",
        listOf("job") to "sign_work",
        listOf("home") to "sign_home",
        listOf("house") to "sign_home",
        listOf("family") to "sign_family",
        listOf("parents") to "sign_family",
        listOf("friend") to "sign_friend",
        listOf("friends") to "sign_friend",
        listOf("eat") to "sign_eat",
        listOf("food") to "sign_eat",
        listOf("hungry") to "sign_eat",
        listOf("happy") to "sign_happy",
        listOf("glad") to "sign_happy",
        listOf("sad") to "sign_sad",
        listOf("sorry") to "sign_sorry",
        listOf("come") to "sign_come",
        listOf("here") to "sign_come",
        listOf("go") to "sign_go",
        listOf("going") to "sign_go",
        listOf("see") to "sign_see",
        listOf("look") to "sign_see",
        listOf("watch") to "sign_see",
        listOf("hear") to "sign_hear",
        listOf("listen") to "sign_hear",
        listOf("sign") to "sign_sign",
        listOf("signing") to "sign_sign",
        listOf("finish") to "sign_finish",
        listOf("finished") to "sign_finish",
        listOf("done") to "sign_finish",
        listOf("ready") to "sign_finish",
        listOf("time") to "sign_time",
        listOf("today") to "sign_today",
        listOf("now") to "sign_today",
        listOf("tomorrow") to "sign_tomorrow",
        listOf("morning") to "sign_today",
        listOf("we") to "sign_we",
        listOf("us") to "sign_we",
        listOf("our") to "sign_we",
        listOf("they") to "sign_they",
        listOf("them") to "sign_they",
        listOf("can") to "sign_can",
        listOf("school") to "sign_school",
        listOf("college") to "sign_school",
        listOf("live") to "sign_live",
        listOf("stay") to "sign_live",
        listOf("from") to "sign_from"
    )

    private val conversationalSigns: Map<String, SignDefinition> = listOf(
        convSign("sign_tell", "TELL", "Share / Speak", "Conversation", true),
        convSign("sign_me", "ME / I", "Referring to self", "Pronouns", false),
        convSign("sign_you", "YOU", "Addressing listener", "Pronouns", false),
        convSign("sign_yourself", "YOURSELF", "You personally", "Pronouns", true),
        convSign("sign_my", "MY", "Belonging to me", "Pronouns", false),
        convSign("sign_your", "YOUR", "Belonging to you", "Pronouns", false),
        convSign("sign_about", "ABOUT", "Topic / Concerning", "Conversation", true),
        convSign("sign_what", "WHAT", "Asking what", "Questions", true),
        convSign("sign_who", "WHO", "Asking who", "Questions", true),
        convSign("sign_where", "WHERE", "Asking location", "Questions", true),
        convSign("sign_when", "WHEN", "Asking time", "Questions", true),
        convSign("sign_why", "WHY", "Asking reason", "Questions", true),
        convSign("sign_how", "HOW", "Asking manner", "Questions", true),
        convSign("sign_name", "NAME", "Name / Title", "Introduction", true),
        convSign("sign_nice_meet_you", "NICE MEET YOU", "Pleased to meet", "Introduction", true),
        convSign("sign_like", "LIKE", "Fondness / Enjoy", "Feelings", true),
        convSign("sign_want", "WANT", "Desire / Wish", "Conversation", true),
        convSign("sign_know", "KNOW", "Know / Aware", "Conversation", false),
        convSign("sign_learn", "LEARN", "Study / Learn", "Conversation", true),
        convSign("sign_work", "WORK", "Job / Task", "Daily Life", true),
        convSign("sign_home", "HOME", "Home / Residence", "Daily Life", false),
        convSign("sign_family", "FAMILY", "Family members", "People", true),
        convSign("sign_friend", "FRIEND", "Close friend", "People", true),
        convSign("sign_eat", "EAT / FOOD", "Meal / Hungry", "Daily Life", true),
        convSign("sign_happy", "HAPPY", "Joyful feeling", "Feelings", true),
        convSign("sign_sad", "SAD", "Feeling down", "Feelings", true),
        convSign("sign_come", "COME", "Come toward me", "Actions", true),
        convSign("sign_go", "GO", "Move / Head out", "Actions", true),
        convSign("sign_see", "SEE", "Look / Notice", "Actions", true),
        convSign("sign_hear", "HEAR", "Listen / Sound", "Actions", false),
        convSign("sign_sign", "SIGN", "Sign language", "Conversation", true),
        convSign("sign_finish", "FINISH", "Completed / Done", "Conversation", true),
        convSign("sign_time", "TIME", "Time / Clock", "Time", true),
        convSign("sign_today", "TODAY / NOW", "Right now / Today", "Time", true),
        convSign("sign_tomorrow", "TOMORROW", "Next day", "Time", true),
        convSign("sign_we", "WE / US", "You and me", "Pronouns", true),
        convSign("sign_they", "THEY", "Other people", "Pronouns", true),
        convSign("sign_can", "CAN", "Able to do", "Conversation", true),
        convSign("sign_school", "SCHOOL", "School / Class", "Daily Life", true),
        convSign("sign_live", "LIVE", "Reside / Life", "Daily Life", true),
        convSign("sign_from", "FROM", "Origin / Place", "Conversation", true)
    ).associateBy { it.id }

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
                val definition = signId?.let { resolveSignDefinition(it) }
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

    private fun resolveSignDefinition(signId: String): SignDefinition? {
        return dictionary.getById(signId) ?: conversationalSigns[signId]
    }

    private fun convSign(
        id: String,
        gloss: String,
        meaning: String,
        category: String,
        isDynamic: Boolean
    ): SignDefinition = SignDefinition(
        id = id,
        gloss = gloss,
        meaning = meaning,
        category = category,
        isDynamic = isDynamic,
        isFingerspelling = false,
        spokenPhrase = gloss.lowercase(),
        iconAsset = "ic_sign_default"
    )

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
            "sign_thank_you" -> "Touch chin with flat fingertips and sweep hand forward"
            "sign_please" -> "Place flat palm on chest and rub in a gentle circle"
            "sign_sorry" -> "Make a closed fist over chest and rub in a circle"
            "sign_help" -> "Place thumbs-up fist on flat open palm and lift together"
            "sign_water" -> "Form a 'W' (3 fingers up) and tap chin twice with index"
            "sign_stop" -> "Slice flat hand edge sharply down onto opposite open palm"
            "sign_yes" -> "Make a closed 'S' fist and nod it forward twice"
            "sign_no" -> "Tap index and middle fingertips onto thumb tip together"
            "sign_good" -> "Touch chin with flat hand, then lower onto open palm"
            "sign_ok" -> "Pinch thumb and index into a circle with 3 fingers up"
            "sign_love" -> "Extend thumb, index finger, and pinky together (ILY)"
            "sign_more" -> "Pinch fingertips of both hands and tap them together"
            "sign_peace" -> "Hold index and middle fingers upright in a 'V' shape"

            // Expanded Conversational ASL Instructions
            "sign_tell" -> "Touch chin with index finger and arc it forward toward listener"
            "sign_me" -> "Point index finger directly inward to the center of your chest"
            "sign_you" -> "Point index finger straight forward toward the other person"
            "sign_yourself" -> "Make a thumbs-up 'A' hand and push forward twice toward her"
            "sign_my" -> "Place open flat palm firmly against the center of your chest"
            "sign_your" -> "Push open flat palm forward facing the other person"
            "sign_about" -> "Circle dominant index finger around opposite tucked fingertips"
            "sign_what" -> "Hold both open palms face-up and shake lightly side-to-side"
            "sign_who" -> "Point index near chin/lips and trace a small circle"
            "sign_where" -> "Hold upright index finger and wag side-to-side"
            "sign_when" -> "Circle dominant index finger around opposite upright index"
            "sign_why" -> "Touch forehead with fingertips, then pull forward into 'Y' shape"
            "sign_how" -> "Place curved knuckles together and roll hands forward and open"
            "sign_name" -> "Tap extended index & middle fingers ('H') across opposite 'H'"
            "sign_nice_meet_you" -> "Brush flat palm across other palm, then bring two upright fingers together"
            "sign_like" -> "Pull thumb & middle finger outward from chest while closing tips"
            "sign_want" -> "Hold both open curved palms up and pull slightly toward yourself"
            "sign_know" -> "Tap fingertips gently against the side of your forehead"
            "sign_learn" -> "Lift pinched fingers from open base palm up toward forehead"
            "sign_work" -> "Tap bottom wrist of closed 'S' fist onto top of opposite 'S' fist"
            "sign_home" -> "Pinch fingertips to cheek near mouth, then move smoothly to ear"
            "sign_family" -> "Make 'F' circles with both hands and sweep outward into a full circle"
            "sign_friend" -> "Hook both index fingers together, flip wrists, and hook again"
            "sign_eat" -> "Pinch fingers into a flat 'O' and tap twice toward your mouth"
            "sign_happy" -> "Brush flat palm upward twice over your heart/chest"
            "sign_sad" -> "Hold both spread hands in front of face and slide gently downward"
            "sign_come" -> "Point both index fingers upward/forward and beckon toward chest"
            "sign_go" -> "Point both index fingers forward in an arc away from your body"
            "sign_see" -> "Hold 'V' fingers near eyes, then point forward toward what you see"
            "sign_hear" -> "Cup or tap index finger neatly right beside your ear"
            "sign_sign" -> "Alternate circling both upright index fingers forward in the air"
            "sign_finish" -> "Hold both '5' hands upright and flick wrists outward briskly"
            "sign_time" -> "Tap bent index finger twice onto the top of your opposite wrist"
            "sign_today" -> "Drop both flat/Y palms gently downward twice in front of waist"
            "sign_tomorrow" -> "Touch cheek with thumb of 'A' fist and arc forward"
            "sign_we" -> "Point index finger from one shoulder around chest to opposite shoulder"
            "sign_they" -> "Point index finger forward and sweep smoothly from left to right"
            "sign_can" -> "Hold both 'S' fists side-by-side and nod them firmly downward"
            "sign_school" -> "Clap open palms together firmly twice in front of chest"
            "sign_live" -> "Place both 'A' thumbs at waist and slide upward along torso"
            "sign_from" -> "Touch index knuckle to opposite upright index and pull back"

            else -> "Show fingerspelled handshape clearly at chest height"
        }
    }
}
