package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.SuperSmashMobsBrawl
import dev.betrix.superSmashMobsBrawl.gui.BrawlGui.Companion.openInventory
import dev.betrix.superSmashMobsBrawl.gui.brawlGui
import dev.betrix.superSmashMobsBrawl.models.brawlData.GameMapDef
import io.papermc.paper.datacomponent.DataComponentTypes
import java.io.File
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The Other Gamemodes menu, opened from Game Settings: SSM Domination, Skywars and Survival Games.
 *
 * It is laid out as the user drew it (a "Large Chest" of 2026-11-30): a row a mode, the mode's own
 * item in the second slot, an eye of ender for "any map" in the fourth and its five maps after
 * that; a redstone block to go back and an emerald block to play. Everything picked in Game
 * Settings goes for these too; the number of players picked there is a share of the mode's own
 * size ([OtherMode.playersFor]).
 *
 * What a player picked here (the mode, and a map for each mode) is kept apart from their game
 * setup, in other-gamemodes.properties.
 */
object OtherGamemodes : KoinComponent {
    private val plugin: SuperSmashMobsBrawl by inject()
    private val dataService: DataService by inject()

    /** A player's choices: the mode last picked, and for each mode a map of it, or null for any. */
    data class Choice(var mode: OtherMode = OtherMode.DOMINATION, val maps: MutableMap<OtherMode, String> = mutableMapOf(),
        /** Chest Items: how full the chests of Skywars and Survival Games are (LootRules.CHEST_LEVELS), whatever Items says in Game Settings. */
        var chests: Int = dev.betrix.superSmashMobsBrawl.minigames.LootRules.CHEST_DEFAULT,
        /**
         * The map modifiers of these modes, apart from the ones Choose Map has for the normal game
         * (the user plays that with Reverse on; here they start off): the four eyes beside the chest.
         */
        var reverse: ReverseMode = ReverseMode.OFF, var reflect: ReflectMode = ReflectMode.OFF, var scale: MapScale = MapScale.NORMAL)

    private val choices = ConcurrentHashMap<UUID, Choice>()
    private var file: File? = null

    /** Kept out of the public backup (see .gitignore). */
    const val FILE = "other-gamemodes.properties"

    fun choiceOf(player: UUID): Choice = choices.getOrPut(player) { Choice() }

    fun setup(folder: File) {
        val saved = File(folder, FILE)
        file = saved
        choices.clear()
        if (!saved.exists()) return
        val props = Properties()
        saved.inputStream().use { props.load(it) }
        for (name in props.stringPropertyNames()) {
            val id = runCatching { UUID.fromString(name) }.getOrNull() ?: continue
            choices[id] = restore(props.getProperty(name))
        }
    }

    /** "dom,dom=dom_civilization,sg=sg_fallout": the mode, then the maps picked (a mode left on "any" is not listed). */
    fun store(choice: Choice): String =
        (listOf(choice.mode.id) + choice.maps.entries.sortedBy { it.key.ordinal }.map { "${it.key.id}=${it.value}" } +
            // (Chest Items only when it is not what it starts as: a file written before there was such a thing reads the same.)
            (if (choice.chests != dev.betrix.superSmashMobsBrawl.minigames.LootRules.CHEST_DEFAULT) listOf("$CHESTS=${choice.chests}") else emptyList()) +
            // (And a map modifier only when it is on.)
            listOfNotNull("$REVERSE=${choice.reverse.name.lowercase()}".takeIf { choice.reverse != ReverseMode.OFF },
                "$REFLECT=${choice.reflect.name.lowercase()}".takeIf { choice.reflect != ReflectMode.OFF },
                "$SIZE=${choice.scale.name.lowercase()}".takeIf { choice.scale != MapScale.NORMAL })).joinToString(",")
    private const val CHESTS = "chests"
    private const val REVERSE = "reverse"
    private const val REFLECT = "reflect"
    private const val SIZE = "size"

