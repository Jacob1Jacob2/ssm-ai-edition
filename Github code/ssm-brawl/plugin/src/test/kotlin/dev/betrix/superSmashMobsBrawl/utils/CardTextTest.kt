package dev.betrix.superSmashMobsBrawl.utils

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.bukkit.configuration.file.YamlConfiguration
import java.io.InputStreamReader

class CardTextTest : StringSpec({
    "what an ability does is broken between words into lines the chat does not break again" {
        val lines = CardText.wrap("You become invulnerable and fly through the sky in the direction you are looking.", 42)
        lines shouldBe listOf("You become invulnerable and fly through", "the sky in the direction you are looking.")
        lines.forEach { (it.length <= 42) shouldBe true }
        CardText.wrap("Blast close foes with a spread of ink pellets") shouldBe listOf("Blast close foes with a spread of ink pellets")
        CardText.wrap("Short") shouldBe listOf("Short")
        CardText.wrap("  two   spaces ") shouldBe listOf("two spaces")
        CardText.wrap("") shouldBe emptyList()
    }

    "a cooldown is said in seconds, whole where it is whole" {
        CardText.seconds(8.0) shouldBe "8 seconds"
        CardText.seconds(2.5) shouldBe "2.5 seconds"
        CardText.seconds(1.0) shouldBe "1 second"
        CardText.cooldown(8.0, usesBar = false) shouldBe "Cooldown: 8 seconds"
        CardText.cooldown(0.0, usesBar = false) shouldBe "No cooldown"
        CardText.cooldown(0.0, usesBar = true) shouldBe "Uses the XP bar"
    }

    fun yaml(path: String) = YamlConfiguration.loadConfiguration(
        InputStreamReader(requireNotNull(CardTextTest::class.java.getResourceAsStream(path)) { "no $path" }, Charsets.UTF_8))
    fun flat(text: String?) = text?.replace(Regex("\\s+"), " ")?.trim()

    "an ability that is held says so, and those are the ones on a sword" {
        CardText.use(leftClick = false, sword = true) shouldBe "Hold Right-Click"
        CardText.use(leftClick = false, sword = false) shouldBe "Right-Click"
        // (The bowmen's: a bow is drawn with the right button, so theirs are on the left one.)
        CardText.use(leftClick = true, sword = false) shouldBe "Left-Click"
        val swords = yaml("/data/abilities.yml").getMapList("abilities").filter { it["hotbarItem"] == "iron_sword" }.map { it["id"] as String }
        // Each of these goes by the button being held down: it fires, charges or steers for as long as it is.
        swords.sorted() shouldBe listOf("bitter_smash", "blizzard", "block_toss", "egg_blaster", "guided_wither_skull", "inferno",
            "needler", "rippling_tsunami", "slime_rocket", "static_laser", "super_squid", "vex_servant", "water_splash")
    }

    "every ability a player can pick has its long text, and all of it shows without opening the chat" {
        val lang = yaml("/data/lang/en.yml")
        val kits = yaml("/data/kits.yml").getMapList("kits").filter { it["userFacing"] != false }
        val ids = kits.flatMap { kit -> (kit["abilities"] as? List<*>).orEmpty().map { (it as Map<*, *>)["id"] as String } }
        fun text(id: String) = flat(lang.getString("cards.$id.text")) ?: flat(lang.getString("abilities.$id.description"))
        ids.filter { text(it) == null } shouldBe emptyList()
        ids.filter { CardText.wrap(text(it)!!).size > CardText.TEXT_LINES } shouldBe emptyList()
        // The Dolphin's three were written long to begin with, and the tool's own text is the card's.
        ids.filter { lang.getString("cards.$it.text") == null } shouldBe listOf("coral_crunch", "rippling_tsunami", "submerge")
        // Nothing is written for an ability no kit has, and it is plain text: no colours, no placeholders.
        val written = lang.getConfigurationSection("cards")!!.getKeys(false)
        written.filter { it !in ids } shouldBe emptyList()
        written.mapNotNull { lang.getString("cards.$it.text") }.filter { Regex("[<>{}\\[\\]]").containsMatchIn(it) } shouldBe emptyList()
        // It says more than the tool does (but for the Polar Bear's fish, whose tool said too much to fit), and it has a number in it.
        written.filter { flat(lang.getString("cards.$it.text"))!!.length <= flat(lang.getString("abilities.$it.description"))!!.length } shouldBe listOf("fish_gun")
        written.filter { !Regex("\\d").containsMatchIn(lang.getString("cards.$it.text")!!) } shouldBe emptyList()
        // A last line of its own is one line.
        written.mapNotNull { flat(lang.getString("cards.$it.cooldown")) }.filter { it.length > CardText.WIDTH } shouldBe emptyList()
        written.filter { lang.getString("cards.$it.cooldown") != null }.sorted() shouldBe listOf("villager_arts", "wool_mine")
    }

    "the numbers on a few cards are the ones the abilities have" {
        val lang = yaml("/data/lang/en.yml")
        val abilities = yaml("/data/abilities.yml").getMapList("abilities").associateBy { it["id"] as String }
        fun number(id: String, key: String) = (abilities.getValue(id)["metadata"] as Map<*, *>)[key].toString().removeSuffix(".0")
        fun card(id: String) = flat(lang.getString("cards.$id.text"))!!
        card("sulphur_bomb").contains("${number("sulphur_bomb", "projectileDamage")} damage") shouldBe true
        card("blink").contains("${number("blink", "teleportDistance")} blocks") shouldBe true
        card("bone_kick").contains("${number("bone_kick", "damage")} damage") shouldBe true
        card("chicken_missile").contains("${number("chicken_missile", "damage")} damage") shouldBe true
        card("cub_carrier").contains("${number("cub_carrier", "cubHealth")} health") shouldBe true
        card("guided_wither_skull").contains("${number("guided_wither_skull", "damage")} damage within ${number("guided_wither_skull", "radius")} blocks") shouldBe true
        card("whirlpool_axe").contains("${number("whirlpool_axe", "damage")} damage") shouldBe true
    }
})
