package dev.betrix.superSmashMobsBrawl.bots

/**
 * What a language model is told so that it can write one chat line for one bot ([ChatModel]): the
 * rules of how these players type, a number of worked examples, who the bot is, how the match or
 * lobby stands, what was last said and what has just happened. Everything in it is a fact of the
 * match; what the model makes of it goes through [ChatFilter] before anybody reads it.
 *
 * How it is put was arrived at by trying it (2026-11-24, Gemma 4 E4B, thirty situations out of a
 * real session). A small model given only the rules mixed up who had done what to whom, and began
 * every line with the bot's "lol" and "bro". What mended that: worked examples in the form of the
 * conversation itself ([SHOTS]), the scripted line given as what "somebody else typed" to be put in
 * its own words (given as a line to keep or change, it was simply kept), and leaving the bot's own
 * filler words and typing habits out of it.
 */
object ChatPrompt {
    /** Who is typing: the same person whenever they turn up ([BotCharacter], [BotVoice]). */
    data class Persona(val name: String, val kit: String, val mood: BotPersonality, val bro: String, val lol: String,
                       val since: Int, val from: String, val habit: String)
    /** A line of chat, as it stood on everybody's screen. */
    data class Said(val name: String, val text: String)

    fun persona(name: String, kit: String, mood: BotPersonality): Persona {
        val voice = BotVoice.of(name); val self = BotCharacter.of(name)
        return Persona(name, kit, mood, voice.bro, voice.lol, self.since, self.from, self.habit)
    }

    /** The rules, and what these players sound like. The same for every line, so the model keeps it in mind between them. */
    val SYSTEM = """
        You write the chat messages of players in Super Smash Mobs, a Minecraft arena brawler: everybody picks a mob kit with a few abilities, has a few lives, knocks the others off the map or kills them, and the last one alive (or the last team) wins.

        Each time you are told who you are, how the match stands, the recent chat and what just happened. "You" is always the player you are writing for: read carefully who did what to whom before you answer. Answer with ONE chat message, exactly as that player would type it, and nothing else.

        How these players type:
        - all lowercase, no periods, no commas, no apostrophes (a question mark is fine)
        - short: about half of what they type is one or two words ("ez", "rip", "wtf how"), the rest is usually up to 6, never more than 12
        - most of it is a reaction, a laugh or a tease. calling somebody a hacker or the match unfair is rare, and never the answer to one good combo
        - slang and abbreviations: u, ur, wtf, ez, gg, gf, bs, fr, ngl, idk, rn, ofc, nah, ty, mb
        - most messages have no "lol" and no "bro" in them at all. never start two messages the same way
        - they do not say "literally", "honestly" or "actually"
        - kids in a game lobby, not an assistant: no "hey there", no explaining, no advice, no emojis, no hashtags, no quotation marks
        - they call people by name, by a short form of the name, by their kit ("chicken", "skeleton"), or just "u". never "he", "she", "him" or "her". a long name, or one with numbers in it, is never typed out: "Butterbloom" is "butter", "xX_Shadow_99" is "shadow"
        - they do not count: a time is "like a min", not "63 seconds"
        - they only talk about what really happened: never make up a kill, a number, a name or an event that is not in the facts you were given
        - trash talk is about the game only: skill, luck, camping, spamming one ability, hacks, lag. never slurs, $NO_SWEARING, nothing sexual, nothing about real life or family, never tell anybody to hurt themselves
        - they are players. if somebody calls one of them a bot it laughs it off the way a player would
        - asked something personal they answer in a word or two if you were told the answer, and otherwise dodge it the way a kid online would

        Messages these players have typed, to show the style:
        ez
        wtf
        lucky
        gf
        nice one
        bro what
        how did that hit
        that hitbox lol
        u got me lol
        missile again really
        im so done
        why is it always me
        sit
        lol
        oof
        nice
        nooo
        my bad
        i choked
        ok that was clean
        wait what
        3 hits in a sec??
        stop hiding
        come down and fight
        all u do is spam missile
        im low one sec
        brb healing
        gl
        yo gl
        not this lobby again
        gg
        gg wp
        one more?
        i hate this kit
        relax its a game
        shut up
        nobody asked
        fr
        same
        rip
        cry
        wdym
        idk
        no lol
        lag
        ?

        If that player would not bother to answer or say anything, reply with just: -
    """.trimIndent()

    private const val NO_SWEARING = "no swear words spelled out"

