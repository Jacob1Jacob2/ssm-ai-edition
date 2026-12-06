package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
import dev.betrix.superSmashMobsBrawl.smash.SmashCatalog
import dev.betrix.superSmashMobsBrawl.smash.SmashItems
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.CustomModelData
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.kyori.adventure.key.Key
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The rules of Ability Art, with nothing of the server in them: which picture a tool is drawn
 * with, and what the resource pack has to hold for that.
 *
 * A picture is the game's own tool with its colours changed and no pixel added or taken away (the
 * user, 2026-12-05: "do not change the amount of pixels only change the color of existing ones to
 * match the theme"), so it is drawn on one kind of tool and fits no other. The handle is left as
 * the tool's own, and is what says what the tool is made of: gold where it is weaker, ruby for a
 * Buffed kit, copper for a Mystery Ability, dark for a Smash Crystal's.
 *
 * A tool with the Ability Upgrade (the arena item that makes it diamond for a few uses) is the one
 * exception to the handle: its whole picture is tinted diamond blue (the user, 2026-12-06: "instead
 * of the tool just being diamond make it also look like the normal item texture ... Just make it
 * blue tinted").
 *
 * The pictures are made by bot-testing\ability-textures (art.txt and ArtTool.java, which writes
 * resources/pack/ability-art.zip): the Chicken Missile the user drew themself is in it exactly as drawn.
 */
object AbilityArtRules {
    val TOOLS = listOf("sword", "axe", "shovel", "pickaxe", "hoe")
    /** What a tool is made of -> the ending of the picture it is drawn with (its handle in that material; all of it in diamond blue). */
    val HANDLES = linkedMapOf("iron" to "", "golden" to "_gold", "copper" to "_copper", "netherite" to "_crystal", "wooden" to RUBY, "diamond" to DIAMOND)
    /** A Buffed kit's: the iron tool drawn as ruby by the pack, or a wooden one for somebody without it. */
    const val RUBY = "_ruby"
    /** A tool with the Ability Upgrade. */
    const val DIAMOND = "_diamond"
    private val ENDING = Regex("(?:_gold|_ruby|_copper|_crystal|_diamond|_pulling_\\d)$")

    /** The kind of tool a material is ("IRON_AXE" -> "axe", "BOW" -> "bow"), or null for one no picture is drawn on. */
    fun toolOf(material: String): String? {
        val name = material.lowercase()
        if (name == "bow") return "bow"
        return name.substringAfter('_', "").takeIf { name.substringBefore('_') in HANDLES && it in TOOLS }
    }

    /** Does a picture drawn on [tool] fit an item of this [material]? */
    fun fits(material: String, tool: String?): Boolean = tool != null && toolOf(material) == tool

    /**
     * The picture an item of this [material] shows for [ability], or null where it shows its own
     * ([ruby]: the item is drawn with the pack's ruby model). What the pack's definitions pick, said again
     * in code: a test holds the two against each other.
     */
    fun picture(material: String, ruby: Boolean, ability: String, tools: Map<String, String>, pictures: Set<String>): String? {
        if (!fits(material, tools[ability])) return null
        val ending = if (ruby) RUBY else HANDLES[material.lowercase().substringBefore('_')] ?: ""
        return "$ability$ending".takeIf { it in pictures } ?: ability.takeIf { it in pictures }
    }

    /** The ability a picture is of ("needler_gold" and "roped_arrow_pulling_1" are the needler's and the roped arrow's). */
    fun abilityOf(picture: String): String = picture.replace(ENDING, "")

    /** What ability-art.zip holds: ability -> the tool it is drawn on (index.txt), and every picture by name. */
    fun read(zip: InputStream): Pair<Map<String, String>, Map<String, ByteArray>> {
        val tools = LinkedHashMap<String, String>()
        val pictures = LinkedHashMap<String, ByteArray>()
        ZipInputStream(zip).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val bytes = input.readBytes()
                if (entry.name == "index.txt") bytes.decodeToString().lines().filter { it.isNotBlank() }.forEach { tools[it.substringBefore(' ')] = it.substringAfter(' ').trim() }
                else if (entry.name.endsWith(".png")) pictures[entry.name.removeSuffix(".png")] = bytes
            }
        }
        return tools to pictures
    }

    private fun model(name: String): JsonObject = buildJsonObject { put("type", "minecraft:model"); put("model", name) }
    private fun art(name: String) = "ssm:item/ability/$name"

    /** Picks by the ability written on the item (the first string of its custom model data); an item with none, or one not listed, is [fallback]. */
    fun select(cases: List<Pair<String, JsonElement>>, fallback: JsonElement): JsonObject = buildJsonObject {
        put("type", "minecraft:select"); put("property", "minecraft:custom_model_data"); put("index", 0)
        putJsonArray("cases") { cases.forEach { (ability, shown) -> addJsonObject { put("when", ability); put("model", shown) } } }
        put("fallback", fallback)
    }

    /** A bow as the game has it: at rest, and the three stages of the pull. [name] gives each one's model. */
    fun bow(name: (String) -> String): JsonObject = buildJsonObject {
        put("type", "minecraft:condition"); put("property", "minecraft:using_item")
        put("on_false", model(name("")))
        putJsonObject("on_true") {
            put("type", "minecraft:range_dispatch"); put("property", "minecraft:use_duration"); put("scale", 0.05)
            putJsonArray("entries") {
                addJsonObject { put("model", model(name("_pulling_1"))); put("threshold", 0.65) }
                addJsonObject { put("model", model(name("_pulling_2"))); put("threshold", 0.9) }
            }
            put("fallback", model(name("_pulling_0")))
        }
    }

    /**
     * The pack's share, into [files] (path -> content).
     *
     * A tool keeps being the item it is. The game's own definition of each tool an ability can be
     * on is replaced by one that looks at the ability written on the item and draws that
     * ability's picture, and draws exactly what the game does for an item with nothing written on
     * it. So nothing changes for any other iron axe, and somebody without the pack sees the plain
     * tool and not a missing model.
     *
     * [rubyTint]: the colour the pack draws an iron tool through for a Buffed kit with no picture.
     * [hiddenIn]: where an unseen fighter's item is not drawn (see items/UnseenGear, whose models
     * for these tools, where [files] has them already, are written again to show the picture too).
     */
    fun assets(tools: Map<String, String>, pictures: Map<String, ByteArray>, files: MutableMap<String, ByteArray>, rubyTint: Int, hiddenIn: List<String>) {
        for ((name, png) in pictures) {
            files["assets/ssm/textures/item/ability/$name.png"] = png
            // (A bow's are the game's bow with another picture: how it sits in the hand comes with it.)
            val parent = if (tools[abilityOf(name)] == "bow") "minecraft:item/bow" else "minecraft:item/handheld"
            files["assets/ssm/models/item/ability/$name.json"] = """{"parent":"$parent","textures":{"layer0":"${art(name)}"}}""".toByteArray()
        }
        fun drawnOn(tool: String) = tools.filterValues { it == tool }.keys.sorted()
        fun write(path: String, tree: JsonObject) { files[path] = buildJsonObject { put("model", tree) }.toString().toByteArray() }
        fun unseen(item: String, tree: JsonObject) {
            val path = "assets/ssm/items/unseen_minecraft_$item.json"
            if (path !in files) return
            files[path] = buildJsonObject {
                put("hand_animation_on_swap", false)
                putJsonObject("model") {
                    put("type", "minecraft:select"); put("property", "minecraft:display_context")
                    putJsonArray("cases") { addJsonObject {
                        putJsonArray("when") { hiddenIn.forEach { add(it) } }
                        putJsonObject("model") { put("type", "minecraft:empty") }
                    } }
                    put("fallback", tree)
                }
            }.toString().toByteArray()
        }
        fun cases(tool: String, ending: String) = drawnOn(tool).mapNotNull { ability ->
            ("$ability$ending".takeIf { it in pictures } ?: ability.takeIf { it in pictures })?.let { ability to model(art(it)) }
        }
        for (tool in TOOLS) {
            for ((made, ending) in HANDLES) {
                val tree = select(cases(tool, ending), model("minecraft:item/${made}_$tool"))
                write("assets/minecraft/items/${made}_$tool.json", tree)
                unseen("${made}_$tool", tree)
            }
            write("assets/ssm/items/ruby_$tool.json", select(cases(tool, RUBY), buildJsonObject {
                put("type", "minecraft:model"); put("model", "minecraft:item/iron_$tool")
                putJsonArray("tints") { addJsonObject { put("type", "minecraft:constant"); put("value", rubyTint) } }
            }))
        }
        val bows = select(drawnOn("bow").filter { it in pictures }.map { ability -> ability to bow { art("$ability$it") } }, bow { "minecraft:item/bow$it" })
        write("assets/minecraft/items/bow.json", bows)
        unseen("bow", bows)
    }
}

