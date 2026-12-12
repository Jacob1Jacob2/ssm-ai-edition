package dev.betrix.superSmashMobsBrawl.kits

import dev.betrix.superSmashMobsBrawl.abilities.EvokerRules
import dev.betrix.superSmashMobsBrawl.abilities.MysteryRules
import dev.betrix.superSmashMobsBrawl.abilities.VexServantAbility
import dev.betrix.superSmashMobsBrawl.bots.AbilityHints
import dev.betrix.superSmashMobsBrawl.bots.combat.EvokerPlay
import dev.betrix.superSmashMobsBrawl.services.EvokerLobby
import dev.betrix.superSmashMobsBrawl.services.GuideMenus
import dev.betrix.superSmashMobsBrawl.services.KitMenuLayout
import dev.betrix.superSmashMobsBrawl.services.MenuIcons
import dev.betrix.superSmashMobsBrawl.services.PodiumShift
import dev.betrix.superSmashMobsBrawl.smash.SmashCatalog
import dev.betrix.superSmashMobsBrawl.smash.SmashDescriptions
import dev.betrix.superSmashMobsBrawl.smash.SmashKind
import dev.betrix.superSmashMobsBrawl.smash.SmashTier
import dev.betrix.superSmashMobsBrawl.smash.TotemOfDyingRules
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.util.Vector
import java.io.InputStreamReader
import kotlin.math.floor

