package dev.betrix.superSmashMobsBrawl.kits

import dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
import dev.betrix.superSmashMobsBrawl.abilities.SweepRules
import dev.betrix.superSmashMobsBrawl.bots.AbilityHints
import dev.betrix.superSmashMobsBrawl.bots.BotSlang
import dev.betrix.superSmashMobsBrawl.bots.combat.CoralPlay
import dev.betrix.superSmashMobsBrawl.bots.combat.KitBehaviors
import dev.betrix.superSmashMobsBrawl.bots.combat.SubmergePlay
import dev.betrix.superSmashMobsBrawl.bots.combat.WavePlay
import dev.betrix.superSmashMobsBrawl.services.GuideMenus
import dev.betrix.superSmashMobsBrawl.services.KitMenuLayout
import dev.betrix.superSmashMobsBrawl.services.MenuIcons
import dev.betrix.superSmashMobsBrawl.smash.SmashCatalog
import dev.betrix.superSmashMobsBrawl.smash.SmashDescriptions
import dev.betrix.superSmashMobsBrawl.smash.SmashKind
import dev.betrix.superSmashMobsBrawl.smash.SmashTier
import dev.betrix.superSmashMobsBrawl.smash.WhirlpoolRules
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import org.bukkit.configuration.file.YamlConfiguration
import java.io.InputStreamReader