/**
 * Ability Art: an ability's tool drawn as the ability (the user, 2026-12-05: "each ability item
 * should have a custom texture (toggleable in /settings) where it looks like the ability so for
 * example I did the chicken missile here it looks like a chicken").
 *
 * It is a look and nothing else. The tool is the same item with the same marks on it; the name of
 * its ability is written on it once more, where the resource pack reads it ([AbilityArtRules.assets]).
 *
 * Each player has their own switch (Misc Settings, on to begin with), and it is about what THEY
 * hold: with it off their tools are the plain ones, to themself and to whoever looks at them. A
 * bot's tools follow the switch of whoever hosts its match.
 */
object AbilityArt : KoinComponent {
    private val minigames: MinigameService by inject()

    /** The icon of the switch in Misc Settings: the first one the user drew. */
    val ICON: Key = Key.key("ssm", "ability_art")
    private const val ICON_PICTURE = "chicken_missile"
    private val abilityKey = NamespacedKey("super-smash-mobs-brawl", "abilityid")

    private val bundle by lazy { AbilityArtRules.read(requireNotNull(javaClass.getResourceAsStream("/pack/ability-art.zip")) { "no pack/ability-art.zip in the jar" }) }
    /** Every ability that has a picture -> the tool it is drawn on. */
    val tools: Map<String, String> get() = bundle.first
    val pictures: Set<String> get() = bundle.second.keys