/** The Evoker (the user's own kit, 2026-12-11): the kit as its card gives it, and what was made up to go with it. */
class EvokerTest : StringSpec({
    fun yaml(path: String) = YamlConfiguration.loadConfiguration(
        InputStreamReader(requireNotNull(EvokerTest::class.java.getResourceAsStream(path)) { "no $path" }, Charsets.UTF_8))
    fun flat(text: String?) = text?.replace(Regex("\\s+"), " ")?.trim()

    "the kit has the card's four numbers, its three tools in the card's order and its totem" {
        val kit = yaml("/data/kits.yml").getMapList("kits").first { it["id"] == "evoker" }
        kit["meleeDamage"] shouldBe 5.5
        kit["armor"] shouldBe 3.5
        kit["knockbackMultiplier"] shouldBe 1.65
        kit["disguiseId"] shouldBe "evoker"
        kit["displayItem"] shouldBe "totem_of_undying"
        val passives = kit["passives"] as List<*>
        passives.map { (it as Map<*, *>)["id"] } shouldBe listOf("double_jump", "totem_of_undying", "regeneration", "hunger")
        val regen = passives.map { it as Map<*, *> }.first { it["id"] == "regeneration" }
        ((regen["overrides"] as Map<*, *>)["metadata"] as Map<*, *>)["healAmount"] shouldBe 0.3
        (kit["abilities"] as List<*>).map { (it as Map<*, *>)["id"] } shouldBe listOf("cursed_tome", "fang_step", "vex_servant")
        // What it wears adds up to the armour it has: two points to an icon.
        val points = mapOf("chainmail_helmet" to 2, "chainmail_chestplate" to 5, "chainmail_leggings" to 4, "chainmail_boots" to 1)
        (kit["armorItems"] as Map<*, *>).values.sumOf { points.getValue(it as String) } / 2.0 shouldBe 3.5

        val abilities = yaml("/data/abilities.yml").getMapList("abilities").associateBy { it["id"] }
        val ids = listOf("cursed_tome", "fang_step", "vex_servant")
        // "AXE · 7s", "SHOVEL · 7s", "SWORD" (no cooldown: it runs on the XP bar).
        ids.map { abilities.getValue(it)["cooldown"] } shouldBe listOf(7.0, 7.0, 0.0)
        ids.map { abilities.getValue(it)["hotbarItem"] } shouldBe listOf("iron_axe", "iron_shovel", "iron_sword")
        ids.map { abilities.getValue(it)["itemSlot"] } shouldBe listOf(0, 1, 2)
        val tome = abilities.getValue("cursed_tome")["metadata"] as Map<*, *>
        tome["damage"] shouldBe EvokerRules.TOME_DAMAGE
        tome["burstRadius"] shouldBe EvokerRules.TOME_BURST
        tome["burstDamage"] shouldBe EvokerRules.TOME_BURST_DAMAGE
        val step = abilities.getValue("fang_step")["metadata"] as Map<*, *>
        step["distance"] shouldBe EvokerRules.STEP_DISTANCE
        step["damage"] shouldBe EvokerRules.FANG_DAMAGE
        val vex = abilities.getValue("vex_servant")["metadata"] as Map<*, *>
        vex["damage"] shouldBe EvokerRules.VEX_DAMAGE
        vex["knockback"] shouldBe EvokerRules.VEX_KNOCKBACK
        yaml("/data/passives.yml").getMapList("passives").first { it["id"] == "totem_of_undying" }["userFacing"] shouldBe true
    }

    "its text is the card's, but for the extra Fang Step the user took out" {
        val lang = yaml("/data/lang/en.yml")
        lang.getString("kits.evoker.name") shouldBe "Evoker"
        // "its a purple kit": the colour of the Polar Bear's and the Dolphin's.
        lang.getString("kits.evoker.color") shouldBe "#ff00ff"
        lang.getString("kits.evoker.color") shouldBe lang.getString("kits.dolphin.color")
        flat(lang.getString("abilities.cursed_tome.description")) shouldBe
            "Shoot a book; direct hits deal 7 damage, launch enemies up and slow them. Right-click again to pause it, then it bursts in a 3 block radius."
        // "Nerf the fang step so you dont get another on hit though thats way too op."
        flat(lang.getString("abilities.fang_step.description")) shouldBe
            "Teleport 11 blocks forward, leaving fangs that deal 5 damage and launch enemies up."
        flat(lang.getString("abilities.vex_servant.description")) shouldBe
            "Hold block to guide a Vex, release to park it. It deals 5 damage and 120% knockback on touch. Drop to call it back."
        flat(lang.getString("passives.totem_of_undying.description")) shouldBe
            "Reach full health to ready a totem. A lethal hit is survived at 2 health with 4 absorption."
        listOf("cursed_tome", "fang_step", "vex_servant").map { lang.getString("abilities.$it.name") } shouldBe
            listOf("Cursed Tome", "Fang Step", "Vex Servant")
    }

    "it comes right after the Dolphin in the kit menu, the guide and the lobby" {
        KitMenuLayout.slots["evoker"] shouldBe 33
        KitMenuLayout.slots.entries.sortedBy { it.value }.last().key shouldBe "evoker"
        (33 in KitMenuLayout.comingSoon) shouldBe false
        GuideMenus.kitOrder.last() shouldBe "evoker"
        GuideMenus.kitOrder.toSet() shouldBe KitMenuLayout.slots.keys
        MenuIcons.flatCornerIcons["evoker"] shouldBe "totem_of_undying"
        // On the podium after the Dolphin's, along the north side, four blocks on and facing the same way.
        EvokerLobby.PODIUM.x shouldBe PodiumShift.NEW_PODIUM.x + PodiumShift.APART
        EvokerLobby.PODIUM.z shouldBe PodiumShift.NEW_PODIUM.z
        EvokerLobby.PODIUM.yaw shouldBe PodiumShift.NEW_PODIUM.yaw
    }

    "a Fang Step leaves a fang where it began and one every block and a quarter, biting a tick apart" {
        EvokerRules.fangCount(0.0) shouldBe 1
        EvokerRules.fangCount(11.0) shouldBe 9
        EvokerRules.fangCount(1.25) shouldBe 2
        EvokerRules.fangCount(20.0) shouldBe 17
        EvokerRules.fangAt(4) shouldBe 5.0
        EvokerRules.biteAge(0) shouldBe 7
        EvokerRules.biteAge(8) shouldBe 15
    }

    "a Fang Step goes its eleven blocks in the open, and stops at a wall rather than going into it" {
        val open = EvokerRules.stepPath(Vector(0, 64, 0), Vector(1, 0, 0), 11.0) { false }
        EvokerRules.along(open) shouldBe (11.0 plusOrMinus 1e-9)
        open.last().x shouldBe (11.0 plusOrMinus 1e-9)
        // A wall from x = 5: a body half a block wide stops short of it.
        val wall = EvokerRules.stepPath(Vector(0, 64, 0), Vector(1, 0, 0), 11.0) { it.x + 0.3 > 5.0 }
        (wall.last().x < 5.0 - 0.3 + 1e-9) shouldBe true
        (wall.last().x > 4.0) shouldBe true
        // Looked down into the floor, it slides along it instead, its whole distance (a steep look
        // used to crawl: the first matches' Fang Rushes went three to six blocks of their twenty).
        val floor = EvokerRules.stepPath(Vector(0, 64, 0), Vector(1, -1, 0), 11.0) { it.y < 64.0 }
        floor.all { it.y >= 64.0 } shouldBe true
        floor.last().x shouldBe (11.0 plusOrMinus 1e-6)
        val steep = EvokerRules.stepPath(Vector(0, 64, 0), Vector(0.15, -1.0, 0.0), 20.0) { it.y < 64.0 }
        steep.last().x shouldBe (20.0 plusOrMinus 1e-6)
        // Looked straight down at the floor, it goes nowhere.
        EvokerRules.stepPath(Vector(0, 64, 0), Vector(0, -1, 0), 11.0) { it.y < 64.0 }.last() shouldBe Vector(0, 64, 0)
        // A block-high step on the way is gone up.
        val step = EvokerRules.stepPath(Vector(0, 64, 0), Vector(1, 0, 0), 11.0) { it.x > 4.0 && it.y < 65.0 }
        step.last().y shouldBe 65.0
        (step.last().x > 10.0) shouldBe true
        // Somewhere along it is found where it should be.
        EvokerRules.pointAlong(open, 2.5).x shouldBe (2.5 plusOrMinus 1e-9)
        EvokerRules.pointAlong(open, 99.0).x shouldBe (11.0 plusOrMinus 1e-9)
    }

    "the Vex is five seconds of fuel, filled again in eight, and the blue crystal makes it faster on half the fuel" {
        (1.0 / EvokerRules.VEX_DRAIN / 20) shouldBe (5.0 plusOrMinus 1e-9)
        (1.0 / EvokerRules.VEX_REFILL / 20) shouldBe (8.0 plusOrMinus 1e-9)
        EvokerRules.vexSpeed(true) shouldBe (EvokerRules.vexSpeed(false) * 1.5 plusOrMinus 1e-9)
        EvokerRules.vexDrain(true) shouldBe (EvokerRules.vexDrain(false) / 2 plusOrMinus 1e-9)
        // It goes at its speed, and stops on its mark rather than past it.
        EvokerRules.vexStep(Vector(0, 0, 0), Vector(10, 0, 0), 0.55).x shouldBe (0.55 plusOrMinus 1e-9)
        EvokerRules.vexStep(Vector(0, 0, 0), Vector(0.3, 0.0, 0.0), 0.55).x shouldBe (0.3 plusOrMinus 1e-9)
        // (Steered for as long as it is held and parked when let go: nothing a few borrowed uses could count.)
        ("vex_servant" in MysteryRules.EXCLUDED) shouldBe true
        // "When you dont use the control the vex for 3 seconds, it despawns and then you can summon it again."
        EvokerRules.VEX_IDLE shouldBe 3 * 20
        VexServantAbility.Mode.entries.first() shouldBe VexServantAbility.Mode.GONE
    }

    "the totem is readied at full health; the yellow crystal readies one every 45 seconds and fills the whole bar" {
        EvokerRules.totemReadies(20.0, 20.0) shouldBe true
        EvokerRules.totemReadies(19.5, 20.0) shouldBe false
        EvokerRules.TOTEM_HEALTH shouldBe 2.0
        EvokerRules.TOTEM_ABSORPTION shouldBe 4.0
        EvokerRules.TOTEM_CHARGE_TICKS shouldBe 45 * 20
    }

    "its four Smash Crystals: blue and yellow last the life, green is twelve Fang Rushes, red is the Totem of Dying" {
        val powers = SmashTier.entries.map { SmashCatalog.get("evoker", it) }
        powers.map { it.name } shouldBe listOf("Swift Vex", "Fang Rush", "Undying Charge", "Totem of Dying")
        powers[1].ability shouldBe "fang_step"
        powers[1].uses shouldBe 12
        powers[3].kind shouldBe SmashKind.BURST
        // It is over by the time the bar that counts it down is empty: its flight, its stream, and the last vex's life.
        ((TotemOfDyingRules.FLIGHT + TotemOfDyingRules.FIRING + TotemOfDyingRules.VEX_LIFE) <= powers[3].seconds * 20) shouldBe true
        SmashTier.entries.forEach { SmashDescriptions.get(SmashCatalog.get("evoker", it)).isNotBlank() shouldBe true }
        // "Turns the fang step into teleport 20 blocks further leaving fangs that are larger and deal more damage."
        EvokerRules.RUSH_DISTANCE shouldBe 20.0
        (EvokerRules.RUSH_DAMAGE > EvokerRules.FANG_DAMAGE) shouldBe true
        (EvokerRules.RUSH_HALF > EvokerRules.FANG_HALF) shouldBe true
    }

    "the Totem of Dying's vexes knock back harder the lower the target's health" {
        TotemOfDyingRules.knockback(20.0, 20.0) shouldBe (0.6 plusOrMinus 1e-9)
        TotemOfDyingRules.knockback(0.0, 20.0) shouldBe (3.0 plusOrMinus 1e-9)
        (TotemOfDyingRules.knockback(5.0, 20.0) > TotemOfDyingRules.knockback(15.0, 20.0)) shouldBe true
        // Steered, it keeps its speed and turns toward its mark.
        val turned = TotemOfDyingRules.steer(Vector(1, 0, 0), Vector(0, 0, 1), 0.8, 0.3)
        turned.length() shouldBe (0.8 plusOrMinus 1e-9)
        (turned.z > 0.0) shouldBe true
    }

    "bots take a Fang Step through somebody, stop the book beside them and send the Vex on a tank worth sending" {
        EvokerPlay.passes(0.0, 0.0, 10.0, 0.0, 5.0, 1.0) shouldBe (1.0 plusOrMinus 1e-9)
        EvokerPlay.passes(0.0, 0.0, 10.0, 0.0, 12.0, 0.0) shouldBe (2.0 plusOrMinus 1e-9)
        EvokerPlay.passes(0.0, 0.0, 0.0, 0.0, 3.0, 4.0) shouldBe (5.0 plusOrMinus 1e-9)
        EvokerPlay.pausesAt(2.0, 2.5) shouldBe true
        EvokerPlay.pausesAt(2.0, 1.5) shouldBe false
        EvokerPlay.pausesAt(3.0, 3.5) shouldBe false
        AbilityHints.of("fang_step").recovery shouldBe true
        AbilityHints.of("fang_step").moves shouldBe EvokerRules.STEP_DISTANCE
        AbilityHints.of("cursed_tome").speed shouldBe EvokerRules.TOME_SPEED
        AbilityHints.of("vex_servant").speed shouldBe EvokerRules.VEX_SPEED
        // Held no longer than a full tank lasts.
        (AbilityHints.of("vex_servant").holdTicks.last <= floor(1.0 / EvokerRules.VEX_DRAIN)) shouldBe true
    }
})
