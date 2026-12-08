package dev.betrix.superSmashMobsBrawl.minigames

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.shouldBe

class DominationRulesTest : StringSpec({
    val blue = TeamSide.BLUE
    val red = TeamSide.RED

    /** Steps a point a quarter of a second at a time, as the game does, for [seconds]. */
    fun DominationRules.Point.run(blueOn: Int, redOn: Int, seconds: Double): List<Int> {
        val changed = ArrayList<Int>()
        repeat((seconds * 4).toInt()) { changed += step(blueOn, redOn, 0.25) }
        return changed
    }

    "one fighter alone turns a neutral platform in the time it says, and owns it only when all of it is theirs" {
        val point = DominationRules.Point(49)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS - 0.5)
        point.owner shouldBe null
        point.taking shouldBe blue
        point.run(1, 0, 0.5)
        point.owner shouldBe blue
        point.held(blue) shouldBe 49
    }

    "the blocks turn in order, the one over the beacon last" {
        val point = DominationRules.Point(5)
        point.run(0, 1, DominationRules.CAPTURE_SECONDS) shouldBe listOf(0, 1, 2, 3, 4)
        point.owner shouldBe red
    }

    "two are half as fast again and three twice as fast, and more than three no faster" {
        DominationRules.speed(1) shouldBe 1.0
        DominationRules.speed(2) shouldBe 1.5
        DominationRules.speed(3) shouldBe 2.0
        DominationRules.speed(9) shouldBe 2.0
        val point = DominationRules.Point(49)
        point.run(3, 0, DominationRules.CAPTURE_SECONDS / 2)
        point.owner shouldBe blue
    }

    "with both sides standing on it nothing moves" {
        val point = DominationRules.Point(49)
        point.run(1, 0, 2.0)
        val held = point.held(blue)
        point.run(1, 2, 5.0) shouldBe emptyList()
        point.contested shouldBe true
        point.held(blue) shouldBe held
    }

    "taking a beacon off the other side is the wool and then the glass, once: theirs until their wool is gone, the taker's when the glass is too" {
        val point = DominationRules.Point(49, wool = 24)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS)
        point.owner shouldBe blue
        // Three and a half seconds in, 21 of the 24 wool blocks are red: still Blue's.
        point.run(0, 1, 3.5)
        point.owner shouldBe blue
        point.held(red) shouldBe 21
        point.taking shouldBe red
        // The last of the wool: nobody's, with the glass still blue.
        point.run(0, 1, 0.5)
        point.owner shouldBe null
        point.held(red) shouldBe 24
        point.held(blue) shouldBe 25
        // And as long as a neutral one takes in all, it is Red's: nothing was turned twice.
        point.run(0, 1, DominationRules.CAPTURE_SECONDS - 4.5)
        point.owner shouldBe null
        point.run(0, 1, 0.5)
        point.owner shouldBe red
        point.held(red) shouldBe 49
    }

    "a beacon being taken turns in the same order as one being captured, the block over the beacon last" {
        val point = DominationRules.Point(5)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS)
        point.run(0, 1, DominationRules.CAPTURE_SECONDS) shouldBe listOf(0, 1, 2, 3, 4)
    }

    "the side that held a half-taken beacon turns it back from where the other started" {
        val point = DominationRules.Point(10, wool = 5)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS)
        point.run(0, 1, 2.5) shouldBe listOf(0, 1, 2)
        point.owner shouldBe blue
        point.run(1, 0, 2.5) shouldBe listOf(0, 1, 2)
        point.held(blue) shouldBe 10
        point.taking shouldBe null
    }

    "left alone, a beacon that is somebody's goes back to them and a half-taken neutral one fades" {
        val owned = DominationRules.Point(10)
        owned.run(1, 0, DominationRules.CAPTURE_SECONDS)
        owned.run(0, 1, 3.0)
        val left = owned.held(blue)
        (left < 10) shouldBe true
        owned.run(0, 0, 30.0)
        owned.held(blue) shouldBe 10
        owned.owner shouldBe blue

        val neutral = DominationRules.Point(10)
        neutral.run(0, 1, 3.0)
        (neutral.held(red) > 0) shouldBe true
        neutral.run(0, 0, 30.0)
        neutral.held(red) shouldBe 0
        neutral.owner shouldBe null
    }

    "standing on a beacon that is all yours does nothing" {
        val point = DominationRules.Point(10)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS)
        point.run(4, 0, 10.0) shouldBe emptyList()
        point.taking shouldBe null
    }

    "every beacon held drains the same, and a match is about as long as it was meant to be" {
        DominationRules.drain(0, 1.0) shouldBe 0.0
        DominationRules.drain(2, 1.0) shouldBe 2 * DominationRules.DRAIN_PER_BEACON
        // Three of five held all match: between five and a half and six and a half minutes (it was
        // nine and a quarter until 2026-12-08; the drain is 1.55 times what it was, which makes a
        // whole match 30% shorter).
        val minutes = DominationRules.TEAM_HEALTH / DominationRules.drain(3, 60.0)
        minutes shouldBeGreaterThan 5.5
        minutes shouldBeLessThan 6.5
        (DominationRules.DRAIN_PER_BEACON / DominationRules.DRAIN_BEFORE) shouldBeGreaterThan 1.54
        (DominationRules.DRAIN_PER_BEACON / DominationRules.DRAIN_BEFORE) shouldBeLessThan 1.56
    }

    "items turn up evenly while the teams are level and more at the base of the one behind" {
        DominationRules.itemChance(20_000.0, 20_000.0) shouldBe 0.5
        DominationRules.itemChance(10_000.0, 20_000.0) shouldBeGreaterThan 0.7
        DominationRules.itemChance(20_000.0, 10_000.0) shouldBeLessThan 0.3
        // With nothing left against everything: five to one.
        DominationRules.itemWeight(0.0, 20_000.0) shouldBe 5.0
        DominationRules.itemWeight(20_000.0, 0.0) shouldBe 1.0
    }

    "bots spread over the beacons that are not theirs, the nearest to each" {
        val spots = listOf(DominationRules.Spot(0.0, 0.0, null, 0), DominationRules.Spot(100.0, 0.0, null, 0))
        val movers = listOf("a" to 5.0, "b" to 10.0, "c" to 90.0, "d" to 95.0).map { DominationRules.Mover(it.first, it.second, 0.0) }
        DominationRules.assign(movers, spots, blue) shouldBe mapOf<Any, Int>("a" to 0, "b" to 0, "c" to 1, "d" to 1)
    }

    "nobody is sent to a beacon that is theirs and quiet while another is still to take" {
        val spots = listOf(DominationRules.Spot(0.0, 0.0, blue, 0), DominationRules.Spot(60.0, 0.0, red, 0))
        val movers = listOf("a", "b", "c").mapIndexed { i, id -> DominationRules.Mover(id, i * 2.0, 0.0) }
        DominationRules.assign(movers, spots, blue).values.toSet() shouldBe setOf(1)
    }

    "a beacon of theirs with the other side at it gets somebody back" {
        val spots = listOf(DominationRules.Spot(0.0, 0.0, blue, 2), DominationRules.Spot(60.0, 0.0, red, 0))
        val movers = listOf("a", "b", "c", "d").mapIndexed { i, id -> DominationRules.Mover(id, 20.0 + i, 0.0) }
        val plan = DominationRules.assign(movers, spots, blue)
        plan.values.count { it == 0 } shouldBe 3
        DominationRules.wanted(spots[0], blue) shouldBe 3
        DominationRules.wanted(spots[0].copy(foesNear = 0), blue) shouldBe 0
    }

    "a bot on its way somewhere does not turn round for a beacon that is only a little nearer" {
        val spots = listOf(DominationRules.Spot(0.0, 0.0, null, 0), DominationRules.Spot(40.0, 0.0, null, 0))
        // Nearer to the first by six blocks, but already sent to the second.
        DominationRules.assign(listOf(DominationRules.Mover("a", 17.0, 0.0, job = 1)), spots, blue) shouldBe mapOf<Any, Int>("a" to 1)
        DominationRules.assign(listOf(DominationRules.Mover("a", 17.0, 0.0)), spots, blue) shouldBe mapOf<Any, Int>("a" to 0)
    }

    "a player counts towards the beacon they are standing at and is sent nowhere" {
        val spots = listOf(DominationRules.Spot(0.0, 0.0, null, 0), DominationRules.Spot(50.0, 0.0, null, 0))
        val movers = listOf(DominationRules.Mover("you", 1.0, 0.0, bot = false), DominationRules.Mover("friend", 2.0, 1.0, bot = false),
            DominationRules.Mover("bot", 20.0, 0.0))
        // Two players have the near one covered: the bot goes to the other, further though it is.
        DominationRules.assign(movers, spots, blue) shouldBe mapOf<Any, Int>("bot" to 1)
    }

    "whoever stands on a point is shown how far it is, and nothing on one that is all theirs" {
        val point = DominationRules.Point(40, 20)
        DominationRules.progress(point, "Fortress", 0, 0) shouldBe null
        // A neutral one: empty at the start, half way after half the time, and gone the moment it is taken.
        DominationRules.progress(point, "Fortress", 1, 0) shouldBe DominationRules.Progress("Capturing Fortress", 0f, blue)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS / 2)
        DominationRules.progress(point, "Fortress", 1, 0) shouldBe DominationRules.Progress("Capturing Fortress", 0.5f, blue)
        point.run(1, 0, DominationRules.CAPTURE_SECONDS / 2)
        point.owner shouldBe blue
        DominationRules.progress(point, "Fortress", 2, 0) shouldBe null
        // The other side on it starts from nothing; with both there it stands still at what the side ahead has.
        DominationRules.progress(point, "Fortress", 0, 1) shouldBe DominationRules.Progress("Capturing Fortress", 0f, red)
        point.run(0, 1, 2.0)
        DominationRules.progress(point, "Fortress", 0, 1) shouldBe DominationRules.Progress("Capturing Fortress", 0.25f, red)
        DominationRules.progress(point, "Fortress", 1, 3) shouldBe DominationRules.Progress("Fortress is contested", 0.75f, null)
        // Its holder back on it alone is turning its own blocks back.
        point.owner shouldBe blue
        DominationRules.progress(point, "Fortress", 1, 0) shouldBe DominationRules.Progress("Securing Fortress", 0.75f, blue)
    }

    "a team's health is written with its thousands" {
        DominationRules.healthText(20_000.0) shouldBe "20,000"
        DominationRules.healthText(9_417.2) shouldBe "9,418"
        DominationRules.healthText(-3.0) shouldBe "0"
    }
})
