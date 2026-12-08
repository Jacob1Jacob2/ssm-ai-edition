package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.bots.Mobility
import dev.betrix.superSmashMobsBrawl.services.ModeTools
import dev.betrix.superSmashMobsBrawl.services.OtherMode
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random
import org.bukkit.Material

class ChestRulesTest : StringSpec({
    "a chest holds what the user said for each item setting, and nothing with items off" {
        LootRules.chestRange(true, 120) shouldBe 1..2
        LootRules.chestRange(true, 30) shouldBe 3..4
        LootRules.chestRange(true, 12) shouldBe 5..8
        LootRules.chestRange(true, 3) shouldBe 9..12
        LootRules.chestRange(false, 3) shouldBe 0..0
        for (seconds in LootRules.INTERVALS) repeat(40) { (LootRules.chestItems(true, seconds, Random(it)) in LootRules.chestRange(true, seconds)) shouldBe true }
        LootRules.chestItems(false, 3) shouldBe 0
        // Random is one of the four, drawn once for the match.
        repeat(20) { (LootRules.interval(-1, Random(it)) in LootRules.INTERVALS) shouldBe true }
        LootRules.interval(30) shouldBe 30
    }

    "the chest items are the user's picture: eight a row, two rows a rarity, the special items along the bottom" {
        LootRules.Loot.entries.size shouldBe 48
        LootRules.Rarity.entries.map { it.weight } shouldBe listOf(60, 30, 10)
        for (rarity in LootRules.Rarity.entries) LootRules.Loot.entries.count { it.rarity == rarity } shouldBe 16
        // Slot for slot: the first of each row of nine is the rarity's glass (or the way back).
        LootRules.Loot.DIRT.guideSlot shouldBe 1
        LootRules.Loot.OAK_PLANKS.guideSlot shouldBe 8
        LootRules.Loot.CHAINMAIL_HELMET.guideSlot shouldBe 10
        LootRules.Loot.BOW.guideSlot shouldBe 19
        LootRules.Loot.GOLDEN_APPLE.guideSlot shouldBe 28
        LootRules.Loot.RECHARGE_CLOCK.guideSlot shouldBe 37
        LootRules.Loot.TRIDENT.guideSlot shouldBe 46
        LootRules.Loot.REVERSE_MAGNET.guideSlot shouldBe 53
        LootRules.Loot.entries.map { it.guideSlot }.toSet().size shouldBe 48
        (LootRules.Loot.entries.none { it.guideSlot % 9 == 0 }) shouldBe true
        // The seven special items have the names and words the user gave them.
        LootRules.Loot.entries.filter { it.kind == LootRules.Kind.SPECIAL }.map { it.title } shouldBe
            listOf("Ice Bridge", "Throwable TNT", "Safe Teleport", "Inferno Staff", "Pocket Tornado", "Magnet", "Reverse Magnet")
        LootRules.Loot.SAFE_TELEPORT.text shouldBe "Click to teleport where you were last touching the ground."
        LootRules.Loot.ICE_BRIDGE.material shouldBe "PACKED_ICE"
        LootRules.Loot.MAGNET.material shouldBe "IRON_HORSE_ARMOR"
        LootRules.Loot.REVERSE_MAGNET.material shouldBe "GOLDEN_HORSE_ARMOR"
        LootRules.Loot.of("pocket_tornado") shouldBe LootRules.Loot.POCKET_TORNADO
    }

    "six in ten things found are common, three uncommon, one rare; and Survival Games has no blocks or pickaxes" {
        val random = Random(7)
        val rolled = List(20_000) { LootRules.roll(true, random) }
        fun share(r: LootRules.Rarity) = rolled.count { it.rarity == r } / 20_000.0
        (kotlin.math.abs(share(LootRules.Rarity.COMMON) - 0.6) < 0.02) shouldBe true
        (kotlin.math.abs(share(LootRules.Rarity.UNCOMMON) - 0.3) < 0.02) shouldBe true
        (kotlin.math.abs(share(LootRules.Rarity.RARE) - 0.1) < 0.02) shouldBe true
        rolled.toSet().size shouldBe 48
        val games = List(5_000) { LootRules.roll(false, random) }
        games.none { it.skywarsOnly } shouldBe true
        LootRules.pool(false).none { it.kind == LootRules.Kind.BLOCK || it == LootRules.Loot.IRON_PICKAXE || it == LootRules.Loot.DIAMOND_PICKAXE } shouldBe true
        // The number on a stack in the picture is about what is found, not exactly.
        val dirt = (0 until 200).map { LootRules.amount(LootRules.Loot.DIRT, Random(it)) }
        (dirt.min() >= 12 && dirt.max() <= 20 && dirt.toSet().size > 4) shouldBe true
        (0 until 50).map { LootRules.amount(LootRules.Loot.ARROWS, Random(it)) }.all { it in 6..10 } shouldBe true
        LootRules.amount(LootRules.Loot.DIAMOND_SWORD) shouldBe 1
    }

    "armor is what is worn: a kit's own pieces give the kit's own number, and a found piece changes it" {
        // (The kits' numbers in kits.yml are exactly what their pieces add up to.)
        LootRules.armorIcons(listOf("chainmail_helmet", "chainmail_chestplate", "chainmail_leggings", "chainmail_boots")) shouldBe 6.0
        LootRules.armorIcons(listOf("iron_helmet", "iron_chestplate", "iron_leggings", "diamond_boots")) shouldBe 8.0
        LootRules.armorIcons(listOf(null, "chainmail_chestplate", "chainmail_leggings", "iron_boots")) shouldBe 5.5
        LootRules.armorIcons(listOf("DIAMOND_HELMET", "DIAMOND_CHESTPLATE", "DIAMOND_LEGGINGS", "DIAMOND_BOOTS")) shouldBe 10.0
        LootRules.armorIcons(listOf("LEATHER_HELMET", "LEATHER_CHESTPLATE", "LEATHER_LEGGINGS", "LEATHER_BOOTS")) shouldBe 3.5
        LootRules.armorIcons(emptyList()) shouldBe 0.0
        LootRules.armorPoints("AIR") shouldBe 0
        LootRules.armorPoints("IRON_SWORD") shouldBe 0
        LootRules.betterArmor("DIAMOND_CHESTPLATE", "CHAINMAIL_CHESTPLATE") shouldBe true
        LootRules.betterArmor("LEATHER_BOOTS", "IRON_BOOTS") shouldBe false
        LootRules.betterArmor("LEATHER_HELMET", "AIR") shouldBe true
        LootRules.armorSlot("IRON_LEGGINGS") shouldBe 2
        LootRules.armorSlot("IRON_AXE") shouldBe -1
        // What a Magnet pulls on: iron, chainmail and gold; not leather, not diamond.
        listOf("IRON_HELMET", "CHAINMAIL_BOOTS", "GOLDEN_LEGGINGS").all { LootRules.metal(it) } shouldBe true
        listOf("LEATHER_HELMET", "DIAMOND_CHESTPLATE", "IRON_SWORD", null).none { LootRules.metal(it) } shouldBe true
        (LootRules.magnetPull(4) > LootRules.magnetPull(2) && LootRules.magnetPull(2) > LootRules.magnetPull(0)) shouldBe true
    }

    "the staff, the tornado and the two magnets are held: thirty uses each, six seconds of holding, and they shoot in front" {
        LootRules.HELD shouldBe setOf(LootRules.Loot.INFERNO_STAFF, LootRules.Loot.POCKET_TORNADO, LootRules.Loot.MAGNET, LootRules.Loot.REVERSE_MAGNET)
        LootRules.HELD.forEach { LootRules.uses(it) shouldBe 30 }
        listOf(LootRules.Loot.ICE_BRIDGE, LootRules.Loot.THROWABLE_TNT, LootRules.Loot.SAFE_TELEPORT, LootRules.Loot.FIRE_CHARGE, LootRules.Loot.IRON_SWORD).forEach { LootRules.uses(it) shouldBe 0 }
        (LootRules.HELD_USES * LootRules.HOLD_TICKS / 20.0) shouldBe 6.0
        // In front: within reach and within the arc; right on top of the holder counts whichever way they face.
        LootRules.inCone(4.0, 10.0, LootRules.INFERNO_REACH, LootRules.INFERNO_ARC) shouldBe true
        LootRules.inCone(4.0, 40.0, LootRules.INFERNO_REACH, LootRules.INFERNO_ARC) shouldBe false
        LootRules.inCone(LootRules.INFERNO_REACH + 1, 0.0, LootRules.INFERNO_REACH, LootRules.INFERNO_ARC) shouldBe false
        LootRules.inCone(0.8, 150.0, LootRules.TORNADO_REACH, LootRules.TORNADO_ARC) shouldBe true
        // A use is a part of what the one click was: thirty of them are more, one is less.
        (LootRules.INFERNO_DAMAGE <= 2.0 && LootRules.TORNADO_LIFT < 1.0 && LootRules.REPEL_PUSH < 1.0) shouldBe true
        LootRules.HELD.forEach { (it.text!!.startsWith("Hold right-click")) shouldBe true }
    }

    "a found sword, axe or pickaxe is the same kind of tool as the kit's gold one, and nothing else is a tool of a kind" {
        LootRules.toolKind("IRON_SWORD") shouldBe "SWORD"
        LootRules.toolKind("DIAMOND_SWORD") shouldBe LootRules.toolKind("GOLDEN_SWORD")
        LootRules.toolKind("iron_axe") shouldBe "AXE"
        // (A pickaxe is not an axe.)
        LootRules.toolKind("DIAMOND_PICKAXE") shouldBe "PICKAXE"
        LootRules.toolKind("GOLDEN_AXE") shouldBe "AXE"
        listOf("TRIDENT", "BOW", "FISHING_ROD", "SHIELD", "IRON_SHOVEL", "COMPASS", null).forEach { LootRules.toolKind(it) shouldBe null }
        // Every sword, axe and pickaxe the chests hold is one of the three.
        LootRules.Loot.entries.filter { LootRules.toolKind(it.material) != null }.map { it.material }.toSet() shouldBe
            setOf("IRON_SWORD", "DIAMOND_SWORD", "IRON_AXE", "DIAMOND_AXE", "IRON_PICKAXE", "DIAMOND_PICKAXE")
    }

    "a weapon out of a chest hits as hard as it does, unless the fighter's own hit is harder; a shield takes three quarters of what comes from in front" {
        LootRules.hit(5.0, "DIAMOND_SWORD") shouldBe 8.0
        LootRules.hit(7.0, "IRON_AXE") shouldBe 7.0
        LootRules.hit(6.0, "STICK") shouldBe 6.0
        (LootRules.weaponDamage("DIAMOND_SWORD") > LootRules.weaponDamage("IRON_SWORD")) shouldBe true
        (LootRules.arrowDamage(1.0) > LootRules.arrowDamage(0.2)) shouldBe true
        LootRules.shielded(10.0, true, 20.0) shouldBe 2.5
        LootRules.shielded(10.0, true, 89.0) shouldBe 2.5
        LootRules.shielded(10.0, true, 150.0) shouldBe 10.0
        LootRules.shielded(10.0, false, 0.0) shouldBe 10.0
        // A blast does all of its damage at the middle and none outside its reach.
        LootRules.blast(0.0, 4.0) shouldBe 1.0
        LootRules.blast(4.0, 4.0) shouldBe 0.0
        (LootRules.blast(2.0, 4.0) in 0.5..0.7) shouldBe true
        // Food is what it is in the game; cooked is better than raw.
        LootRules.food("COOKED_BEEF") shouldBe 8
        LootRules.food("BEEF") shouldBe 3
        LootRules.food("DIRT") shouldBe 0
    }

    "the rework of 2026-12-08: the same picture of 48, without the three things nobody used and with three finds that last" {
        // Raw porkchop, eggs and flint and steel are gone; what came in their place is carried, not used.
        LootRules.Loot.entries.map { it.name }.none { it in setOf("RAW_PORKCHOP", "EGGS", "FLINT_AND_STEEL") } shouldBe true
        LootRules.UPGRADES shouldBe setOf(LootRules.Loot.RECHARGE_CLOCK, LootRules.Loot.JUMP_CHARM, LootRules.Loot.HEART_CHARM)
        LootRules.Loot.entries.filter { it.kind == LootRules.Kind.UPGRADE }.toSet() shouldBe LootRules.UPGRADES
        LootRules.UPGRADES.forEach { (it.text!!.startsWith("While you carry it, ")) shouldBe true; it.about shouldBe 1 }
        // (No two of them, and nothing else in a chest, are made of the same thing: that is how one is told in an inventory.)
        LootRules.Loot.entries.map { it.material }.toSet().size shouldBe 48
        // Where things went: cooked beef and the rod down to common, the shield and the Fireball down to uncommon.
        listOf(LootRules.Loot.COOKED_BEEF, LootRules.Loot.FISHING_ROD, LootRules.Loot.SNOWBALLS, LootRules.Loot.RAW_BEEF).forEach { it.rarity shouldBe LootRules.Rarity.COMMON }
        listOf(LootRules.Loot.SHIELD, LootRules.Loot.FIRE_CHARGE, LootRules.Loot.JUMP_CHARM).forEach { it.rarity shouldBe LootRules.Rarity.UNCOMMON }
        listOf(LootRules.Loot.RECHARGE_CLOCK, LootRules.Loot.HEART_CHARM).forEach { it.rarity shouldBe LootRules.Rarity.RARE }
        // The special items are still the bottom row, and armor and weapons are where they were.
        LootRules.Loot.entries.takeLast(8).map { it.name } shouldBe
            listOf("TRIDENT", "ICE_BRIDGE", "THROWABLE_TNT", "SAFE_TELEPORT", "INFERNO_STAFF", "POCKET_TORNADO", "MAGNET", "REVERSE_MAGNET")
        LootRules.Loot.IRON_SWORD.guideSlot shouldBe 26
        LootRules.Loot.DIAMOND_SWORD.guideSlot shouldBe 44
        LootRules.Loot.DIAMOND_HELMET.guideSlot shouldBe 38
        LootRules.Loot.IRON_HELMET.guideSlot shouldBe 30
    }

    "bigger stacks: sixteen snowballs give or take, three fireballs, two of a special item, and a bow has its arrows beside it" {
        val balls = (0 until 200).map { LootRules.amount(LootRules.Loot.SNOWBALLS, Random(it)) }
        (balls.min() >= 12 && balls.max() <= 20) shouldBe true
        // The two or three of a special item are that many exactly, every time.
        repeat(40) { seed ->
            LootRules.amount(LootRules.Loot.FIRE_CHARGE, Random(seed)) shouldBe 3
            LootRules.amount(LootRules.Loot.THROWABLE_TNT, Random(seed)) shouldBe 2
            LootRules.amount(LootRules.Loot.SAFE_TELEPORT, Random(seed)) shouldBe 2
            LootRules.amount(LootRules.Loot.ICE_BRIDGE, Random(seed)) shouldBe 2
            LootRules.amount(LootRules.Loot.RECHARGE_CLOCK, Random(seed)) shouldBe 1
        }
        (0 until 60).map { LootRules.amount(LootRules.Loot.COOKED_BEEF, Random(it)) }.all { it in 3..5 } shouldBe true
        LootRules.comesWith(LootRules.Loot.BOW) shouldBe LootRules.Loot.ARROWS
        LootRules.comesWith(LootRules.Loot.CROSSBOW) shouldBe LootRules.Loot.ARROWS
        LootRules.Loot.entries.filter { it != LootRules.Loot.BOW && it != LootRules.Loot.CROSSBOW }.all { LootRules.comesWith(it) == null } shouldBe true
    }

    "what is thrown and shot hits about twice as hard as it did, and shoves" {
        // (Before: an arrow 2 to 6, a bolt 6, a fireball 5 within 3 blocks, a TNT 8 within 4.5, a snowball half a point.)
        LootRules.arrowDamage(0.0) shouldBe 3.0
        LootRules.arrowDamage(1.0) shouldBe 9.0
        LootRules.BOLT_DAMAGE shouldBe 10.0
        (LootRules.FIREBALL_DAMAGE >= 5.0 * 1.6 && LootRules.FIREBALL_REACH > 3.0) shouldBe true
        (LootRules.TNT_DAMAGE >= 8.0 * 1.6 && LootRules.TNT_REACH > 4.5 && LootRules.TNT_KNOCKBACK > 2.2) shouldBe true
        (LootRules.PELLET_DAMAGE >= 1.0 && LootRules.PELLET_KNOCKBACK >= 2.4) shouldBe true
        LootRules.INFERNO_DAMAGE shouldBe 1.5
        // A snowball's shove against a sword's: the shove goes by the logarithm of the damage (2 at the least) times this.
        val snowball = kotlin.math.log10(2.0) * LootRules.PELLET_KNOCKBACK
        val sword = kotlin.math.log10(7.0) * 1.0
        (snowball >= sword) shouldBe true
        // Weapons in the hand are what they were.
        LootRules.weaponDamage("DIAMOND_SWORD") shouldBe 8.0
        LootRules.weaponDamage("IRON_SWORD") shouldBe 7.0
        LootRules.TRIDENT_THROWN shouldBe 7.0
    }

    "food heals: a heart for raw beef, two for cooked, three for a golden apple, all of it for an enchanted one" {
        LootRules.heals("BEEF") shouldBe 2.0
        LootRules.heals("COOKED_BEEF") shouldBe 4.0
        LootRules.heals("GOLDEN_APPLE") shouldBe 6.0
        LootRules.heals("ENCHANTED_GOLDEN_APPLE") shouldBe 20.0
        // (All of it is all of what the eater has: a Heart Charm's two hearts too.)
        LootRules.heals("ENCHANTED_GOLDEN_APPLE", 24.0) shouldBe 24.0
        LootRules.heals("DIRT") shouldBe 0.0
        LootRules.heals(null) shouldBe 0.0
        // Everything that is food in a chest gives health back, and nothing else does.
        LootRules.Loot.entries.forEach { (LootRules.heals(it.material) > 0) shouldBe (it.kind == LootRules.Kind.FOOD) }
        LootRules.CHARM_HEALTH shouldBe 4.0
    }

    "the fishing rod yanks whoever it hooks most of the way over, harder the further off, and never without end" {
        (LootRules.rodPull(4.0) < LootRules.rodPull(10.0) && LootRules.rodPull(10.0) < LootRules.rodPull(16.0)) shouldBe true
        LootRules.rodPull(0.5) shouldBe 0.6
        LootRules.rodPull(200.0) shouldBe 1.9
        (LootRules.rodLift(4.0) > 0.3 && LootRules.rodLift(200.0) <= 0.6) shouldBe true
        (LootRules.ROD_GAP_TICKS >= 60) shouldBe true
    }

    "Skywars and Survival Games play every kit weaker; the normal game and Domination are as they were" {
        for (mode in listOf(OtherMode.SKYWARS, OtherMode.SURVIVAL_GAMES)) {
            mode.cooldownScale shouldBe 2.0
            mode.damageScale shouldBe 0.9
            mode.knockbackScale shouldBe 0.8
            mode.chargeScale shouldBe 0.5
            mode.toolNotes.joinToString(" ").let { (("2x cooldown" in it) && ("-10% damage" in it) && ("-20% knockback" in it)) shouldBe true }
            // With a Recharge Clock the tool says only what is still so: the damage and the knockback, not the cooldown.
            mode.clockNotes shouldBe listOf("-10% damage, -20% knockback")
            mode.toolNotes shouldBe listOf("2x cooldown, XP bar fills 2x slower") + mode.clockNotes
        }
        OtherMode.DOMINATION.let { listOf(it.cooldownScale, it.damageScale, it.knockbackScale, it.chargeScale) shouldBe listOf(1.0, 1.0, 1.0, 1.0); it.toolNotes shouldBe emptyList() }
        // The players picked in Game Settings are a share of the mode, and the menu says which.
        listOf(2, 4, 8, 16).map { OtherMode.percent(it) } shouldBe listOf(25, 50, 75, 100)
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
        // The timer on the sidebar is the user's five hundred seconds.
        ChestRules.BORDER_HOLDS shouldBe 500
    }

    "Skywars ends by the map going from the outside in: after the same five hundred seconds, down to the middle" {
        ChestRules.CORRUPT_AFTER shouldBe 500
        ChestRules.corruptFrom(-1) shouldBe 500
        // With two left it does not wait: half a minute from then (two on islands of their own are not left there eight minutes).
        ChestRules.corruptFrom(116) shouldBe 116 + ChestRules.DUEL_GRACE
        ChestRules.corruptFrom(490) shouldBe 500
        ChestRules.corruptReach(0, 96.0) shouldBe 96.0
        ChestRules.corruptReach(ChestRules.CORRUPT_SECONDS / 2, 96.0) shouldBe (96.0 + ChestRules.CORRUPT_INNER) / 2
        ChestRules.corruptReach(ChestRules.CORRUPT_SECONDS, 96.0) shouldBe ChestRules.CORRUPT_INNER
        ChestRules.corruptReach(100_000, 96.0) shouldBe ChestRules.CORRUPT_INNER
        // Steadily inwards, never out again.
        (0..ChestRules.CORRUPT_SECONDS).map { ChestRules.corruptReach(it, 96.0) }.zipWithNext().all { (a, b) -> b <= a } shouldBe true
        // The middle is what is left to fight on.
        (ChestRules.CORRUPT_INNER >= 8.0) shouldBe true
    }

    "the sidebar says a time the way the user's picture does" {
        ChestRules.clock(162.0) shouldBe "2.7 Minutes"
        ChestRules.clock(21.2) shouldBe "21.2 Seconds"
        ChestRules.clock(500.0) shouldBe "8.3 Minutes"
        ChestRules.clock(59.9) shouldBe "59.9 Seconds"
        ChestRules.clock(-3.0) shouldBe "0.0 Seconds"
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
        OtherMode.SKYWARS.toolTag shouldBe "[SSM Skywars]"
    }

    "with the weaker double jump every kit is planned for with less of its own jump, and the Chicken has all its flaps" {
        // (The user, 2026-12-06: "you should be able to double jump but it should be less than normal same with the chicken flaps and the amount of flaps will go back to normal".)
        OtherMode.WEAK_JUMP shouldBe 0.75
        Mobility.of("creeper", airJump = true, weak = true) shouldBe Mobility.WEAK_JUMPER
        Mobility.of("creeper", airJump = true) shouldBe Mobility.JUMPER
        Mobility.of("chicken", airJump = true, weak = true) shouldBe Mobility.WEAK_FLIER
        Mobility.of("chicken", airJump = true) shouldBe Mobility.FLIER
        Mobility.of("spider", airJump = false, weak = true) shouldBe Mobility.WEAK_CLIMBER
        // (A spider is a climber whether or not it has the breath to leap just now.)
        Mobility.of("spider", airJump = false) shouldBe Mobility.CLIMBER
        Mobility.of("slime", airJump = true, weak = true) shouldBe Mobility.WEAK_BOUNCER
        Mobility.of("wolf", airJump = true, weak = true) shouldBe Mobility.WEAK_POUNCER
        Mobility.of("goat", airJump = true, weak = true) shouldBe Mobility.WEAK_LEAPER
        // With no air jump in hand there (somebody too hungry for it) only a one-block gap is jumped: less than a walker's running jump.
        Mobility.of("creeper", airJump = false, weak = true) shouldBe Mobility.CAREFUL
        Mobility.of("creeper", airJump = false) shouldBe Mobility.WALKER
        (Mobility.CAREFUL.across < Mobility.WALKER.across) shouldBe true
        Mobility.CAREFUL.airborne shouldBe false
        // Every one of them is in the air again, and none gets as far as it does in the normal game.
        val pairs = listOf(Mobility.WEAK_JUMPER to Mobility.JUMPER, Mobility.WEAK_FLIER to Mobility.FLIER, Mobility.WEAK_CLIMBER to Mobility.CLIMBER,
            Mobility.WEAK_BOUNCER to Mobility.BOUNCER, Mobility.WEAK_POUNCER to Mobility.POUNCER, Mobility.WEAK_LEAPER to Mobility.LEAPER)
        for ((weak, full) in pairs) {
            weak.airborne shouldBe true
            (weak.up < full.up && weak.across < full.across) shouldBe true
            (weak.jumps.rise < full.jumps.rise) shouldBe true
            // Three quarters of the push, whichever way it looks.
            for (pitch in doubleArrayOf(0.0, -40.0, -80.0)) {
                val (a, u) = weak.jumps.launch.speeds(pitch)
                val (fa, fu) = full.jumps.launch.speeds(pitch)
                (kotlin.math.abs(a - fa * 0.75) < 1e-9 && kotlin.math.abs(u - fu * 0.75) < 1e-9) shouldBe true
            }
        }
        // A chicken still plans with the plain jump of its strength, and files its jumps with it.
        Mobility.WEAK_FLIER.home shouldBe Mobility.WEAK_JUMPER
        Mobility.FLIER.home shouldBe Mobility.JUMPER
        (Mobility.WEAK_JUMPER.jumps.id != Mobility.JUMPER.jumps.id) shouldBe true
        // What the rules promise is what the weaker jump really does in open air: a ledge that
        // much overhead from beside it, and a gap that wide to a landing at its own height.
        val reach = dev.betrix.superSmashMobsBrawl.bots.JumpSim.reachOf(Mobility.WEAK_JUMPER.jumps.launch)
        // (Flown 2026-12-06: a ledge 3.5 up and a gap of 7.5 at a run, where the normal jump has 5.5 and 10.25.)
        reach.rise shouldBe 3.5
        reach.at(0.0) shouldBe 7.5
        (reach.rise >= Mobility.WEAK_UP) shouldBe true
        (reach.at(0.0) >= Mobility.WEAK_ACROSS) shouldBe true
    }
})