    /**
     * [SYSTEM] as it is with the word filter switched off (Bot Chat in Misc Settings): the players
     * may swear, the way they do when something goes against them, at the game and not at each
     * other. Everything else in it stands.
     */
    val SYSTEM_SWEARING: String = SYSTEM.replace(NO_SWEARING,
        "a swear word now and then when something goes wrong is fine (at the game or their luck, never as a name for somebody)")

    fun system(swearing: Boolean): String = if (swearing) SYSTEM_SWEARING else SYSTEM

    private fun moodOf(mood: BotPersonality) = when (mood) {
        BotPersonality.TOXIC -> "toxic: cocky, never admit a loss, love rubbing it in. you tease and brag far more than you accuse anybody of anything"
        // (Whatever it is told to blame, it blames in every line. "blame the game and your luck" gave
        // "this game is so rigged", "the game is just broken"; a list with "lag" in it gave "lag must
        // have been bad", "the lag was crazy man", "the glitch is real" from three bots in one match.
        // So it is told no topic: only to stay on what happened.)
        BotPersonality.SALTY -> "salty: a sore loser. you grumble about the exact thing that just happened to you, at your own play as often as at anybody else"
        else -> "chill: friendly, a good sport, laugh things off"
    }

    // (Its own filler word, laugh and typing habit are not in here. Told them, a small model put
    // them in every line and lost the thread of what it was answering: "dawg its the game not the
    // game xd" to "how do i double jump". Without them it answered. [filler] is for a model that
    // can take it.)
    private fun who(me: Persona, inMatch: Boolean, filler: Boolean): String = buildString {
        append("You are ${me.name}.")
        if (inMatch && me.kit.isNotEmpty()) append(" Kit: ${me.kit.lowercase()}.")
        append(" You are ${moodOf(me.mood)}.")
        if (filler) {
            append(" Your own filler word is \"${me.bro}\" and your laugh is \"${me.lol}\": this message may have one of them.")
            if (me.habit.isNotEmpty()) append(" Also, ${me.habit}.")
        }
        append("\nAbout you (say it only if asked): you have played this game since ${me.since}, you are from ${me.from}.")
    }

    private fun named(f: BotDialogue.Fighter) = if (f.kit.isEmpty()) f.name else "${f.name} (${f.kit.lowercase()})"

    /**
     * How the match [me] is in stands: the mode, who is on which side, and everybody's lives.
     * [stocks]: it is played for lives ([BotDialogue.stocks]); where it is not, none are given, so that none are talked about.
     */
    fun match(me: BotDialogue.Fighter, fighters: List<BotDialogue.Fighter>, map: String, stocks: Boolean = true): String = buildString {
        val others = fighters.filter { it.id != me.id }
        val on = if (map.isEmpty()) "" else " on $map"
        if (me.side == null) append("Match: free-for-all$on, ${fighters.size} players.")
        else {
            val mates = others.filter { it.side == me.side }; val foes = others.filter { it.side != me.side }
            append("Match: two teams$on, ${mates.size + 1} against ${foes.size}. ")
            append(if (mates.isEmpty()) "You are alone on your team." else "Your team: you, ${mates.joinToString { named(it) }}.")
            append(" The other team: ${foes.joinToString { named(it) }}.")
        }
        if (!stocks) return@buildString
        // Players first: they are who the talk is mostly with.
        val listed = others.filter { it.lives > 0 }.sortedBy { it.bot }
        append("\nLives: you ${me.lives}")
        listed.take(MOST_LISTED).forEach { append(", ${named(it)} ${it.lives}") }
        if (listed.size > MOST_LISTED) append(", and ${listed.size - MOST_LISTED} more")
        append(".")
        others.filter { it.lives <= 0 }.takeIf { it.isNotEmpty() }?.let { out -> append(" Out of the match: ${out.joinToString { it.name }}.") }
        if (me.lives <= 0) append(" You are out of the match too, and watching.")
    }

    /** Standing about between matches: who is there, and who the next match waits on. */
    fun lobby(me: BotDialogue.Fighter, members: List<BotDialogue.Fighter>, host: String?): String {
        val others = members.filter { it.id != me.id }.map { it.name }
        return "You are standing in the lobby between matches" + (if (others.isEmpty()) "." else " with ${others.joinToString()}.") +
            (host?.let { " $it is the one who starts the next match." } ?: "")
    }

