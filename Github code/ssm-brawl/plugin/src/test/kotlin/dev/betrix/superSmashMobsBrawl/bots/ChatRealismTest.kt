package dev.betrix.superSmashMobsBrawl.bots

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.util.UUID
import kotlin.random.Random

/**
 * What was changed after the bots' chat was counted against what players type on the server the
 * user plays on (2026-12-07): shorter lines, less blaming, talk that no kill set off, names and
 * numbers as people type them, a second message from the same hands, and in Domination the points
 * instead of lives.
 */
class ChatRealismTest : StringSpec({
    val human = BotDialogue.Fighter(UUID(0, 1), "Jacob", "Chicken", 4, false)
    val bot = BotDialogue.Fighter(UUID(0, 2), "Dino", "Guardian", 3, true)
    val other = BotDialogue.Fighter(UUID(0, 3), "Fox", "Creeper", 2, true)
    val facts = listOf(human, bot, other)
    fun engine(mode: BotPersonality = BotPersonality.TOXIC, seed: Int = 2) = BotDialogue(Random(seed), LineMemory(), 1.0).also { it.mode = mode }
    val foes: (UUID, UUID) -> Boolean = { a, b -> a != b }
    fun words(text: String) = text.split(' ').count { it.isNotEmpty() }

    // ---------------------------------------------------------------- names and numbers

    "a name nobody types out is cut short, whoever wrote the line" {
        BotSlang.awkward("Q____Q") shouldBe true
        BotSlang.awkward("worstraveeever") shouldBe true
        BotSlang.awkward("Dino") shouldBe false
        BotSlang.shorten("ok q____q chill", listOf("Q____Q", "Dino")) shouldBe "ok q chill"
        BotSlang.shorten("worstraveeever is camping", listOf("worstraveeever", "Jacob")) shouldBe "worst is camping"
        BotSlang.shorten("gf dino", listOf("Dino", "Q____Q")) shouldBe "gf dino"
        // (A word that only has the name in it is another word.)
        BotSlang.shorten("the butterbloomers", listOf("Butterbloom")) shouldBe "the butterbloomers"
        // A short form two of them would share is nobody's: the name stays as it is.
        BotSlang.shorten("gf jacob1jacob2", listOf("Jacob1Jacob2", "Jacob7")) shouldBe "gf jacob1jacob2"
        // And the script does not type one out to begin with.
        val long = BotDialogue.Fighter(UUID(0, 9), "worstraveeever", "Chicken", 4, false)
        for (seed in 0..80) {
            val d = engine(seed = seed)
            d.death(long.id, bot.id, "Attack", 1000)
            d.poll(4000, listOf(long, bot, other), foes)?.text?.shouldNotContain("worstraveeever")
        }
    }
    "a length of time and a count are said the way somebody says them who was not counting" {
        BotSlang.about(12) shouldBe "like 10s"
        BotSlang.about(25) shouldBe "like 30s"
        BotSlang.about(63) shouldBe "a min"
        BotSlang.about(130) shouldBe "like 2 min"
        BotSlang.aboutWords(40) shouldBe "about 40 seconds"
        BotSlang.aboutWords(63) shouldBe "about a minute"
        BotSlang.some(3) shouldBe "3"
        BotSlang.some(6) shouldBe "like 6"
        // (How many are left, asked with two dozen in it: nobody has counted the sidebar.)
        BotSlang.rough(9) shouldBe "9"
        BotSlang.rough(21) shouldBe "20"
        BotSlang.rough(23) shouldBe "25"
        // ("like 21 hits in a sec??" was typed in a test match.)
        BotSlang.some(21) shouldBe "like 20"
        // "for 63s" was said in one of the user's matches. Not any more, and a model is not handed the 63 either.
        for (seed in 0..60) {
            val d = engine(seed = seed).also { it.wordsmith = BotDialogue.Brief.Kind.REMARK }
            var at = 1000L
            repeat(3) {
                if (d.holding(human.id, bot.id, 63, 1, at)) d.poll(at + 3000, listOf(human, bot), foes)?.let { r ->
                    r.text shouldNotContain "63"
                    r.brief?.event?.shouldNotContain("63")
                }
                at += 90_000
            }
        }
    }

    // ---------------------------------------------------------------- short, and not blaming

    "most of what is said about a kill or a death is a word or two, and a word or two is not given to a model" {
        var short = 0; var all = 0
        for (mode in listOf(BotPersonality.TOXIC, BotPersonality.SALTY, BotPersonality.CHILL)) for (seed in 0..150) {
            val d = engine(mode, seed).also { it.wordsmith = BotDialogue.Brief.Kind.REMARK }
            if (seed % 2 == 0) d.death(human.id, bot.id, "Attack", 1000) else d.death(bot.id, human.id, "Attack", 1000)
            val reply = d.poll(4000, listOf(human, bot), foes) ?: continue
            all++
            if (words(reply.text) <= 2) { short++; reply.brief shouldBe null } else reply.brief shouldNotBe null
        }
        println("kill and death lines of one or two words: $short of $all")
        (short * 10 >= all * 4) shouldBe true
    }
    "a combo is a wtf or an ow far more often than it is called cheating" {
        BotDialogue.accuses("nah thats hacks") shouldBe true
        BotDialogue.accuses("reported") shouldBe true
        BotDialogue.accuses("wtf how") shouldBe false
        // ("reach" is a word like any other.)
        BotDialogue.accuses("i cant reach u up there") shouldBe false
        var accusing = 0; var all = 0
        for (mode in listOf(BotPersonality.TOXIC, BotPersonality.SALTY)) for (seed in 0..300) {
            val d = engine(mode, seed)
            d.burst(bot.id, human.id, 4, 1000)
            val text = d.poll(4000, listOf(human, bot), foes)?.text ?: continue
            all++
            if (BotDialogue.accuses(text) || "unfair" in text) accusing++
        }
        println("combo lines that call it cheating or unfair: $accusing of $all")
        (accusing > 0) shouldBe true
        (accusing * 100 < all * 12) shouldBe true
    }

    "now and then a death is the bot's own doing, whatever its temper" {
        val own = Regex("i choked|i threw|my bad|on me\\b|walked into that|i panicked|my fault|im so bad")
        for (mode in listOf(BotPersonality.TOXIC, BotPersonality.SALTY, BotPersonality.CHILL)) {
            var mine = 0; var all = 0
            for (seed in 0..400) {
                val d = engine(mode, seed)
                d.death(bot.id, human.id, "Attack", 1000)
                val text = d.poll(4000, listOf(human, bot), foes)?.text ?: continue
                all++
                if (own.containsMatchIn(text)) mine++
            }
            println("$mode death lines at the bot's own expense: $mine of $all")
            (mine * 100 >= all * 5) shouldBe true
            (mine * 100 <= all * 35) shouldBe true
        }
    }
    "in Skywars and Survival Games one player is told to come and fight every so often, not one after another" {
        // (Two dozen on a map that size: there is always somebody a bot cannot get to.)
        val chests = engine().also { it.chestMode = "sg" }
        chests.holding(human.id, bot.id, 30, 1, 1000) shouldBe true
        chests.poll(4000, facts, foes) shouldNotBe null
        chests.holding(other.id, bot.id, 30, 1, 24_000) shouldBe false
        chests.holding(other.id, bot.id, 30, 1, 4000 + BotDialogue.CHEST_HOLD_GAP_MS + 21_000) shouldBe true
        // The normal game is as it was: the next one who hides is the next one called out.
        val normal = engine()
        normal.holding(human.id, bot.id, 30, 1, 1000) shouldBe true
        normal.poll(4000, facts, foes) shouldNotBe null
        normal.holding(other.id, bot.id, 30, 1, 24_000) shouldBe true
    }

    // ---------------------------------------------------------------- somebody who only saw it

    "a death is as often remarked on by somebody who was not in the fight, in a word or two" {
        var seen = 0
        for (seed in 0..60) {
            val d = BotDialogue(Random(seed), LineMemory(), 1.0, BotDialogue.TIRE, 1.0).also { it.mode = BotPersonality.CHILL; it.wordsmith = BotDialogue.Brief.Kind.REMARK }
            d.death(bot.id, human.id, "Attack", 1000)
            val reply = d.poll(4000, facts, foes) ?: continue
            seen++
            // Fox was neither killed nor the killer.
            reply.speaker shouldBe other.id
            (words(reply.text) <= 4) shouldBe true
            reply.brief?.let { it.event shouldContain "Jacob just killed Dino"; it.event shouldContain "You were not in that fight" }
        }
        (seen > 50) shouldBe true
        // Where the kills are not in the chat for everybody to see (Domination), nobody has a word for one they were not in.
        val dom = BotDialogue(Random(3), LineMemory(), 1.0, BotDialogue.TIRE, 1.0).also { it.mode = BotPersonality.CHILL; it.stocks = false }
        dom.death(bot.id, human.id, "Attack", 1000)
        dom.poll(4000, facts, foes)?.let { it.speaker shouldBe bot.id }
    }
    "what is said about a kill does not always come two seconds after it, and never from a killer who has died since" {
        var quick = 0; var late = 0; var all = 0
        for (seed in 0..400) {
            val d = BotDialogue(Random(seed), LineMemory(), 0.65, BotDialogue.TIRE, 0.0).also { it.mode = BotPersonality.CHILL }
            d.death(bot.id, human.id, "Attack", 1000)
            val at = (1250L..24_000L step 250).firstOrNull { d.poll(it, listOf(human, bot), foes) != null } ?: continue
            all++
            if (at - 1000 <= 4000) quick++
            if (at - 1000 >= 9000) late++
        }
        println("death lines: $all, within 4 s $quick, after 9 s or more $late")
        (quick * 10 >= all * 2) shouldBe true
        (late * 10 >= all * 2) shouldBe true
        // Dino kills Jacob, and is killed by Fox before it has typed anything: no "ez" from the respawn screen.
        val d = engine()
        d.death(human.id, bot.id, "Attack", 1000)
        d.death(bot.id, other.id, "Attack", 1500)
        (2000L..12_000L step 250).mapNotNull { d.poll(it, facts, foes) }.none { it.speaker == bot.id } shouldBe true
    }

    // ---------------------------------------------------------------- a quiet moment

    "now and then somebody says something that no kill set off, and one of the others may answer" {
        var said = 0; var answered = 0
        val topics = HashSet<String>()
        for (mode in listOf(BotPersonality.TOXIC, BotPersonality.SALTY, BotPersonality.CHILL)) for (seed in 0..60) {
            val d = engine(mode, seed)
            // (The first look only sets the clock: nobody opens a match with it.)
            d.idle(1000) shouldBe false
            d.idle(2000) shouldBe false
            val at = 1000 + BotDialogue.IDLE_GAP_MS * 2
            d.idle(at) shouldBe true
            // (And not again straight away.)
            d.idle(at + 500) shouldBe false
            val lines = (at + 250..at + 12_000 step 250).mapNotNull { d.poll(it, facts, foes) }
            val first = lines.firstOrNull() ?: continue
            said++
            (first.speaker == bot.id || first.speaker == other.id) shouldBe true
            // (Nothing in it about a kill, a camper or a cheater: nothing happened.)
            BotDialogue.accuses(first.text) shouldBe false
            first.text shouldNotContain "camp"
            topics += first.text
            lines.getOrNull(1)?.let { back ->
                answered++
                back.speaker shouldNotBe first.speaker
                // Asked who is ahead, the answer is who is: Jacob, on 4 lives.
                if (Regex("winning|ahead|most lives").containsMatchIn(first.text)) (Regex("jacob|not me").containsMatchIn(back.text)) shouldBe true
            }
        }
        println("quiet-moment lines: $said, answered $answered, ${topics.size} different")
        (said > 150) shouldBe true
        (answered > 100) shouldBe true
        (topics.size > 25) shouldBe true
    }

    // ---------------------------------------------------------------- Domination

    "in Domination the talk is about the points, to the speaker's own team, and never about lives" {
        val blue = (0 until 4).map { BotDialogue.Fighter(UUID(7, it.toLong()), listOf("Aoryuuu", "Kimchar", "Pebble", "Mango")[it], "Zombie", 4, true, side = "BLUE") }
        val red = (0 until 4).map { BotDialogue.Fighter(UUID(8, it.toLong()), listOf("Rook", "Ivy", "Sunny", "Tong")[it], "Skeleton", 4, true, side = "RED") }
        val me = human.copy(side = "BLUE")
        val all = listOf(me) + blue + red
        val sides: (UUID, UUID) -> Boolean = { a, b -> all.first { it.id == a }.side != all.first { it.id == b }.side }
        // (Only there: a match played for lives has no points.)
        engine().domEvent("taking", "Mill", "BLUE", 1000) shouldBe false
        var calls = 0; var backs = 0
        for (what in listOf("taking", "took", "lost", "behind", "ahead")) for (seed in 0..40) {
            val d = engine(listOf(BotPersonality.TOXIC, BotPersonality.SALTY, BotPersonality.CHILL)[seed % 3], seed).also { it.stocks = false }
            d.domEvent(what, "Town Square", "BLUE", 1000) shouldBe true
            // (Not a call-out for every block that turns.)
            d.domEvent("lost", "Mill", "RED", 3000) shouldBe false
            val lines = (1250L..12_000L step 250).mapNotNull { d.poll(it, all, sides) }
            val first = lines.firstOrNull() ?: continue
            calls++
            blue.any { it.id == first.speaker } shouldBe true
            first.team shouldBe "BLUE"
            first.brief shouldBe null
            if (what in listOf("taking", "took", "lost") && "nobody defends" !in first.text && "long enough" !in first.text && first.text !in listOf("nice cap", "gj team"))
                first.text shouldContain "square"
            lines.drop(1).forEach { back -> backs++; blue.any { it.id == back.speaker } shouldBe true; back.team shouldBe "BLUE" }
        }
        println("Domination call-outs: $calls, answered by a teammate $backs")
        (calls > 150) shouldBe true
        (backs > 5) shouldBe true
        // Nothing anybody says there is about lives: "we both have 4 lives" was said in the user's match of 2026-12-06.
        val lives = Regex("\\b(lives|life)\\b|\\b\\d to \\d\\b|both on \\d")
        for (mode in listOf(BotPersonality.TOXIC, BotPersonality.SALTY, BotPersonality.CHILL)) for (seed in 0..120) {
            val d = engine(mode, seed).also { it.stocks = false }
            when (seed % 4) {
                0 -> d.death(red[0].id, blue[0].id, "Attack", 1000)
                1 -> d.death(blue[0].id, red[0].id, "Attack", 1000)
                2 -> d.chat(me.id, "ez rook", 1000)
                else -> { d.death(blue[1].id, red[1].id, "Attack", 500); d.chat(me.id, "rook how many lives", 1000) }
            }
            (1250L..14_000L step 250).mapNotNull { d.poll(it, all, sides) }.forEach { (lives.containsMatchIn(it.text)) shouldBe false }
        }
        // (Nor who is ahead on them.)
        engine().also { it.stocks = false; it.prompt(1000) }.poll(4000, all, sides) shouldBe null
        // A taunt from the other team is still answered, with something that is true there.
        val d = engine().also { it.stocks = false }
        d.chat(me.id, "ez rook", 1000)
        d.poll(4000, all, sides)!!.speaker shouldBe red[0].id
    }

    // ---------------------------------------------------------------- hands

    "a line is now and then sent in two pieces, or with a slip in it that is put right" {
        BotTyping.split("ty nonic but im so done") shouldBe ("ty nonic" to "but im so done")
        BotTyping.split("that was close tho i nearly had it") shouldBe ("that was close tho" to "i nearly had it")
        BotTyping.split("ez") shouldBe null
        BotTyping.split("how did that hit") shouldBe null
        // Nothing follows a "gg" or a bare "?".
        BotTyping.tail("gg", "lol", Random(1)) shouldBe null
        BotTyping.tail("?", "lol", Random(1)) shouldBe null
        BotTyping.tail("omw", "lol", Random(1)) shouldBe null
        BotTyping.tail("that was dirty", "lmao", Random(1)) shouldNotBe null
        // (Nobody laughs twice.)
        (0..20).forEach { BotTyping.tail("rip lol", "lol", Random(it)) shouldBe null }
        // A slip is in one plain word of four letters or more, and never in a name.
        for (seed in 0..200) {
            val (wrong, word) = BotTyping.typo("jacob that was so close", listOf("jacob"), Random(seed)) ?: continue
            (word in listOf("that", "close")) shouldBe true
            wrong shouldNotBe "jacob that was so close"
            wrong.split(' ').first() shouldBe "jacob"
            wrong.split(' ').size shouldBe 5
        }
        BotTyping.typo("ez", emptyList(), Random(1)) shouldBe null
        BotTyping.typo("jacob", listOf("jacob"), Random(1)) shouldBe null
        // Whose hands they are decides how often: some never slip and never send a line in two.
        val names = (0 until 400).map { "Bot$it" }
        val steady = names.first { BotCharacter.of(it).typos == 0.0 && BotCharacter.of(it).doubles == 0.0 }
        (0..300).forEach { BotTyping.type("that was so close", steady, emptyList(), Random(it)) shouldBe BotTyping.Typed("that was so close") }
        var two = 0; var slips = 0; var all = 0
        val lines = listOf("that was so close", "wtf", "ez", "how did that hit", "nice one jacob", "rip", "this map is mid", "im so done", "ok that was clean", "whos winning")
        for (name in names.take(120)) for (seed in 0..40) {
            val text = lines[(seed + name.length) % lines.size]
            val typed = BotTyping.type(text, name, listOf("jacob"), Random(seed * 131 + name.hashCode()))
            all++
            if (typed.second != null) two++
            if (typed.first != text && typed.second?.let { text.startsWith(typed.first) } != true) slips++
        }
        println("lines sent as two messages: $two of $all; with a slip: $slips")
        (two * 100 >= all * 3) shouldBe true
        (two * 100 <= all * 20) shouldBe true
        (slips > 0) shouldBe true
        (slips * 100 <= all * 6) shouldBe true
        // A slip that would make a word of it that is not said here is not made.
        for (name in names.take(60)) for (seed in 0..40)
            BotTyping.type("that was so close", name, emptyList(), Random(seed)) { it == "that was so close" }.first shouldBe "that was so close"
    }
})
