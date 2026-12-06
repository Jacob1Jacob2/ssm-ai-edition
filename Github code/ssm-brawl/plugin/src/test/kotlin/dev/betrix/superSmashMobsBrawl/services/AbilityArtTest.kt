package dev.betrix.superSmashMobsBrawl.services

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import javax.imageio.ImageIO
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.bukkit.configuration.file.YamlConfiguration

class AbilityArtTest : StringSpec({
    fun yaml(path: String) = YamlConfiguration.loadConfiguration(
        InputStreamReader(requireNotNull(AbilityArtTest::class.java.getResourceAsStream(path)) { "no $path" }, Charsets.UTF_8))
    val (tools, pictures) = AbilityArtRules.read(requireNotNull(AbilityArtTest::class.java.getResourceAsStream("/pack/ability-art.zip")) { "no ability-art.zip" })
    val rubyTint = -1564614
    val hiddenIn = listOf("thirdperson_righthand", "thirdperson_lefthand", "head")

    fun models(of: JsonElement): List<String> = when (of) {
        is JsonObject -> of.entries.flatMap { (key, value) -> if (key == "model" && value is JsonPrimitive) listOf(value.content) else models(value) }
        is JsonArray -> of.flatMap(::models)
        else -> emptyList()
    }

    "every ability of every kit in the menu has a picture, drawn on the tool the ability is on" {
        val kits = yaml("/data/kits.yml").getMapList("kits").filter { it["userFacing"] != false && it["id"] in KitMenuLayout.slots }
        val ids = kits.flatMap { kit -> (kit["abilities"] as? List<*>).orEmpty().map { (it as Map<*, *>)["id"] as String } }.distinct()
        val items = yaml("/data/abilities.yml").getMapList("abilities").associate { it["id"] as String to it["hotbarItem"] as String }
        kits.size shouldBe 26
        ids.size shouldBe 60
        ids.filter { it !in tools } shouldBe emptyList()
        tools.keys.filter { it !in ids } shouldBe emptyList()
        ids.filter { tools[it] != AbilityArtRules.toolOf(items.getValue(it)) } shouldBe emptyList()
        tools.values.groupingBy { it }.eachCount().toSortedMap() shouldBe sortedMapOf("axe" to 26, "bow" to 2, "hoe" to 1, "pickaxe" to 4, "shovel" to 15, "sword" to 12)
    }

    "a tool has its picture with each handle and in diamond, a bow its three pulls, and every picture is the size of the game's own" {
        for ((ability, tool) in tools) {
            val wanted = if (tool == "bow") listOf("", "_pulling_0", "_pulling_1", "_pulling_2") else listOf("", "_gold", "_ruby", "_copper", "_crystal", "_diamond")
            wanted.filter { "$ability$it" !in pictures } shouldBe emptyList()
        }
        pictures.keys.filter { AbilityArtRules.abilityOf(it) !in tools } shouldBe emptyList()
        pictures.size shouldBe 58 * 6 + 2 * 4
        pictures.filter { (_, png) -> ImageIO.read(ByteArrayInputStream(png)).let { it.width != 16 || it.height != 16 } }.keys shouldBe emptySet()
    }

    "a handle in another material changes the handle and nothing else, and no pixel comes or goes" {
        fun pixels(name: String) = ImageIO.read(ByteArrayInputStream(pictures.getValue(name))).let { image -> IntArray(256) { image.getRGB(it % 16, it / 16) } }
        val wrong = ArrayList<String>()
        // (The two the user drew are a hair short of solid, 253 or 254 of 255, as their program saved them:
        // their own files go out untouched, the handles made from them are solid. Nobody can see that.)
        fun there(pixel: Int) = (pixel ushr 24) >= 0x20
        for ((ability, tool) in tools) {
            if (tool == "bow") continue
            val plain = pixels(ability)
            val changed = listOf("_gold", "_ruby", "_copper", "_crystal").map { ending ->
                val other = pixels("$ability$ending")
                // The same pixels are there; only colours differ.
                if ((0 until 256).any { there(plain[it]) != there(other[it]) }) wrong += "$ability$ending has other pixels"
                (0 until 256).filter { there(plain[it]) && (plain[it] and 0xFFFFFF) != (other[it] and 0xFFFFFF) }.toSet()
            }
            // Every material recolours the handle, which is there and is not the whole tool; nothing outside it changes.
            val handle = changed.reduce { all, some -> all + some }
            if (handle.size !in 4 until plain.count(::there)) wrong += "$ability: a handle of ${handle.size} pixels"
            changed.forEachIndexed { index, some -> if (some.size < handle.size - 2) wrong += "$ability: material $index changes ${some.size} of the handle's ${handle.size} pixels" }
        }
        wrong shouldBe emptyList()
    }

    "a tool with the Ability Upgrade is its picture tinted diamond blue: the same pixels, bluer" {
        fun pixels(name: String) = ImageIO.read(ByteArrayInputStream(pictures.getValue(name))).let { image -> IntArray(256) { image.getRGB(it % 16, it / 16) } }
        fun there(pixel: Int) = (pixel ushr 24) >= 0x20
        // How much bluer than red a pixel is.
        fun blue(pixel: Int) = (pixel and 0xFF) - ((pixel shr 16) and 0xFF)
        val wrong = ArrayList<String>()
        for ((ability, tool) in tools) {
            if (tool == "bow") continue
            val plain = pixels(ability)
            val diamond = pixels("${ability}_diamond")
            if ((0 until 256).any { there(plain[it]) != there(diamond[it]) }) wrong += "${ability}_diamond has other pixels"
            val drawn = (0 until 256).filter { there(plain[it]) }
            // The head of the tool is tinted (the wood of the handle is the diamond tool's own, so it stays), and what is tinted is blue.
            val changed = drawn.filter { (plain[it] and 0xFFFFFF) != (diamond[it] and 0xFFFFFF) }
            if (changed.size < 5) wrong += "$ability: only ${changed.size} of ${drawn.size} pixels are tinted"
            if (changed.count { blue(diamond[it]) > 0 } < changed.size * 9 / 10) wrong += "$ability: tinted, but not blue"
        }
        wrong shouldBe emptyList()
    }

    "what a material is drawn with" {
        AbilityArtRules.toolOf("IRON_AXE") shouldBe "axe"
        AbilityArtRules.toolOf("golden_pickaxe") shouldBe "pickaxe"
        AbilityArtRules.toolOf("NETHERITE_SWORD") shouldBe "sword"
        AbilityArtRules.toolOf("DIAMOND_SWORD") shouldBe "sword"
        AbilityArtRules.toolOf("BOW") shouldBe "bow"
        // Nothing is drawn on these: a crossbow is another shape, and no ability tool is stone.
        AbilityArtRules.toolOf("CROSSBOW") shouldBe null
        AbilityArtRules.toolOf("DIAMOND_HELMET") shouldBe null
        AbilityArtRules.toolOf("STONE_AXE") shouldBe null
        AbilityArtRules.toolOf("IRON_INGOT") shouldBe null
        AbilityArtRules.toolOf("NETHER_STAR") shouldBe null
        fun picture(material: String, ability: String, ruby: Boolean = false) = AbilityArtRules.picture(material, ruby, ability, tools, pictures.keys)
        picture("IRON_AXE", "chicken_missile") shouldBe "chicken_missile"
        picture("GOLDEN_AXE", "chicken_missile") shouldBe "chicken_missile_gold"
        picture("COPPER_AXE", "chicken_missile") shouldBe "chicken_missile_copper"
        picture("NETHERITE_AXE", "chicken_missile") shouldBe "chicken_missile_crystal"
        picture("WOODEN_AXE", "chicken_missile") shouldBe "chicken_missile_ruby"
        picture("IRON_AXE", "chicken_missile", ruby = true) shouldBe "chicken_missile_ruby"
        // The Ability Upgrade makes the tool diamond: the picture, tinted.
        picture("DIAMOND_AXE", "chicken_missile") shouldBe "chicken_missile_diamond"
        picture("DIAMOND_SWORD", "egg_blaster") shouldBe "egg_blaster_diamond"
        picture("DIAMOND_SWORD", "chicken_missile") shouldBe null
        picture("IRON_SWORD", "egg_blaster") shouldBe "egg_blaster"
        picture("BOW", "roped_arrow") shouldBe "roped_arrow"
        // A picture fits the tool it was drawn on and no other.
        picture("IRON_SWORD", "chicken_missile") shouldBe null
        picture("NETHERITE_AXE", "egg_blaster") shouldBe null
        picture("CROSSBOW", "roped_arrow") shouldBe null
        picture("IRON_AXE", "not_an_ability") shouldBe null
        AbilityArtRules.abilityOf("needler_gold") shouldBe "needler"
        AbilityArtRules.abilityOf("needler_diamond") shouldBe "needler"
        AbilityArtRules.abilityOf("roped_arrow_pulling_2") shouldBe "roped_arrow"
        AbilityArtRules.abilityOf("wool_mine") shouldBe "wool_mine"
    }

    "the pack draws every tool as the rules say, and an item with nothing written on it as the game does" {
        val files = sortedMapOf<String, ByteArray>()
        // (The unseen models the pack already has for these items: only those are written again.)
        files["assets/ssm/items/unseen_minecraft_iron_axe.json"] = "{}".toByteArray()
        files["assets/ssm/items/unseen_minecraft_bow.json"] = "{}".toByteArray()
        AbilityArtRules.assets(tools, pictures, files, rubyTint, hiddenIn)
        fun tree(path: String) = (Json.parseToJsonElement(files.getValue(path).decodeToString()) as JsonObject)["model"] as JsonObject
        fun case(of: JsonObject, ability: String) = (of["cases"] as JsonArray).map { it as JsonObject }.firstOrNull { (it["when"] as JsonPrimitive).content == ability }?.get("model")
        // A model of the pack's -> the picture it draws; the model and the picture are both there.
        fun pictureOf(model: String): String {
            val name = model.removePrefix("ssm:item/ability/")
            val texture = (((Json.parseToJsonElement(files.getValue("assets/ssm/models/item/ability/$name.json").decodeToString()) as JsonObject)["textures"] as JsonObject)["layer0"] as JsonPrimitive).content
            files.containsKey("assets/ssm/textures/item/ability/${texture.removePrefix("ssm:item/ability/")}.png") shouldBe true
            return texture.removePrefix("ssm:item/ability/")
        }
        for (made in AbilityArtRules.HANDLES.keys) for (tool in AbilityArtRules.TOOLS) {
            val definition = tree("assets/minecraft/items/${made}_$tool.json")
            definition["property"] shouldBe JsonPrimitive("minecraft:custom_model_data")
            // Exactly the game's own definition of the item, for any item that has no ability written on it.
            definition["fallback"].toString() shouldBe """{"type":"minecraft:model","model":"minecraft:item/${made}_$tool"}"""
            for (ability in tools.keys) {
                val want = AbilityArtRules.picture("${made}_$tool".uppercase(), false, ability, tools, pictures.keys)
                case(definition, ability)?.let { pictureOf(models(it).single()) } shouldBe want
            }
        }
        for (tool in AbilityArtRules.TOOLS) {
            val definition = tree("assets/ssm/items/ruby_$tool.json")
            // A Buffed kit's tool with no picture is the iron one through the ruby tint, as before.
            definition["fallback"].toString() shouldBe """{"type":"minecraft:model","model":"minecraft:item/iron_$tool","tints":[{"type":"minecraft:constant","value":$rubyTint}]}"""
            for (ability in tools.keys) case(definition, ability)?.let { pictureOf(models(it).single()) } shouldBe
                AbilityArtRules.picture("IRON_${tool.uppercase()}", true, ability, tools, pictures.keys)
        }
        val bow = tree("assets/minecraft/items/bow.json")
        // The game's own bow, word for word (26.3's items/bow.json).
        bow["fallback"].toString() shouldBe """{"type":"minecraft:condition","property":"minecraft:using_item","on_false":{"type":"minecraft:model","model":"minecraft:item/bow"},""" +
            """"on_true":{"type":"minecraft:range_dispatch","property":"minecraft:use_duration","scale":0.05,"entries":[{"model":{"type":"minecraft:model","model":"minecraft:item/bow_pulling_1"},"threshold":0.65},""" +
            """{"model":{"type":"minecraft:model","model":"minecraft:item/bow_pulling_2"},"threshold":0.9}],"fallback":{"type":"minecraft:model","model":"minecraft:item/bow_pulling_0"}}}"""
        (bow["cases"] as JsonArray).map { ((it as JsonObject)["when"] as JsonPrimitive).content } shouldBe listOf("deaths_grasp", "roped_arrow")
        for (ability in listOf("deaths_grasp", "roped_arrow"))
            models(case(bow, ability)!!).map(::pictureOf).sorted() shouldBe listOf(ability, "${ability}_pulling_0", "${ability}_pulling_1", "${ability}_pulling_2")
        // A bow's pictures sit in the hand as the game's bow does; a tool's as a tool.
        files.getValue("assets/ssm/models/item/ability/roped_arrow_pulling_1.json").decodeToString().contains("\"minecraft:item/bow\"") shouldBe true
        files.getValue("assets/ssm/models/item/ability/chicken_missile_gold.json").decodeToString().contains("\"minecraft:item/handheld\"") shouldBe true
        // An invisible fighter's own tool: nothing in the hand seen from outside, the picture everywhere else.
        for (item in listOf("iron_axe", "bow")) {
            val unseen = Json.parseToJsonElement(files.getValue("assets/ssm/items/unseen_minecraft_$item.json").decodeToString()) as JsonObject
            unseen["hand_animation_on_swap"] shouldBe JsonPrimitive(false)
            val model = unseen["model"] as JsonObject
            model["property"] shouldBe JsonPrimitive("minecraft:display_context")
            model["fallback"] shouldBe tree("assets/minecraft/items/$item.json")
        }
        // (And none is made up for an item the pack had no unseen model of.)
        files.containsKey("assets/ssm/items/unseen_minecraft_iron_sword.json") shouldBe false
        // Nothing else of the game's is touched.
        files.keys.filter { it.startsWith("assets/minecraft/") }.size shouldBe 6 * 5 + 1
    }

    "the Chicken Missile the user drew is in the pack exactly as drawn, and the Egg Blaster is the sword recoloured" {
        fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
        sha(pictures.getValue("chicken_missile")).take(12) shouldBe "4B5827F7BE74"
        // (Its handle in gold is another picture.)
        (sha(pictures.getValue("chicken_missile_gold")) == sha(pictures.getValue("chicken_missile"))) shouldBe false
        // The Egg Blaster was the user's own drawing too, a few pixels off the sword; drawn again on
        // 2026-12-06 at their word, it has the sword's pixels like every other sword here.
        fun shape(name: String) = ImageIO.read(ByteArrayInputStream(pictures.getValue(name))).let { image -> (0 until 256).filter { (image.getRGB(it % 16, it / 16) ushr 24) >= 0x20 } }
        shape("egg_blaster") shouldBe shape("needler")
        shape("egg_blaster").size shouldBe 84
    }

    "Ability Art is on for a player who has never touched the switch" {
        MiscSettings.forget()
        MiscSettings.on(java.util.UUID.randomUUID(), MiscSettings.Option.ABILITY_ART) shouldBe true
        MiscSettings.Option.ABILITY_ART.key shouldBe "ability-art"
    }
})
