package dev.betrix.superSmashMobsBrawl.bots

import kotlin.random.Random

/**
 * What somebody's hands do to a line between thinking of it and it standing in the chat: a slip of
 * the fingers, put right in a second message or left; a thought sent in two pieces; a word tacked
 * on after it. A script, and a model, sends every line whole and spelled right, one line a turn,
 * and that is one of the things that gave the bots away: on the server the user plays on, one line
 * in eleven came from whoever had typed the line before it, inside eight seconds, and of the bots'
 * one in a hundred (the user's client logs, 2026-11-24 to 2026-12-06).
 *
 * Nothing here knows about Bukkit: it is given the line and the bot's habits ([BotCharacter.typos],
 * [BotCharacter.doubles]) and says what is typed.
 */
object BotTyping {
    /** What is sent: [first], and after it [second] if there is one. */
    data class Typed(val first: String, val second: String? = null)

    private val plain = Regex("^[a-z]{4,}$")
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private fun neighbour(c: Char, random: Random): Char {
        val row = rows.firstOrNull { c in it } ?: return c
        val i = row.indexOf(c)
        return listOfNotNull(row.getOrNull(i - 1), row.getOrNull(i + 1)).random(random)
    }

    /**
     * [text] with one word of it mistyped, and that word as it was meant; null when there is no
     * word in it to mistype. [keep]: words that are not touched, in lower case (the names of the
     * people there: a name spelled wrong is somebody else).
     */
    fun typo(text: String, keep: Collection<String>, random: Random): Pair<String, String>? {
        val words = text.split(' ')
        val at = words.indices.filter { plain.matches(words[it]) && words[it] !in keep }.randomOrNull(random) ?: return null
        val word = words[at]
        val i = random.nextInt(1, word.length - 1)
        val wrong = when (random.nextInt(100)) {
            // Two letters the wrong way round, a letter missed, a key hit twice, the key next to the one meant.
            in 0..44 -> word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2)
            in 45..69 -> word.removeRange(i, i + 1)
            in 70..84 -> word.substring(0, i) + word[i] + word.substring(i)
            else -> word.substring(0, i) + neighbour(word[i], random) + word.substring(i + 1)
        }
        if (wrong == word) return null
        return (words.take(at) + wrong + words.drop(at + 1)).joinToString(" ") to word
    }

    private val leads = setOf("but", "and", "bc", "cuz", "so", "like", "then")
    private val closes = setOf("tho", "lol", "lmao", "lmfao", "xd", "fr", "ngl")

    /** [text] as two messages, where it has a join in it to be broken at: "ty nonic" and "but im so done". */
    fun split(text: String): Pair<String, String>? {
        val words = text.split(' ')
        if (words.size < 5) return null
        for (i in 2..words.size - 2) {
            if (words[i] in leads) return words.take(i).joinToString(" ") to words.drop(i).joinToString(" ")
            if (words[i] in closes && i <= words.size - 3) return words.take(i + 1).joinToString(" ") to words.drop(i + 1).joinToString(" ")
        }
        return null
    }

    private val laughs = Regex("\\b(lol|lmao+|lmfao|xd|haha)\\b")
    /** Words of politeness and of doing what was asked. */
    private val bare = setOf("gg", "ggs", "gf", "wp", "gl", "glhf", "hf", "hi", "hey", "yo", "sup", "ty", "thx", "np", "ok", "k", "omw", "on", "it", "going", "all")
    private val asks = Regex("\\?|^(who|how|why|what|where|is|does|anyone)\\b")

    /** A word sent after [text] by the same hands: the bot's own laugh ([laugh]), or "fr"; null when nothing follows it naturally. */
    fun tail(text: String, laugh: String, random: Random): String? {
        val words = text.split(' ')
        // (Not after a bare "?" or a "gg": nothing follows those.)
        if (words.size < 2 || text.endsWith("?") && words.size < 3 || words.all { it in bare }) return null
        val options = ArrayList<String>()
        if (!laughs.containsMatchIn(text)) repeat(3) { options += laugh }
        if (words.size >= 3 && !asks.containsMatchIn(text) && "fr" !in words) options += "fr"
        return options.randomOrNull(random)
    }

    /**
     * [text] as the bot called [name] types it. [keep] as for [typo]. [ok]: may this be said (the
     * word filter: a slip must not make a word of it that is not said here)?
     */
    fun type(text: String, name: String, keep: Collection<String>, random: Random, ok: (String) -> Boolean = { true }): Typed {
        val self = BotCharacter.of(name)
        val roll = random.nextDouble()
        if (roll < self.typos) {
            val (wrong, word) = typo(text, keep, random) ?: return Typed(text)
            if (!ok(wrong)) return Typed(text)
            // Put right more often than not: with a star before the word, or after it, or just the word again.
            return Typed(wrong, when (random.nextInt(100)) { in 0..39 -> null; in 40..74 -> "*$word"; in 75..84 -> "$word*"; else -> word })
        }
        if (roll < self.typos + self.doubles) {
            split(text)?.let { return Typed(it.first, it.second) }
            if (random.nextBoolean()) tail(text, BotVoice.of(name).lol, random)?.let { return Typed(text, it) }
        }
        return Typed(text)
    }
}