/** The Dolphin: the kit as its card gives it, and what was made up to go with it. */
class DolphinTest : StringSpec({
    fun yaml(path: String) = YamlConfiguration.loadConfiguration(
        InputStreamReader(requireNotNull(DolphinTest::class.java.getResourceAsStream(path)) { "no $path" }, Charsets.UTF_8))
    fun flat(text: String?) = text?.replace(Regex("\\s+"), " ")?.trim()

    "the kit has the card's four numbers and its three tools, in the card's order" {
        val kits = yaml("/data/kits.yml").getMapList("kits")
        val kit = kits.first { it["id"] == "dolphin" }
        kit["meleeDamage"] shouldBe 5.0
        kit["armor"] shouldBe 4.0
        kit["knockbackMultiplier"] shouldBe 1.55
        kit["displayItem"] shouldBe "tube_coral"
        kit["disguiseId"] shouldBe "dolphin"
        val passives = kit["passives"] as List<*>
        passives.map { (it as Map<*, *>)["id"] } shouldBe listOf("double_jump", "regeneration", "hunger")
        val regen = passives.map { it as Map<*, *> }.first { it["id"] == "regeneration" }
        ((regen["overrides"] as Map<*, *>)["metadata"] as Map<*, *>)["healAmount"] shouldBe 0.25
        (kit["abilities"] as List<*>).map { (it as Map<*, *>)["id"] } shouldBe listOf("coral_crunch", "rippling_tsunami", "submerge")
        // What it wears adds up to the armour it has: two points to an icon.
        val worn = kit["armorItems"] as Map<*, *>
        val points = mapOf("chainmail_helmet" to 2, "chainmail_chestplate" to 5, "chainmail_leggings" to 4, "chainmail_boots" to 1)
        worn.values.sumOf { points.getValue(it as String) } / 2.0 shouldBe 4.0

        val abilities = yaml("/data/abilities.yml").getMapList("abilities").associateBy { it["id"] }
        listOf("coral_crunch", "rippling_tsunami", "submerge").map { abilities.getValue(it)["cooldown"] } shouldBe listOf(8.5, 9.0, 11.0)
        listOf("coral_crunch", "rippling_tsunami", "submerge").map { abilities.getValue(it)["hotbarItem"] } shouldBe
            listOf("iron_axe", "iron_sword", "iron_pickaxe")
        listOf("coral_crunch", "rippling_tsunami", "submerge").map { abilities.getValue(it)["itemSlot"] } shouldBe listOf(0, 1, 2)
    }
    "its name, colour and the two given descriptions are in the language file word for word" {
        val lang = yaml("/data/lang/en.yml")
        lang.getString("kits.dolphin.name") shouldBe "Dolphin"
        // Green, like the Mooshroom before it.
        lang.getString("kits.dolphin.color") shouldBe lang.getString("kits.mooshroom.color")
        lang.getString("kits.dolphin.color") shouldBe "#55ff55"
        lang.getString("abilities.coral_crunch.name") shouldBe "Coral Crunch"
        flat(lang.getString("abilities.coral_crunch.description")) shouldBe
            "Launch coral that explodes on blocks, or right-click again to detonate early. It pulls enemies in, then launches them up for 2-6 damage, more the farther it flew."
        lang.getString("abilities.rippling_tsunami.name") shouldBe "Rippling Tsunami"
        flat(lang.getString("abilities.rippling_tsunami.description")) shouldBe
            "Hold block to charge a wave, release to send it forward for 3-7 damage, launching enemies up. It sweeps up enemy projectiles and adds half their damage."
        lang.getString("abilities.submerge.name") shouldBe "Submerge"
        // Written to go with the other two: about as long, and it says the number.
        val mine = flat(lang.getString("abilities.submerge.description"))!!
        (mine.length in 110..170) shouldBe true
        mine.contains("4 damage") shouldBe true
        // In the bots' chat a kit is called by the last word of its name.
        BotSlang.kit("Dolphin") shouldBe "dolphin"
    }
    "it comes right after the Mooshroom in the kit menu and the guide, and nothing shares a slot" {
        val order = KitMenuLayout.slots.entries.sortedBy { it.value }.map { it.key }
        order.indexOf("dolphin") shouldBe order.indexOf("mooshroom") + 1
        order.indexOf("sheep") shouldBe order.indexOf("dolphin") + 1
        // The four pink kits are still the last four, in the order they were.
        order.takeLast(4) shouldBe listOf("sheep", "villager", "phantom", "polar_bear")
        KitMenuLayout.slots.values.toSet().size shouldBe KitMenuLayout.slots.size
        (KitMenuLayout.slots.values.toSet() intersect KitMenuLayout.comingSoon.toSet()) shouldBe emptySet()
        // Never in the frame of the chest, nor on the buttons along its bottom.
        KitMenuLayout.slots.values.all { it % 9 in 1..7 && it < 45 } shouldBe true
        GuideMenus.kitOrder.indexOf("dolphin") shouldBe GuideMenus.kitOrder.indexOf("mooshroom") + 1
        GuideMenus.kitOrder.toSet() shouldBe KitMenuLayout.slots.keys
        MenuIcons.flatCornerIcons["dolphin"] shouldBe "tube_coral"
    }
    "Coral Crunch does 2 to 6, more the farther it flew" {
        DolphinRules.coralDamage(0.0) shouldBe 2.0
        DolphinRules.coralDamage(10.0) shouldBe 4.0
        DolphinRules.coralDamage(20.0) shouldBe 6.0
        DolphinRules.coralDamage(60.0) shouldBe 6.0
        // Its pop reaches less far than its pull: whoever it throws, it first drew in.
        (DolphinRules.CORAL_POP < DolphinRules.CORAL_PULL) shouldBe true
    }
    "Rippling Tsunami does 3 to 7 by how long it was held" {
        DolphinRules.waveCharge(0) shouldBe 0.0
        DolphinRules.waveCharge(12) shouldBe 0.5
        DolphinRules.waveCharge(24) shouldBe 1.0
        DolphinRules.waveCharge(200) shouldBe 1.0
        DolphinRules.waveDamage(0.0) shouldBe 3.0
        DolphinRules.waveDamage(0.5) shouldBe 5.0
        DolphinRules.waveDamage(1.0) shouldBe 7.0
        DolphinRules.waveReach(0.0) shouldBe 8.0
        DolphinRules.waveReach(1.0) shouldBe 16.0
        // Narrow enough that a step to the side (two and a half blocks) is a step out of it.
        (DolphinRules.WAVE_HALF + 0.45 + 0.5 <= 2.5) shouldBe true
    }
    "what it launches goes up harder the more it hurt and the lighter they are, within bounds" {
        (DolphinRules.lift(7.0, 1.0) > DolphinRules.lift(3.0, 1.0)) shouldBe true
        (DolphinRules.lift(5.0, 2.0) > DolphinRules.lift(5.0, 1.0)) shouldBe true
        DolphinRules.lift(2.0, 0.0) shouldBe 0.45
        DolphinRules.lift(20.0, 10.0) shouldBe 1.3
    }
    "a wave adds half of what it sweeps up, and never more than as much again as a full wave" {
        SweepRules.bonus(0.0, 6.0) shouldBe 3.0
        SweepRules.bonus(3.0, 1.0) shouldBe 3.5
        SweepRules.bonus(6.5, 8.0) shouldBe SweepRules.MOST
        SweepRules.bonus(0.0, -4.0) shouldBe 0.0
        SweepRules.MOST shouldBe DolphinRules.waveDamage(1.0)
        // What something in the air is worth is read from the ability it belongs to.
        SweepRules.abilityOf("whirlpool_axe") shouldBe "whirlpool_axe"
        SweepRules.abilityOf("abilities.egg_blaster.name") shouldBe "egg_blaster"
        SweepRules.abilityOf("Bone Rush") shouldBe "bone_rush"
        SweepRules.abilityOf("Death's Grasp") shouldBe "deaths_grasp"
        SweepRules.abilityOf("wool_projectile") shouldBe "wool_mine"
        SweepRules.abilityOf("messages.projectiles.arrow") shouldBe null
        SweepRules.worth(mapOf("projectileDamage" to 6.5, "projectileSize" to 0.65)) shouldBe 6.5
        SweepRules.worth(mapOf("eggDamage" to 1.0, "eggPairs" to 8.0)) shouldBe 1.0
        SweepRules.worth(mapOf("cooldownTicks" to 50.0)) shouldBe null
        // A Bone Rush's bone by its data; a Blizzard's snowball by its code, its data having nothing to say.
        SweepRules.worth("bone_rush", mapOf("damagePerBone" to 0.7, "bonesPerTick" to 4.0)) shouldBe 0.7
        SweepRules.worth("blizzard", emptyMap()) shouldBe 1.0
        SweepRules.worth("bouncy_bacon", mapOf("healAmount" to 1.0)) shouldBe 4.0
        // Nothing known of it (a Barrage is not an ability): whoever asks falls back on what kind of thing it is.
        SweepRules.worth("barrage", null) shouldBe null
        // Every ability named there is one the kits have.
        val known = yaml("/data/abilities.yml").getMapList("abilities").map { it["id"] }.toSet()
        (SweepRules.IN_CODE.keys + SweepRules.ALIASES.values - known) shouldBe emptySet()
    }
    "a bot sets its coral off as it passes somebody, not before and not when it is nowhere near" {
        // Still closing in: not yet.
        CoralPlay.setsOff(3.5, 2.6) shouldBe false
        // As near as it is going to get, and near enough to draw them in.
        CoralPlay.setsOff(3.5, 3.6) shouldBe true
        // Going past, but too far off for its pull to matter.
        CoralPlay.setsOff(5.0, 5.4) shouldBe false
        // Right on them.
        CoralPlay.setsOff(1.2, 0.4) shouldBe true
        (CoralPlay.NEAR <= DolphinRules.CORAL_PULL) shouldBe true
    }
    "a bot under water looks along the arc that comes down on the ground it is making for" {
        SubmergePlay.SPEED shouldBe DolphinRules.LEAP
        // Thrown level it sinks: a block and a bit under where it started, eight blocks on.
        SubmergePlay.heightAt(0.0, 8.0)!! shouldBe (-1.25 plusOrMinus 0.25)
        // Thrown straight up it gets nowhere across.
        SubmergePlay.heightAt(90.0, 4.0) shouldBe null
        // At somebody level with it, eight blocks off: a little up is enough, and it gets there.
        val level = SubmergePlay.dart(8.0, 0.0)
        level.reaches shouldBe true
        (level.pitch in 5.0..20.0) shouldBe true
        (SubmergePlay.heightAt(level.pitch, 8.0)!! >= SubmergePlay.CLEAR) shouldBe true
        // Somebody six blocks overhead: steeper, and still made.
        val above = SubmergePlay.dart(6.0, 6.0)
        above.reaches shouldBe true
        (above.pitch > level.pitch) shouldBe true
        // Somebody below it is looked down at.
        (SubmergePlay.dart(6.0, -8.0).pitch < 0.0) shouldBe true
        // Twelve blocks up and fourteen off is beyond it. It still looks the best way there is: the
        // throw that is highest when it has gone that far (a steeper one never gets that far at all).
        val far = SubmergePlay.dart(14.0, 12.0)
        far.reaches shouldBe false
        (far.pitch in 10.0..35.0) shouldBe true
        PITCHES@ for (pitch in SubmergePlay.PITCHES) {
            val height = SubmergePlay.heightAt(pitch, 14.0) ?: continue@PITCHES
            (height <= SubmergePlay.heightAt(far.pitch, 14.0)!!) shouldBe true
        }
    }
    "falling, it throws itself high enough to come down on the ledge, not past it" {
        // The ledge the first Dolphin bot died beside: two blocks off and level with it. A dart
        // arrives over it at well over a block a tick; a lob comes down on it at a crawl.
        val flat = SubmergePlay.dart(2.0, -0.3)
        val high = SubmergePlay.lob(2.0, -0.3)
        high.reaches shouldBe true
        (high.pitch >= 75.0) shouldBe true
        val down = SubmergePlay.landing(high.pitch, -0.3)!!
        down.across shouldBe (2.0 plusOrMinus SubmergePlay.ON_IT)
        (down.speed < 0.05) shouldBe true
        (SubmergePlay.SPEED * Math.cos(Math.toRadians(flat.pitch)) > 1.4) shouldBe true
        // Ground four blocks overhead and three off, ground eight blocks below and six off, ground
        // level and ten off: all made, and landed on slowly.
        listOf(3.0 to 4.0, 6.0 to -8.0, 10.0 to 0.0).forEach { (across, up) ->
            val aim = SubmergePlay.lob(across, up)
            aim.reaches shouldBe true
            val land = SubmergePlay.landing(aim.pitch, up)!!
            land.across shouldBe (across plusOrMinus SubmergePlay.ON_IT)
            (land.speed <= SubmergePlay.SOFT) shouldBe true
        }
        // Of the two throws that land on a level spot, it takes the high one: the low one is still going too fast.
        (SubmergePlay.lob(10.0, 0.0).pitch > 45.0) shouldBe true
        // Ground straight down and a little to the side is dived at, which is far sooner there than a throw up and over.
        val dive = SubmergePlay.lob(2.6, -15.0)
        dive.reaches shouldBe true
        (dive.pitch < -45.0) shouldBe true
        (SubmergePlay.landing(dive.pitch, -15.0)!!.ticks < 20) shouldBe true
        // Further than any throw comes down: the one that comes down nearest, and it knows it is short.
        val beyond = SubmergePlay.lob(16.0, 0.0)
        beyond.reaches shouldBe false
        (beyond.pitch in 25.0..50.0) shouldBe true
        // Higher than any throw gets: still the best way there is to look.
        SubmergePlay.lob(3.0, 20.0).reaches shouldBe false
        // A throw never comes down to a height it never got above.
        SubmergePlay.landing(10.0, 5.0) shouldBe null
    }
    "the bots know what each of the three is for" {
        val coral = AbilityHints.of("coral_crunch")
        val wave = AbilityHints.of("rippling_tsunami")
        val dive = AbilityHints.of("submerge")
        coral.speed shouldBe DolphinRules.CORAL_SPEED
        coral.recovery shouldBe false
        // The wave is held, for no longer than a full charge takes, and is for somebody on the ground.
        (wave.holdTicks.first > 0 && wave.holdTicks.last <= DolphinRules.WAVE_FULL) shouldBe true
        wave.grounded shouldBe true
        wave.speed shouldBe DolphinRules.WAVE_SPEED
        // It is held for as long as it takes to reach whoever it is for: a tap at arm's length, all
        // of it at the far end of its range, and always enough to get there with room to spare.
        WavePlay.hold(2.0) shouldBe WavePlay.LEAST
        WavePlay.hold(5.0) shouldBe WavePlay.LEAST
        WavePlay.hold(9.0) shouldBe 12
        WavePlay.hold(wave.maxRange) shouldBe 21
        WavePlay.hold(40.0) shouldBe DolphinRules.WAVE_FULL
        for (far in 2..12) {
            val hold = WavePlay.hold(far.toDouble())
            (hold in wave.holdTicks) shouldBe true
            (DolphinRules.waveReach(DolphinRules.waveCharge(hold)) >= far + 2.0) shouldBe true
        }
        // Submerge is the way back to the map, and carries its user: never pressed toward a drop.
        dive.recovery shouldBe true
        (dive.moves > 0) shouldBe true
        // Coral first, then the wave under them as they come down.
        // (Whether a bot carries a combo through is a roll of its difficulty, so the kit is asked, not the planner.)
        val combo = KitBehaviors.of("dolphin").combos.single()
        combo.opener shouldBe "coral_crunch"
        combo.steps.map { (it as dev.betrix.superSmashMobsBrawl.bots.combat.ComboStep.Ability).id } shouldBe listOf("rippling_tsunami")
        combo.mechanical shouldBe false
    }
    "in the lobby it takes the podium next to the Mooshroom, and the pink kits each move one along" {
        val shift = dev.betrix.superSmashMobsBrawl.services.PodiumShift
        // Next to the Mooshroom: the next podium of its row, facing the same way.
        shift.DOLPHIN.x shouldBe shift.MOOSHROOM.x
        (shift.MOOSHROOM.z - shift.DOLPHIN.z) shouldBe shift.APART
        shift.DOLPHIN.yaw shouldBe shift.MOOSHROOM.yaw
        // The pink kits, in the order of the kit menu, each onto the podium the next one had.
        shift.MOVES.map { it.kit }.reversed() shouldBe listOf("sheep", "villager", "phantom", "polar_bear")
        shift.MOVES.first { it.kit == "sheep" }.from shouldBe shift.DOLPHIN
        listOf("sheep" to "villager", "villager" to "phantom", "phantom" to "polar_bear").forEach { (mover, onto) ->
            shift.MOVES.first { it.kit == mover }.to shouldBe shift.MOVES.first { it.kit == onto }.from
        }
        // The Polar Bear goes round the corner, onto the north side, and faces into the lobby from there.
        val bear = shift.MOVES.first { it.kit == "polar_bear" }
        bear.to shouldBe shift.NEW_PODIUM
        (bear.to.yaw != bear.from.yaw) shouldBe true
        // Done in that order, no two of them ever stand on one podium, and nobody ends on the Dolphin's.
        val standing = shift.MOVES.associate { it.kit to it.from }.toMutableMap()
        for (move in shift.MOVES) {
            (standing.values.none { it.x == move.to.x && it.z == move.to.z }) shouldBe true
            standing[move.kit] = move.to
        }
        (standing.values.none { it.x == shift.DOLPHIN.x && it.z == shift.DOLPHIN.z }) shouldBe true
        // A podium is the nine blocks round its middle: the Sheep's old one and the one round the corner, as they are in the lobby.
        shift.blocks(shift.DOLPHIN).toSet() shouldBe (-21..-19).flatMap { x -> (-1..1).map { z -> x to z } }.toSet()
        shift.blocks(shift.NEW_PODIUM).toSet() shouldBe (-17..-15).flatMap { x -> (-17..-15).map { z -> x to z } }.toSet()
        shift.stands(-19.5, 0.5, shift.DOLPHIN) shouldBe true
        shift.stands(-19.5, -3.5, shift.DOLPHIN) shouldBe false
    }
    "its four crystals: one for each tool, and the red one is the whirlpool as described" {
        val powers = SmashTier.entries.map { SmashCatalog.get("dolphin", it) }
        powers.map { it.name } shouldBe listOf("Coral Reef", "Tidal Wave", "Breach", "Crashing Whirlpool")
        powers.take(3).map { it.kind } shouldBe List(3) { SmashKind.TOOL }
        powers.take(3).map { it.ability } shouldBe listOf("coral_crunch", "rippling_tsunami", "submerge")
        powers.take(3).all { it.uses in 8..12 } shouldBe true
        powers[3].kind shouldBe SmashKind.BURST
        SmashDescriptions.get(powers[3]) shouldBe
            "Throw a kelp that grows into a huge whirlpool, pulling every enemy toward its center before flinging them all outward."
        // It is over by the time the bar that counts it down is empty.
        ((WhirlpoolRules.FLIGHT + WhirlpoolRules.GROW + WhirlpoolRules.TURN) <= powers[3].seconds * 20) shouldBe true
        // It pulls harder as it goes, and holds what is in reach of it and no more.
        (WhirlpoolRules.pull(1.0) > WhirlpoolRules.pull(0.0)) shouldBe true
        WhirlpoolRules.holds(11.9, 0.0) shouldBe true
        WhirlpoolRules.holds(12.1, 0.0) shouldBe false
        WhirlpoolRules.holds(3.0, 9.0) shouldBe false
    }
})