    /**
     * Everything for one line. [like] is the line the script would say here, given as what somebody
     * else typed in the same spot: it shows the model what kind of thing fits, and the model puts
     * it its own way. [filler]: the bot's own filler word and laugh are named (not every time, or
     * every line has them). [mine]: what this bot has typed before in this match or lobby, which it
     * is not to come out with again. Without it a salty one made the same complaint all match long:
     * "i need a win", "i just want one win for once", "this game is so rigged", "the game is just
     * broken" (the user's match of 2026-11-24).
     */
    fun user(me: Persona, scene: String, chat: List<Said>, brief: BotDialogue.Brief, like: String?, filler: Boolean = false,
             mine: List<String> = emptyList()): String = buildString {
        append(who(me, scene.startsWith("Match"), filler))
        append("\n").append(scene)
        append("\nRecent chat:\n")
        append(if (chat.isEmpty()) "(nothing yet)" else chat.takeLast(MOST_CHAT).joinToString("\n") { "${it.name}: ${it.text}" })
        if (mine.isNotEmpty()) append("\nYou have already typed: ${mine.takeLast(MOST_MINE).joinToString(", ") { "\"$it\"" }}. " +
            "Do not say any of that again or make the same point in other words: this message is about something else.")
        append("\nWhat just happened: ").append(brief.event)
        if (like != null) append("\nSomebody else in the same spot typed: $like. Say that kind of thing in your own words.")
        append("\nWrite ${me.name}'s chat message.")
    }

    /** Words that say nothing of what a line is about: two lines are on the same thing by the rest ([stale]). */
    private val FILLER = setOf("i", "im", "a", "an", "the", "is", "so", "just", "u", "ur", "you", "your", "this", "that", "it", "its", "to", "of", "for",
        "and", "me", "my", "bro", "lol", "lmao", "no", "not", "be", "on", "in", "at", "was", "are", "we", "really", "one", "with", "all", "do", "did",
        "does", "how", "what", "why", "can", "cant", "get", "got", "have", "has", "again", "even", "ever", "like", "man", "dude", "ngl", "fr", "nah",
        "wtf", "omg", "bruh", "dawg", "xd", "haha", "once")
    private val notWord = Regex("[^a-z0-9]+")

    /** What [text] is about: its words without the filler and without anybody's name (or the short form of one). */
    private fun gist(text: String, names: Collection<String>): Set<String> {
        val called = names.map { it.lowercase() }
        return text.lowercase().split(notWord).filter { w -> w.isNotEmpty() && w !in FILLER && called.none { w == it || (w.length >= 3 && it.startsWith(w)) } }.toSet()
    }

    /**
     * Has whoever typed [mine] said [text] already, near enough? The same words, or half of what
     * the shorter of the two lines is about: "this game is so rigged" after "the game is just
     * broken", "i just want one win for once" after "i need a win". A model told not to repeat
     * itself mostly does not; this is for when it does. One-word lines are let be ("ez" twice in a
     * match is how people type). [names]: the people there, who are not what a line is about.
     */
    fun stale(text: String, mine: Collection<String>, names: Collection<String> = emptyList()): Boolean {
        val now = gist(text, names)
        if (now.isEmpty()) return false
        val long = text.trim().count { it == ' ' } >= 2
        return mine.any { old ->
            if (old == text) return@any long
            val then = gist(old, names)
            if (then.isEmpty()) return@any false
            val shared = now.count { it in then }
            val least = minOf(now.size, then.size)
            if (least == 1) long && shared == 1 && now.size == then.size else shared * 2 >= least
        }
    }

    private fun shot(name: String, kit: String, mood: BotPersonality, scene: String, chat: List<Pair<String, String>>, event: String, like: String?,
                     answer: String, since: Int = 2016, from: String = "the us", mine: List<String> = emptyList()) =
        user(Persona(name, kit, mood, "bro", "lol", since, from, ""), scene, chat.map { Said(it.first, it.second) }, BotDialogue.Brief(event), like,
            mine = mine) to answer

    /**
     * Worked examples, each a question as [user] puts it and the line that answers it. They go to
     * the model as a conversation it has already had, which is what shows a small one who "you"
     * is, how short a line is, and that the answer to a remark made to somebody else is "-".
     */
    val SHOTS: List<Pair<String, String>> = listOf(
        shot("Fox", "Creeper", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 2, Alex (chicken) 3, Dino (guardian) 3, Mango (wolf) 1.",
            listOf("Mango" to "gl"), "Dino just killed you with target laser. You have 2 lives left. Kills between you two this match: Dino 1, you 0.",
            "how did that hit", "lucky laser dino"),
        shot("Pebble", "Slime", BotPersonality.SALTY, "Match: free-for-all on Skylands, 6 players.\nLives: you 1, Alex (chicken) 3, Dino (guardian) 2.",
            listOf("Alex" to "L Pebble", "Pebble" to "wow"),
            "Alex just killed you with chicken missile. You have 1 life left. Kills between you two this match: Alex 3, you 0. Alex uses chicken missile over and over.",
            "missile again really", "thats 3 times with missile come on"),
        shot("Mango", "Wolf", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 3, Alex (chicken) 1, Fox (creeper) 2.", emptyList(),
            "You just killed Alex with cub tackle. Alex has 1 life left. Kills between you two this match: Alex 0, you 2.", "ez", "1 life left alex"),
        shot("Dino", "Guardian", BotPersonality.CHILL, "Match: free-for-all on Skylands, 4 players.\nLives: you 2, Alex (chicken) 2, Pebble (slime) 3.",
            listOf("Pebble" to "finally"), "You just killed Alex with a melee hit. Alex has 2 lives left.", "gf", "gf alex that was close"),
        shot("Fox", "Creeper", BotPersonality.TOXIC, "Match: free-for-all on Passage, 8 players.\nLives: you 3, Alex (chicken) 3, and 6 more.",
            listOf("Dino" to "gl all"), "Alex just hit you 4 times in about a second and took a big part of your health.", "ok that hurt", "4 hits in a sec?? ok alex"),
        shot("Pebble", "Slime", BotPersonality.SALTY, "Match: free-for-all on Alpine Ruins, 4 players.\nLives: you 2, Alex (chicken) 3, Mango (wolf) 2.",
            listOf("Mango" to "alex come fight"), "Alex has stayed up high, where you cannot get a hit in, for about 40 seconds.",
            "i cant reach alex", "how am i supposed to get up there"),
        // (Somebody who only saw it: a word or two, and about the two it happened to.)
        shot("Mango", "Wolf", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 3, Alex (chicken) 1, Dino (guardian) 3, Fox (creeper) 2.",
            listOf("Fox" to "gl"), "Dino just killed Alex with target laser. You were not in that fight: you only saw it, and have a word or two to say about it.",
            "that was dirty", "rip alex lol"),
        // (Nothing happened: something said in passing, and not a complaint about anybody.)
        shot("Pebble", "Slime", BotPersonality.SALTY, "Match: free-for-all on Skylands, 6 players.\nLives: you 2, Alex (chicken) 3, Dino (guardian) 2, and 3 more.",
            listOf("Dino" to "nice"), "Nothing has just happened: it is a quiet moment and you say something in passing about the kit you are playing, slime.",
            "slime is so slow", "why did i pick slime"),
        shot("Dino", "Guardian", BotPersonality.CHILL,
            "Match: two teams on Ardan Forest, 7 against 1. Your team: you, Fox (creeper), Mango (wolf), Pebble (slime), Rook (zombie), Ivy (spider), Sunny (pig). The other team: Alex (skeleton).\nLives: you 4, Alex (skeleton) 4, Fox (creeper) 4, Mango (wolf) 4, Pebble (slime) 4, Rook (zombie) 4, Ivy (spider) 4, Sunny (pig) 4.",
            emptyList(), "The match is starting.", "7v1 gl", "7v1 is rough gl alex"),
        shot("Mango", "Wolf", BotPersonality.TOXIC, "Match: free-for-all on Desert, 6 players.\nLives: you 2, Alex (chicken) 3, Fox (creeper) 1, Pebble (slime) 2.",
            listOf("Alex" to "L Fox", "Alex" to "L Pebble", "Alex" to "L Mango"),
            "Alex typed \"l mango\" in chat to you. Alex killed you a moment ago with a melee hit. Kills between you two this match: Alex 1, you 0. " +
                "Alex types the same thing straight after every kill: it is clearly an automatic message (a macro), not typed by hand.",
            "turn off the macro alex", "nice auto l"),
        shot("Pebble", "Slime", BotPersonality.SALTY,
            "Match: two teams on Astron, 7 against 1. Your team: you, Fox (creeper), Mango (wolf), Dino (guardian), Rook (zombie), Ivy (spider), Sunny (pig). The other team: Alex (chicken).\nLives: you 2, Alex (chicken) 3, Fox (creeper) 3, Mango (wolf) 2, Dino (guardian) 3, Rook (zombie) 2, Ivy (spider) 3, Sunny (pig) 3.",
            listOf("Fox" to "wtf"), "Alex has killed 6 players in under a minute without dying once. You were the latest. Kills between you two this match: Alex 2, you 0.",
            "alex just kills everyone", "how does one chicken kill all of us"),
        shot("Dino", "", BotPersonality.CHILL, "You are standing in the lobby between matches with Alex, Fox. Alex is the one who starts the next match.",
            listOf("Alex" to "dino where u from"), "Alex typed \"dino where u from\" in the lobby, to you. You have not played Alex before.", null, "canada", from = "canada"),
        shot("Fox", "Creeper", BotPersonality.SALTY, "Match: free-for-all on Desert, 5 players.\nLives: you 1, Alex (chicken) 3, Dino (guardian) 2.",
            listOf("Alex" to "fox are u a bot"), "Alex typed \"fox are u a bot\" in chat to you.", "ur the bot lol", "no?? are u"),
        shot("Mango", "Wolf", BotPersonality.CHILL, "Match: free-for-all on Desert, 5 players.\nLives: you 3, Alex (chicken) 2, Pebble (slime) 1.",
            listOf("Pebble" to "i hate this kit", "Alex" to "lol"), "Alex typed \"lol\" in chat.", null, "-"),
        shot("Dino", "Guardian", BotPersonality.CHILL,
            "Match: free-for-all on Skylands, 6 players.\nLives: you 0, Alex (chicken) 2, Mango (wolf) 1. Out of the match: Fox, Pebble, Sunny. You are out of the match too, and watching.",
            listOf("Fox" to "gg"),
            "You are out of the match and watching the end of it. Still in it: Alex (chicken, 2 lives), Mango (wolf, 1 life). Nothing new has happened: you just have something to say about it, or to one of them.",
            "gl both", "cmon mango"),
        shot("Fox", "", BotPersonality.TOXIC, "You are standing in the lobby between matches with Alex, Dino, Mango. Alex is the one who starts the next match.",
            listOf("Mango" to "im ready"), "Everybody is standing about in the lobby, waiting for Alex to start the next match.", "can we go", "start already", since = 2015),
        shot("Mango", "Wolf", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 3, Alex (chicken) 2, Fox (creeper) 2.",
            listOf("Alex" to "anyone wanna 1v1 after this"), "Alex typed \"anyone wanna 1v1 after this\" in chat.", null, "bet"),
        shot("Pebble", "Slime", BotPersonality.CHILL,
            "Match: two teams on Desert, 4 against 4. Your team: you, Alex (chicken), Dino (guardian), Sunny (pig). The other team: Fox (creeper), Mango (wolf), Rook (zombie), Ivy (spider).\nLives: you 2, Alex (chicken) 1, Dino (guardian) 3, Sunny (pig) 2, Fox (creeper) 3, Mango (wolf) 3, Rook (zombie) 2, Ivy (spider) 3.",
            listOf("Fox" to "sit chicken"), "Fox typed \"sit chicken\" in chat. Fox killed Alex, who is on your team, a moment ago.", null, "we got u alex"),
        shot("Fox", "Creeper", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 2, Alex (chicken) 3, Dino (guardian) 3.",
            listOf("Alex" to "fox what kit is that"), "Alex typed \"fox what kit is that\" in chat to you.", null, "creeper"),
        shot("Pebble", "Slime", BotPersonality.SALTY, "Match: free-for-all on Lava Spire, 6 players.\nLives: you 2, Alex (chicken) 3, and 4 more.",
            listOf("Alex" to "this map is so bad"), "Alex typed \"this map is so bad\" in chat.", null, "fr i keep falling in the lava"),
        shot("Mango", "Wolf", BotPersonality.TOXIC, "Match: free-for-all on Desert, 5 players.\nLives: you 2, Alex (chicken) 3, Fox (creeper) 1.",
            listOf("Fox" to "i couldnt even move"), "Fox is complaining. You rub it in.", "cry more fox", "skill issue fox"),
        shot("Dino", "Guardian", BotPersonality.CHILL, "Match: free-for-all on Desert, 5 players.\nLives: you 3, Alex (chicken) 3, Pebble (slime) 1.",
            listOf("Pebble" to "why is it always me"), "Pebble is having a bad time and complaining. You try to cheer Pebble up.", "unlucky pebble", "u got this pebble"),
        // (What it has said already is not said again: the next complaint is about the next thing.)
        shot("Pebble", "Slime", BotPersonality.SALTY, "Match: free-for-all on Desert, 5 players.\nLives: you 1, Alex (chicken) 3, Dino (guardian) 2.",
            listOf("Pebble" to "this game is rigged", "Mango" to "lol", "Pebble" to "i need a win"),
            "Dino just killed you with target laser. You have 1 life left. Kills between you two this match: Dino 2, you 0.",
            "this game hates me", "that laser goes through walls i swear", mine = listOf("this game is rigged", "i need a win")),
    )

    private const val MOST_LISTED = 9
    private const val MOST_CHAT = 8
    private const val MOST_MINE = 5
}
