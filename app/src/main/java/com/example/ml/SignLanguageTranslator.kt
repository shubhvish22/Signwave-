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
 * 120+ everyday conversational ASL signs, omits English copulas/articles not signed in ASL,
 * and falls back to ASL fingerspelling handshapes for proper names and rare words.
 */
class SignLanguageTranslator(
    private val dictionary: SignDictionaryRepository
) {
    private val aslOmittedFillers: Set<String> = setOf(
        "a", "an", "the",
        "am", "is", "are", "was", "were", "be", "been", "being",
        "do", "does", "did"
    )

    private val phraseToSignId: Map<List<String>, String> = mapOf(
        // Multi-word phrases (longest span matched first)
        listOf("nice", "to", "meet") to "sign_nice_meet_you",
        listOf("you", "are", "welcome") to "sign_welcome",
        listOf("how", "are", "you") to "sign_how",
        listOf("what", "is", "your") to "sign_what",
        listOf("where", "is", "the") to "sign_where",
        listOf("see", "you", "later") to "sign_later",
        listOf("i", "love", "you") to "sign_love",
        listOf("love", "you") to "sign_love",
        listOf("thank", "you") to "sign_thank_you",
        listOf("all", "clear") to "sign_ok",
        listOf("excuse", "me") to "sign_sorry",
        listOf("got", "it") to "sign_ok",
        listOf("meet", "you") to "sign_nice_meet_you",
        listOf("no", "problem") to "sign_ok",
        listOf("take", "care") to "sign_careful",
        listOf("dont", "worry") to "sign_peace",
        listOf("good", "morning") to "sign_morning",
        listOf("good", "afternoon") to "sign_today",
        listOf("good", "evening") to "sign_night",
        listOf("good", "night") to "sign_night",
        listOf("how", "much") to "sign_money",
        listOf("what", "time") to "sign_time",
        listOf("see", "you", "soon") to "sign_soon",
        listOf("see", "you", "tomorrow") to "sign_tomorrow",
        listOf("wait", "a", "minute") to "sign_wait",
        listOf("wait", "a", "second") to "sign_wait",
        listOf("hold", "on") to "sign_wait",
        listOf("be", "careful") to "sign_careful",
        listOf("stay", "safe") to "sign_safe",
        listOf("feel", "better") to "sign_good",
        listOf("get", "well") to "sign_good",
        listOf("slow", "down") to "sign_slow",
        listOf("speak", "slowly") to "sign_slow",
        listOf("sit", "down") to "sign_sit",
        listOf("stand", "up") to "sign_stand",
        listOf("wake", "up") to "sign_morning",
        listOf("go", "straight") to "sign_straight",
        listOf("turn", "left") to "sign_left",
        listOf("turn", "right") to "sign_right",
        listOf("no", "worries") to "sign_ok",
        listOf("whats", "up") to "sign_how",
        listOf("what", "happened") to "sign_what",

        // Core dictionary signs & synonyms
        listOf("hello") to "sign_hello",
        listOf("hi") to "sign_hello",
        listOf("hey") to "sign_hello",
        listOf("bye") to "sign_hello",
        listOf("goodbye") to "sign_hello",
        listOf("welcome") to "sign_welcome",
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
        listOf("wait") to "sign_wait",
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
        listOf("bad") to "sign_bad",
        listOf("terrible") to "sign_bad",
        listOf("ok") to "sign_ok",
        listOf("okay") to "sign_ok",
        listOf("understand") to "sign_ok",
        listOf("love") to "sign_love",
        listOf("more") to "sign_more",
        listOf("again") to "sign_more",
        listOf("extra") to "sign_more",
        listOf("peace") to "sign_peace",
        listOf("calm") to "sign_peace",

        // Pronouns, Questions & Conversation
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
        listOf("office") to "sign_work",
        listOf("home") to "sign_home",
        listOf("house") to "sign_home",
        listOf("room") to "sign_room",
        listOf("family") to "sign_family",
        listOf("parents") to "sign_family",
        listOf("friend") to "sign_friend",
        listOf("friends") to "sign_friend",
        listOf("come") to "sign_come",
        listOf("here") to "sign_come",
        listOf("go") to "sign_go",
        listOf("going") to "sign_go",
        listOf("leave") to "sign_go",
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
        listOf("later") to "sign_later",
        listOf("morning") to "sign_morning",
        listOf("night") to "sign_night",
        listOf("evening") to "sign_night",
        listOf("we") to "sign_we",
        listOf("us") to "sign_we",
        listOf("our") to "sign_we",
        listOf("they") to "sign_they",
        listOf("them") to "sign_they",
        listOf("can") to "sign_can",
        listOf("able") to "sign_can",
        listOf("school") to "sign_school",
        listOf("college") to "sign_school",
        listOf("live") to "sign_live",
        listOf("stay") to "sign_live",
        listOf("from") to "sign_from",

        // People & Family
        listOf("mother") to "sign_mother",
        listOf("mom") to "sign_mother",
        listOf("mama") to "sign_mother",
        listOf("father") to "sign_father",
        listOf("dad") to "sign_father",
        listOf("papa") to "sign_father",
        listOf("brother") to "sign_brother",
        listOf("sister") to "sign_sister",
        listOf("baby") to "sign_baby",
        listOf("child") to "sign_child",
        listOf("kid") to "sign_child",
        listOf("children") to "sign_child",
        listOf("boy") to "sign_boy",
        listOf("girl") to "sign_girl",
        listOf("man") to "sign_man",
        listOf("woman") to "sign_woman",
        listOf("husband") to "sign_husband",
        listOf("wife") to "sign_wife",
        listOf("teacher") to "sign_teacher",
        listOf("student") to "sign_student",

        // Food, Drink & Daily Life
        listOf("eat") to "sign_eat",
        listOf("food") to "sign_eat",
        listOf("hungry") to "sign_hungry",
        listOf("coffee") to "sign_coffee",
        listOf("tea") to "sign_tea",
        listOf("milk") to "sign_milk",
        listOf("bread") to "sign_bread",
        listOf("fruit") to "sign_fruit",
        listOf("sweet") to "sign_sweet",
        listOf("bathroom") to "sign_bathroom",
        listOf("restroom") to "sign_bathroom",
        listOf("toilet") to "sign_bathroom",
        listOf("sleep") to "sign_sleep",
        listOf("bed") to "sign_sleep",
        listOf("phone") to "sign_phone",
        listOf("call") to "sign_phone",
        listOf("money") to "sign_money",
        listOf("pay") to "sign_money",
        listOf("cost") to "sign_money",
        listOf("buy") to "sign_buy",
        listOf("shop") to "sign_buy",
        listOf("store") to "sign_buy",
        listOf("read") to "sign_read",
        listOf("write") to "sign_write",
        listOf("book") to "sign_book",

        // Health, Safety & Travel
        listOf("tired") to "sign_tired",
        listOf("exhausted") to "sign_tired",
        listOf("sick") to "sign_sick",
        listOf("ill") to "sign_sick",
        listOf("hurt") to "sign_sick",
        listOf("pain") to "sign_sick",
        listOf("doctor") to "sign_doctor",
        listOf("hospital") to "sign_hospital",
        listOf("clinic") to "sign_hospital",
        listOf("medicine") to "sign_medicine",
        listOf("police") to "sign_police",
        listOf("danger") to "sign_danger",
        listOf("emergency") to "sign_danger",
        listOf("safe") to "sign_safe",
        listOf("careful") to "sign_careful",
        listOf("car") to "sign_car",
        listOf("drive") to "sign_car",
        listOf("bus") to "sign_bus",
        listOf("train") to "sign_train",

        // Feelings, Actions & Descriptions
        listOf("happy") to "sign_happy",
        listOf("glad") to "sign_happy",
        listOf("sad") to "sign_sad",
        listOf("upset") to "sign_sad",
        listOf("angry") to "sign_angry",
        listOf("mad") to "sign_angry",
        listOf("scared") to "sign_scared",
        listOf("afraid") to "sign_scared",
        listOf("excited") to "sign_excited",
        listOf("feel") to "sign_feel",
        listOf("feeling") to "sign_feel",
        listOf("beautiful") to "sign_beautiful",
        listOf("pretty") to "sign_beautiful",
        listOf("problem") to "sign_problem",
        listOf("issue") to "sign_problem",
        listOf("question") to "sign_question",
        listOf("ask") to "sign_question",
        listOf("answer") to "sign_answer",
        listOf("reply") to "sign_answer",
        listOf("remember") to "sign_remember",
        listOf("forget") to "sign_forget",
        listOf("forgot") to "sign_forget",
        listOf("give") to "sign_give",
        listOf("take") to "sign_take",
        listOf("open") to "sign_open",
        listOf("close") to "sign_close",
        listOf("shut") to "sign_close",
        listOf("walk") to "sign_walk",
        listOf("run") to "sign_run",
        listOf("sit") to "sign_sit",
        listOf("stand") to "sign_stand",
        listOf("right") to "sign_right",
        listOf("correct") to "sign_right",
        listOf("wrong") to "sign_wrong",
        listOf("mistake") to "sign_wrong",
        listOf("hot") to "sign_hot",
        listOf("warm") to "sign_hot",
        listOf("cold") to "sign_cold",
        listOf("cool") to "sign_cold",
        listOf("big") to "sign_big",
        listOf("large") to "sign_big",
        listOf("small") to "sign_small",
        listOf("little") to "sign_small",
        listOf("fast") to "sign_fast",
        listOf("quick") to "sign_fast",
        listOf("slow") to "sign_slow",
        listOf("easy") to "sign_easy",
        listOf("hard") to "sign_hard",
        listOf("difficult") to "sign_hard",
        listOf("new") to "sign_new",
        listOf("old") to "sign_old",
        listOf("clean") to "sign_clean",
        listOf("dirty") to "sign_dirty",
        listOf("same") to "sign_same",
        listOf("similar") to "sign_same",
        listOf("different") to "sign_different",
        listOf("birthday") to "sign_birthday",
        listOf("congratulations") to "sign_congrats",

        // Numbers as spoken words
        listOf("zero") to "sign_num_0",
        listOf("one") to "sign_num_1",
        listOf("two") to "sign_num_2",
        listOf("three") to "sign_num_3",
        listOf("four") to "sign_num_4",
        listOf("five") to "sign_num_5",
        listOf("six") to "sign_num_6",
        listOf("seven") to "sign_num_7",
        listOf("eight") to "sign_num_8",
        listOf("nine") to "sign_num_9",
        listOf("ten") to "sign_num_10",

        // Additional everyday words & conversational sentences
        listOf("soon") to "sign_soon",
        listOf("shortly") to "sign_soon",
        listOf("yesterday") to "sign_yesterday",
        listOf("day") to "sign_day",
        listOf("days") to "sign_day",
        listOf("week") to "sign_week",
        listOf("together") to "sign_together",
        listOf("alone") to "sign_alone",
        listOf("solo") to "sign_alone",
        listOf("busy") to "sign_busy",
        listOf("free") to "sign_free",
        listOf("available") to "sign_free",
        listOf("late") to "sign_late",
        listOf("delayed") to "sign_late",
        listOf("early") to "sign_early",
        listOf("inside") to "sign_inside",
        listOf("outside") to "sign_outside",
        listOf("left") to "sign_left",
        listOf("straight") to "sign_straight",
        listOf("ahead") to "sign_straight",
        listOf("near") to "sign_near",
        listOf("far") to "sign_far",
        listOf("breakfast") to "sign_breakfast",
        listOf("lunch") to "sign_lunch",
        listOf("dinner") to "sign_dinner",
        listOf("rain") to "sign_rain",
        listOf("sun") to "sign_sun",
        listOf("sunny") to "sign_sun",
        listOf("hope") to "sign_hope",
        listOf("try") to "sign_try",
        listOf("find") to "sign_find",
        listOf("start") to "sign_start",
        listOf("begin") to "sign_start",
        listOf("bring") to "sign_bring",
        listOf("keep") to "sign_keep",
        listOf("use") to "sign_use",
        listOf("play") to "sign_play",
        listOf("rest") to "sign_rest",
        listOf("relax") to "sign_rest",
        listOf("share") to "sign_share",
        listOf("send") to "sign_send",
        listOf("message") to "sign_send",
        listOf("text") to "sign_send",
        listOf("agree") to "sign_agree",
        listOf("lost") to "sign_lost",
        listOf("missing") to "sign_lost",
        listOf("ticket") to "sign_ticket",
        listOf("travel") to "sign_travel",
        listOf("trip") to "sign_travel",
        listOf("cant") to "sign_no",
        listOf("wont") to "sign_no",
        listOf("youre") to "sign_you"
    )

    private val conversationalSigns: Map<String, SignDefinition> = listOf(
        convSign("sign_welcome", "WELCOME", "Warm welcome", "Greetings", true),
        convSign("sign_wait", "WAIT", "Wait a moment", "Conversation", true),
        convSign("sign_bad", "BAD", "Not good / Bad", "Conversation", true),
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
        convSign("sign_room", "ROOM", "Room / Space", "Daily Life", true),
        convSign("sign_family", "FAMILY", "Family members", "People", true),
        convSign("sign_friend", "FRIEND", "Close friend", "People", true),
        convSign("sign_eat", "EAT / FOOD", "Meal / Food", "Daily Life", true),
        convSign("sign_hungry", "HUNGRY", "Wanting food", "Daily Life", true),
        convSign("sign_coffee", "COFFEE", "Coffee drink", "Daily Life", true),
        convSign("sign_tea", "TEA", "Tea drink", "Daily Life", true),
        convSign("sign_milk", "MILK", "Milk drink", "Daily Life", true),
        convSign("sign_bread", "BREAD", "Bread / Loaf", "Daily Life", true),
        convSign("sign_fruit", "FRUIT", "Fresh fruit", "Daily Life", true),
        convSign("sign_sweet", "SWEET", "Sweet taste", "Daily Life", true),
        convSign("sign_happy", "HAPPY", "Joyful feeling", "Feelings", true),
        convSign("sign_sad", "SAD", "Feeling down", "Feelings", true),
        convSign("sign_angry", "ANGRY", "Upset / Angry", "Feelings", true),
        convSign("sign_scared", "SCARED", "Afraid / Scared", "Feelings", true),
        convSign("sign_excited", "EXCITED", "Eager / Excited", "Feelings", true),
        convSign("sign_beautiful", "BEAUTIFUL", "Lovely / Pretty", "Description", true),
        convSign("sign_come", "COME", "Come toward me", "Actions", true),
        convSign("sign_go", "GO", "Move / Head out", "Actions", true),
        convSign("sign_see", "SEE", "Look / Notice", "Actions", true),
        convSign("sign_hear", "HEAR", "Listen / Sound", "Actions", false),
        convSign("sign_sign", "SIGN", "Sign language", "Conversation", true),
        convSign("sign_finish", "FINISH", "Completed / Done", "Conversation", true),
        convSign("sign_time", "TIME", "Time / Clock", "Time", true),
        convSign("sign_today", "TODAY / NOW", "Right now / Today", "Time", true),
        convSign("sign_tomorrow", "TOMORROW", "Next day", "Time", true),
        convSign("sign_later", "LATER", "Afterward / Later", "Time", true),
        convSign("sign_morning", "MORNING", "Morning time", "Time", true),
        convSign("sign_night", "NIGHT", "Evening / Night", "Time", true),
        convSign("sign_we", "WE / US", "You and me", "Pronouns", true),
        convSign("sign_they", "THEY", "Other people", "Pronouns", true),
        convSign("sign_can", "CAN", "Able to do", "Conversation", true),
        convSign("sign_school", "SCHOOL", "School / Class", "Daily Life", true),
        convSign("sign_live", "LIVE", "Reside / Life", "Daily Life", true),
        convSign("sign_from", "FROM", "Origin / Place", "Conversation", true),
        convSign("sign_bathroom", "BATHROOM", "Restroom / Toilet", "Essentials", true),
        convSign("sign_tired", "TIRED", "Need rest", "Feelings", true),
        convSign("sign_sick", "SICK / HURT", "Unwell or in pain", "Health", true),
        convSign("sign_doctor", "DOCTOR", "Doctor / Medical", "Health", true),
        convSign("sign_hospital", "HOSPITAL", "Hospital / Clinic", "Health", true),
        convSign("sign_medicine", "MEDICINE", "Medicine / Care", "Health", true),
        convSign("sign_police", "POLICE", "Police / Officer", "Safety", false),
        convSign("sign_danger", "DANGER", "Hazard / Emergency", "Safety", true),
        convSign("sign_safe", "SAFE", "Safe / Protected", "Safety", true),
        convSign("sign_careful", "CAREFUL", "Be careful", "Safety", true),
        convSign("sign_car", "CAR / DRIVE", "Vehicle / Drive", "Travel", true),
        convSign("sign_bus", "BUS", "Public bus", "Travel", true),
        convSign("sign_train", "TRAIN", "Train / Rail", "Travel", true),
        convSign("sign_phone", "PHONE / CALL", "Phone or call", "Daily Life", true),
        convSign("sign_money", "MONEY / PAY", "Money or payment", "Daily Life", true),
        convSign("sign_buy", "BUY / SHOP", "Purchase / Store", "Daily Life", true),
        convSign("sign_read", "READ", "Read text", "Actions", true),
        convSign("sign_write", "WRITE", "Write down", "Actions", true),
        convSign("sign_book", "BOOK", "Book / Notebook", "Daily Life", true),
        convSign("sign_sleep", "SLEEP", "Sleep / Bed", "Daily Life", true),
        convSign("sign_feel", "FEEL", "Emotion / Sensation", "Feelings", true),
        convSign("sign_problem", "PROBLEM", "Issue / Trouble", "Conversation", true),
        convSign("sign_right", "RIGHT", "Correct / True", "Conversation", true),
        convSign("sign_wrong", "WRONG", "Incorrect / Mistake", "Conversation", true),
        convSign("sign_hot", "HOT", "High temperature", "Daily Life", true),
        convSign("sign_cold", "COLD", "Chilly / Cold", "Daily Life", true),
        convSign("sign_big", "BIG", "Large size", "Description", true),
        convSign("sign_small", "SMALL", "Little size", "Description", true),
        convSign("sign_fast", "FAST", "Quick / Fast", "Description", true),
        convSign("sign_slow", "SLOW", "Take it slow", "Description", true),
        convSign("sign_easy", "EASY", "Simple / Easy", "Description", true),
        convSign("sign_hard", "HARD", "Difficult / Hard", "Description", true),
        convSign("sign_new", "NEW", "Brand new", "Description", true),
        convSign("sign_old", "OLD", "Older / Aged", "Description", true),
        convSign("sign_clean", "CLEAN", "Clean / Tidy", "Description", true),
        convSign("sign_dirty", "DIRTY", "Messy / Dirty", "Description", true),
        convSign("sign_mother", "MOTHER", "Mom / Mother", "People", true),
        convSign("sign_father", "FATHER", "Dad / Father", "People", true),
        convSign("sign_brother", "BROTHER", "Male sibling", "People", true),
        convSign("sign_sister", "SISTER", "Female sibling", "People", true),
        convSign("sign_baby", "BABY", "Infant / Baby", "People", true),
        convSign("sign_child", "CHILD", "Young child", "People", true),
        convSign("sign_boy", "BOY", "Boy / Young male", "People", true),
        convSign("sign_girl", "GIRL", "Girl / Young female", "People", true),
        convSign("sign_man", "MAN", "Adult man", "People", true),
        convSign("sign_woman", "WOMAN", "Adult woman", "People", true),
        convSign("sign_husband", "HUSBAND", "Spouse (husband)", "People", true),
        convSign("sign_wife", "WIFE", "Spouse (wife)", "People", true),
        convSign("sign_teacher", "TEACHER", "Instructor / Teacher", "People", true),
        convSign("sign_student", "STUDENT", "Learner / Student", "People", true),
        convSign("sign_question", "QUESTION", "Ask a question", "Questions", true),
        convSign("sign_answer", "ANSWER", "Reply / Answer", "Conversation", true),
        convSign("sign_remember", "REMEMBER", "Keep in mind", "Conversation", true),
        convSign("sign_forget", "FORGET", "Slip from mind", "Conversation", true),
        convSign("sign_give", "GIVE", "Hand over / Give", "Actions", true),
        convSign("sign_take", "TAKE", "Grab / Take", "Actions", true),
        convSign("sign_open", "OPEN", "Open up", "Actions", true),
        convSign("sign_close", "CLOSE", "Shut / Close", "Actions", true),
        convSign("sign_walk", "WALK", "Walk / Stroll", "Actions", true),
        convSign("sign_run", "RUN", "Run fast", "Actions", true),
        convSign("sign_sit", "SIT", "Take a seat", "Actions", true),
        convSign("sign_stand", "STAND", "Stand up", "Actions", true),
        convSign("sign_same", "SAME", "Alike / Same", "Conversation", true),
        convSign("sign_different", "DIFFERENT", "Not the same", "Conversation", true),
        convSign("sign_birthday", "BIRTHDAY", "Happy birthday", "Celebration", true),
        convSign("sign_congrats", "CONGRATS", "Congratulations", "Celebration", true),
        convSign("sign_num_0", "0", "Number zero", "Numbers", false),
        convSign("sign_num_1", "1", "Number one", "Numbers", false),
        convSign("sign_num_2", "2", "Number two", "Numbers", false),
        convSign("sign_num_3", "3", "Number three", "Numbers", false),
        convSign("sign_num_4", "4", "Number four", "Numbers", false),
        convSign("sign_num_5", "5", "Number five", "Numbers", false),
        convSign("sign_num_6", "6", "Number six", "Numbers", false),
        convSign("sign_num_7", "7", "Number seven", "Numbers", false),
        convSign("sign_num_8", "8", "Number eight", "Numbers", false),
        convSign("sign_num_9", "9", "Number nine", "Numbers", false),
        convSign("sign_num_10", "10", "Number ten", "Numbers", true),
        convSign("sign_soon", "SOON", "In a little while", "Time", true),
        convSign("sign_yesterday", "YESTERDAY", "Previous day", "Time", true),
        convSign("sign_day", "DAY", "Day / Daytime", "Time", true),
        convSign("sign_week", "WEEK", "Seven days", "Time", true),
        convSign("sign_together", "TOGETHER", "With each other", "Conversation", true),
        convSign("sign_alone", "ALONE", "By oneself", "Conversation", true),
        convSign("sign_busy", "BUSY", "Occupied / Busy", "Daily Life", true),
        convSign("sign_free", "FREE", "Available / Free", "Daily Life", true),
        convSign("sign_late", "LATE", "Running late", "Time", true),
        convSign("sign_early", "EARLY", "Ahead of time", "Time", true),
        convSign("sign_inside", "INSIDE", "Indoors / Inside", "Directions", true),
        convSign("sign_outside", "OUTSIDE", "Outdoors / Outside", "Directions", true),
        convSign("sign_left", "LEFT", "To the left", "Directions", true),
        convSign("sign_straight", "STRAIGHT", "Straight ahead", "Directions", true),
        convSign("sign_near", "NEAR", "Close by", "Directions", true),
        convSign("sign_far", "FAR", "Long distance", "Directions", true),
        convSign("sign_breakfast", "BREAKFAST", "Morning meal", "Daily Life", true),
        convSign("sign_lunch", "LUNCH", "Midday meal", "Daily Life", true),
        convSign("sign_dinner", "DINNER", "Evening meal", "Daily Life", true),
        convSign("sign_rain", "RAIN", "Rainy weather", "Weather", true),
        convSign("sign_sun", "SUN", "Bright sunshine", "Weather", true),
        convSign("sign_hope", "HOPE", "Wish / Hope", "Feelings", true),
        convSign("sign_try", "TRY", "Attempt / Try", "Actions", true),
        convSign("sign_find", "FIND", "Discover / Locate", "Actions", true),
        convSign("sign_start", "START", "Begin / Start", "Actions", true),
        convSign("sign_bring", "BRING", "Carry here", "Actions", true),
        convSign("sign_keep", "KEEP", "Hold onto", "Actions", true),
        convSign("sign_use", "USE", "Make use of", "Actions", true),
        convSign("sign_play", "PLAY", "Play / Game", "Actions", true),
        convSign("sign_rest", "REST", "Take a break", "Health", true),
        convSign("sign_share", "SHARE", "Share with others", "Conversation", true),
        convSign("sign_send", "SEND", "Send a message", "Actions", true),
        convSign("sign_agree", "AGREE", "Same mind / Agree", "Conversation", true),
        convSign("sign_lost", "LOST", "Lost / Cannot find", "Safety", true),
        convSign("sign_ticket", "TICKET", "Travel or entry pass", "Travel", true),
        convSign("sign_travel", "TRAVEL", "Trip / Journey", "Travel", true)
    ).associateBy { it.id }

    fun translate(input: String): List<SignTranscriptToken> {
        val sanitized = com.example.security.InputSanitizer.sanitizeReplyInput(input)
        val cleanedWords = sanitized
            .split(Regex("\\s+"))
            .map { it.lowercase().replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotEmpty() }
            .take(MAX_TRANSLATION_WORDS)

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
                // Omit English articles/copulas when other words are present (authentic ASL gloss)
                if (word in aslOmittedFillers && cleanedWords.size > 1) {
                    index++
                    continue
                }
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
        return conversationalSigns[signId] ?: dictionary.getById(signId)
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
        private const val MAX_TRANSLATION_WORDS = 120

        fun gestureInstruction(signId: String): String = when (signId) {
            "sign_hello" -> "Raise open hand near forehead or shoulder and wave"
            "sign_welcome" -> "Sweep flat open palm smoothly inward toward your waist"
            "sign_wait" -> "Hold both open curved hands up and wiggle fingertips lightly"
            "sign_thank_you" -> "Touch chin with flat fingertips and sweep hand forward"
            "sign_please" -> "Place flat palm on chest and rub in a gentle circle"
            "sign_sorry" -> "Make a closed fist over chest and rub in a circle"
            "sign_help" -> "Place thumbs-up fist on flat open palm and lift together"
            "sign_water" -> "Form a 'W' (3 fingers up) and tap chin twice with index"
            "sign_stop" -> "Slice flat hand edge sharply down onto opposite open palm"
            "sign_yes" -> "Make a closed 'S' fist and nod it forward twice"
            "sign_no" -> "Tap index and middle fingertips onto thumb tip together"
            "sign_good" -> "Touch chin with flat hand, then lower onto open palm"
            "sign_bad" -> "Touch chin with flat hand, then flip palm down sharply"
            "sign_ok" -> "Pinch thumb and index into a circle with 3 fingers up"
            "sign_love" -> "Extend thumb, index finger, and pinky together (ILY)"
            "sign_more" -> "Pinch fingertips of both hands and tap them together"
            "sign_peace" -> "Hold index and middle fingers upright in a 'V' shape"

            // Pronouns, Questions & Conversation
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
            "sign_room" -> "Hold flat palms facing each other, then turn to form box walls"
            "sign_family" -> "Make 'F' circles with both hands and sweep outward into a full circle"
            "sign_friend" -> "Hook both index fingers together, flip wrists, and hook again"
            "sign_come" -> "Point both index fingers upward/forward and beckon toward chest"
            "sign_go" -> "Point both index fingers forward in an arc away from your body"
            "sign_see" -> "Hold 'V' fingers near eyes, then point forward toward what you see"
            "sign_hear" -> "Cup or tap index finger neatly right beside your ear"
            "sign_sign" -> "Alternate circling both upright index fingers forward in the air"
            "sign_finish" -> "Hold both '5' hands upright and flick wrists outward briskly"
            "sign_time" -> "Tap bent index finger twice onto the top of your opposite wrist"
            "sign_today" -> "Drop both flat/Y palms gently downward twice in front of waist"
            "sign_tomorrow" -> "Touch cheek with thumb of 'A' fist and arc forward"
            "sign_later" -> "Touch 'L' thumb to chest/palm and pivot index forward"
            "sign_morning" -> "Tuck opposite hand under elbow and raise flat palm up like sunrise"
            "sign_night" -> "Curve dominant hand downward over the back of opposite wrist"
            "sign_we" -> "Point index finger from one shoulder around chest to opposite shoulder"
            "sign_they" -> "Point index finger forward and sweep smoothly from left to right"
            "sign_can" -> "Hold both 'S' fists side-by-side and nod them firmly downward"
            "sign_school" -> "Clap open palms together firmly twice in front of chest"
            "sign_live" -> "Place both 'A' thumbs at waist and slide upward along torso"
            "sign_from" -> "Touch index knuckle to opposite upright index and pull back"

            // People, Food, Health & Safety
            "sign_mother" -> "Open spread '5' hand and tap thumb lightly onto your chin twice"
            "sign_father" -> "Open spread '5' hand and tap thumb lightly onto your forehead twice"
            "sign_brother" -> "Touch 'L' thumb near forehead, then lower onto opposite index finger"
            "sign_sister" -> "Touch 'A' thumb to chin, then lower onto opposite index finger"
            "sign_baby" -> "Rest forearms together as if cradling and rock gently side-to-side"
            "sign_child" -> "Pat flat palm gently downward twice as if showing child height"
            "sign_boy" -> "Pinch fingertips near forehead like grabbing a cap brim twice"
            "sign_girl" -> "Trace thumb of closed 'A' fist downward along jawline toward chin"
            "sign_man" -> "Touch spread thumb to forehead and bring flat palm to chest"
            "sign_woman" -> "Touch spread thumb to chin and bring flat palm to chest"
            "sign_husband" -> "Touch forehead, then clasp both hands together smoothly"
            "sign_wife" -> "Touch chin, then clasp both hands together smoothly"
            "sign_teacher" -> "Pinch flat 'O' hands at temples, move forward, then push palms down"
            "sign_student" -> "Lift pinched hand from open palm to forehead, then sweep down"
            "sign_eat" -> "Pinch fingers into a flat 'O' and tap twice toward your mouth"
            "sign_hungry" -> "Curve hand into a 'C' and slide downward from throat to chest"
            "sign_coffee" -> "Stack closed 'S' fists and rotate top fist like grinding beans"
            "sign_tea" -> "Dip pinched 'F' fingertips into opposite 'O' cup in small circles"
            "sign_milk" -> "Squeeze closed fist open and shut twice like milking"
            "sign_bread" -> "Slice edge of dominant hand downward across back of opposite hand"
            "sign_fruit" -> "Twist 'F' circle fingertips lightly against your cheek twice"
            "sign_sweet" -> "Brush extended fingers gently downward from lower lip twice"
            "sign_bathroom" -> "Form a 'T' hand (thumb under index) and shake wrist side-to-side"
            "sign_tired" -> "Place curved fingertips on chest and drop elbows gently downward"
            "sign_sick" -> "Touch bent middle finger to forehead and other hand to stomach"
            "sign_doctor" -> "Tap 'M' or 'D' fingertips gently onto opposite inner wrist twice"
            "sign_hospital" -> "Trace a small '+' cross on upper arm with extended 'H' fingers"
            "sign_medicine" -> "Circle middle fingertip gently inside opposite open palm"
            "sign_police" -> "Tap curved 'C' hand neatly against left shoulder badge area"
            "sign_danger" -> "Brush thumbs-up fist sharply upward past opposite clenched arm"
            "sign_safe" -> "Cross clenched 'S' fists at chest and uncross outward firmly"
            "sign_careful" -> "Tap stacked 'K' fingers together smoothly downward twice"
            "sign_car" -> "Hold both 'S' fists like gripping a steering wheel and turn gently"
            "sign_bus" -> "Hold 'B' hand up and pull backward smoothly beside ear"
            "sign_train" -> "Rub extended 'H' fingers back-and-forth over opposite 'H' fingers"
            "sign_phone" -> "Make a 'Y' hand (thumb & pinky out) and hold beside ear and chin"
            "sign_money" -> "Tap flat 'O' fingers twice onto the open palm of opposite hand"
            "sign_buy" -> "Tap back of hand on open palm, then sweep flat 'O' outward"
            "sign_read" -> "Move 'V' fingertips down and across opposite open flat palm"
            "sign_write" -> "Pinch fingers like holding a pen and write across opposite palm"
            "sign_book" -> "Press flat palms together, then open them flat like book covers"
            "sign_sleep" -> "Hold spread hand in front of face and close fingers while lowering"

            // Feelings, Actions & Descriptions
            "sign_happy" -> "Brush flat palm upward twice over your heart/chest"
            "sign_sad" -> "Hold both spread hands in front of face and slide gently downward"
            "sign_angry" -> "Curve fingers into a claw in front of stomach/face and pull out"
            "sign_scared" -> "Hold fists at sides and open palms suddenly inward at chest"
            "sign_excited" -> "Alternate brushing bent middle fingers upward on chest"
            "sign_feel" -> "Brush middle fingertip smoothly upward along center of chest"
            "sign_beautiful" -> "Circle open '5' hand around face and close fingertips to 'O'"
            "sign_problem" -> "Twist both bent 'V' knuckles together firmly in front of chest"
            "sign_question" -> "Trace a question mark curve in the air with your index finger"
            "sign_answer" -> "Point both index fingers near lips and arc forward together"
            "sign_remember" -> "Touch 'A' thumb to forehead, then bring down onto opposite thumb"
            "sign_forget" -> "Wipe flat fingertips across forehead outward into a closed fist"
            "sign_give" -> "Hold flat 'O' pinched fingers and sweep smoothly forward toward listener"
            "sign_take" -> "Reach open spread hand out and pull back closing into a fist"
            "sign_open" -> "Hold flat palms together side-by-side and swing both hands open"
            "sign_close" -> "Swing open flat hands smoothly inward until fingers meet"
            "sign_walk" -> "Step flat palms alternately forward like walking feet"
            "sign_run" -> "Hook index into opposite thumb 'L' and wiggle forward briskly"
            "sign_sit" -> "Hook 'H' fingers downward across top of opposite 'H' fingers"
            "sign_stand" -> "Place inverted 'V' fingertips upright on opposite open palm"
            "sign_right" -> "Hold upright index fingers together and bring one down cleanly"
            "sign_wrong" -> "Tap 'Y' hand knuckles gently against the tip of your chin"
            "sign_hot" -> "Hold curved claw hand at mouth and turn outward briskly"
            "sign_cold" -> "Hold both closed 'S' fists near shoulders and shiver lightly"
            "sign_big" -> "Hold 'L' hands facing inward and pull them wide apart"
            "sign_small" -> "Hold flat palms facing each other and push closely together"
            "sign_fast" -> "Pull extended thumb-tucked index fingers back briskly"
            "sign_slow" -> "Slide flat palm smoothly and slowly up opposite forearm"
            "sign_easy" -> "Brush curved fingers upward twice off opposite fingertips"
            "sign_hard" -> "Strike bent 'V' knuckles firmly down onto opposite bent 'V'"
            "sign_new" -> "Scoop curved palm smoothly across opposite flat open palm"
            "sign_old" -> "Hold 'C' fist at chin and pull downward slightly into 'S'"
            "sign_clean" -> "Slide flat palm smoothly across opposite open palm outward"
            "sign_dirty" -> "Place back of hand under chin and wiggle spread fingers"
            "sign_same" -> "Extend 'Y' hand forward and slide smoothly side-to-side"
            "sign_different" -> "Cross index fingers lightly, then pull them apart cleanly"
            "sign_birthday" -> "Touch middle finger to chin, then chest (or pat chin to heart)"
            "sign_congrats" -> "Clasp both hands together cheerfully and shake lightly"
            "sign_num_0" -> "Form a clean circle touching all fingertips to thumb ('0')"
            "sign_num_1" -> "Hold index finger straight upright ('1')"
            "sign_num_2" -> "Hold index and middle fingers upright in a 'V' ('2')"
            "sign_num_3" -> "Hold thumb, index, and middle fingers extended ('3')"
            "sign_num_4" -> "Hold all four fingers upright with thumb tucked ('4')"
            "sign_num_5" -> "Open all five fingers spread wide ('5')"
            "sign_num_6" -> "Touch pinky tip to thumb with three fingers up ('6')"
            "sign_num_7" -> "Touch ring fingertip to thumb with three fingers up ('7')"
            "sign_num_8" -> "Touch middle fingertip to thumb with three fingers up ('8')"
            "sign_num_9" -> "Touch index tip to thumb with three fingers up ('9')"
            "sign_num_10" -> "Hold thumbs-up 'A' hand and wiggle wrist side-to-side ('10')"
            "sign_soon" -> "Hold 'F' or index finger near chin and twist wrist forward twice"
            "sign_yesterday" -> "Touch 'A' thumb to cheek, then rock backward toward ear"
            "sign_day" -> "Hold index finger upright on opposite horizontal forearm and arc down"
            "sign_week" -> "Slide upright index finger smoothly across opposite open palm"
            "sign_together" -> "Press both 'A' fists side-by-side and circle forward together"
            "sign_alone" -> "Hold upright index finger in front and trace a small circle"
            "sign_busy" -> "Tap 'B' hand edge back-and-forth across opposite closed fist"
            "sign_free" -> "Cross both 'F' hands at chest, then turn outward smoothly"
            "sign_late" -> "Drop flat open hand backward at waist side twice"
            "sign_early" -> "Slide bent middle finger cleanly over back of opposite fist"
            "sign_inside" -> "Dip pinched flat-O fingers smoothly into opposite cupped C-hand"
            "sign_outside" -> "Pull pinched hand out of opposite C-hand and open fingers"
            "sign_left" -> "Hold upright 'L' hand and turn smoothly toward your left"
            "sign_straight" -> "Point flat 'B' hand forward and slide straight ahead"
            "sign_near" -> "Bring bent palm closely in front of opposite stationary bent palm"
            "sign_far" -> "Start with 'A' fists together, then move one smoothly forward"
            "sign_breakfast" -> "Sign 'EAT' at mouth, then raise open palm like 'MORNING'"
            "sign_lunch" -> "Sign 'EAT' at mouth, then tap 'L' thumb cleanly to chin"
            "sign_dinner" -> "Sign 'EAT' at mouth, then tap 'D' hand gently to chin"
            "sign_rain" -> "Hold both claw hands high and lower fingers gently like falling rain"
            "sign_sun" -> "Trace a small circle near forehead, then open fingers wide downward"
            "sign_hope" -> "Hold open hands facing each other and bend fingers together twice"
            "sign_try" -> "Push both 'T' fists smoothly forward and slightly downward"
            "sign_find" -> "Pinch index and thumb together while lifting upward cleanly"
            "sign_start" -> "Place index between opposite index and middle fingers and twist"
            "sign_bring" -> "Hold both flat palms upward and sweep smoothly toward yourself"
            "sign_keep" -> "Place stacked 'K' fingers firmly on top of opposite 'K' hand"
            "sign_use" -> "Circle upright 'U' hand gently forward in front of chest"
            "sign_play" -> "Hold both 'Y' hands up and shake wrists cheerfully"
            "sign_rest" -> "Cross flat open palms gently across your chest/shoulders"
            "sign_share" -> "Sweep flat hand edge side-to-side over opposite vertical palm"
            "sign_send" -> "Slide bent fingertips off back of opposite hand outward"
            "sign_agree" -> "Touch forehead with index, then drop both index fingers parallel"
            "sign_lost" -> "Hold both spread hands up and drop wrists apart helplessly"
            "sign_ticket" -> "Pinch 'V' fingers briskly across edge of opposite flat palm"
            "sign_travel" -> "Move bent 'V' hand forward in small gentle arcs"

            else -> "Show fingerspelled handshape clearly at chest height"
        }
    }
}
