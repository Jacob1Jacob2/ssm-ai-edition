package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.bots.Mobility
import dev.betrix.superSmashMobsBrawl.services.ModeTools
import dev.betrix.superSmashMobsBrawl.services.OtherMode
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random
import org.bukkit.Material

class ChestRulesTest : StringSpec({
    "the quicker items were set to come, the fuller the chests, and none at all with items off" {
        ChestRules.itemsAChest(false, 3) shouldBe 0.0
        val steps = listOf(3, 12, 30, 120).map { ChestRules.itemsAChest(true, it) }
        steps shouldBe steps.sortedDescending()
        steps.toSet().size shouldBe 4
        // Random is one of the four, drawn for the match.
        repeat(20) { (ChestRules.itemsAChest(true, -1, Random(it)) in steps) shouldBe true }
    }

    "the map's total is what the setting says, and no chest holds more than three" {
        val counts = ChestRules.spread(60, ChestRules.total(60, 1.25), Random(1))
        counts.sum() shouldBe 75
        (counts.max() <= ChestRules.MOST_IN_A_CHEST) shouldBe true
        // Not the same chests every match.
        (ChestRules.spread(60, 75, Random(2)).toList() == counts.toList()) shouldBe false
        // More than the chests can hold is left out; no chests, nothing.
        ChestRules.spread(2, 50, Random(1)).toList() shouldBe listOf(3, 3)
        ChestRules.spread(0, 5).size shouldBe 0
    }

    "a bridge always has something underfoot: each block shares a side with the one before" {
        val cells = ChestRules.bridge(0, 20, 0, 9, 20, 4)
        var x = 0; var z = 0
        for (c in cells + ChestRules.Cell(9, 20, 4)) {
            (kotlin.math.abs(c.x - x) + kotlin.math.abs(c.z - z)) shouldBe 1
            x = c.x; z = c.z
        }
        // The two ends are there already: only what is between them is built.
        cells.size shouldBe 9 + 4 - 1
        cells.all { it.y == 20 } shouldBe true
    }

    "a bridge to higher ground climbs at once, and one to lower ground comes down at the far end" {
        val up = ChestRules.bridge(0, 20, 0, 10, 23, 0)
        up.take(3).map { it.y } shouldBe listOf(21, 22, 23)
        up.drop(3).all { it.y == 23 } shouldBe true
        val down = ChestRules.bridge(0, 20, 0, 10, 17, 0)
        down.first().y shouldBe 20
        // Never more than a block at a time, and level with the far end when it gets there.
        (listOf(20) + down.map { it.y }).zipWithNext().all { (a, b) -> a - b in 0..1 } shouldBe true
        down.last().y shouldBe 18
    }

    "a bridge straight along one axis is a straight line" {
        ChestRules.bridge(5, 30, 5, 5, 30, 1) shouldBe listOf(ChestRules.Cell(5, 30, 4), ChestRules.Cell(5, 30, 3), ChestRules.Cell(5, 30, 2))
        ChestRules.bridge(5, 30, 5, 6, 30, 5) shouldBe emptyList()
    }

    "a bot wants the gap ahead and a few blocks to spare before it sets out" {
        ChestRules.blocksFor(10) shouldBe 13
        // The stack on every starting island covers the dozen or so blocks to the next one.
        (ChestRules.ISLAND_BLOCKS >= ChestRules.blocksFor(20)) shouldBe true
    }

    "the border of Survival Games holds, then closes steadily to the middle" {
        ChestRules.borderAt(0, 700.0) shouldBe 700.0
        ChestRules.borderAt(ChestRules.BORDER_HOLDS, 700.0) shouldBe 700.0
        ChestRules.borderAt(ChestRules.BORDER_HOLDS + ChestRules.BORDER_CLOSES / 2, 700.0) shouldBe (700.0 + ChestRules.BORDER_END) / 2
        ChestRules.borderAt(ChestRules.BORDER_HOLDS + ChestRules.BORDER_CLOSES, 700.0) shouldBe ChestRules.BORDER_END
        ChestRules.borderAt(100_000, 700.0) shouldBe ChestRules.BORDER_END
        // A map smaller than where the border ends is never made wider.
        ChestRules.borderAt(100_000, 30.0) shouldBe 30.0
        // Skywars: later, and only down to the middle island.
        ChestRules.borderAt(200, 190.0, ChestRules.SKY_BORDER_HOLDS, ChestRules.SKY_BORDER_CLOSES, ChestRules.SKY_BORDER_END) shouldBe 190.0
        ChestRules.borderAt(900, 190.0, ChestRules.SKY_BORDER_HOLDS, ChestRules.SKY_BORDER_CLOSES, ChestRules.SKY_BORDER_END) shouldBe ChestRules.SKY_BORDER_END
        // With two left in Skywars it starts in from that second: two bots on islands of their own are not left there five minutes.
        ChestRules.skyHolds(-1) shouldBe ChestRules.SKY_BORDER_HOLDS
        ChestRules.skyHolds(116) shouldBe 116
        ChestRules.skyHolds(400) shouldBe ChestRules.SKY_BORDER_HOLDS
        ChestRules.borderAt(116 + ChestRules.SKY_BORDER_CLOSES, 190.0, ChestRules.skyHolds(116), ChestRules.SKY_BORDER_CLOSES, ChestRules.SKY_BORDER_END) shouldBe ChestRules.SKY_BORDER_END
    }

    "a runner in Survival Games makes for a chest straight out from where it started, well clear of the ring" {
        // Started north of the middle (at -12 on z): a chest forty blocks north is the way to run.
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 0.5, -40.0) shouldBe true
        // Not the chests of the middle, not one across the ring, not one off the edge of the map.
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 2.0, -6.0) shouldBe false
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 0.5, 40.0) shouldBe false
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 40.0, 0.5) shouldBe false
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 0.5, -200.0) shouldBe false
        // A little to one side is still out; and the middle is where the ring is, not where 0 0 is.
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 20.0, -35.0) shouldBe true
        ChestRules.away(-1.0, -1.0, -13.0, -1.0, -45.0, 3.0) shouldBe true
        ChestRules.away(-1.0, -1.0, -13.0, -1.0, 45.0, 3.0) shouldBe false
        // Most run: a start with everybody at the chests in the middle was over in a minute.
        (ChestRules.RUSH_SHARE < 0.5) shouldBe true
        // Whoever ran is after chests for a minute or two, and not all for the same time.
        val ends = (0 until 40).map { ChestRules.earlyEnd(Random(it)) }
        ends.all { it in ChestRules.EARLY_FROM..ChestRules.EARLY_TO } shouldBe true
        (ends.toSet().size > 10) shouldBe true
        // With no chest straight out it looks further off and further round, in that order, and never back at the ring.
        ChestRules.AWAY_TRIES.first() shouldBe (ChestRules.AWAY_SPREAD to ChestRules.AWAY_FAR)
        ChestRules.AWAY_TRIES.zipWithNext().all { (a, b) -> b.first >= a.first && b.second >= a.second } shouldBe true
        val (widest, farthest) = ChestRules.AWAY_TRIES.last()
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 60.0, -100.0, widest, farthest) shouldBe true
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 60.0, -100.0) shouldBe false
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 2.0, -6.0, widest, farthest) shouldBe false
        ChestRules.away(0.0, 0.0, 0.0, -12.0, 0.5, 100.0, widest, farthest) shouldBe false
    }

    "hunger is on there too: a bot leaves its chests to go and hit somebody while it still has most of a minute to find them" {
        val hunts = (0 until 40).map { ChestRules.huntAt(Random(it)) }
        hunts.all { it in ChestRules.HUNT_FROM..ChestRules.HUNT_TO } shouldBe true
        // Not all at the same moment.
        (hunts.toSet().size >= 3) shouldBe true
        // Half a minute at the least before the bar is empty (a point goes every 6.25 seconds), and it is fed well above where it set off.
        (dev.betrix.superSmashMobsBrawl.utils.HungerRules.secondsUntilEmpty(ChestRules.HUNT_FROM) >= 30.0) shouldBe true
        (ChestRules.FED > ChestRules.HUNT_TO) shouldBe true
    }

    "an ability tool is gold in Skywars and Survival Games and what it was anywhere else" {
        ModeTools.gold(Material.IRON_AXE) shouldBe Material.GOLDEN_AXE
        ModeTools.gold(Material.IRON_SHOVEL) shouldBe Material.GOLDEN_SHOVEL
        ModeTools.gold(Material.IRON_SWORD) shouldBe Material.GOLDEN_SWORD
        ModeTools.gold(Material.IRON_PICKAXE) shouldBe Material.GOLDEN_PICKAXE
        ModeTools.gold(Material.IRON_HOE) shouldBe Material.GOLDEN_HOE
        // What is not an iron tool is itself: a Skeleton's bow, a Chicken's feather.
        ModeTools.gold(Material.BOW) shouldBe Material.BOW
        ModeTools.gold(Material.FEATHER) shouldBe Material.FEATHER
        OtherMode.SKYWARS.toolTag shouldBe "[Skywars]"
    }

    "without a double jump a kit is planned for as a walker; a Chicken has its two flaps and a Spider its walls" {
        Mobility.of("creeper", airJump = false, grounded = true) shouldBe Mobility.CAREFUL
        // (With nothing to put a short hop right, only a one-block gap is jumped: less than a walker's running jump.)
        (Mobility.CAREFUL.across < Mobility.WALKER.across) shouldBe true
        Mobility.CAREFUL.airborne shouldBe false
        Mobility.of("creeper", airJump = false) shouldBe Mobility.WALKER
        Mobility.of("creeper", airJump = true) shouldBe Mobility.JUMPER
        Mobility.of("chicken", airJump = true, grounded = true) shouldBe Mobility.TWO_FLAPS
        Mobility.of("chicken", airJump = true) shouldBe Mobility.FLIER
        Mobility.of("spider", airJump = false, grounded = true) shouldBe Mobility.WALL_WALKER
        // (In the normal game a spider is a climber whether or not it has the breath to leap just now.)
        Mobility.of("spider", airJump = false) shouldBe Mobility.CLIMBER
        Mobility.WALKER.airborne shouldBe false
        Mobility.WALL_WALKER.airborne shouldBe false
        (Mobility.TWO_FLAPS.up < Mobility.FLIER.up) shouldBe true
    }
})
