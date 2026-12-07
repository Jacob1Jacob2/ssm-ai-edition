package dev.betrix.superSmashMobsBrawl.bots

import java.util.UUID
import kotlin.random.Random

/** How bot chat is typed: all lowercase, no commas, apostrophes or periods, the way players type mid-fight. */
object BotSlang {
    private val dropped = Regex("[,.'’`]")
    private val spaces = Regex("\\s+")

    /** Applied to every line a bot sends, so no line can slip through with proper grammar. */
    fun style(text: String): String = spaces.replace(dropped.replace(text.lowercase(), ""), " ").trim()

    /**
     * How many server ticks a line takes to type, during which the bot stands still: a quick "ez"
     * is under half a second, a full sentence about two seconds.
     */
    fun typingTicks(text: String): Int = (6 + text.length * 6 / 5).coerceIn(8, 44)

    /** Trash talk, as players type it (matched against a line in lower case). */
    const val INSULT = "\\b(ez+|easy|trash|bad|suck|sucks|noob|nub|cope|skill issue|washed|loser|bozo|garbage|dogwater|get good|git gud|mad|cry|lmao|lmfao)\\b|" +
        "^l+(?:\\s|$)|\\b(shut up|stfu|you lost|u lost|you'?re dead|ur dead|i win|i won|winning)\\b"
    /** Calling somebody a cheater. */
    const val CHEATS = "\\b(hack|hacks|hacker|hacking|cheat|cheats|cheater|cheating|aimbot|reach|kill ?aura|client)\\b"
    /** Being friendly. */
    const val NICE = "\\b(gg|ggs|good game|gf|good fight|wp|gl|glhf|good luck|ns|nice|sorry|sry|my bad|mb)\\b"

    /** Does [text] (in lower case) call somebody named [name] by name, or by the short form people would use? */
    fun names(name: String, text: String): Boolean {
        fun word(w: String) = Regex("(?<![a-z0-9_])${Regex.escape(w)}(?![a-z0-9_])").containsMatchIn(text)
        val nick = nick(name)
        return word(name.lowercase()) || (nick.length >= 4 && word(nick))
    }

    private val chunk = Regex("[A-Z]?[a-z]+|[A-Z]+(?![a-z])")
    // (Nor is anybody called by a part of their name that reads as an insult: "AnIdiotInATree" is "tree", not "idiot".)
    private val notNames = setOf("its", "the", "not", "just", "iam", "you", "mrs", "sir", "xxx",
        "idiot", "stupid", "dumb", "noob", "trash", "loser", "ugly", "fat", "hate", "kill", "die", "dead", "bad")

    /**
     * Words a long name made of one run of letters is likely to begin or end with: "Butterbloom" is
     * "butter", "newavatar" is "avatar". (Nobody types "worstraveeever" out to tell somebody they are
     * hiding. In the user's games of late 2026 the bots typed a name of nine letters or more, or one
     * with digits or underscores in it, in full in one line in nine; players shorten it or leave it out.)
     */
    private val nameWords = listOf("storm", "blaze", "butter", "bloom", "quack", "duck", "ghost", "dark", "shadow", "fire", "frost", "blue",
        "moon", "star", "wolf", "bear", "king", "lord", "queen", "ninja", "epic", "mega", "super", "ultra", "toxic", "cringe", "running", "fridge",
        "expired", "worst", "best", "olive", "gardens", "garden", "thirty", "rats", "poultry", "agony", "dragons", "dragon", "fluffy", "avatar", "master",
        "sunset", "virtual", "slender", "slayer", "cupcake", "toasted", "pizza", "pickle", "hazard", "smarty", "teddy", "trunks", "laser", "crafted",
        "falcon", "dino", "burger", "truck", "gentle", "eternal", "horror", "hush", "great", "jimmy", "madame", "russian", "city", "meme", "coin",
        "boost", "might", "toggle", "myth", "hunt", "onyx", "moose", "phobia", "rave", "lyzard", "lizard", "gamer", "craft", "night", "light",
        "blood", "soul", "void", "ender", "creeper", "zombie", "skeleton", "spider", "chicken", "golem", "snow", "magma", "slime", "witch", "swag",
        "dank", "lucky", "happy", "angry", "crazy", "silent", "sneaky", "speedy", "tiny", "giant", "baby", "captain", "doctor", "mister", "little",
        "mlg", "sail", "sweet", "sour", "salty", "spicy", "frozen", "golden", "silver", "iron", "diamond", "pixel", "turbo", "hyper", "nova")
        .sortedByDescending { it.length }
    private val nameEndings = listOf("guy", "man", "boy", "girl", "kid", "dude", "plays", "playz", "gaming", "pvp", "xd", "lol", "yt", "tv", "mc")

    /** A run of letters too long to type out, cut down to what somebody would call them. */
    private fun cut(word: String): String {
        if (word.length <= LONG_NAME) return word
        nameEndings.firstOrNull { word.endsWith(it) && word.length - it.length >= 4 }?.let { return cut(word.dropLast(it.length)) }
        nameWords.firstOrNull { word.startsWith(it) && word.length - it.length >= 2 }?.let { return it }
        nameWords.firstOrNull { it.length >= 4 && word.endsWith(it) && word.length - it.length >= 3 }?.let { return it }
        return word.take(4)
    }
    /** A name of more letters than this is not typed out. */
    private const val LONG_NAME = 8

    /**
     * What people actually call someone: "JezusLuver44" is "jezus", "Jacob1Jacob2" is "jacob",
     * "Q____Q" is "q", "worstraveeever" is "worst".
     */
    fun nick(name: String): String {
        val parts = chunk.findAll(name).map { it.value.lowercase() }.toList()
        val short = parts.firstOrNull { it.length >= 3 && it !in notNames }
            // (No piece of three letters in it: "Q____Q" is "q". A name that is one short run of letters is itself.)
            ?: return parts.firstOrNull()?.takeIf { parts.size >= 2 && it !in notNames } ?: name.lowercase()
        return cut(short)
    }

    /** Is [name] one that gets shortened whenever it is typed: long, or with digits or underscores in it? */
    fun awkward(name: String) = name.length > LONG_NAME || name.any { !it.isLetter() }

    /**
     * [text] with every awkward name of [names] in it put the way people type it ([nick]), whoever
     * wrote the line, script or model. A short form two of them would share is left alone.
     */
    fun shorten(text: String, names: Collection<String>): String {
        var out = text
        val nicks = names.associateWith(::nick)
        for ((name, short) in nicks) {
            val full = name.lowercase()
            if (!awkward(name) || short == full || nicks.values.count { it == short } != 1) continue
            out = Regex("(?<![a-z0-9_])${Regex.escape(full)}(?![a-z0-9_])").replace(out, Regex.escapeReplacement(short))
        }
        return out
    }

    /** A length of time the way somebody says it who was not holding a stopwatch: "like 30s", "a min", "like 2 min". */
    fun about(seconds: Int): String = when {
        seconds < 50 -> "like ${((seconds + 5) / 10 * 10).coerceAtLeast(10)}s"
        seconds < 90 -> "a min"
        else -> "like ${(seconds + 30) / 60} min"
    }
    /** The same in plain words, for what a model is told ([BotDialogue.Brief]): it says a number only if it was given it. */
    fun aboutWords(seconds: Int): String = when {
        seconds < 50 -> "about ${((seconds + 5) / 10 * 10).coerceAtLeast(10)} seconds"
        seconds < 90 -> "about a minute"
        else -> "about ${(seconds + 30) / 60} minutes"
    }
    /** A count somebody made in their head: up to three is said as it is, more than that is "like 5". */
    fun some(count: Int): String = if (count <= 3) "$count" else "like ${rough(count)}"
    /** How many are still in it, as somebody says it who has not counted the sidebar: 9 is 9, 21 is 20. */
    fun rough(count: Int): String = if (count <= 12) "$count" else "${(count + 2) / 5 * 5}"

    /** What a point of Domination is called in chat: "Town Square" is "square", "Beacon A" is "a". */
    fun point(name: String): String = name.lowercase().trim().substringAfterLast(' ')

    private val kitWords = mapOf("magma cube" to "magma", "wither skeleton" to "wither", "iron golem" to "golem",
        "polar bear" to "bear", "skeletal horse" to "horse")

    /** "Magma Cube" is "magma" in chat, "Chicken" is "chicken". */
    fun kit(displayName: String): String = displayName.lowercase().let { kitWords[it] ?: it.substringAfterLast(' ') }

    /** "Chicken Missile" is often just "missile". */
    fun move(ability: String, short: Boolean): String {
        val full = ability.lowercase()
        val last = full.substringAfterLast(' ')
        return if (short && last != full && last.length >= 4) last else full
    }
}

/**
 * Which wordings were used recently. Shared by every match on the server, so bots work through
 * all the ways of saying something before any one of them comes round again.
 */
class LineMemory {
    private val used = HashMap<String, Long>()
    private var clock = 0L
    @Synchronized fun lastUsed(key: String): Long = used[key] ?: 0L
    @Synchronized fun mark(key: String) { used[key] = ++clock }
    companion object { val shared = LineMemory() }
}

/** A bot's habits, fixed by who it is: its filler words and how it refers to people. */
class BotVoice private constructor(seed: Long) {
    private val r = Random(seed)
    val bro = listOf("bro", "bro", "bro", "dude", "dawg", "man", "bruh").random(r)
    val lol = listOf("lol", "lol", "lol", "lmao", "lmao", "lmfao", "xd").random(r)
    /** Chance of calling someone by a shortened name. */
    val nicknames = listOf(0.15, 0.5, 0.8).random(r)
    /** Chance of calling someone by their kit ("chicken") instead of their name. */
    val kitNames = listOf(0.1, 0.3, 0.5).random(r)
    val shortMoves = r.nextBoolean()

    companion object {
        /** By name, not by id: the same bot has a different id in every lobby and is still the same person ([BotCharacter]). */
        fun of(name: String) = BotVoice(BotCharacter.seedOf(name) xor 0x5DEECE66DL)
    }
}

/**
 * Every line a bot can say. Each function is handed facts from the match (who, which ability, how
 * many lives) and returns one line in that bot's voice; nothing here invents an event.
 * A " / " in a line means the bot sends it as two messages.
 */
/** Wordings that call the match unfair: not for the side that has the numbers. */
private val UNFAIR = Regex("unfair|not fair|that fair")
/** Wordings that call a kill or a win easy: not for a side with twice the numbers. */
private val BRAG = Regex("\\be+z+\\b|ggez|\\bfree\\b|get good|skill issue|\\bdiff\\b|too strong for u")
/** Wordings about a whole lobby being after this bot: not with one opponent. */
private val CROWD = Regex("everyone (goes for|targets|targeted|fought|camp)|everyone on me|fighting 2 ppl|targeted first")
/** Wordings about lives: not where the match is not played for any ([BotLines.stocks]). */
private val LIVES = Regex("\\b(lives|life)\\b")
/** Wordings that send somebody off to fight another fighter: not in a match of two. */
private val OTHERS = Regex("someone else|nobody else")

class BotLines(private val random: Random, private val memory: LineMemory) {
    /**
     * The first minutes of Skywars or Survival Games, with everybody at their chests
     * ([BotDialogue.looting]): no wording that calls anybody a camper or tells them to come out.
     */
    var looting = false
    /**
     * The match is played for lives, which is every mode but Domination: there everybody comes
     * back after dying, and "we both have 4 lives" or "still has 4 tho" is about nothing (said in
     * the user's Domination match of 2026-12-06 all the same).
     */
    var stocks = true

    /** How often a line that calls somebody a cheater is among those to pick from, where there are any: now and then, not every combo. */
    private fun accusing() = random.nextDouble() < ACCUSE

    companion object {
        /**
         * The share of combos, runs of kills and the like at which calling it cheating is on the
         * table at all. A third of what the bots typed in the user's games blamed somebody or
         * called somebody out, and "is hacking", "reported", "that is so unfair" were most of the
         * first half; players mostly laugh, or type one word.
         */
        const val ACCUSE = 0.2
        /** Wordings about camping, hiding and not coming to fight. */
        val CAMPING = Regex("camp|\\bhid(e|es|ing)\\b|come out|come fight|come down|fight me|actually fight|scared|coward|stop running|run(ning)? away")
    }

    /** [personality] is this bot's own: in a Random match the bots in one lobby differ. */
    fun speaker(bot: BotDialogue.Fighter, fighters: List<BotDialogue.Fighter>, personality: BotPersonality) =
        Speaker(bot, fighters, personality)

    /** The least recently used wording in this pool, so nothing repeats until everything has been said. */
    private fun pick(pool: String, options: List<String>, personality: BotPersonality): String? {
        if (options.isEmpty()) return null
        val oldest = options.indices.minOf { memory.lastUsed("$personality/$pool/$it") }
        val index = options.indices.filter { memory.lastUsed("$personality/$pool/$it") == oldest }.random(random)
        memory.mark("$personality/$pool/$index")
        return options[index]
    }