    fun restore(saved: String): Choice {
        val parts = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val choice = Choice(OtherMode.of(parts.firstOrNull()) ?: OtherMode.DOMINATION)
        for (part in parts.drop(1)) {
            val value = part.substringAfter('=', "")
            when (part.substringBefore('=')) {
                CHESTS -> { value.toIntOrNull()?.takeIf { it in dev.betrix.superSmashMobsBrawl.minigames.LootRules.CHEST_LEVELS }?.let { choice.chests = it }; continue }
                REVERSE -> { ReverseMode.entries.find { it.name.equals(value, true) }?.let { choice.reverse = it }; continue }
                REFLECT -> { ReflectMode.entries.find { it.name.equals(value, true) }?.let { choice.reflect = it }; continue }
                SIZE -> { MapScale.entries.find { it.name.equals(value, true) }?.let { choice.scale = it }; continue }
            }
            val mode = OtherMode.of(part.substringBefore('=')) ?: continue
            part.substringAfter('=', "").takeIf { it.isNotBlank() }?.let { choice.maps[mode] = it }
        }
        return choice
    }

    private fun save() {
        val target = file ?: return
        val props = Properties()
        choices.forEach { (id, choice) -> props.setProperty(id.toString(), store(choice)) }
        target.parentFile?.mkdirs()
        target.outputStream().use { props.store(it, "SSM AI Edition - what each player picked in Other Gamemodes") }
    }

    // ------------------------------------------------------------------ the menu

    /** The row of the menu each mode has (the first slot of it), top to bottom. */
    fun rowOf(mode: OtherMode): Int = mode.ordinal * 18
    const val MODE_COLUMN = 1
    const val RANDOM_COLUMN = 3
    const val FIRST_MAP_COLUMN = 4
    const val MAPS_A_ROW = 5
    const val BACK_SLOT = 45
    const val PLAY_SLOT = 47
    const val CHESTS_SLOT = 49
    /** The map modifiers, in the four slots right of the chest (the user, 2026-12-06: "theres 4 slots next to the chest which is perfect spot to put the reverse, flip, big or small"). */
    const val REVERSE_SLOT = 50
    const val REFLECT_SLOT = 51
    const val BIGGER_SLOT = 52
    const val SMALLER_SLOT = 53

    /**
     * Why a mode cannot be played on a map made this size, or null where it can. A button of the
     * menu that would do nothing says so and is dark, and the match is played at the map's own size.
     */
    fun refused(mode: OtherMode, scale: MapScale): String? = null

    /** The size a match of [mode] is played at with [choice]: the one picked, if the mode can have it. */
    fun scaleFor(mode: OtherMode, choice: Choice): MapScale = choice.scale.takeIf { refused(mode, it) == null } ?: MapScale.NORMAL

    /**
     * The maps a mode is to have and the block each is shown as, in the order of the user's
     * picture, for as long as a map is not installed yet: its block is there, dark.
     */
    private val PLANNED: Map<OtherMode, List<Pair<String, Material>>> = mapOf(
        // (Six of these are the user's corrections of 2026-12-01 to what I had read off the picture:
        // Old Village jungle planks, Roots stone, Spire birch planks, Fallout bricks, Riverton Castle
        // stone bricks, Tropia jungle leaves. A map's own "map info.txt" says the same.)
        OtherMode.DOMINATION to listOf("Civilization" to Material.TERRACOTTA, "Gulley Revamp" to Material.GRASS_BLOCK, "Old Village" to Material.JUNGLE_PLANKS,
            "Pyramid Remastered" to Material.SANDSTONE, "Twin Peaks Extreme" to Material.SNOW_BLOCK),
        OtherMode.SKYWARS to listOf("Aztec" to Material.POLISHED_ANDESITE, "Domes" to Material.QUARTZ_BLOCK, "Refuge" to Material.DARK_PRISMARINE,
            "Roots" to Material.STONE, "Spire" to Material.BIRCH_PLANKS),
        OtherMode.SURVIVAL_GAMES to listOf("Aztec Islands" to Material.LAVA, "Fallout" to Material.BRICKS, "Riverton Castle" to Material.STONE_BRICKS,
            "Shattered Kingdom" to Material.OAK_PLANKS, "Tropia" to Material.JUNGLE_LEAVES),
    )

    private fun plain(text: String, color: NamedTextColor) = Component.text(text, color).decoration(TextDecoration.ITALIC, false)