    /** The switch's icon, before the selected icons are made (so that it gets one). */
    fun addIcon(files: MutableMap<String, ByteArray>) {
        files["assets/ssm/items/${ICON.value()}.json"] = """{"model":{"type":"minecraft:model","model":"ssm:item/ability/$ICON_PICTURE"}}""".toByteArray()
    }

    /** Everything else, after the ruby tools and the unseen models are in [files]. */
    fun addAssets(files: MutableMap<String, ByteArray>) = AbilityArtRules.assets(tools, bundle.second, files,
        ResourcePackService.RUBY_TINT, dev.betrix.superSmashMobsBrawl.items.UnseenGear.HIDDEN_IN)

    /** Are [player]'s tools drawn as their abilities? Their own switch; a bot in a match has its host's. */
    fun wanted(player: Player): Boolean {
        val whose = if (BotManager.isBot(player)) minigames.getMinigameForPlayer(player)?.host ?: player.uniqueId else player.uniqueId
        return MiscSettings.on(whose, MiscSettings.Option.ABILITY_ART)
    }

    /** The ability whose picture is written on [item], if one is. */
    fun written(item: ItemStack?): String? =
        item?.takeIf { !it.type.isAir }?.getData(DataComponentTypes.CUSTOM_MODEL_DATA)?.strings()?.firstOrNull()?.takeIf { it in tools }

    /**
     * The ability a tool is for: a kit's own tool or a borrowed one, one carried about the lobby,
     * a Smash Crystal's (the ability it powers up). Not a sword out of a chest that does a kit's
     * ability: that is the thing that was found, and looks it.
     */
    fun abilityOf(item: ItemStack?): String? {
        val data = item?.takeIf { !it.type.isAir && it.hasItemMeta() }?.itemMeta?.persistentDataContainer ?: return null
        data.get(SmashItems.POWER, PersistentDataType.STRING)?.let { key -> return SmashCatalog.specs.firstOrNull { it.key == key }?.ability }
        data.get(KitPresentation.cardKey, PersistentDataType.STRING)?.let { return it.substringAfter(':') }
        if (data.has(ChestLoot.KEY, PersistentDataType.STRING)) return null
        return data.get(abilityKey, PersistentDataType.STRING)
    }

    /** Writes [ability]'s picture on [item], or takes a picture off it ([show] false, or one that does not fit this tool). True when that changed the item. */
    private fun stamp(item: ItemStack, ability: String?, show: Boolean): Boolean {
        val now = written(item)
        val want = ability?.takeIf { show && AbilityArtRules.fits(item.type.name, tools[it]) }
        if (want == now) return false
        if (want == null) item.resetData(DataComponentTypes.CUSTOM_MODEL_DATA)
        else item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addString(want).build())
        return true
    }

    /** [item], the tool of [ability] in [player]'s hands, as their switch has it. (The same item, changed: it is handed back for the caller's convenience.) */
    fun dress(player: Player, item: ItemStack, ability: String?): ItemStack {
        stamp(item, ability, wanted(player))
        return item
    }

    /** The picture [item] is drawn with for somebody who has the pack, or null for the item's own. */
    fun shown(item: ItemStack?): String? {
        val ability = written(item) ?: return null
        val ruby = item!!.getData(DataComponentTypes.ITEM_MODEL)?.let { it.namespace() == "ssm" && it.value().startsWith("ruby_") } == true
        return AbilityArtRules.picture(item.type.name, ruby, ability, tools, pictures)
    }

    /**
     * [player] switched Ability Art: what they hold is shown the other way from now, and so is
     * what the bots of a match they host hold.
     */
    fun refresh(player: Player) {
        redraw(player)
        val game = minigames.getMinigameForPlayer(player) ?: return
        if (game.host == player.uniqueId) game.allPlayers().mapNotNull { it.player }.filter { BotManager.isBot(it) }.forEach(::redraw)
    }

    /**
     * Every tool of [player]'s as their switch has it now, each where it is: nothing is moved, and
     * no slot is written that did not hold that same tool. What is put away to come back later
     * changes with it (the copy an ability takes its tool out by when the kit ends, the hotbar a
     * Smash Crystal keeps), so that what comes back is still the tool that is looked for.
     */
    fun redraw(player: Player) {
        val show = wanted(player)
        KitService.getKitForPlayer(player)?.redrawTools()
        SmashService.session(player)?.redress { stamp(it, abilityOf(it), show) }
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            val item = inventory.getItem(slot)?.takeIf { !it.type.isAir } ?: continue
            if (stamp(item, abilityOf(item) ?: continue, show)) inventory.setItem(slot, item)
        }
        val held = player.itemOnCursor
        if (!held.type.isAir) abilityOf(held)?.let { if (stamp(held, it, show)) player.setItemOnCursor(held) }
    }
}