    inner class Speaker(private val bot: BotDialogue.Fighter, private val fighters: List<BotDialogue.Fighter>,
                        private val personality: BotPersonality) {
        private val voice = BotVoice.of(bot.name)
        private val bro = voice.bro
        private val lol = voice.lol
        private val names = HashMap<UUID, String>()
        private val myKit get() = BotSlang.kit(bot.kit)

        // The numbers, in a match of two teams: how many are on this bot's side (itself included)
        // and how many it is up against. In a free-for-all it is one against all the others.
        private val mates = if (bot.side == null) 1 else 1 + fighters.count { it.id != bot.id && it.side == bot.side }
        private val foes = fighters.count { it.id != bot.id && (bot.side == null || it.side != bot.side) }
        /** Its side has the numbers. */
        private val stacked = foes in 1 until mates
        /** Its side has at least twice the numbers: nothing it does to the other side is skill. */
        private val ganging = foes >= 1 && mates >= 2 * foes
        /** Its side is the smaller one. */
        private val outnumbered = bot.side != null && mates < foes
        /** "7v1", its own side first. */
        private val odds = "${mates}v$foes"
        private fun mate(f: BotDialogue.Fighter) = bot.side != null && f.side == bot.side && f.id != bot.id

        /**
         * A wording has to be true of the match it is said in. The side with more fighters does
         * not call anything unfair, the side with twice as many does not call a kill easy, and
         * with one opponent there is no "everyone" who is after this bot.
         */
        private fun fits(line: String) = !(looting && CAMPING.containsMatchIn(line)) && !(!stocks && LIVES.containsMatchIn(line)) &&
            !(stacked && UNFAIR.containsMatchIn(line)) && !(ganging && BRAG.containsMatchIn(line)) &&
            !(foes <= 1 && CROWD.containsMatchIn(line)) && !(fighters.size <= 2 && OTHERS.containsMatchIn(line))
        /** (Every line of this bot goes through here, [say] included.) */
        private fun pick(pool: String, options: List<String>, personality: BotPersonality) =
            this@BotLines.pick(pool, options.filter(::fits), personality)
        /**
         * One line from the pool for this bot's personality. A Salty bot (the complainer) uses its
         * own wording where it has one and otherwise sounds like a Toxic one.
         */
        private fun say(pool: String, toxic: List<String>, chill: List<String>, salty: List<String>? = null) =
            pick(pool, when (personality) {
                BotPersonality.CHILL -> chill
                BotPersonality.SALTY -> salty ?: toxic
                else -> toxic
            }, personality)

        /** Name, nickname or kit, chosen once so a line never calls the same person two things. */
        fun ref(f: BotDialogue.Fighter): String = names.getOrPut(f.id) {
            val kit = BotSlang.kit(f.kit)
            val nick = BotSlang.nick(f.name)
            val roll = random.nextDouble()
            when {
                // "nice chicken missile chicken" reads wrong; use a name next to that kit's own moves.
                // (In the lobby nobody has a kit yet.)
                roll < voice.kitNames && kit.isNotEmpty() && kit !in moveInLine && fighters.count { BotSlang.kit(it.kit) == kit } == 1 -> kit
                roll < voice.kitNames + voice.nicknames && fighters.count { BotSlang.nick(it.name) == nick } == 1 -> nick
                // (A name nobody types out is cut short whoever is typing: "Q____Q" is "q", not "q____q".)
                BotSlang.awkward(f.name) && fighters.count { BotSlang.nick(it.name) == nick } == 1 -> nick
                else -> f.name.lowercase()
            }
        }
        private var moveInLine = ""
        private fun move(ability: String) = BotSlang.move(ability, voice.shortMoves && random.nextBoolean()).also { moveInLine = ability.lowercase() }
        /** Kill-feed labels that are not ability names read badly in a sentence. */
        private fun named(ability: String) = ability !in setOf("Attack", "Projectile", "Explosion", "Slam", "Void", "the environment")

        // ------------------------------------------------------------ match events

        fun start(human: BotDialogue.Fighter?): String? {
            val kit = human?.let { BotSlang.kit(it.kit) }
            // Lopsided teams: somebody says so, the way anybody would on seeing a 7v1.
            if (ganging && random.nextDouble() < 0.6) return say("start.ganging",
                listOf("$odds $lol", "$odds this wont take long", "$odds gl with that $lol", "$odds ok then"),
                listOf("$odds gl", "$odds is rough gl", "$odds $lol gl", "thats a lot of us $lol gl"),
                listOf("$odds and ill still die first", "$odds and i bet i still lose", "$odds watch me die anyway"))
            if (outnumbered && random.nextDouble() < 0.6) return say("start.outnumbered",
                listOf("$odds ok", "$odds whatever lets go", "$odds $lol ok", "$odds bring it"),
                listOf("$odds lets try", "$odds gl $lol", "$odds this will be hard gl"),
                listOf("$odds great", "$odds ofc", "$odds how is that fair", "$odds im so dead"))
            return say("start",
                listOf("gl", "yo", "lets go", "gl dont camp", "no campers this round pls", "pls actually fight this time",
                    "first one to camp gets reported $lol", "gl no hiding") +
                    if (kit != null) listOf("ugh $kit", "ofc theres a $kit", "$kit huh") else emptyList(),
                listOf("gl", "glhf", "gl all", "hf", "yo gl", "lets go", "gl everyone"),
                listOf("gl i guess", "pls no campers this time", "watch me get targeted first again", "bet i get the worst spawn",
                    "if i lag again im done", "pls let me have one good game", "everyone goes for me first watch"))
        }

        // ------------------------------------------------------------ the chest modes (Skywars, Survival Games)

        /**
         * The match starting in Skywars or Survival Games. About chests and getting about: nobody
         * has had the time to camp, and "no campers this round" at somebody opening their first
         * chest is the wrong game's line (the user's matches of 2026-12-06).
         */
        fun chestStart(skywars: Boolean, human: BotDialogue.Fighter?): String? {
            val kit = human?.let { BotSlang.kit(it.kit) }
            val kits = if (kit != null) listOf("ugh $kit", "ofc theres a $kit", "$kit huh") else emptyList()
            return if (skywars) say("start.sw",
                listOf("gl", "yo", "lets go", "gl dont fall $lol", "mid is mine", "first one to mid wins", "nobody bridge to me $lol", "pls have blocks in my chest") + kits,
                listOf("gl", "glhf", "gl all", "hf", "gl everyone", "gl dont fall", "see u all in mid"),
                listOf("gl i guess", "watch my chests be empty", "bet i get no blocks again", "im falling off first watch", "pls one good chest thats all i ask",
                    "if i get knocked off a bridge again im done"))
            else say("start.sg",
                listOf("gl", "yo", "lets go", "mid is mine", "im going mid", "not going mid this time", "whoever gets the good chest wins", "gl with the chests $lol") + kits,
                listOf("gl", "glhf", "gl all", "hf", "gl everyone", "gl with the chests", "im not going mid gl"),
                listOf("gl i guess", "watch every chest be empty", "bet someone gets mid before me", "pls one good chest", "i always get the bad chests",
                    "everyone goes mid and i get nothing watch"))
        }

        /** It has just been through a chest: [found] names the best thing that was in it, or is empty when there was nothing for it. */
        fun loot(found: String): String? {
            val f = found.lowercase()
            return if (f.isEmpty()) say("loot.none",
                listOf("empty chest nice", "who looted this already", "nothing in this one $lol", "$bro this chest had nothing"),
                listOf("empty chest oh well", "nothing in this one", "someone got here first"),
                listOf("ofc its empty", "another empty chest", "i get the worst chests", "every chest i open is trash", "nothing again cool"))
            else say("loot.rare",
                listOf("got $f", "$f lets go", "$f from a chest $lol", "yall are done i got $f", "$f is mine"),
                listOf("oh nice $f", "got $f", "$f nice", "ooh $f"),
                listOf("finally $f", "$f for once", "ok $f maybe i dont lose this one", "got $f watch me waste it"))
        }

        /** A supply drop is on its way down. */
        fun supply(): String? = say("supply",
            listOf("drop is mine", "supply drop mid", "whos going for the drop", "nobody touch that drop", "crystal in the drop lets go"),
            listOf("supply drop", "drop incoming", "anyone going for the drop", "ill race u to the drop"),
            listOf("bet i dont get the drop", "someone always beats me to the drop", "watch everyone go for the drop and i die", "im too far from the drop ofc"))

        /** Survival Games: the border has started closing in. */
        fun border(): String? = say("border",
            listOf("border is moving", "border time", "ok now u have to fight", "nowhere left to go soon", "border is coming $lol"),
            listOf("border is closing", "border incoming", "time to head in", "see u all in the middle"),
            listOf("great the border", "ofc im on the edge", "im so far out", "the border is gonna get me watch"))

        /** Skywars: the map has started going. */
        fun corrupt(): String? = say("corrupt",
            listOf("map is going", "get mid or fall $lol", "ok everyone mid", "no more islands soon", "the map is falling apart"),
            listOf("map is going get mid", "time to go mid", "the islands are falling", "see u in mid"),
            listOf("great the map is going", "ofc my island goes first", "i have no blocks and the map is going", "im so dead"))

        /** Survival Games: the first seconds, in which nobody could be hurt, are over. */
        fun graceOver(): String? = say("grace",
            listOf("ok now we fight", "grace is over", "times up $lol", "ok whos first"),
            listOf("grace over gl", "ok gl all", "here we go"),
            listOf("great now everyone comes for me", "and now i die", "that went fast", "i found nothing and its over"))

        fun killed(victim: BotDialogue.Fighter, ability: String): String? {
            val a = move(ability); val v = ref(victim); val left = victim.lives
            val out = victim.lives <= 0
            val withMove = if (named(ability)) listOf("$bro walked right into $a", "$a diff") else emptyList()
            return if (out) say("kill.out",
                listOf("ez", "ez $v", "$v is out $lol", "bye $v", "sit down $v", "gg $v ur done", "gg ez $v", "that was free", "ez / next", "bye", "cya $v"),
                listOf("gg $v", "gf $v", "wp $v", "gg that was close", "gf", "gg"),
                listOf("finally", "about time $v", "took way too long", "ok finally one goes my way", "finally $v is out", "thank god", "yes"))
            // (Mostly a word or two, and as often a laugh as a boast: what somebody types with a fight still going on.)
            else say("kill",
                listOf("ez", "ez $v", "ezz", "sit", "sit $v", "bye $v", "$lol", "$v $lol", "next", "gotcha", "got u", "too ez", "free",
                    "u good $v? $lol", "there it is", "see ya $v", "skill issue", "ez / next") +
                    (if (stocks) listOf("$v down to $left $lol", "thats $left left $v") else emptyList()) + withMove +
                    (if (ganging) listOf("$odds $lol", "$v had no chance $lol", "nowhere to run $v") else emptyList()) +
                    (if (outnumbered) listOf("$odds and u still die $lol", "$odds btw $v") else emptyList()),
                listOf("gf", "gf $v", "nice fight $v", "got u $lol", "close one", "wp", "gotcha $lol", "that was close", "nice try $v", "sorry $v $lol") +
                    (if (named(ability)) listOf("that $a finally hit $lol") else emptyList()) +
                    (if (ganging) listOf("sorry $v $odds is rough", "$odds isnt fun for u $v sorry $lol") else emptyList()),
                listOf("finally", "about time", "ok finally", "one thing goes right for once", "finally got one", "took me long enough", "lets go",
                    "yes", "ok i can play", "thank god", "took like 5 tries") +
                    (if (stocks) listOf("$v still has $left tho ugh") else emptyList()) +
                    (if (named(ability)) listOf("finally $a hits something", "$a actually worked for once") else emptyList()) +
                    (if (outnumbered) listOf("finally and its $odds") else emptyList()))
        }

        fun diedTo(killer: BotDialogue.Fighter?, ability: String, killerSpams: Boolean): String? {
            val a = move(ability)
            if (killer == null) return if (ability == "Void") say("death.void",
                listOf("wtf", "i fell $lol", "bruh i slipped", "nah the void", "my double jump didnt work", "$bro i missed the jump", "$lol", "oops", "nooo"),
                listOf("oops", "whoops fell off", "lol i fell", "missed that jump", "whoops", "i fell $lol"),
                listOf("are u kidding me", "i pressed jump", "ofc i fall", "why is the edge right there", "i hate this map", "nooo", "ugh", "not again",
                    "i choked", "im so bad at jumping", "nah im so done"))
            else (if (ability == "the environment") "the map" else a).let { what ->
                say("death.map", listOf("wtf was that", "died to $what $lol", "bruh", "nah $what got me"), listOf("oops", "rip", "lol $what got me"),
                    listOf("ofc", "are u kidding", "why does $what even exist", "this map is so bad", "i cant even walk around without dying"))
            }
            val k = ref(killer)
            val withMove = if (named(ability)) listOf("ofc $a", "that $a tho", "$a again $lol") else emptyList()
            val spam = if (killerSpams && named(ability)) listOf("$k only knows one button $lol", "all $k does is $a") else emptyList()
            // An excuse now and then, not at every death: most of the time it is a grunt, and now and then the other one was just better.
            val excuses = if (!accusing()) emptyList() else listOf("how did that hit", "$k got lucky", "ok that was bs", "im lagging", "that hitbox $lol") +
                if (named(ability)) listOf("$a is so bs", "how did that $a hit") else emptyList()
            // Dying to the smaller side, or to the bigger one: the numbers are part of what it says.
            val numbers = when {
                stacked -> Triple(listOf("$mates of us and i die $lol", "how is $k still alive", "$odds and $k gets me ok"),
                    listOf("ok $k is good", "$k is cracked", "$odds and u still got me $lol"),
                    listOf("theres $mates of us how did i die", "$mates of us and $k still gets me", "$odds and its me who dies ofc"))
                outnumbered -> Triple(listOf("$odds btw", "$odds ok"), listOf("$odds is hard $lol"),
                    listOf("$odds what do u expect", "its $odds ofc i die", "$odds is so unfair"))
                else -> Triple(emptyList(), emptyList(), emptyList())
            }
            return say("death",
                listOf("wtf", "bruh", "??", "ok $k", "$bro what", "whatever", "nah", "k", "ok", "$lol ok", "ur next $k", "ill be back $k",
                    "ok that one was good", "fine", "wait what", "bs", "lucky", "wtf / how", "i choked", "ok i threw", "i walked into that $lol") +
                    withMove + spam + excuses + numbers.first,
                listOf("gf", "ok that was clean", "u got me $lol", "nice one", "wp $k", "oof", "nice", "that was good", "ok ok", "rip me $lol", "close one",
                    "i choked $lol", "my bad", "i walked into that") +
                    (if (named(ability)) listOf("nice $a $k") else emptyList()) + numbers.second,
                listOf("ugh", "nooo", "omg", "bruh", "why", "rip", "ofc", "i choked", "i panicked", "ok that was my fault", "im so bad", "i threw",
                    "i had u $k", "i was one hit off", "every time", "im so done", "are u kidding", "why is it always me", "my $myKit does nothing",
                    "this kit is so bad", "nothing i do works", "are u kidding / i was one hit off") +
                    (if (named(ability)) listOf("$a again really", "im so sick of $a", "how do u even dodge $a") else emptyList()) +
                    (if (killerSpams && named(ability)) listOf("$k just spams $a", "all i ever see is $a") else emptyList()) +
                    numbers.third)
        }

        fun crystal(holder: BotDialogue.Fighter, tier: String): String? {
            val n = ref(holder); val t = tier.lowercase()
            return say("crystal",
                listOf("ofc $n gets the crystal", "$n with a crystal great", "run", "oh no", "everyone run $lol", "$bro who let $n get that", "not the $t"),
                listOf("$n has a crystal watch out", "uh oh $n got the $t", "nice grab $n", "careful $n has smash"),
                listOf("ofc i never get the crystal", "why does $n always get it", "i was right there", "great now im dead",
                    "that crystal spawned on $n i swear", "i never get a smash", "and $n gets the $t ofc"))
        }

        fun spam(spammer: BotDialogue.Fighter, ability: String, count: Int): String? {
            val a = move(ability); val n = ref(spammer)
            // (Nobody counts them: "like 6", unless it is two or three.)
            val many = BotSlang.some(count)
            return say("spam",
                listOf("$n stop spamming $a", "$many ${a}s in a row $lol", "$n only has one button", "its just $a over and over", "all $n does is $a",
                    "$bro learn another move", "spam $a more $n", "$a $a $a", "wow $n big skill", "sit and spam $a", "press something else $n"),
                listOf("thats a lot of $a $n $lol", "$n loves that $a", "ok $n i see the $a plan", "$a again $lol"),
                listOf("$n pls stop with the $a", "i cant move without getting hit by $a", "$many ${a}s in a row come on", "$a is so annoying",
                    "im so tired of $a", "can u use anything else $n", "i cant even get close bc of $a", "$a every 2 seconds im done"))
        }

        /** [height] is 1 when the camper is above this bot, -1 below, 0 level. [level] rises each time they are called out. */
        fun hold(camper: BotDialogue.Fighter, seconds: Int, height: Int, level: Int, spammed: String?): String? {
            val useSpam = spammed != null && random.nextBoolean()
            val a = if (useSpam) move(spammed!!) else ""
            val n = ref(camper)
            val where = when (height) { 1 -> "up there"; -1 -> "down there"; else -> "over there" }
            val come = when (height) { 1 -> "come down"; -1 -> "come up"; else -> "come out" }
            val kit = BotSlang.kit(camper.kit)
            if (useSpam) {
                return say("hold.spam",
                    listOf("$n just sits $where spamming $a", "sit and spam $a", "camp and $a thats the whole strat", "all $n does is hide and $a",
                        "$a spam from $where wow", "big skill $n", "hide spam $a repeat $lol", "$n $come and stop spamming $a"),
                    listOf("$n u been $where using $a for a while $lol", "that $a from $where is annoying ngl", "$come and fight up close $n"),
                    listOf("i cant even get to $n and i keep getting hit by $a", "$a from $where is so unfair", "how am i supposed to fight that",
                        "$n pls $come im so sick of $a", "i cant do anything about $a from $where"))
            }
            return when (level) {
                0 -> say("hold.0",
                    listOf("$n come fight", "$n $come", "$bro $come", "$n stop hiding", "u gonna fight or what $n", "$n is hiding $lol",
                        "$n stop running", "fight me $n", "why is $n just standing $where"),
                    listOf("$n $come lets fight", "come fight $n", "where u hiding $n $lol"),
                    listOf("$n pls just fight", "i cant reach $n", "how am i supposed to get $where", "why does $n get to hide",
                        "$n $come pls", "i cant hit anything $where"))
                // (How long, the way somebody says it who was not timing it: "a min", not "63s".)
                1 -> BotSlang.about(seconds).let { time -> say("hold.1",
                    listOf("$n has been $where for $time", "$n is camping", "$n is just camping", "$bro is camping $where $lol",
                        "aint no way ur having fun $n", "actually play the game $n", "$n playing hide n seek", "imagine camping $lol",
                        "this $kit just camps", "$n scared?", "whats the point $n", "$time in the same spot $lol", "$n just sits $where"),
                    listOf("nice spot $n", "ok i cant reach u $where $lol", "$n found a good spot", "how do i get $where"),
                    listOf("ive been trying to hit $n for $time", "this is so annoying", "why does everyone camp against me",
                        "i cant get $where", "$time and i cant touch $n", "this isnt even fun anymore", "my $myKit cant reach $where")) }
                else -> say("hold.2",
                    listOf("ok im not chasing u $n", "whatever have fun camping", "so boring", "$n still $where $lol", "$n is not gonna come out",
                        "im just gonna wait", "camp harder $n", "wake me up when $n moves", "still camping", "yawn") +
                        (if (stocks) listOf("$bro u have ${camper.lives} lives and ur hiding") else emptyList()),
                    listOf("ill wait here then", "ur safe $where i guess $lol", "ok u win that spot", "coming for u eventually $n"),
                    listOf("im so bored", "i give up", "whats even the point", "ok i quit chasing $n", "this game is so boring like this",
                        "$n still $where im done", "i hate this"))
            }
        }

        fun burst(attacker: BotDialogue.Fighter, hits: Int): String? {
            val n = ref(attacker)
            val many = BotSlang.some(hits)
            // Calling it cheating is for once in a while: the rest of the time a combo is a "wtf" or an "ow".
            val accuse = if (!accusing()) emptyList() else listOf("hacks", "$n is hacking", "nah thats hacks", "reported", "sus", "nice client $n",
                "kill aura $lol", "?? / reported")
            return say("burst",
                listOf("wtf", "wtf $n", "$many hits in a sec??", "ok $n chill", "bruh", "how", "??", "$n is sweating $lol", "ok that hurt", "ow",
                    "what was that $n", "ok ok $n", "wtf / how") + accuse,
                listOf("nice combo $n", "wow $n", "that combo tho", "ok that was clean", "$n is cracked", "sheesh", "how did u do that $lol", "teach me that $n",
                    "ow $lol", "wow"),
                listOf("how do i even fight that", "i couldnt even move", "$many hits and im dead", "i got no time to react", "i was stuck",
                    "why cant i ever do that", "omg $n", "what am i supposed to do there", "ow", "ok ow", "that hurt", "$n chill", "wow ok",
                    "i was stuck / $many hits in a sec"))
        }

        /**
         * Somebody who was not in it saw [victim] die ([killer]: to whom, when it was to anybody). A
         * word, or two: what most of a lobby's chat is, and what the bots hardly ever typed (one
         * line in fourteen of theirs was a single word, of players' more than one in four).
         */
        fun react(victim: BotDialogue.Fighter, killer: BotDialogue.Fighter?): String? {
            val v = ref(victim)
            // Somebody of its own side went down, or got the kill: it is for them.
            if (mate(victim)) return say("react.mate", listOf("rip", "unlucky", "oof", "nooo", "rip $v", "f"), listOf("rip", "unlucky", "oof", "unlucky $v", "f", "nooo"),
                listOf("rip", "nooo", "oof", "great", "ofc", "f"))
            if (killer != null && mate(killer)) return ref(killer).let { k ->
                say("react.ours", listOf("nice", "clean", "lets go", "nice $k", "ez", "sit"), listOf("nice", "nice one", "clean", "nice $k", "gj", "lets go"),
                    listOf("nice", "finally", "nice $k", "lets go", "ok good"))
            }
            if (killer == null) return say("react.fell", listOf("$lol", "lmao", "rip", "nice jump $v", "lmaoo", "f"), listOf("rip", "oof", "unlucky", "f", "ouch"),
                listOf("rip", "same", "oof", "f", "that edge gets everyone"))
            return say("react",
                listOf("$lol", "lol", "lmao", "rip", "$v $lol", "oof", "f", "lmaoo", "sit", "bye $v", "that was dirty", "yikes"),
                listOf("rip", "oof", "nice", "f", "gf", "ouch", "clean", "nice one", "unlucky", "sheesh", "wow", "rip $v"),
                listOf("rip", "oof", "f", "same", "ouch", "yikes", "thatll be me next", "at least its not me", "rip $v"))
        }

        /** This bot has been killed [times] times by [camper] sitting in one spot, and has had enough of walking into it. */
        fun trapped(camper: BotDialogue.Fighter, times: Int): String? {
            val n = ref(camper)
            return if (times <= 1) say("trap.1",
                listOf("ok not going that way again", "nah im not walking into that twice", "ok i see the setup $n", "not falling for that again $lol",
                    "u can keep that spot $n", "ok $n u got ur one", "yeah im not coming back in there", "cool spot $n im going around"),
                listOf("ok not going that way again $lol", "good spot ngl", "noted $n $lol", "ok that way is a no", "nice setup $n im going around"),
                listOf("im not going in there again", "ofc theres no safe way in", "i cant even get near $n", "every way in is a death trap",
                    "ok so i just cant go that way great"))
            else say("trap.2",
                listOf("ok im done going in there", "nah im staying out $n", "come out if u want the kill $n", "im not feeding u anymore $n",
                    "sit there all game idc", "u want me u come here $n", "not doing that a third time $lol"),
                listOf("ok im staying out of there $lol", "ur spot wins $n ill wait", "not walking into that a third time $lol", "ill be out here $n"),
                listOf("im done going in there", "i die every time i go near $n", "whats the point of going in", "im just gonna stand here then",
                    "i give up on that spot"))
        }

        fun retreat(threat: BotDialogue.Fighter?): String? {
            val t = threat?.let(::ref) ?: return say("retreat.alone", listOf("im low", "one sec", "im one hit"), listOf("im low one sec", "need a sec"),
                listOf("im always low", "im one hit again", "i cant get one second to heal"))
            return say("retreat",
                listOf("$t chill", "im one hit", "stop chasing me $t", "$bro im low", "ofc $t targets me when im low", "leave me alone $lol",
                    "one sec", "go fight someone else $t", "why me"),
                listOf("im low one sec", "brb healing $lol", "need a sec", "ok ok backing off", "u almost got me $t"),
                listOf("why is it always me $t", "$t pls go hit someone else", "i cant get one second", "everyone targets me",
                    "im one hit leave me alone", "ofc im the one getting chased", "can i heal for once", "$t pls"))
        }

        fun status(leader: BotDialogue.Fighter): String? {
            if (!stocks) return null
            val n = ref(leader)
            return say("status", listOf("$n still has ${leader.lives} lives", "$n is winning somehow", "${leader.lives} lives $n?? ok"),
                listOf("$n is up with ${leader.lives} lives", "$n leading rn with ${leader.lives}"),
                listOf("how does $n still have ${leader.lives} lives", "$n has ${leader.lives} lives its so over", "nobody ever hits $n"))
        }

        fun won(): String? = when {
            // Nobody brags about winning with twice the numbers, and winning against them is worth a word.
            ganging -> say("won.ganging", listOf("gg", "gg $lol", "ggs", "$odds gg $lol"), listOf("gg", "ggs", "gg wp", "gg that was a lot of us $lol"),
                listOf("gg", "finally", "gg finally", "ok finally a win"))
            outnumbered -> say("won.outnumbered", listOf("gg ez", "$odds and ${if (mates > 1) "we" else "i"} won $lol", "ez $odds", "gg get good"),
                listOf("gg", "gg wp", "$odds and ${if (mates > 1) "we" else "i"} did it $lol", "that was fun gg"),
                listOf("finally", "gg finally", "finally and it was $odds", "gg that was stressful"))
            else -> say("won", listOf("gg ez", "ez", "ggez", "gg", "too ez", "ez game", "gg get good"), listOf("gg", "gg all", "ggs", "gg wp", "that was fun gg"),
                listOf("finally", "gg finally", "about time i won one", "gg that was stressful", "ok finally a win"))
        }

        /** [streak]: how many matches in a row with this bot in them [winner] has now won, as far as it remembers. */
        fun lost(winner: BotDialogue.Fighter, camped: Boolean, streak: Int = 0): String? {
            val w = ref(winner)
            val again = streak >= 2
            // Losing with the numbers on its side, or against them.
            val numbers = when {
                stacked -> Triple(listOf("how did we lose a $odds", "$odds and we lost $lol", "$mates of us and we lost to $w"),
                    listOf("gg $w that was insane", "$odds and u won wp $w"), listOf("$mates of us and we still lost", "we lost a $odds im done"))
                outnumbered -> Triple(listOf("$odds gg", "gg it was $odds"), listOf("gg $odds was hard"), listOf("it was $odds what do u expect", "$odds ofc we lose"))
                else -> Triple(emptyList(), emptyList(), emptyList())
            }
            return say("lost",
                listOf("gg", "gg i guess", "ok $w", "whatever gg", "$w got lucky", "rematch", "run it back", "bs game") +
                    (if (camped) listOf("gg $w nice camping", "camped the whole game and won gg") else emptyList()) +
                    (if (again) listOf("$streak in a row ok $w", "$w again whatever", "someone beat $w pls", "$w wins again wow") else emptyList()) + numbers.first,
                listOf("gg $w", "gg wp", "wp $w", "ggs", "gg that was close") +
                    (if (again) listOf("$w again gg", "$streak in a row $w wp", "$w is on a streak gg") else emptyList()) + numbers.second,
                listOf("gg i guess", "ofc", "i never win", "this game hates me", "gg whatever i had the worst luck", "i was lagging the whole game",
                    "everyone targeted me all game", "i hate this kit", "im done") +
                    (if (camped) listOf("$w camped all game ofc", "cant win when $w hides the whole time") else emptyList()) +
                    (if (again) listOf("$w wins every game", "$streak in a row how", "ofc $w again", "does $w ever lose") else emptyList()) + numbers.third)
        }

        /** A second bot backing up what another bot just said. */
        fun agree(about: String): String? = when (about) {
            "hold" -> say("agree.hold", listOf("fr", "fr fr", "real", "ikr", "just ignore it", "let them camp $lol", "so annoying", "$bro fr", "facts"),
                listOf("lol", "its a good spot tbh", "fr", "lets go get them"),
                listOf("fr its so annoying", "ikr i cant reach either", "same", "fr im so sick of it", "every game"))
            "burst" -> say("agree.burst", listOf("fr", "i saw that", "$lol", "ouch", "that looked bad"), listOf("that was clean", "cracked", "fr"),
                listOf("same thing happened to me", "fr", "ikr", "ouch"))
            "run" -> say("agree.run", listOf("fr", "someone stop that", "ikr", "its crazy", "$lol ya"),
                listOf("fr", "cracked", "lol ya", "good luck stopping that"), listOf("fr", "ikr", "i cant even get near", "same got me too"))
            // (Its own team has just taken a point of Domination.)
            "ours" -> say("agree.ours", listOf("nice", "gj", "lets go", "ez", "nice cap"), listOf("nice", "gj", "nice cap", "lets go", "gj team"),
                listOf("nice", "finally", "gj", "ok good"))
            else -> say("agree.kill", listOf("rip", "f", "lol", "oof"), listOf("rip", "f", "oof", "gf"), listOf("rip", "f", "thatll be me next", "oof"))
        }

        // ------------------------------------------------------------ bots talking to each other
        //
        // What makes a mixed lobby: one bot's line gets an answer from another bot, in that bot's
        // own personality. [about] is what the first line was on: "kill", "death", "hold", "spam",
        // "burst", "retreat", or "beef" for an argument that is already going.

        /** Answering a line that was aimed at this bot: a salty bot claps back, a chill one shrugs it off. */
        fun comeback(to: BotDialogue.Fighter, about: String): String? {
            val n = ref(to)
            // (How the two of them stand in lives, where the match is played for lives.)
            val score = when {
                !stocks -> emptyList()
                to.lives < bot.lives -> listOf("u have ${to.lives} lives $n", "ur on ${to.lives} lives and typing", "im up ${bot.lives} to ${to.lives} keep talking")
                to.lives > bot.lives -> listOf("its not over $n", "${to.lives} to ${bot.lives} isnt over $bro")
                else -> listOf("were both on ${bot.lives} $n relax")
            }
            val heated = when (about) {
                "kill" -> listOf("one kill $n relax", "u got lucky", "do it again then", "lucky hit and now ur typing", "wow one kill")
                "hold", "spam" -> listOf("its called strategy", "then come get me", "im not camping ur just slow", "cry about it $n", "works on u every time $lol")
                // (The line it answers is as often an "ow" as an accusation now: nothing here denies what may not have been said.)
                "burst" -> listOf("its called a combo $n", "get good", "then dodge $lol", "stand still more $n", "it was right there $lol")
                "death" -> listOf("ya i killed u and", "stay mad $n", "it hit bc ur slow", "skill issue", "dodge next time")
                "retreat" -> listOf("no", "run then $lol", "nah ur dead", "come back $n", "ur one hit ofc im chasing")
                else -> emptyList()
            }
            val easygoing = when (about) {
                "kill" -> listOf("gf $n", "ya u got me $lol", "nice one $n", "ill get u back $lol")
                "hold", "spam" -> listOf("my bad $lol", "ok ok im coming", "sorry $n its a good spot", "fair $lol")
                "burst" -> listOf("sorry $n $lol", "just got lucky $n", "ty i guess $lol")
                "death" -> listOf("gf $n", "sorry $lol", "it was close tho", "unlucky $n")
                "retreat" -> listOf("sorry $n $lol", "gotta finish it sorry", "gf im still coming tho")
                else -> emptyList()
            }
            return say("comeback.$about",
                listOf("shut up $n", "ok $n", "nobody asked $n", "$n talks so much", "1v1 me then $n", "cry", "$bro shut up $lol", "keep typing $n") + score + heated,
                listOf("lol ok $n", "relax $n its a game", "all good $n", "its not that serious $n $lol") + easygoing,
                listOf("leave me alone $n", "why is everyone on me", "ok i get it $n", "u dont have to rub it in", "wow thx $n",
                    "it wasnt even my fault", "stop $n im already mad", "omg $n stop") + when (about) {
                    "kill" -> listOf("u got lucky and u know it", "i was already low $n", "i was fighting 2 ppl", "i had no jump left")
                    "hold", "spam" -> listOf("what else am i supposed to do", "its the only thing that works for me", "im not camping i just keep dying",
                        "every time i go in i die $n")
                    "burst" -> listOf("i finally hit something", "the one time i land a combo", "so im not allowed to hit u")
                    "death" -> listOf("so im not allowed to hit u", "u do it to me all game", "ok sorry for playing", "now u know how it feels")
                    "retreat" -> listOf("u chased me all game", "now u know how it feels", "nobody lets me heal either")
                    else -> emptyList()
                })
        }

        /** A chill bot sticking up for [victim] (or just telling [bully] to calm down) after a salty line. */
        fun defend(victim: BotDialogue.Fighter?, bully: BotDialogue.Fighter, about: String): String? {
            val b = ref(bully)
            val v = victim?.takeIf { it.id != bot.id }?.let(::ref)
            val forThem = if (v == null) emptyList() else when (about) {
                "kill" -> listOf("be nice $b", "$v played fine", "leave $v alone $lol", "that was a good fight tho")
                "hold", "spam" -> listOf("let $v play", "$v isnt camping ur just missing", "its a legit strat $b", "leave $v alone")
                "burst" -> listOf("thats just a good combo $b", "$v is just good", "that was a nice combo tho")
                "death" -> listOf("$v got u fair $b", "that was clean tho", "$v outplayed u its ok", "it happens $b")
                else -> listOf("leave $v alone $lol")
            }
            return pick("defend.$about", listOf("chill $b", "$b relax its a game", "$b is so mad $lol", "calm down $b", "$bro its not that deep",
                "$b breathe $lol", "why so salty $b") + forThem, BotPersonality.CHILL)
        }

        /** The salty bot turning on whoever just told it to calm down. */
        fun rebuke(defender: BotDialogue.Fighter): String? {
            val d = ref(defender)
            return pick("rebuke", listOf("nobody asked $d", "ok $d", "$d stay out of it", "who asked", "$d defending everyone $lol", "ur next $d",
                "im not mad", "not mad just right", "ok so ur teaming with them", "$bro who asked") +
                (if (stocks) listOf("$d u have ${defender.lives} lives worry about that") else emptyList()),
                BotPersonality.TOXIC)
        }

        /** A chill bot suggesting everyone goes after [bully] first. */
        fun rally(bully: BotDialogue.Fighter): String? {
            val b = ref(bully)
            return pick("rally", listOf("lets team on $b $lol", "everyone get $b", "ok who wants to get $b first", "$b first then we fight",
                "truce til $b is out?", "all on $b $lol", "can we all just get $b"), BotPersonality.CHILL)
        }

        /** Another chill bot taking the first one up on it. */
        fun joinIn(bully: BotDialogue.Fighter): String? {
            val b = ref(bully)
            return pick("joinin", listOf("bet", "im down", "omw", "say less", "on it $lol", "ya get $b", "deal", "finally $lol"), BotPersonality.CHILL)
        }

        /** A chill bot with nobody to team with going after [bully] alone. */
        fun duel(bully: BotDialogue.Fighter): String? {
            val b = ref(bully)
            return pick("duel", listOf("ok im coming for u $b", "$b ur first $lol", "fine come here $b", "ok $b lets go then", "u talk a lot $b come fight"),
                BotPersonality.CHILL)
        }

        /** The salty bot finding [count] fighters have turned on it. */
        fun ganged(count: Int): String? = pick("ganged", listOf("teaming?? ok", "yall teaming is crazy", "${count}v1 nice", "wow ${count}v1 so brave",
            "reported for teaming $lol", "need $count of u to beat me $lol", "ok all of u come then", "teamers $lol"), BotPersonality.TOXIC)

        // ------------------------------------------------------------ Team-Ups: the lobby turning on a player

        /**
         * Calling for everybody to go after [target], who has been asking for it ([reason]).
         * [spammed] is the ability they keep pressing, [mine] how often they have killed this bot
         * lately, [team] how many bots are in on it.
         */
        fun rallyOn(target: BotDialogue.Fighter, reason: TeamUps.Reason, spammed: String?, mine: Int, team: Int): String? {
            val a = spammed?.let(::move)
            val t = ref(target)
            return when {
                reason == TeamUps.Reason.SPAM && a != null -> say("teamup.spam",
                    listOf("everyone get the $a spammer", "all on $t til the $a stops", "$t spams we team", "truce / everyone on $t",
                        "$t only presses $a so all of us on $t", "ok whos sick of $a / get $t", "$a $a $a ok everybody on $t"),
                    listOf("ok thats a lot of $a / lets all get $t", "sorry $t the $a has to stop $lol", "truce til $t stops with the $a?",
                        "ok $t we coming for u and ur $a $lol"),
                    listOf("pls everyone get $t i cant take the $a anymore", "team on $t til the $a stops pls", "im so tired of $a / all on $t",
                        "can someone help me kill $t the $a is nonstop", "i cant move bc of $a / everybody get $t"))
                reason == TeamUps.Reason.FARMING -> say("teamup.farm",
                    listOf("ok $t thinks this is ez / everyone on $t", "$t keeps farming kills team up", "all on $t $lol", "can we all just kill $t first",
                        "truce til $t loses a life", "$t is getting too comfy everyone on $t", "kill $t first then we fight", "$t has ${target.lives} lives still get them"),
                    listOf("$t is too good we gotta team $lol", "ok $t is carrying / truce til we get them?", "lets even it out / all on $t",
                        "ok $t ur too strong we teaming $lol"),
                    listOf("ok thats it / everyone on $t", "$t keeps killing me help", "im not dying to $t again someone team with me",
                        "why does $t only kill me / get them", "can we pls team on $t") +
                        if (mine >= 2) listOf("$t killed me $mine times can we team on them", "$mine times $t has killed me / everybody get them") else emptyList())
                reason == TeamUps.Reason.MOUTH -> say("teamup.mouth",
                    listOf("$t talks too much everyone get $t", "ok $t has a lot to say / all on $t", "lets shut $t up real quick", "everyone on the loud one $lol",
                        "$t typed their way into a ${team}v1", "ok $t said ez / everybody get $t"),
                    listOf("ok $t asked for it $lol", "$t u kinda earned this one / all on $t", "ok lets humble $t real quick $lol"),
                    listOf("$t wont stop talking / get them", "ok $t wants to talk / everyone on $t", "im so done with $t typing / team on them"))
                else -> say("teamup.camp",
                    listOf("ok everyone get $t", "truce til $t is dead", "all on $t $lol", "$t camps we team simple", "new plan everyone jump $t",
                        "stop fighting each other and get $t", "who wants to gang up on the camper", "everyone on the camper",
                        "$t wants to camp so we all go $t", "truce / everyone on $t", "yo forget each other get $t"),
                    listOf("ok $t we gotta come get u now $lol", "truce til $t comes out of there?", "sorry $t but this is taking forever / all on $t",
                        "ok lets all just go get $t", "$t ur making us team $lol"),
                    listOf("can we pls all get $t", "im so sick of the camping / everyone get $t", "someone help me get $t out of there",
                        "team on $t pls i cant reach them alone", "$t has been hiding all game can we team", "ok im done / all on $t"))
            }
        }

        /** Telling [target] what is coming if they keep it up: the last thing a lobby says before it teams. */
        fun warnTeam(target: BotDialogue.Fighter, reason: TeamUps.Reason, spammed: String?): String? {
            val a = spammed?.let(::move)
            val t = ref(target)
            val doing = when {
                reason == TeamUps.Reason.SPAM && a != null -> "spamming $a"
                reason == TeamUps.Reason.FARMING -> "farming"
                reason == TeamUps.Reason.MOUTH -> "talking"
                else -> "camping"
            }
            return say("teamup.warn",
                listOf("$t keep $doing and we all jump u", "$t ur about to get teamed on", "last warning $t", "one more minute of $doing and its all of us on u $t",
                    "$t u really want a ${fighters.count { it.bot && it.lives > 0 }}v1?", "keep $doing $t see what happens", "$t ur making this a team game"),
                listOf("$t come on dont make us team $lol", "$t careful ur making everyone mad $lol", "$t maybe ease up on the $doing $lol",
                    "$t they gonna team on u if u keep $doing"),
                listOf("$t if u dont stop $doing im getting everyone", "im this close to teaming on $t", "dont make me get the others $t",
                    "$t stop $doing or i swear we team", "ok $t one more and im asking them to team"))
        }

        /** Taking another bot up on its call to go after [target]. */
        fun joinTeam(target: BotDialogue.Fighter): String? {
            val t = ref(target)
            return say("teamup.join",
                listOf("bet", "say less", "omw", "finally", "on it", "ya get $t", "been waiting for this $lol", "im in", "lets go", "$t is done", "ez"),
                listOf("ok fine", "ok just this once $lol", "alright alright", "ok ya its been long enough", "sorry $t $lol", "ok im in but thats it", "fair enough"),
                listOf("finally", "yes pls", "thank u", "ya im so done with $t", "about time", "im in", "fr get $t", "ok ya"))
        }

        /** A chill bot that wants no part in teaming on [target]. */
        fun declineTeam(target: BotDialogue.Fighter): String? {
            val t = ref(target)
            return pick("teamup.decline", listOf("nah not teaming", "im good $lol", "teaming is lame tho", "nah let $t play", "ill fight $t 1v1",
                "not my thing", "u do that im out", "nah thats weak", "no teaming for me gl tho", "nah id rather win fair", "not doing that sorry"),
                BotPersonality.CHILL)
        }

        /** The team-up on [target] is over. */
        fun teamDone(target: BotDialogue.Fighter, how: TeamUps.End): String? {
            val t = ref(target)
            return when (how) {
                TeamUps.End.KILLED -> say("teamup.done",
                    listOf("ez", "get teamed on $lol", "thats what u get $t", "ok truce over", "ok back to ffa", "stay out of that spot $t",
                        "ok everyone for themselves again", "bye $t $lol"),
                    listOf("ok thats enough", "ok we good now $t $lol", "sorry $t gf", "truce over gl all", "ok back to normal", "ok no more teaming"),
                    listOf("finally", "ok now we fight normal", "that felt good", "truce over i guess", "dont do that again $t", "about time"))
                TeamUps.End.TIMEOUT -> say("teamup.bored",
                    listOf("ok forget it", "whatever truce over", "$t isnt worth it", "ok im bored / ffa again", "this is taking too long"),
                    listOf("ok lets just play", "truce over $lol", "eh not worth it", "ok back to ffa"),
                    listOf("this isnt working", "ok i give up on $t", "we cant even get $t together", "whatever im done"))
                TeamUps.End.GONE -> say("teamup.gone", listOf("$t is out $lol", "bye $t", "gg $t $lol", "and $t is gone"), listOf("gg $t", "ok gl everyone"),
                    listOf("finally $t is gone", "ok good"))
                else -> null
            }
        }

        /** A toxic bot turning on [partner] the moment the team-up is over. */
        fun turnOn(partner: BotDialogue.Fighter): String? {
            val x = ref(partner)
            return pick("teamup.turn", listOf("and now ur next $x", "truce over $x $lol", "thx for the help $x / ur next", "never said i was ur friend $x",
                "ok $x ur turn", "nothing personal $x", "$x u really thought $lol"), BotPersonality.TOXIC)
        }

        /** Finding the partner of a moment ago, [snake], has turned on this bot. */
        fun turnedOn(snake: BotDialogue.Fighter): String? {
            val s = ref(snake)
            return say("teamup.turned",
                listOf("knew it $lol", "wow ok", "bet come here", "snake", "$s u snake"),
                listOf("lol ok fair", "saw that coming $lol", "ok ok gf", "that was fast $lol"),
                listOf("are u serious", "we literally just teamed", "i helped u??", "this is why i dont team", "ofc u did"))
        }

        /** [player] complains about being teamed on, to a bot that is in on it. */
        fun whyTeamed(player: BotDialogue.Fighter, reason: TeamUps.Reason, spammed: String?, mine: Int, team: Int): String? {
            val a = spammed?.let(::move)
            val t = ref(player)
            val toxic = when {
                reason == TeamUps.Reason.SPAM && a != null -> listOf("stop spamming $a then", "u spam we team", "$a spam gets u teamed $lol", "press another button then")
                reason == TeamUps.Reason.FARMING -> listOf("u were winning too hard $lol", "get good at ${team}v1 then", "ur the one with all the kills", "ur too comfy thats why")
                reason == TeamUps.Reason.MOUTH -> listOf("u talked ur way into it $lol", "less typing next time", "u said ez so", "u asked for it in chat")
                else -> listOf("then stop camping", "come out and we stop $lol", "u camp we team", "cry about it", "thats what campers get", "should have fought us")
            }
            return say("teamup.why", toxic,
                listOf("sorry $t its the only way to get u $lol", "ya sorry about that", "we stop when u come fight", "my bad it was getting old tho",
                    "one life then we stop promise"),
                listOf("u started it", "its the only way to get u", "now u know how it feels", "well stop then", "what did u expect") +
                    if (mine >= 2) listOf("u killed me $mine times what did u expect") else emptyList())
        }

        /** [player] complains about being teamed on, to a bot that stayed out of it. */
        fun notTeaming(player: BotDialogue.Fighter) = say("teamup.notme", listOf("im not even teaming thats them", "wasnt me $lol", "i didnt sign up for that"),
            listOf("im not teaming on u thats them $lol", "i told them no", "not me ${ref(player)}"))

        /** A chill bot letting [player] off after an apology. */
        fun truceTaken(player: BotDialogue.Fighter): String? {
            val t = ref(player)
            return pick("teamup.forgive", listOf("ok all good", "ok im out of this", "np truce", "ok ok we cool", "ok im done chasing u $lol", "ok $t we good"),
                BotPersonality.CHILL)
        }

        /** A bot that is not letting [player] off for saying sorry. [mine] is how often they have killed it lately. */
        fun truceRefused(player: BotDialogue.Fighter, mine: Int) = say("teamup.nope",
            listOf("too late $lol", "nah", "should have thought of that", "no", "sorry doesnt work here $lol"),
            listOf("one life then we good ${ref(player)}", "almost done $lol"),
            listOf("now ur sorry", "nope", "u had ur chance", "too late") + if (mine >= 2) listOf("after u killed me $mine times? no") else emptyList())

        // ------------------------------------------------------------ Two teams: a player on this bot's side asked for something

        /**
         * This bot says it heard what [player], who is on its side, asked of it ([TeamTalk]) and is
         * doing it. [target] is the opponent a FOCUS is on, when one could be made out.
         */
        fun teamAck(player: BotDialogue.Fighter, ask: TeamTalk.Ask, target: BotDialogue.Fighter?): String? {
            val p = ref(player)
            val t = target?.let(::ref)
            return when (ask) {
                TeamTalk.Ask.COME -> say("team.come",
                    listOf("omw", "coming", "ok omw", "on my way", "k coming", "bet omw", "1 sec omw", "ok coming to u", "omw dont die"),
                    listOf("omw", "coming", "ok on my way", "got u omw", "be right there", "ok coming $lol", "on my way $p", "ok 1 sec"),
                    listOf("ok ok omw", "fine coming", "omw", "coming hold on", "ok 1 sec", "k omw dont die", "ya ya coming"))
                TeamTalk.Ask.FOCUS -> if (t == null) say("team.who",
                    listOf("who", "which one", "who tho", "get who"), listOf("who do u mean", "which one", "who $lol"), listOf("who", "which one tho"))
                else say("team.focus",
                    listOf("ok im on $t", "bet $t is done", "on $t", "k going $t", "$t first got it", "say less im on $t", "ok $t then"),
                    listOf("ok going for $t", "on $t", "got it $t first", "ok ill help with $t", "ok $t it is", "k im on $t"),
                    listOf("ok on $t", "fine $t first", "k $t", "ok ok going $t", "finally ya get $t"))
                TeamTalk.Ask.RETREAT -> say("team.retreat",
                    listOf("ok backing up", "k falling back", "fine im out", "ok ok running", "k pulling out", "bet backing off"),
                    listOf("ok backing off", "good call falling back", "ok im out", "ok running", "k backing up"),
                    listOf("ok ok im running", "ya lets back up", "k backing up", "finally ok", "ok im out of there"))
                TeamTalk.Ask.HOLD -> say("team.hold",
                    listOf("ok holding", "k staying here", "ok ill wait", "holding here", "ok not moving", "bet ill hold"),
                    listOf("ok ill hold here", "got it staying", "ok waiting", "k holding", "ok ill stay put"),
                    listOf("fine ill stay", "ok holding", "k waiting here", "ok ok not moving"))
                TeamTalk.Ask.PUSH -> say("team.push",
                    listOf("lets go", "bet going in", "ok pushing", "say less", "k going in", "ok we go"),
                    listOf("ok lets go", "going in", "ok pushing with u", "k lets get them", "ok im with u"),
                    listOf("ok going in", "finally lets go", "k pushing", "ok ok im going"))
                TeamTalk.Ask.FREE -> say("team.free",
                    listOf("ok", "k", "aight", "bet"), listOf("ok np", "all good", "ok", "k np"), listOf("ok", "k", "fine"))
                TeamTalk.Ask.UNCLEAR -> say("team.unclear",
                    listOf("wdym", "what do u need", "huh", "say that again", "what u want me to do"),
                    listOf("what do u need", "wdym", "whats the plan", "say again", "what should i do $p"),
                    listOf("what", "wdym", "what do u want me to do", "huh"))
            }
        }

        /** Asked for something by a teammate while dead: it will do it once it is back. */
        fun teamDead(ask: TeamTalk.Ask): String? = say("team.dead",
            listOf("im dead rn 1 sec", "respawning gimme a sec", "dead rn", "1 sec im respawning", "just died hold on") +
                if (ask == TeamTalk.Ask.COME) listOf("dead rn omw after", "respawning then omw") else emptyList(),
            listOf("just died 1 sec", "respawning 1 sec", "im dead rn $lol give me a sec", "back in a sec") +
                if (ask == TeamTalk.Ask.COME) listOf("respawning then omw") else emptyList(),
            listOf("im dead rn", "i just died give me a sec", "dead again 1 sec", "respawning"))

        /** Asked to come to a teammate it has found no way to: it says so and fights on where it is. */
        fun teamCant(): String? = say("team.cant",
            listOf("cant get to u", "no way to u from here", "cant reach u there", "how do i even get there", "theres no way up there for me"),
            listOf("cant get to u from here sorry", "no way up there for me", "cant reach u there $lol", "i cant get there come to me"),
            listOf("i cant get there", "theres no way to u", "cant reach u", "how am i supposed to get there"))

        /** Asked for something by a teammate with no lives left to do it with. */
        fun teamOut(): String? = say("team.out",
            listOf("im out of lives", "cant im out", "im out $lol", "no lives left its on u"),
            listOf("im out sorry", "no lives left gl tho", "im out u got this", "cant im out gl"),
            listOf("im out", "i have no lives left", "cant im dead dead", "im out its all u"))

        /** A salty bot annoyed that [nice] is being friendly about a fight. */
        fun sneer(nice: BotDialogue.Fighter, about: String): String? {
            val n = ref(nice)
            val topic = when (about) {
                "burst" -> listOf("that wasnt a combo that was luck", "dont hype it up $n")
                "hold" -> listOf("its not a nice spot its camping", "$n stop encouraging it")
                "death" -> listOf("u died and said gf $lol", "just say u got outplayed $n")
                else -> listOf("gf?? ok", "less gf more fighting")
            }
            return pick("sneer.$about", listOf("stop being nice $n its a fight", "$n complimenting the enemy $lol", "why r u so nice $n",
                "$n is too friendly", "nobody says that $n $lol") + topic, BotPersonality.TOXIC)
        }

        /** A chill bot not taking the bait. */
        fun brushOff(to: BotDialogue.Fighter): String? {
            val n = ref(to)
            return pick("brushoff", listOf("lol relax $n", "its a game $n", "someones mad $lol", "ok $n $lol", "u good $n?", "just having fun $n",
                "$n needs a snack $lol"), BotPersonality.CHILL)
        }

        /** A toxic bot going after [whiner], who just complained: it wants them madder. [mine] is true when this bot killed them. */
        fun needle(whiner: BotDialogue.Fighter, about: String, mine: Boolean): String? {
            val n = ref(whiner)
            val topic = when (about) {
                "death" -> listOf("u died bc ur bad $n", "nothing is ever ur fault huh $n", "its not the game its u $n") +
                    if (mine) listOf("ez", "ez $n", "ez / stay mad", "that was so free $n", "u make it too ez $n") else emptyList()
                "hold", "spam" -> listOf("then go hit them $n", "u cant reach bc ur slow", "sounds like a u problem $n")
                "burst" -> listOf("its called a combo $n", "u stood still and got hit $lol", "learn to dodge $n")
                "retreat" -> listOf("run $n run $lol", "$n running again", "low again $n? $lol")
                else -> emptyList()
            }
            return pick("needle.$about", listOf("cry more $n", "$n is so mad $lol", "$n always whining", "stay mad $n", "skill issue $n",
                "excuses $lol", "$n complaining again", "u complain more than u fight $n", "someone get $n a tissue $lol", "mad?",
                "$n types more than $n hits") + topic, BotPersonality.TOXIC)
        }

        /** The salty bot losing it at [heckler] and going after them. */
        fun snap(heckler: BotDialogue.Fighter): String? {
            val n = ref(heckler)
            return pick("snap", listOf("shut up $n", "im so sick of u $n", "ok thats it $n", "$n ur dead", "im coming for u $n", "say that again $n",
                "u wont be laughing in a sec $n", "ok $n ur first", "omg shut up $n", "i swear $n ur next", "shut up / im coming for u $n",
                "$n i am so done with u"), BotPersonality.SALTY)
        }

        /** The toxic bot loving that [angry] took the bait. */
        fun taunt(angry: BotDialogue.Fighter): String? {
            val n = ref(angry)
            return pick("taunt", listOf("come then $lol", "ok come get me $n", "im so scared $lol", "u cant even hit me $n", "$n so mad $lol",
                "bet", "pull up then $n", "ur gonna lose that too $n", "aw $n is mad", "come die again $n"), BotPersonality.TOXIC)
        }

        /** A chill bot trying to cheer [sad] up after a complaint. */
        fun console(sad: BotDialogue.Fighter): String? {
            val n = ref(sad)
            return pick("console", listOf("its ok $n", "unlucky $n", "u got this $n", "happens to everyone $n", "ur doing fine $n",
                "that was unlucky ngl", "next one $n", "dont worry about it $n", "it was close tho $n"), BotPersonality.CHILL)
        }

        /** The salty bot not really cheered up by [kind]. */
        fun grumble(kind: BotDialogue.Fighter): String? {
            val n = ref(kind)
            return pick("grumble", listOf("thx i guess", "easy for u to say", "ya ya", "im still mad", "doesnt help $n", "ok but its still bs",
                "ty $n but im so done") + (if (stocks) listOf("u have ${kind.lives} lives ofc ur fine") else emptyList()), BotPersonality.SALTY)
        }

        /** One salty bot recognising another's pain. */
        fun sameHere(): String? = pick("samehere", listOf("same", "fr this game", "ikr im so done too", "happens to me every time",
            "fr nothing works", "literally me all game", "at least its not just me"), BotPersonality.SALTY)

        /** A salty bystander laughing at another bot's excuse for dying. [fell] is true when it fell off the map. */
        fun mock(dead: BotDialogue.Fighter, fell: Boolean): String? {
            val n = ref(dead)
            return pick("mock", listOf("skill issue", "$lol", "nice one $n", "sure $n", "excuses", "$n always has an excuse") +
                if (fell) listOf("nice jump $n", "u fell $lol", "lag sure $lol", "void diff") else listOf("get good $n", "u got outplayed $n"),
                BotPersonality.TOXIC)
        }

        // ------------------------------------------------------------ answering chat

        fun gg(p: BotDialogue.Fighter) = ref(p).let { n -> say("gg", listOf("gg", "gg $n", "gf", "ggs"), listOf("gg", "gg $n", "gg wp", "gf $n", "ggs")) }
        fun greet(p: BotDialogue.Fighter) = ref(p).let { n ->
            say("greet", listOf("yo", "hi", "sup $n", "gl u need it $lol", "yo $n"), listOf("hey $n", "yo gl", "hi gl hf", "sup"))
        }
        fun thanks(p: BotDialogue.Fighter) = say("thanks", listOf("ik", "ty", "thx $lol", "i know"), listOf("ty", "thx ${ref(p)}", "ty u too"))
        fun forgive(p: BotDialogue.Fighter) = say("forgive", listOf("ur fine", "its fine", "ok", "sure $lol"), listOf("np", "all good", "ur good ${ref(p)}", "no worries"))
        fun kit() = listOf("$myKit", "im $myKit", "$myKit rn", "playing $myKit").let { say("kit", it, it) }
        fun lives(p: BotDialogue.Fighter) =
            listOf("u have ${p.lives} i have ${bot.lives}", "${p.lives} to ${bot.lives}", "im on ${bot.lives} ur on ${p.lives}").let { say("lives", it, it) }

        fun sameTeam(p: BotDialogue.Fighter) = say("team", listOf("were on the same team $lol", "$bro im ur teammate", "wasnt me were teamed"),
            listOf("were teammates ${ref(p)}", "not me im on ur team"))
        fun neverHit(p: BotDialogue.Fighter) = say("neverhit",
            listOf("i havent even hit u", "i didnt touch u", "wasnt me", "$bro i havent hit u once", "im not even near u"),
            listOf("wasnt me ${ref(p)}", "i havent hit u", "not me $lol"))
        /** Two teams: why this bot and the rest of its side are all on [p]. It is not a free-for-all, and it does not say it is. */
        private fun sidedWhy(p: BotDialogue.Fighter) = say("sided.why",
            listOf("its $odds $bro", "its $odds thats the mode", "were a team $lol", "its teams $bro", "thats what $odds means $lol", "ur on the other team $lol"),
            listOf("its $odds sorry $lol", "thats the mode ${ref(p)}", "were a team sorry", "its teams nothing personal $lol"))
        fun manyHit(p: BotDialogue.Fighter, attackers: Int) = if (bot.side != null) sidedWhy(p) else say("manyhit",
            listOf("$attackers of us hit u its ffa", "its ffa $bro", "ur just in the middle of it $lol", "$attackers ppl hit u thats not a team thats ffa",
                "everyone hits everyone its not teaming"),
            listOf("its just a messy fight ${ref(p)}", "$attackers of us were there not teaming", "ffa things $lol"))
        fun opponents(p: BotDialogue.Fighter) = if (bot.side != null) sidedWhy(p) else say("opponents",
            listOf("its ffa", "ur the closest", "im allowed to hit u $lol", "thats the game $bro", "cry", "stop being close to me then", "nobody else is near me"),
            listOf("ur just closest $lol", "nothing personal ${ref(p)}", "its ffa sorry"))

        fun ownSpam(ability: String, count: Int) = move(ability).let { a ->
            say("ownspam", listOf("it works", "$a is my kit $bro", "its called a kit", "and it keeps hitting u", "dodge it then",
                "used it $count times and u still get hit $lol", "skill issue", "cope"),
                listOf("ya i used $a a lot $lol", "fair $lol", "my bad its all i got", "$a is fun tho"))
        }
        fun theirSpam(ability: String, count: Int) = move(ability).let { a ->
            say("theirspam", listOf("u used $a $count times $lol", "says the $a spammer", "$count ${a}s and im the spammer", "look whos talking", "u literally spam $a"),
                listOf("u use $a a lot too $lol", "we both spam tbh"))
        }
        fun notCamping(p: BotDialogue.Fighter) = say("notcamping",
            listOf("im not camping", "come here then", "im right here", "what spam", "then fight me", "u come to me"),
            listOf("im coming $lol", "ok lets fight", "not camping just lost $lol"))

        fun fightWhileTheyAreOut() = say("fight.theyout", listOf("ur dead $lol", "ur not even alive rn", "respawn first"), listOf("when ur back", "after u respawn $lol"))
        fun fightWhileOut() = say("fight.imout", listOf("im dead rn chill", "let me respawn", "one sec im dead"), listOf("one sec respawning", "brb"))
        fun fight(p: BotDialogue.Fighter) = say("fight",
            listOf("ok", "bet", "come here then", "im coming", "ok bet", "say less", "pull up", "$myKit vs ${BotSlang.kit(p.kit)} lets go", "dont run then", "u first"),
            listOf("ok coming", "lets go", "omw", "sure ${ref(p)}", "bet"))

        fun oneKill(ability: String) = move(ability).let { a ->
            say("onekill", listOf("one kill and ur typing", "u got one kill relax", "ok and", "congrats on the one kill", "wow one kill") +
                if (named(ability)) listOf("$a is carrying u", "u hit one $a", "lucky $a") else emptyList(),
                listOf("ya u got me", "fair $lol", "that was a good one") + if (named(ability)) listOf("nice $a") else emptyList())
        }
        /** [p] has now killed this bot [times] times in the match and is rubbing it in: "one kill" it is not. */
        fun killedAgain(p: BotDialogue.Fighter, times: Int): String? {
            val n = ref(p)
            return say("killedagain",
                listOf("ok thats $times whatever", "$times kills on me and ur proud", "go fight someone else $n", "ur obsessed with me $n", "keep counting $n",
                    "ok $n i get it", "$times and ur still typing"),
                listOf("ok u got me again $lol", "thats $times now $lol", "ur too good $n", "again really $lol", "ok ok $n"),
                listOf("$times times now come on", "why always me $n", "can u pick someone else", "im so sick of u $n", "ok i get it $n", "$times times how"))
        }

        /** [p] is on a run of [run] kills, has just killed this bot too, and is rubbing it in. */
        fun onRun(p: BotDialogue.Fighter, run: Int): String? {
            val n = ref(p)
            val accuse = if (!accusing()) emptyList() else listOf("ok hacker", "$run in a row sure thats legit", "turn it off $n", "reported $n", "nice client $n")
            return say("onrun",
                listOf("yeah ok $n $lol", "ok $n we get it", "$run in a row ok", "enjoy it while it lasts $n", "keep typing $n", "ur not that good $n",
                    "ok $n") + accuse,
                listOf("ok ur cracked $n", "$run in a row wow", "how r u doing that $lol", "ok that is impressive ngl", "chill $n $lol"),
                listOf("$run kills in like a min how", "this is so dumb", "i cant even respawn in peace", "ofc $n kills everyone", "whats even the point",
                    "ok i get it $n"))
        }

        /** [p] has killed [count] fighters in under a minute without dying. Said by one of those it is being done to. */
        fun run(p: BotDialogue.Fighter, count: Int): String? {
            val n = ref(p)
            val accuse = if (!accusing()) emptyList() else listOf("$n is hacking", "nah $n is cheating", "reported $n", "aint no way thats legit")
            return say("run",
                listOf("wtf $n", "$count kills in a row??", "someone kill $n", "how is $n not dead yet", "can someone stop $n", "$n is sweating",
                    "ok $n relax", "$n chill $lol") + accuse,
                listOf("$n is cracked", "ok $n is on one", "someone stop $n $lol", "$count in a row wow", "how do we stop $n $lol", "$n is on fire"),
                listOf("$n just kills everyone", "how do u even stop $n", "$count kills and nobody can touch $n", "can we all just get $n",
                    "whats the point $n kills everyone", "im not even getting to play"))
        }

        // ------------------------------------------------------------ a quiet moment: talk that no kill set off
        //
        // More than a third of what the bots typed in the user's games came inside eight seconds of
        // a kill its typist was part of; of what players typed on the server the user plays on,
        // one line in fourteen did. People in a match talk about the map, their kit, the lobby and
        // each other, and ask things. [BotDialogue.idle] decides when and which; a question gets an
        // answer from another of them ([idleAnswer]).

        /** Something about its own kit. */
        fun idleKit(): String? = say("idle.kit",
            listOf("$myKit is so good", "$myKit is too ez", "why does nobody play $myKit", "$myKit diff", "$myKit is carrying me $lol"),
            listOf("$myKit is fun", "i like $myKit", "first time on $myKit $lol", "$myKit is kinda fun ngl", "still learning $myKit"),
            listOf("$myKit is so slow", "why did i pick $myKit", "never playing $myKit again", "$myKit needs a buff", "i miss my main", "i cant play $myKit"))

        /** Something about the map they are on. */
        fun idleMap(): String? = say("idle.map",
            listOf("this map is mid", "who picked this map", "this map again", "i always win on this map", "this map is so open"),
            listOf("good map", "i like this map", "this map is fun", "havent played this map in a while", "nice map"),
            listOf("i hate this map", "i always fall on this map", "not this map again", "who keeps picking this map", "this map is so big"))

        /** Something about the lobby. */
        fun idleLobby(): String? = say("idle.lobby",
            listOf("this lobby is free", "yall are quiet", "anyone actually good here", "im bored", "wake up lobby"),
            listOf("this lobby is fun", "good lobby", "yall are good", "fun game so far", "this is a good one"),
            listOf("this lobby is so sweaty", "why is everyone so good", "i need a break after this", "im so tired", "everyone here tryhards"))

        /** Asking how many are still in it. */
        fun idleLeft(): String? = pick("idle.left", listOf("how many left", "whos still alive", "how many alive", "how many are left", "who is left"), personality)

        /** Asking who is ahead. */
        fun idleLead(): String? = pick("idle.lead", listOf("whos winning", "who has the most lives", "whos ahead", "who is winning rn"), personality)

        /** Asking who is playing [kit], seen about the map. */
        fun idleWho(kit: String): String? = pick("idle.who", listOf("whos the $kit", "who is $kit", "whos playing $kit", "wait whos $kit"), personality)

        /** Skywars and Survival Games, once the chests are done with. */
        fun idleChests(skywars: Boolean): String? = say(if (skywars) "idle.sw" else "idle.sg",
            listOf("anyone find anything good", "who has the good stuff", "where is everyone", "i got everything $lol") +
                (if (skywars) listOf("who is bridging to me", "come to mid") else listOf("this map is huge", "nobody near me")),
            listOf("anyone find anything good", "where is everyone", "found some nice stuff", "is anyone near mid") +
                (if (skywars) listOf("dont fall $lol") else listOf("this map is huge")),
            listOf("i found nothing good", "where is everyone", "my chests were all bad", "everyone else got the good stuff") +
                (if (skywars) listOf("i have like no blocks") else listOf("this map is too big", "i cant find anyone")))

        /** Domination: something to its own team, between fights. */
        fun idleTeam(): String? = say("idle.dom",
            listOf("stay on the points", "stop chasing kills", "group up", "we need 3 points", "who is defending"),
            listOf("stay on the points", "lets group up", "we need 3 points", "gj so far team", "whos defending"),
            listOf("nobody stays on the points", "can we group up", "we need 3 points", "why is nobody defending", "im always alone on the point"))

        /**
         * What another of them says back to a quiet-moment line of kind [topic]. [fact]: the answer
         * to a question, when it has one (how many are left, who is ahead); [mine]: the question was
         * who plays this bot's own kit, or who is ahead and it is this bot.
         */
        fun idleAnswer(topic: String, fact: String = "", mine: Boolean = false): String? = when (topic) {
            "left" -> pick("idle.left.a", listOf(fact, "like $fact", "$fact i think", "$fact rn"), personality)
            "lead" -> if (mine) pick("idle.lead.me", listOf("me", "me $lol", "me rn", "i think me"), personality)
                else pick("idle.lead.a", listOf(fact, "$fact i think", "$fact rn", "not me $lol", "$fact prob"), personality)
            "who" -> pick("idle.who.a", listOf("me", "me why", "thats me", "me $lol"), personality)
            "kit" -> say("idle.kit.a", listOf("fr", "nah its trash", "play something else then", "its mid", "$lol ok"), listOf("fr", "its good", "i like it", "same", "its fun"),
                listOf("same", "fr", "mine is worse", "at least u can hit things"))
            "map" -> say("idle.map.a", listOf("fr", "its fine", "skill issue $lol", "same", "its mid"), listOf("fr", "i like it", "same", "its fun"),
                listOf("fr", "same", "i keep falling", "ikr"))
            "chests" -> say("idle.chests.a", listOf("yes $lol", "nope", "not telling", "come find out"), listOf("nope", "a few things", "not really", "same"),
                listOf("no", "nothing", "same", "nope ofc"))
            "team" -> say("idle.dom.a", listOf("ok", "k", "on it", "im on one"), listOf("ok", "on it", "omw", "im on one"), listOf("ok", "fine", "im trying", "omw"))
            else -> say("idle.lobby.a", listOf("fr", "$lol", "speak for urself", "same"), listOf("fr", "lol", "same", "ya"), listOf("fr", "same", "ikr", "lol"))
        }

        // ------------------------------------------------------------ Domination: the points
        //
        // Two teams and five points to hold: what a team types there is about the points. [p] is a
        // point as it is called in chat ([BotSlang.point]). Said to the whole match, as everything is.

        /** The other team has started on a point this bot's team holds. */
        fun domTaking(p: String): String? = say("dom.taking",
            listOf("theyre on $p", "get $p", "someone get $p", "$p $p $p", "who is watching $p", "back to $p", "defend $p"),
            listOf("theyre taking $p", "$p needs help", "theyre on $p", "anyone near $p", "help at $p pls"),
            listOf("theyre on $p again", "nobody is at $p", "why is nobody defending $p", "ofc theyre taking $p", "can someone go $p"))

        /** This bot's team has just taken a point. */
        fun domTook(p: String): String? = say("dom.took",
            listOf("$p is ours", "got $p", "ez $p", "$p $lol", "nice cap", "hold $p now"),
            listOf("got $p", "nice cap", "$p is ours nice", "good job on $p", "gj team"),
            listOf("finally got $p", "ok we have $p", "$p finally", "took long enough", "ok now hold $p pls"))

        /** This bot's team has just lost a point. */
        fun domLost(p: String): String? = say("dom.lost",
            listOf("who lost $p", "get $p back", "$bro we lost $p", "how did we lose $p", "$p is gone wake up"),
            listOf("we lost $p", "lets get $p back", "$p is gone get it back", "unlucky lets retake $p"),
            listOf("ofc we lost $p", "we lost $p great", "nobody defends anything", "we keep losing $p", "and there goes $p"))

        /** How its team stands: [behind] when it is the one running out of health. */
        fun domScore(behind: Boolean): String? = if (behind) say("dom.behind",
                listOf("were losing wake up", "cmon team", "we need more points", "get on the points", "we are throwing"),
                listOf("we need more points", "lets get a point back", "we can still win this", "cmon we got this"),
                listOf("were losing ofc", "this is so over", "we never hold anything", "we need points pls"))
            else say("dom.ahead",
                listOf("ez", "were winning ez", "keep holding", "theyre done $lol", "just hold"),
                listOf("were ahead keep it up", "nice work team", "just hold the points", "gj team"),
                listOf("dont throw this", "we better not lose this now", "ok were actually winning", "pls just hold"))

        /** A teammate saying it is on its way to what was called out. */
        fun domOnIt(p: String): String? = say("dom.onit", listOf("omw", "on it", "going", "im there", "going $p"), listOf("omw", "on it", "going $p", "im close omw"),
            listOf("omw", "ok going", "fine omw", "im going"))

        /** This bot is out of the match and watching the end of it. [left] are the fighters still in it. */
        fun watching(left: List<BotDialogue.Fighter>): String? {
            // Somebody of its own team still in it is who it is for.
            left.firstOrNull { mate(it) }?.let { m ->
                val n = ref(m)
                return say("watch.mate", listOf("cmon $n", "$n carry", "$n dont choke", "its on u $n", "$n u got this"),
                    listOf("cmon $n", "gl $n", "u got this $n", "lets go $n", "$n is still in it"),
                    listOf("$n pls win this", "cmon $n dont die too", "its all on $n now", "at least $n is alive"))
            }
            val n = ref(left.first())
            return if (left.size == 1) null else say("watch",
                listOf("just end it already", "this is taking forever", "someone win pls", "wake me up when its over", "$n is so lucky to be alive $lol", "fight already"),
                listOf("gl both", "good fight", "this is close", "cmon $n", "this is a good one", "who wins this"),
                listOf("i should still be in this", "wish that was me", "how is $n still alive", "$n got lucky to be there", "at least its not me dying"))
        }

        /** [p] types [word] straight after every kill: it is a macro, and this bot says so. */
        fun macro(p: BotDialogue.Fighter, word: String): String? {
            val n = ref(p); val w = word.take(8)
            return say("macro",
                listOf("nice auto $w $n", "$bro has it on a macro $lol", "turn off the macro $n", "auto $w $lol ok", "u dont even type that urself $n",
                    "imagine needing a macro to talk"),
                listOf("is that a macro $lol", "auto $w $lol", "u got that on a macro $n?", "ok we get it $n $lol"),
                listOf("ofc $n has auto $w on", "even the $w is automatic", "the auto $w is so annoying", "can u turn that off $n", "great an auto $w"))
        }

        fun youDied(ability: String) = move(ability).let { a ->
            say("youdied", listOf("u just died to me", "didnt u just die", "ur the one who died $lol", "says the dead guy") +
                if (named(ability)) listOf("$bro u died to $a", "i just killed u with $a") else emptyList(),
                listOf("i did just get u tho $lol", "gf tho", "we both got hits in"))
        }
        fun youAreOut() = say("youout", listOf("ur out", "ur literally dead", "ur spectating $lol", "talking from spectator $lol", "0 lives and still typing"),
            listOf("gg u played well", "ggs"))
        fun iAmOut(p: BotDialogue.Fighter) = say("imout", listOf("ya im out whatever", "ok u won that", "rematch", "run it back", "gg i guess"),
            listOf("u got me gg", "gg wp ${ref(p)}"))
        fun behind(p: BotDialogue.Fighter) = say("behind",
            listOf("ur up ${p.lives} to ${bot.lives} relax", "${p.lives} to ${bot.lives} its not over", "ok ur ahead by ${p.lives - bot.lives}",
                "${p.lives} to ${bot.lives} game isnt over $bro"),
            listOf("ya ur ahead ${p.lives} to ${bot.lives}", "ur winning rn ${p.lives} to ${bot.lives} nice"))
        fun ahead(p: BotDialogue.Fighter) = say("ahead",
            listOf("ur down ${p.lives} to ${bot.lives} $lol", "${p.lives} lives to my ${bot.lives} and its ez?", "u have ${p.lives} lives $bro",
                "ez? ur losing ${p.lives} to ${bot.lives}"),
            listOf("im up ${bot.lives} to ${p.lives} but its close", "its ${bot.lives} to ${p.lives} still anyones game"))
        fun tied() = say("tied",
            listOf("were both on ${bot.lives}", "its tied ${bot.lives} to ${bot.lives} $bro", "${bot.lives} to ${bot.lives} relax", "both on ${bot.lives} win first then talk"),
            listOf("were tied ${bot.lives} each", "tied on ${bot.lives} rn gl"))

        fun notHacking() = say("nothacking",
            listOf("im legit ur just bad", "$lol no", "not hacking", "blame the hitbox", "get good", "everyone who kills u is hacking?", "report me then", "cope", "its called aim"),
            listOf("nah just lucky", "no hacks just $myKit", "lol no", "wish i was that good"))
        fun calledBot() = say("calledbot", listOf("ur the bot $lol", "beep boop", "says the bot", "ok bot"), listOf("beep boop $lol", "maybe", "$lol"))
        fun kitAgain(p: BotDialogue.Fighter) = say("kitagain", listOf("im on $myKit deal with it", "$myKit is fun", "ya $myKit", "and ur on ${BotSlang.kit(p.kit)}"),
            listOf("ya i like $myKit", "$myKit this round"))
        fun notFun() = say("notfun", listOf("im having fun", "winning is fun", "sounds like a u problem", "then leave $lol", "its fun for me"),
            listOf("we can switch kits next round", "sorry $lol", "its just a game"))

        fun aboutSpam(ability: String) = move(ability).let { a -> say("about.spam", listOf("the $a", "im talking about $a", "$a $bro", "u know what"), listOf("the $a $lol", "i meant $a")) }
        fun aboutTargeting() = if (bot.side != null) say("about.target.sided", listOf("bc its $odds", "bc were a team", "thats the mode"),
                listOf("its just the mode", "no hard feelings its $odds"))
            else say("about.target", listOf("bc its ffa", "bc ur there", "nothing personal"), listOf("just the fight", "no hard feelings"))
        fun aboutFighting() = say("about.fight", listOf("then come", "stop typing and fight", "less typing more fighting", "im waiting"), listOf("ready when u are", "lets go then"))
        fun aboutFun() = say("about.fun", listOf("to win", "same reason as u", "bc winning"), listOf("were both trying to win $lol"))
        fun aboutScore(p: BotDialogue.Fighter) = say("about.score", listOf("this round ${p.lives} to ${bot.lives}", "the score ${p.lives} to ${bot.lives}"),
            listOf("this round i mean ${p.lives} to ${bot.lives}", "the score ${p.lives} to ${bot.lives}"))

        // ------------------------------------------------------------ somebody it has played before ([Acquaintance])
        //
        // Every number in these is one the bot remembers: how often they killed each other in the
        // last match they were both in, and who won it. [fresh] is whether that was a moment ago.

        /** The match is starting and [p] is in it again. */
        fun startKnown(p: BotDialogue.Fighter, a: Acquaintance, fresh: Boolean): String? {
            val n = ref(p); val k = a.killedMe; val mine = a.killedThem
            val last = if (fresh) "last game" else "last time"
            return when {
                // (Toxic and salty ones mean it: see [BotDialogue.grudge]. Every line of theirs here says so.)
                a.farmedMe -> say("known.farmed",
                    listOf("$n ur first", "im coming for u first $n", "payback time $n", "$n u killed me $k times $last ur first",
                        "not this time $n", "$n again ok bet / ur first", "run $n", "$k times $last $n / not happening again"),
                    listOf("gl $n go easy this time $lol", "$n pls not $k times again $lol", "round 2 $n gl", "ok $n im ready this time", "gl again $n"),
                    listOf("ok $n u killed me $k times $last ur first", "im not letting $n farm me again", "$n im so done with u / ur first",
                        "not again $n im coming for u", "$k times $last $n / never again", "$n ur not doing that to me twice"))
                a.farmedThem -> say("known.owned",
                    listOf("$n back for more $lol", "another free one", "$n again ez", "u want another L $n", "$mine times $last $n / want more",
                        "$n didnt learn $lol", "free kills are back"),
                    listOf("gl $n rematch", "round 2 $n", "gl again $n", "gl $n ill go easy $lol", "rematch time gl"),
                    listOf("ok maybe i win again", "pls let it go like $last", "$n again ok that went fine $last", "gl i guess"))
                a.theyWon && a.theirStreak >= 2 -> say("known.streak",
                    listOf("$n isnt winning again", "someone stop $n", "everyone get $n first", "${a.theirStreak} in a row $n / not today",
                        "$n has won ${a.theirStreak} in a row get them", "ok $n ur streak ends here"),
                    listOf("$n going for ${a.theirStreak + 1} in a row $lol gl", "gl $n ur on a streak", "can someone beat $n this time $lol", "gl all $n is on fire"),
                    listOf("$n wins every game", "watch $n win again", "$n has won ${a.theirStreak} in a row its so over", "how does $n keep winning",
                        "not $n again"))
                a.theyWon -> say("known.lost",
                    listOf("rematch $n", "u got lucky $last $n", "$n again ok", "not losing to $n twice", "run it back $n", "$n won one game and came back $lol"),
                    listOf("gg $last $n gl", "gl again $n", "rematch gl $n", "$n again gl hf", "yo $n gl"),
                    listOf("not $n again", "$n again great", "pls no repeat of $last", "ugh $n won $last", "$n pls let someone else win"))
                a.iWon -> say("known.won",
                    listOf("another one for me", "$n wants a rematch $lol", "back for more $n", "same result as $last gl $lol", "ez $last ez now"),
                    listOf("gg $last gl all", "gl $n rematch", "gl again", "that was fun $last gl"),
                    listOf("ok i won $last pls again", "one more win pls", "gl i guess", "finally a lobby i can win in"))
                else -> say("known.again",
                    listOf("$n again", "oh its $n", "$n again $lol", "yo $n", "this guy again", "gl $n u need it"),
                    listOf("yo $n again gl", "hey $n gl", "gl again $n", "$n gl hf", "oh hey $n"),
                    listOf("$n again", "oh no $n", "gl i guess $n", "pls be nice this time $n", "not this lobby again"))
            }
        }

        /** This bot has just killed [p], who it had a score to settle with: they ran their mouth last time, or kept killing it. */
        fun payback(p: BotDialogue.Fighter, a: Acquaintance, fresh: Boolean): String? {
            val n = ref(p); val last = if (fresh) "last game" else "last time"
            return if (a.mouthed) say("payback.mouth",
                listOf("whos trash now $n", "still ez $n?", "say ez again $n", "u were saying $n", "not so loud now $n", "type something now $n $lol",
                    "all that talk $last $n"),
                listOf("got u back $n $lol", "there we go gf $n", "that one was for $last $lol", "ok were even $n"),
                listOf("thats for $last $n", "not so funny now $n", "see $n", "finally shut $n up", "u had a lot to say $last $n"))
            else say("payback.farm",
                listOf("thats for $last $n", "payback $n", "how does it feel $n", "told u $n", "not so ez this time $n", "one back $n"),
                listOf("got u back $n $lol", "finally got one on u $n", "ok were even $lol", "gf $n that was for $last"),
                listOf("finally", "finally got $n", "thats for $last", "see i can kill u too $n", "one back for the ${a.killedMe} $last"))
        }

        // ------------------------------------------------------------ the end of a match

        /** The match is over and somebody has said so already: a word after them. [won] is this bot's own result. */
        fun after(won: Boolean): String? = if (won) say("after.won",
                listOf("gg", "ggs", "ez", "gg ez", "too ez", "gg $lol"), listOf("gg", "ggs", "gg wp", "gg all", "gf all", "that was fun"),
                listOf("gg", "finally", "gg finally", "ok gg"))
            else say("after.lost",
                listOf("gg", "ggs", "gg i guess", "whatever", "bs", "lucky", "k"),
                listOf("gg", "ggs", "gg wp", "wp", "gg all", "gf", "close one gg"),
                listOf("gg", "gg i guess", "ofc", "im so bad", "ugh", "nvm gg"))

        /** Asking for another one. */
        fun rematch(): String? = say("rematch",
            listOf("rematch", "run it back", "again", "one more", "1 more", "rematch that was bs", "again i wasnt trying"),
            listOf("one more?", "again?", "rematch?", "that was fun one more", "1 more?", "go again"),
            listOf("one more i wasnt ready", "rematch that didnt count", "again", "1 more and no camping", "one more i need a win", "again pls"))

        /** This one is not staying for the next match. */
        fun leaving(): String? = say("leaving",
            listOf("gtg", "im out", "gtg gg", "im off", "bye $lol", "last one for me", "gotta go"),
            listOf("gtg gg all", "last one for me gg", "gotta go cya", "gtg cya", "im off gn", "gg cya all"),
            listOf("im done", "im done with this game", "nah im off", "gtg", "im out", "last one im so done", "ok im leaving"))

        /** This bot has had enough of the match and is walking out of it ([RageQuit]). [killer] has just killed it. */
        fun rageQuit(killer: BotDialogue.Fighter?): String? {
            val k = killer?.let(::ref)
            return say("ragequit",
                listOf("this lobby is trash im out", "whatever im leaving", "not wasting my time on this", "trash game im out", "yall are boring bye",
                    "im out this is so bs", "nah im done with this lobby") + (if (k != null) listOf("ok $k u win im out", "have fun $k im leaving") else emptyList()),
                listOf("gtg gg"),
                listOf("im done", "nah im out", "im so done with this game", "i quit", "this game is so bad im leaving", "ok im done bye",
                    "im leaving", "i cant do this anymore bye", "nope im out") +
                    (if (k != null) listOf("ok $k u win im leaving", "$k im done bye", "im done $k happy now") else emptyList()))
        }

        /** [quitter] has just walked out of the match. */
        fun quitReaction(quitter: BotDialogue.Fighter): String? {
            val n = ref(quitter)
            // (One of its own team walking out is not "one down".)
            if (mate(quitter)) return say("quit.mate",
                listOf("$n left us $lol", "great $n left", "thx for leaving $n", "and now were down one", "$bro $n just left us"),
                listOf("aw $n left", "oh $n left", "rip were down one", "did $n just leave"),
                listOf("ofc $n leaves", "great now its even harder", "$n left us wow", "wish i could leave too"))
            return say("quit.reaction",
                listOf("$n left $lol", "rage quit $lol", "$n rage quit $lol", "bye $n $lol", "and $n is gone", "cya $n $lol", "one down"),
                listOf("aw $n left", "rip $n", "oh $n left", "gg $n", "did $n just leave"),
                listOf("wish i could leave too", "$n left ofc", "great now its uneven", "lucky $n", "same honestly"))
        }

        /** What it thinks of the map that was just played. */
        fun mapMoan(map: String): String? = map.lowercase().let { m -> say("mapmoan",
            listOf("$m is so bad", "who picked $m", "trash map", "never $m again", "$m $lol"),
            listOf("$m is fun", "i like $m", "good map", "$m again?"),
            listOf("i hate $m", "this map is so bad", "pls not $m again", "i always lose on $m", "who keeps picking $m")) }

        // ------------------------------------------------------------ the lobby, between matches

        /** [p] has come into the lobby this bot is standing in. [a] is what it remembers of them, if anything. */
        fun lobbyHello(p: BotDialogue.Fighter, a: Acquaintance?, fresh: Boolean): String? {
            val n = ref(p)
            if (a == null) return say("lobby.hello",
                listOf("yo", "sup", "yo $n", "hi", "sup $n", "new guy $lol", "finally someone"),
                listOf("hi", "hey $n", "yo", "hi $n", "hey", "welcome $n", "sup", "hey hey"),
                listOf("hi", "yo", "hey", "hi $n", "pls be a normal lobby", "finally someone"))
            val last = if (fresh) "last game" else "last time"
            return when {
                a.farmedMe -> say("lobby.hello.farmed",
                    listOf("$n again", "oh its $n", "rematch $n", "$n im getting u back", "ur not farming me again $n"),
                    listOf("oh hey $n", "yo $n go easy on me $lol", "hey $n rematch?", "wb $n", "$n $lol hi"),
                    listOf("not $n again", "oh no its $n", "ugh $n", "$n pls dont target me this time", "$n killed me ${a.killedMe} times $last"))
                a.theyWon -> say("lobby.hello.lost",
                    listOf("$n again", "rematch $n", "u got lucky $last $n", "oh look who it is", "yo $n ur not winning again"),
                    listOf("yo $n gg $last", "hey $n", "wb $n", "oh hey $n", "hi $n rematch?"),
                    listOf("oh its $n", "$n again", "hi $n", "ugh $n won $last", "not $n again"))
                a.farmedThem || a.iWon -> say("lobby.hello.won",
                    listOf("$n back for more $lol", "yo $n want another L", "oh $n again $lol", "$n $lol", "back already $n"),
                    listOf("hey $n gg $last", "yo $n", "wb $n", "hi $n again", "hey $n rematch?"),
                    listOf("hi $n", "oh $n", "yo $n", "$n again ok", "hi again"))
                else -> say("lobby.hello.again",
                    listOf("yo $n", "$n again", "sup $n", "oh its $n", "back again $n"),
                    listOf("hey $n", "wb $n", "yo $n", "hi again $n", "oh hey $n"),
                    listOf("hi $n", "$n again", "oh hi", "yo"))
            }
        }

        /** A second bot saying hello after the first. */
        fun lobbyHi(): String? = say("lobby.hi", listOf("yo", "sup", "hi", "hey"), listOf("hi", "hey", "yo", "hello", "heyy"), listOf("hi", "yo", "hey"))

        /**
         * Back in the lobby after a match this bot was in. [winner] is who won it (null: this bot
         * did), [kills] and [deaths] its own, and [nemesis] whoever killed it most, [times] times.
         */
        fun lobbyAfter(winner: BotDialogue.Fighter?, kills: Int, deaths: Int, nemesis: BotDialogue.Fighter?, times: Int,
                       sided: Pair<Int, Int>? = null): String? {
            val w = winner?.let(::ref)
            val x = nemesis?.takeIf { times >= 2 && it.id != winner?.id }?.let(::ref)
            // [sided]: that match was two teams, with this many on this bot's side and on the other.
            // Winning it with twice the numbers is nothing to brag about, and losing it with more is.
            val m = sided?.first ?: 1; val f = sided?.second ?: 0
            val was = "${m}v$f"
            val gang = sided != null && f >= 1 && m >= 2 * f
            val more = sided != null && f in 1 until m
            val toxic = (if (w == null) (if (gang) listOf("$was $lol", "that was quick", "$was isnt even a game $lol")
                        else listOf("ez game", "that was free", "too ez", "carried that lobby", "yall made that ez")) +
                    (if (kills >= 2) listOf("$kills kills $lol") else emptyList())
                else listOf("$w got lucky", "rematch $w", "$w wont win again", "that game was bs") +
                    (if (sided == null) listOf("$w only won bc everyone fought me") else emptyList()) +
                    (if (more) listOf("how did we lose a $was", "$w beat $m of us ok") else emptyList())) +
                if (x != null) listOf("$x only went for me", "$x killed me $times times / ur first next game", "why u targeting me $x") else emptyList()
            val chill = (if (w == null) listOf("that was fun", "that was a good one", "ggs all") +
                    (if (gang) listOf("that was a lot of us $lol", "$was was rough on them") else listOf("close game"))
                else listOf("gg $w", "$w was cracked", "wp $w that was clean", "$w deserved that one", "good game $w") +
                    (if (more) listOf("$w beat $m of us wp") else emptyList())) +
                if (x != null) listOf("$x got me $times times $lol", "$x u had my number") else emptyList()
            val salty = (if (w == null) listOf("finally won one", "ok that felt good", "about time") + (if (gang) emptyList() else listOf("finally a good game"))
                else listOf("i was so close", "$w always wins", "i had no chance", "that game was so bad") +
                    (if (deaths >= 2) listOf("i died $deaths times how") else emptyList()) +
                    (if (more) listOf("$m of us and we still lost") else emptyList())) +
                if (x != null) listOf("$x killed me $times times", "$x wouldnt leave me alone", "$x targeted me all game", "why always me $x") else emptyList()
            return say("lobby.after", toxic, chill, salty)
        }

        /** Standing about in the lobby waiting for [host] to start the next one. */
        fun lobbyWait(host: BotDialogue.Fighter): String? {
            val h = ref(host)
            return say("lobby.wait",
                listOf("start", "start already", "$h start", "can we go", "start the game $h", "who are we waiting on", "im winning this one",
                    "hurry up $h", "go", "this lobby is slow"),
                listOf("ready when u are", "ready", "im ready", "gl next one everyone", "whenever ur ready $h", "lets go", "r"),
                listOf("can we start", "start pls", "$h pls start", "i need a win", "pls nobody target me this time", "im gonna lose again arent i",
                    "ready i guess", "can we go already"))
        }

        /** About the map: [last] is the one that was just played, if one was. */
        fun lobbyMap(last: String?): String? = last?.lowercase().let { m ->
            if (m == null) say("lobby.map", listOf("what map", "pick a good map", "no trash maps pls"), listOf("what map we playing", "any map is fine", "what map"),
                listOf("what map", "pls a small map", "pls not a huge map", "not a void map pls"))
            else say("lobby.map.last", listOf("not $m again", "different map this time", "$m again and im leaving $lol", "any map but $m"),
                listOf("$m again?", "different map?", "$m was fun", "new map this time?"),
                listOf("pls not $m again", "anything but $m", "if its $m again im done", "i hate $m pick something else"))
        }

        /** A word from a second bot after something another one said in the lobby. [sour]: that was a complaint or a boast. */
        fun lobbyEcho(sour: Boolean, mate: Boolean = false): String? =
            // ([mate]: the two were on one team in the match it is about. They agree; they do not tell each other to cope.)
            if (sour && mate) say("lobby.echo.mate", listOf("fr", "real", "$lol", "facts"), listOf("fr", "ya", "lol", "true"), listOf("fr", "same", "ikr"))
            else if (sour) say("lobby.echo.sour",
                listOf("cope", "$lol", "nobody asked", "skill issue", "cry", "sure $lol", "excuses"),
                listOf("lol", "it was close tho", "next one", "gg tho", "u played fine", "happens"),
                listOf("same", "fr", "same here", "ikr", "this game $lol"))
            else say("lobby.echo", listOf("fr", "same", "real", "go", "ya start", "$lol"), listOf("same", "ya", "lol", "fr", "ready too"), listOf("same", "fr", "ya pls", "ikr"))

        /** [p] asked whether everybody is ready, or for another match. */
        fun lobbyReady(p: BotDialogue.Fighter): String? = ref(p).let { n -> say("lobby.ready",
            listOf("ready", "been ready", "start it", "go", "bet", "r", "ya start", "im ready hurry up", "lets go $n"),
            listOf("ready", "yep", "im ready", "lets go", "ya go ahead", "ready $n", "r"),
            listOf("ready i guess", "ok", "ya", "fine one more", "ok but no camping", "ready", "k go")) }

        /** [p] is talking trash in the lobby. [a] is what this bot remembers of them. */
        fun lobbyComeback(p: BotDialogue.Fighter, a: Acquaintance?, fresh: Boolean): String? {
            val n = ref(p); val last = if (fresh) "last game" else "last time"
            val facts: Triple<List<String>, List<String>, List<String>> = when {
                a == null -> Triple(emptyList(), emptyList(), emptyList())
                a.killedThem > a.killedMe && a.killedThem >= 2 -> Triple(
                    listOf("i killed u ${a.killedThem} times $last", "u died to me ${a.killedThem} times relax", "${a.killedThem} to ${a.killedMe} $last $n"),
                    listOf("i did get u ${a.killedThem} times $last tho $lol"),
                    listOf("i killed u ${a.killedThem} times $last so", "u died to me ${a.killedThem} times and im the bad one"))
                a.theyWon -> Triple(
                    listOf("one win relax", "do it again then", "u won one game $n", "lucky game and now ur typing"),
                    listOf("ya u won $last gg", "u were good $last ngl", "fair u did win $lol"),
                    listOf("u got lucky $last", "ok u won one game", "ya u won $last i know"))
                a.iWon -> Triple(
                    listOf("i won $last $lol", "who won $last again", "says the one who lost $last"),
                    listOf("i did win $last tho $lol"),
                    listOf("i literally won $last", "i won $last and im still getting this"))
                else -> Triple(emptyList(), emptyList(), emptyList())
            }
            return say("lobby.comeback",
                listOf("ok $n", "talk in game $n", "say that after the game", "shut up $n $lol", "we will see", "keep typing $n", "1v1 me $n", "prove it") + facts.first,
                listOf("lol ok $n", "we will see $lol", "relax $n its a game", "ok ok $lol", "gl then $n") + facts.second,
                listOf("leave me alone $n", "ok $n", "why are u like this", "we havent even started", "wow ok", "whatever $n") + facts.third)
        }

        /** [asker] asked who won the last match. [winner] is null when this bot did. */
        fun lobbyWhoWon(winner: BotDialogue.Fighter?, asker: BotDialogue.Fighter): String? {
            if (winner == null) return say("lobby.whowon.me", listOf("me", "me $lol", "i did", "me obviously"), listOf("me $lol", "i did somehow", "me"),
                listOf("me finally", "i did", "me for once"))
            if (winner.id == asker.id) return say("lobby.whowon.you", listOf("u did relax", "u", "u won one game calm down"), listOf("u did gg", "u $lol gg", "u wp"),
                listOf("u did", "u ofc", "u again"))
            val w = ref(winner)
            return say("lobby.whowon", listOf("$w", "$w got lucky", "$w somehow"), listOf("$w did", "$w gg", "$w won"), listOf("$w", "$w ofc", "not me"))
        }

        /** Somebody asked what this bot is going to play. */
        fun lobbyKit(): String? = say("lobby.kit", listOf("not telling", "u will see", "something that beats u", "idk yet", "random"),
            listOf("idk yet", "random prob", "not sure yet", "whatever i get"), listOf("idk", "whatever doesnt lose", "random i guess", "idk yet"))

        /** [p] says they are going. */
        fun lobbyBye(p: BotDialogue.Fighter): String? = ref(p).let { n -> say("lobby.bye", listOf("bye", "cya", "bye $lol", "later", "finally $lol"),
            listOf("cya $n", "bye $n", "gn", "cya gg", "later $n"), listOf("bye", "cya", "ok bye", "everyone leaves")) }

        /** This bot has just walked into a lobby where the others have come back from a match. */
        fun lobbyJoined(): String? = say("lobby.joined", listOf("yo", "sup", "who wants to lose", "room for one more", "yo whats this lobby"),
            listOf("hi", "hey all", "yo", "hi all", "hey can i join", "room for one more?"), listOf("hi", "yo", "hey", "hi is this lobby any good"))

        /** Somebody said something to this bot by name that it can make nothing of. */
        fun lobbyWhat(): String? = say("lobby.what", listOf("?", "what", "wdym", "huh"), listOf("?", "wdym", "what $lol", "hm?"), listOf("what", "?", "huh"))
    }
}
