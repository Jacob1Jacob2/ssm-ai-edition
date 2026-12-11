package dev.betrix.superSmashMobsBrawl.kits

import dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
import dev.betrix.superSmashMobsBrawl.abilities.DolphinStates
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
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2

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
        // Purple, like the Polar Bear before it.
        lang.getString("kits.dolphin.color") shouldBe lang.getString("kits.polar_bear.color")
        lang.getString("kits.dolphin.color") shouldBe "#ff00ff"
        lang.getString("abilities.coral_crunch.name") shouldBe "Coral Crunch"
        flat(lang.getString("abilities.coral_crunch.description")) shouldBe
            "Launch coral that explodes on blocks, or right-click again to detonate early. It pulls enemies in, then launches them up for 2-6 damage, more the farther it flew."
        lang.getString("abilities.rippling_tsunami.name") shouldBe "Rippling Tsunami"
        flat(lang.getString("abilities.rippling_tsunami.description")) shouldBe
            // (The card's two sentences, and one more since whoever sends the wave rides it.)
            "Hold block to charge a wave, release to send it forward for 3-7 damage, launching enemies up. It sweeps up enemy projectiles and adds half their damage. You ride the wave; sneak to get off."
        lang.getString("abilities.submerge.name") shouldBe "Submerge"
        // Written to go with the other two: not much longer, and it says its numbers.
        val mine = flat(lang.getString("abilities.submerge.description"))!!
        (mine.length in 110..200) shouldBe true
        listOf("2.5 seconds", "4 damage", "50% more knockback").all { mine.contains(it) } shouldBe true
        // In the bots' chat a kit is called by the last word of its name.
        BotSlang.kit("Dolphin") shouldBe "dolphin"
    }
    "it comes right after the Polar Bear in the kit menu and the guide, and nothing shares a slot" {
        val order = KitMenuLayout.slots.entries.sortedBy { it.value }.map { it.key }
        // The last of the purple kits: the other four where they were before there was a Dolphin.
        // (The Evoker came after it on 2026-12-11.)
        order.dropLast(1).takeLast(5) shouldBe listOf("sheep", "villager", "phantom", "polar_bear", "dolphin")
        order.indexOf("sheep") shouldBe order.indexOf("mooshroom") + 1
        listOf("sheep", "villager", "phantom", "polar_bear", "dolphin").map { KitMenuLayout.slots.getValue(it) } shouldBe listOf(28, 29, 30, 31, 32)
        KitMenuLayout.slots.values.toSet().size shouldBe KitMenuLayout.slots.size
        (KitMenuLayout.slots.values.toSet() intersect KitMenuLayout.comingSoon.toSet()) shouldBe emptySet()
        // Never in the frame of the chest, nor on the buttons along its bottom.
        KitMenuLayout.slots.values.all { it % 9 in 1..7 && it < 45 } shouldBe true
        GuideMenus.kitOrder.indexOf("dolphin") shouldBe GuideMenus.kitOrder.indexOf("polar_bear") + 1
        GuideMenus.kitOrder.dropLast(1).last() shouldBe "dolphin"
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
    "Coral Crunch falls as a Sulphur Bomb does, and a bot throws it over whoever it is for" {
        // The game's thrown potion, which is what a Sulphur Bomb is: 0.05 down a tick, then times 0.99.
        DolphinRules.CORAL_GRAVITY shouldBe 0.05
        DolphinRules.CORAL_DRAG shouldBe 0.99
        DolphinRules.coralUp(0.0) shouldBe (-0.05 * 0.99)
        DolphinRules.coralAcross(1.0) shouldBe 0.99
        // Thrown level it has sunk a good two blocks by ten out (it had sunk a third of one before).
        val sunk = DolphinRules.coralHeightAt(10.0, 0.0)!!
        (sunk < -2.0 && sunk > -2.5) shouldBe true
        // So at somebody ten blocks off it is thrown some degrees up, and comes down on them.
        val aim = DolphinRules.coralAim(10.0, 0.0)!!
        (aim > 8.0 && aim < 16.0) shouldBe true
        (abs(DolphinRules.coralHeightAt(10.0, aim)!!) < 0.1) shouldBe true
        // Higher for somebody above, and always more than a straight line at them.
        (DolphinRules.coralAim(8.0, 3.0)!! > Math.toDegrees(atan2(3.0, 8.0))) shouldBe true
        (DolphinRules.coralAim(10.0, 3.0)!! > aim) shouldBe true
        // It still gets to the far end of what a bot throws it at, and not to twice that.
        val far = AbilityHints.of("coral_crunch").maxRange
        (DolphinRules.coralAim(far, -0.6) != null) shouldBe true
        (DolphinRules.coralAim(far, 3.0) != null) shouldBe true
        DolphinRules.coralAim(far * 2.5, 0.0) shouldBe null
        // A bot's head, as the game counts it: up is negative.
        CoralPlay.pitch(10.0, 0.0) shouldBe (-aim).toFloat()
        CoralPlay.pitch(far * 2.5, 0.0) shouldBe null
    }
    "Rippling Tsunami carries one fish let go at once and five fully charged, and does 3 to 7 by its fish" {
        // Half again as long to charge as the 24 ticks it took at first.
        DolphinRules.WAVE_FULL shouldBe 36
        DolphinRules.waveCharge(0) shouldBe 0.0
        DolphinRules.waveCharge(18) shouldBe 0.5
        DolphinRules.waveCharge(36) shouldBe 1.0
        DolphinRules.waveCharge(200) shouldBe 1.0
        // One fish at first, another for every quarter charged, the fifth only when it is full.
        listOf(1, 8, 9, 18, 27, 35, 36, 80).map { DolphinRules.waveFish(DolphinRules.waveCharge(it)) } shouldBe listOf(1, 1, 2, 3, 4, 4, 5, 5)
        (1..5).map { DolphinRules.waveDamage(it) } shouldBe listOf(3.0, 4.0, 5.0, 6.0, 7.0)
        DolphinRules.waveDamage(9) shouldBe 7.0
        // It lasts a second let go at once and a second and three quarters fully charged (it was over in well under one).
        DolphinRules.waveReach(0.0) shouldBe 16.0
        DolphinRules.waveReach(1.0) shouldBe 28.0
        (DolphinRules.waveReach(0.0) / DolphinRules.WAVE_SPEED) shouldBe (20.0 plusOrMinus 1e-9)
        (DolphinRules.waveReach(1.0) / DolphinRules.WAVE_SPEED) shouldBe (35.0 plusOrMinus 1e-9)
        // Wider with every fish: a little over a block with one, four blocks with five.
        DolphinRules.waveHalf(1) shouldBe (0.6 plusOrMinus 1e-9)
        DolphinRules.waveHalf(5) shouldBe (2.0 plusOrMinus 1e-9)
        // The wave a second of holding gives (three fish) is still narrow enough that a step to the
        // side (two and a half blocks) is a step out of it.
        (DolphinRules.waveHalf(3) + 0.45 + 0.5 <= 2.5) shouldBe true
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
        SweepRules.MOST shouldBe DolphinRules.waveDamage(DolphinRules.WAVE_FISH_MOST)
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
    "Submerge lasts two and a half seconds at most, and comes up in a leap of about eight blocks" {
        DolphinRules.UNDER_MOST shouldBe 50
        // A dash as it goes under, then the glide.
        DolphinRules.glideSpeed(0) shouldBe DolphinRules.DASH_SPEED
        DolphinRules.glideSpeed(DolphinRules.DASH_TICKS) shouldBe DolphinRules.GLIDE_SPEED
        (DolphinRules.DASH_SPEED > DolphinRules.GLIDE_SPEED) shouldBe true
        // It falls as the game makes anything fall.
        DolphinRules.fall(0.0) shouldBe (-0.0784 plusOrMinus 1e-9)
        DolphinRules.rise() shouldBe (8.2 plusOrMinus 0.3)
        (DolphinRules.rise(0.42) in 1.2..1.3) shouldBe true
        // Thrown all but straight up: it comes down about where it came up.
        (DolphinRules.SURFACE_ALONG <= 0.2) shouldBe true
    }
    "nobody under can be found, and whoever is waterlogged takes half again the knockback until it is taken off" {
        val id = UUID.randomUUID()
        DolphinStates.isUnder(id, 100) shouldBe false
        DolphinStates.dive(id, 155)
        DolphinStates.isUnder(id, 100) shouldBe true
        DolphinStates.isUnder(id, 155) shouldBe true
        // Never taken back (a kit torn down in the middle of it): over by itself.
        DolphinStates.isUnder(id, 156) shouldBe false
        DolphinStates.dive(id, 155)
        DolphinStates.surface(id)
        DolphinStates.isUnder(id, 100) shouldBe false

        DolphinStates.knockbackTaken(id, 10) shouldBe 1.0
        DolphinStates.soak(id, 110)
        DolphinStates.knockbackTaken(id, 50) shouldBe DolphinRules.WATERLOGGED
        DolphinRules.WATERLOGGED shouldBe 1.5
        // Dried by an earlier soaking's end: no, they have been soaked again since.
        DolphinStates.dry(id, 90)
        DolphinStates.knockbackTaken(id, 50) shouldBe 1.5
        DolphinStates.dry(id, 110)
        DolphinStates.knockbackTaken(id, 50) shouldBe 1.0
        DolphinStates.soak(id, 110)
        DolphinStates.knockbackTaken(id, 111) shouldBe 1.0
    }
    "a bot swimming at somebody comes up under them, and never in its first ticks" {
        SubmergePlay.QUIET shouldBe DolphinRules.UNDER_QUIET
        // Right under them, but only just gone under: the kit would not take the press.
        SubmergePlay.surfacesAt(1.2, 0.8, 3) shouldBe false
        SubmergePlay.surfacesAt(1.2, 0.8, 10) shouldBe true
        // Still a way off.
        SubmergePlay.surfacesAt(6.0, 5.5, 10) shouldBe false
        // In reach of them and still getting nearer: on it goes. As near as it is going to get: up.
        SubmergePlay.surfacesAt(2.3, 1.9, 10) shouldBe false
        SubmergePlay.surfacesAt(2.3, 2.4, 10) shouldBe true
        (SubmergePlay.NEAR_THEM < DolphinRules.SURFACE_RADIUS) shouldBe true
    }
    "falling, a bot comes up as soon as the leap gets it over the edge, and at once if it is already too low" {
        // Level ground three blocks off, or lower ground further off: the leap makes it.
        SubmergePlay.leapReaches(3.0, 0.0) shouldBe true
        SubmergePlay.leapReaches(6.0, -10.0) shouldBe true
        // An edge six blocks overhead and a block off: up past the wall under it, and over.
        SubmergePlay.leapReaches(1.0, 6.0) shouldBe true
        // Higher than the leap goes, or further than it carries.
        SubmergePlay.leapReaches(1.0, 9.0) shouldBe false
        SubmergePlay.leapReaches(20.0, 0.0) shouldBe false
        // Not in its first ticks, whatever is there.
        SubmergePlay.surfacesHome(3.0, 0.0, 2) shouldBe false
        SubmergePlay.surfacesHome(3.0, 0.0, 6) shouldBe true
        // Well above the edge and a long way from it: it swims on, which brings it nearer.
        SubmergePlay.surfacesHome(15.0, -6.0, 10) shouldBe false
        // So far below that the leap barely tops the edge: now, before it is lower still.
        SubmergePlay.surfacesHome(2.0, 7.5, 10) shouldBe true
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
        // With a little room, long enough for a second fish; with more, a third.
        WavePlay.hold(5.0) shouldBe 9
        WavePlay.hold(7.0) shouldBe 18
        listOf(2.0, 5.0, 7.0).map { DolphinRules.waveFish(DolphinRules.waveCharge(WavePlay.hold(it))) } shouldBe listOf(1, 2, 3)
        WavePlay.hold(9.0) shouldBe 18
        WavePlay.hold(wave.maxRange) shouldBe 18
        WavePlay.hold(40.0) shouldBe DolphinRules.WAVE_FULL
        for (far in 2..12) {
            val hold = WavePlay.hold(far.toDouble())
            (hold in wave.holdTicks) shouldBe true
            (DolphinRules.waveReach(DolphinRules.waveCharge(hold)) >= far + 2.0) shouldBe true
        }
        // The wave carries whoever sends it, so it is a way back to the map as well, and is not sent toward a drop.
        wave.recovery shouldBe true
        (wave.moves > 0) shouldBe true
        // Ridden back: level for ground no higher than a step, and only as far as an uncharged wave runs.
        WavePlay.ride(6.0, 0.0).let { it.pitch shouldBe 0.0; it.reaches shouldBe true }
        WavePlay.ride(6.0, -9.0).pitch shouldBe 0.0
        WavePlay.ride(20.0, 0.0).reaches shouldBe false
        // For higher ground: at a block over its edge, and never less than the wave needs to leave the level.
        val climb = Math.toDegrees(Math.asin(DolphinRules.WAVE_CLIMBS))
        WavePlay.ride(4.0, 6.0).let { (it.pitch in 53.0..56.0) shouldBe true; it.reaches shouldBe true }
        // From right under the edge it is still aimed in over the ground, not straight up the cliff.
        (WavePlay.ride(0.2, 2.3).pitch < 75.0) shouldBe true
        WavePlay.ride(10.0, 1.5).let { (it.pitch > climb) shouldBe true; (it.pitch < climb + 2.0) shouldBe true; it.reaches shouldBe true }
        WavePlay.ride(3.0, 14.0).reaches shouldBe false
        // With a Submerge to hand as well: the Submerge first if its leap gets there or the fall is fast;
        // the wave first for ground a long way out and no higher (it loses no height on the way).
        WavePlay.first(3.0, 0.0, 0.2, true) shouldBe false
        WavePlay.first(1.7, 11.4, 1.4, true) shouldBe false
        WavePlay.first(1.7, 11.4, 0.2, true) shouldBe true
        WavePlay.first(27.0, -19.0, 0.3, false) shouldBe true
        WavePlay.first(3.0, 20.0, 0.2, false) shouldBe false
        // Submerge is the way back to the map, and carries its user: never pressed toward a drop.
        dive.recovery shouldBe true
        (dive.moves > 0) shouldBe true
        (dive.maxRange <= DolphinRules.UNDER_MOST * DolphinRules.GLIDE_SPEED) shouldBe true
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
        // A day later it became the last of the purple kits: the four go back where they were built, and
        // the Dolphin takes the podium round the corner, after the Polar Bear's.
        shift.BACK.map { it.kit } shouldBe listOf("polar_bear", "phantom", "villager", "sheep", "dolphin")
        shift.MOVES.forEach { first -> shift.BACK.first { it.kit == first.kit }.let { it.from shouldBe first.to; it.to shouldBe first.from } }
        shift.BACK.last().let { it.from shouldBe shift.DOLPHIN; it.to shouldBe shift.NEW_PODIUM }
        // Every podium that is left by one of the five is taken by another, but for the corner one's old tenant.
        shift.BACK.map { it.to }.toSet().size shouldBe 5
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
        powers.take(2).all { it.uses in 8..12 } shouldBe true
        // The yellow one is fuel, not uses: ten seconds of it, on the XP bar, and homing in costs double.
        powers[2].uses shouldBe -1
        powers[2].fuelSeconds shouldBe 10
        DolphinRules.HOME_FUEL shouldBe 2
        SmashDescriptions.get(powers[2]).let { it.contains("fuel") shouldBe true; it.contains("Sneak") shouldBe true }
        powers[3].kind shouldBe SmashKind.BURST
        SmashDescriptions.get(powers[3]) shouldBe
            "Throw a kelp that grows into a huge whirlpool, pulling every enemy toward its center before flinging them all outward."
        // It is over by the time the bar that counts it down is empty.
        ((WhirlpoolRules.FLIGHT + WhirlpoolRules.GROW + WhirlpoolRules.TURN) <= powers[3].seconds * 20) shouldBe true
        // It pulls harder as it goes, and holds what is in reach of it and no more.
        (WhirlpoolRules.pull(1.0) > WhirlpoolRules.pull(0.0)) shouldBe true
        WhirlpoolRules.holds(17.9, 0.0) shouldBe true
        WhirlpoolRules.holds(18.1, 0.0) shouldBe false
        // It is a spout now: it holds whoever it has carried up it, to its top and no higher.
        WhirlpoolRules.holds(3.0, 9.0) shouldBe true
        WhirlpoolRules.holds(3.0, 17.0) shouldBe false
        (WhirlpoolRules.CARRY < WhirlpoolRules.HEIGHT) shouldBe true
        // Narrow at its foot and wide at its top, and never wider than it reaches.
        (WhirlpoolRules.funnel(0.0) < WhirlpoolRules.funnel(WhirlpoolRules.HEIGHT)) shouldBe true
        (WhirlpoolRules.funnel(WhirlpoolRules.HEIGHT) < WhirlpoolRules.RADIUS) shouldBe true
        // It tears up a lot of ground: several hundred blocks while it grows and turns.
        ((WhirlpoolRules.GROW + WhirlpoolRules.TURN) / WhirlpoolRules.TEAR_EVERY * WhirlpoolRules.TEAR_BLOCKS >= 300) shouldBe true
        // Thirty percent more damage than it began with (1 every half second, 8 at the throw).
        WhirlpoolRules.GRIND shouldBe 1.3
        WhirlpoolRules.FLING shouldBe 10.4
        // Breach: a held button that comes as a press every four or five ticks is one hold, and let go of within half a second.
        (WhirlpoolRules.HELD_GAP in 5..10) shouldBe true
    }
})