    private fun item(material: Material, name: String, color: NamedTextColor, lore: List<Component>, selected: Boolean = false): ItemStack {
        // Lava has no item form: a magma block, drawn as lava by the resource pack (as in Choose Map).
        val lava = material == Material.LAVA
        return ItemStack.of(if (lava) Material.MAGMA_BLOCK else material.takeIf { it.isItem } ?: Material.PAPER).apply {
            editMeta {
                it.displayName(plain(name, color))
                it.lore(lore)
                it.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES)
            }
            if (lava) setData(DataComponentTypes.ITEM_MODEL, ResourcePackService.LAVA_BLOCK_MODEL)
            setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, selected)
        }
    }

    private fun gray(text: String) = plain(text, NamedTextColor.GRAY)

    /** The block a map is shown as: the `icon:` of its "map info.txt", a block's name in words or as the game spells it. */
    fun iconOf(map: GameMapDef): Material =
        map.icon?.trim()?.uppercase()?.replace(' ', '_')?.let { Material.matchMaterial(it) } ?: Material.PAPER

    fun mapsOf(mode: OtherMode): List<GameMapDef> = dataService.getModeMaps(mode.id).take(MAPS_A_ROW)

    /** The map of [mode] this player has picked, if it is still one of the mode's maps; null is "any map". */
    fun pickedMap(player: UUID, mode: OtherMode): GameMapDef? =
        choiceOf(player).maps[mode]?.let { id -> mapsOf(mode).firstOrNull { it.id == id } }

    fun openMenu(player: Player) {
        val choice = choiceOf(player.uniqueId)
        // A mode with no map installed cannot be the one picked.
        if (mapsOf(choice.mode).isEmpty()) OtherMode.entries.firstOrNull { mapsOf(it).isNotEmpty() }?.let { choice.mode = it }
        val gui = brawlGui(Component.text("Other Gamemodes"), 54, selectionEffects = true) {
            onClick { isCancelled = true }
            for (slot in 0 until 54) set(slot, item(Material.GRAY_STAINED_GLASS_PANE, "", NamedTextColor.GRAY, emptyList()))
            for (mode in OtherMode.entries) {
                val row = rowOf(mode)
                val maps = mapsOf(mode)
                val current = choice.mode == mode
                val picked = pickedMap(player.uniqueId, mode)
                if (maps.isEmpty()) {
                    // Not installed yet: the row is there as it will be, dark.
                    set(row + MODE_COLUMN, MenuIcons.dark(item(mode.icon, mode.label, NamedTextColor.DARK_GRAY, listOf(gray("Coming soon"))))) { unavailable(player) }
                    set(row + RANDOM_COLUMN, MenuIcons.dark(randomItem("Random Map", NamedTextColor.DARK_GRAY, listOf(gray("Coming soon")), false))) { unavailable(player) }
                    PLANNED.getValue(mode).forEachIndexed { index, (name, block) ->
                        set(row + FIRST_MAP_COLUMN + index, MenuIcons.dark(item(block, name, NamedTextColor.DARK_GRAY, listOf(gray("Coming soon"))))) { unavailable(player) }
                    }
                    continue
                }
                // (How many will play, and that it is the Players row of Game Settings that says so.)
                val sized = GameSetupService.setupOf(player).let { s ->
                    if (s.playersRandom) listOf(plain("Players: 25% to 100% of ${mode.players}", NamedTextColor.YELLOW))
                    else listOf(plain("Players: ${mode.playersFor(s.players)} of ${mode.players} (${OtherMode.percent(s.players)}%)", NamedTextColor.YELLOW))
                } + gray("Set by Players in Game Settings")
                set(row + MODE_COLUMN, item(mode.icon, mode.label, NamedTextColor.AQUA,
                    mode.about.map(::gray) + sized + footer(current, "Selected", "Click to select"), current)) { pick(player, mode, choice.maps[mode]) }
                set(row + RANDOM_COLUMN, randomItem("Random Map", NamedTextColor.LIGHT_PURPLE,
                    listOf(gray("Any ${mode.label} map")) + footer(current && picked == null, "Chosen", "Click to choose"), current && picked == null)) { pick(player, mode, null) }
                maps.forEachIndexed { index, map ->
                    val mine = current && picked?.id == map.id
                    set(row + FIRST_MAP_COLUMN + index, item(iconOf(map), map.displayName ?: map.id, NamedTextColor.GOLD,
                        picture(player, map) + footer(mine, "Chosen", "Click to choose"), mine)) { pick(player, mode, map.id) }
                }
            }
            set(BACK_SLOT, item(Material.REDSTONE_BLOCK, "Back", NamedTextColor.RED, listOf(gray("Back to Game Settings")))) { GameSetupService.openMenu(player) }
            // How full the chests of the two chest modes are: their own setting, apart from Items in Game Settings.
            val rules = dev.betrix.superSmashMobsBrawl.minigames.LootRules
            set(CHESTS_SLOT, item(Material.CHEST, "Chest Items", NamedTextColor.YELLOW, listOf(
                plain(rules.chestLabel(choice.chests), if (choice.chests > 0) NamedTextColor.GREEN else NamedTextColor.RED),
                gray("In SSM Skywars and SSM Survival Games")) + footer(false, "", "Click to change"), choice.chests > 0)) {
                choice.chests = rules.chestNext(choice.chests, back = isRightClick)
                save()
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.6f, 1.2f)
                openMenu(player)
            }
            // The map modifiers of these three modes: the same four eyes as Choose Map has, kept apart from those.
            fun modifier(slot: Int, name: String, model: net.kyori.adventure.key.Key, active: Boolean, about: String, refused: String? = null, click: () -> Unit) {
                val eye = ItemStack.of(Material.ENDER_EYE).apply {
                    editMeta {
                        it.displayName(plain(name, if (refused != null) NamedTextColor.DARK_GRAY else if (active) NamedTextColor.AQUA else NamedTextColor.GRAY))
                        it.lore(listOf(gray(about)) + if (refused != null) listOf(plain(refused, NamedTextColor.RED)) else footer(false, "", "Click to change"))
                    }
                    setData(DataComponentTypes.ITEM_MODEL, model)
                    setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, active && refused == null)
                }
                set(slot, if (refused != null) MenuIcons.dark(eye) else eye) {
                    if (refused != null) return@set unavailable(player)
                    click()
                    save()
                    player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.6f, 1.2f)
                    openMenu(player)
                }
            }
            modifier(REVERSE_SLOT, "Reverse: ${choice.reverse.label}", ResourcePackService.REVERSE_EYE_MODEL, choice.reverse != ReverseMode.OFF,
                "Mirror the whole map") { choice.reverse = ReverseMode.entries[(choice.reverse.ordinal + 1) % ReverseMode.entries.size] }
            modifier(REFLECT_SLOT, "Reflect: ${choice.reflect.label}", net.kyori.adventure.key.Key.key("ssm", "eye_reflect"), choice.reflect != ReflectMode.OFF,
                "Keep one half and mirror it") { choice.reflect = ReflectMode.entries[(choice.reflect.ordinal + 1) % ReflectMode.entries.size] }
            modifier(BIGGER_SLOT, "2× Bigger: ${if (choice.scale == MapScale.BIG) "On" else "Off"}", net.kyori.adventure.key.Key.key("ssm", "eye_expand"), choice.scale == MapScale.BIG,
                "Twice the size", refused(choice.mode, MapScale.BIG)) { choice.scale = if (choice.scale == MapScale.BIG) MapScale.NORMAL else MapScale.BIG }
            modifier(SMALLER_SLOT, "2× Smaller: ${if (choice.scale == MapScale.SMALL) "On" else "Off"}", net.kyori.adventure.key.Key.key("ssm", "eye_shrink"), choice.scale == MapScale.SMALL,
                "Half the size", refused(choice.mode, MapScale.SMALL)) { choice.scale = if (choice.scale == MapScale.SMALL) MapScale.NORMAL else MapScale.SMALL }
            val mode = choice.mode
            val playable = mapsOf(mode).isNotEmpty()
            if (playable) set(PLAY_SLOT, item(Material.EMERALD_BLOCK, "Play", NamedTextColor.GREEN, listOf(
                gray("${mode.label}: ${pickedMap(player.uniqueId, mode)?.let { it.displayName ?: it.id } ?: "random map"}"),
                gray(GameSetupService.setupOf(player).let { s -> if (s.playersRandom) "A random number of players" else "${mode.playersFor(s.players)} of ${mode.players} players" })))) {
                player.closeInventory()
                start(player)
            } else set(PLAY_SLOT, MenuIcons.dark(item(Material.EMERALD_BLOCK, "Play", NamedTextColor.DARK_GRAY, listOf(gray("No maps installed"))))) { unavailable(player) }
        }
        player.openInventory(gui)
    }

    private fun footer(on: Boolean, yes: String, no: String): List<Component> =
        listOf(Component.empty(), if (on) plain(yes, NamedTextColor.GREEN) else plain(no, NamedTextColor.AQUA))

    private fun randomItem(name: String, color: NamedTextColor, lore: List<Component>, selected: Boolean) =
        item(Material.ENDER_EYE, name, color, lore, selected).apply { setData(DataComponentTypes.ITEM_MODEL, ResourcePackService.GREEN_EYE_MODEL) }

    /** The map's picture, drawn by the resource pack's font, for a player who has the pack (as in Choose Map). */
    private fun picture(player: Player, map: GameMapDef): List<Component> {
        val glyph = ResourcePackService.glyphFor(map.id)?.takeIf { ResourcePackService.hasPack(player) } ?: return emptyList()
        return listOf(Component.text(glyph).font(ResourcePackService.MAP_FONT).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none())
            .decoration(TextDecoration.ITALIC, false)) + List(ResourcePackService.PICTURE_BLANK_LINES) { Component.empty() }
    }

    private fun unavailable(player: Player) = player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_BASS, 0.4f, 0.7f)

    /** Picks a mode and, for it, a map ([map] null is "any"). */
    fun pick(player: Player, mode: OtherMode, map: String?) {
        val choice = choiceOf(player.uniqueId)
        choice.mode = mode
        if (map == null) choice.maps.remove(mode) else choice.maps[mode] = map
        save()
        player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.6f, 1.2f)
        openMenu(player)
    }

    // ------------------------------------------------------------------ starting

    /**
     * The setup a match of [mode] is played with: everything [base] has from Game Settings, with
     * the mode's own number of players, its own map, and what the mode fixes (two teams in
     * Domination, one life in the other two). The map modifiers are the modes' own ([modifiers],
     * the four eyes of this menu; none for a match that names none), not the ones Choose Map has
     * for the normal game. (They were off altogether, by the user's "Off for now" of 2026-11-30,
     * until 2026-12-06: "now the map modifiers lets add them here".)
     */
    fun setupFor(base: GameSetupService.Setup, mode: OtherMode, map: String?, random: kotlin.random.Random = kotlin.random.Random.Default, chests: Int? = null,
                 modifiers: Choice? = null): GameSetupService.Setup = base.copy().apply {
        this.mode = mode
        modeMap = map
        // ([chests]: Chest Items as the player has it; null for a match that goes by the Items setting, as a test's does.)
        chestSeconds = chests.takeIf { mode.weakened }
        // The number picked in Game Settings is a share of the mode's own size; Random is any of the four.
        players = mode.playersFor(if (base.playersRandom) GameSetupService.PLAYER_COUNTS.random(random) else base.players)
        playersRandom = false
        if (mode.oneLife) lives = 1
        if (mode.alwaysTeams) matchMode = MatchMode.TEAMS
        reverseMode = modifiers?.reverse ?: ReverseMode.OFF
        reflectMode = modifiers?.reflect ?: ReflectMode.OFF
        mapScale = modifiers?.let { scaleFor(mode, it) } ?: MapScale.NORMAL
    }

    fun start(player: Player) {
        val choice = choiceOf(player.uniqueId)
        val mode = choice.mode
        if (mapsOf(mode).isEmpty()) {
            player.sendMessage(plain("${mode.label} has no maps installed yet.", NamedTextColor.YELLOW))
            return
        }
        GameSetupService.startGame(player, setupFor(GameSetupService.setupOf(player), mode, pickedMap(player.uniqueId, mode)?.id, chests = choice.chests, modifiers = choice))
    }
}
