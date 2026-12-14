package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.gui.BrawlGui.Companion.openInventory
import dev.betrix.superSmashMobsBrawl.gui.brawlGui
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.io.File
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The odds and ends a player can switch for themselves, from the Misc Settings button of Game
 * Settings: their Auto L (kept by [AutoL], as before), whether a bot may rage quit a match they
 * host, whether they get the server's resource pack, and whether their ability tools are drawn as
 * their abilities. Each has a default, and only what a player changed is written down.
 */
object MiscSettings {
    enum class Option(val key: String, val default: Boolean) {
        /** In a match this player hosts, a bot having a bad game may walk out of it, now and then (see bots/RageQuit). */
        RAGE_QUITS("rage-quits", false),
        /** This player is sent the server's resource pack (see [ResourcePackService]). */
        RESOURCE_PACK("resource-pack", true),
        /** This player's ability tools are drawn as their abilities, and so are the tools of the bots in a match they host (see [AbilityArt]). */
        ABILITY_ART("ability-art", true),
        /** This player has every crystal and item, none of it used up, and an air jump that is not spent (see [OpMode]). */
        OP_MODE("op-mode", false),
    }

    private val chosen = ConcurrentHashMap<Pair<UUID, Option>, Boolean>()
    private var file: File? = null

    fun on(player: UUID, option: Option): Boolean = chosen[player to option] ?: option.default

    fun set(player: UUID, option: Option, value: Boolean) {
        chosen[player to option] = value
        save()
    }

    /** Reads what everybody chose out of [folder], and keeps it there from now on. */
    fun setup(folder: File) {
        val saved = File(folder, FILE)
        file = saved
        chosen.clear()
        if (!saved.exists()) return
        val props = Properties()
        saved.inputStream().use { props.load(it) }
        for (name in props.stringPropertyNames()) {
            val id = runCatching { UUID.fromString(name.substringBefore('.')) }.getOrNull() ?: continue
            val option = Option.entries.find { it.key == name.substringAfter('.') } ?: continue
            chosen[id to option] = props.getProperty(name).toBoolean()
        }
    }

    /** Tests: nobody has chosen anything, and nothing is written anywhere. */
    internal fun forget() { chosen.clear(); file = null }

    private fun save() {
        val target = file ?: return
        val props = Properties()
        chosen.forEach { (who, on) -> props.setProperty("${who.first}.${who.second.key}", on.toString()) }
        target.parentFile?.mkdirs()
        target.outputStream().use { props.store(it, "SSM AI Edition - what each player switched in Misc Settings") }
    }

    /** A player's choices: kept out of the public backup (see .gitignore). */
    const val FILE = "misc-settings.properties"

    /** What a player is told in chat when they join: this menu is a command, not a button of Game Settings. */
    val JOIN_LINE: Component = Component.text("Settings> ", NamedTextColor.BLUE)
        .append(Component.text("Type ", NamedTextColor.GRAY))
        .append(Component.text("/settings", NamedTextColor.YELLOW))
        .append(Component.text(" for Auto L, OP Mode, the resource pack and more.", NamedTextColor.GRAY))

    // ------------------------------------------------------------------ the menu

    const val AUTO_L_SLOT = 9
    const val RAGE_QUITS_SLOT = 11
    const val RESOURCE_PACK_SLOT = 13
    const val ABILITY_ART_SLOT = 15
    const val BOT_CHAT_SLOT = 17
    /** (By itself in the middle of the bottom row: the row above is full.) */
    const val OP_MODE_SLOT = 22

    private fun button(material: Material, name: String, on: Boolean, vararg about: String) = ItemStack.of(material).apply {
        editMeta {
            it.displayName(Component.text("$name: ", NamedTextColor.YELLOW)
                .append(Component.text(if (on) "On" else "Off", if (on) NamedTextColor.GREEN else NamedTextColor.RED))
                .decoration(TextDecoration.ITALIC, false))
            it.lore((about.toList() + "Click to turn ${if (on) "off" else "on"}").map { line -> Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) })
        }
        setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, on)
    }

    fun openMenu(player: Player) {
        val id = player.uniqueId
        fun click(on: Boolean) = player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.6f, if (on) 1.4f else 0.9f)
        player.openInventory(brawlGui(Component.text("Misc Settings"), 27, selectionEffects = true) {
            onClick { isCancelled = true }
            // (Five across the middle row, a gap between each.)
            val autoL = AutoL.on(id)
            set(AUTO_L_SLOT, button(Material.NAME_TAG, "Auto L", autoL, "Says L in chat after each of your kills")) {
                click(AutoL.toggle(id)); openMenu(player)
            }
            val quits = on(id, Option.RAGE_QUITS)
            set(RAGE_QUITS_SLOT, button(Material.IRON_DOOR, "Bot Rage Quits", quits, "Once in a while a bot leaves mid-match")) {
                set(id, Option.RAGE_QUITS, !quits); click(!quits); openMenu(player)
            }
            val pack = on(id, Option.RESOURCE_PACK)
            set(RESOURCE_PACK_SLOT, button(Material.PAINTING, "Resource Pack", pack, "Map pictures and menu icons")) {
                set(id, Option.RESOURCE_PACK, !pack); click(!pack)
                // (The pack is taken off or asked for now, not at the next join.)
                ResourcePackService.apply(player)
                openMenu(player)
            }
            val art = on(id, Option.ABILITY_ART)
            set(ABILITY_ART_SLOT, button(Material.IRON_AXE, "Ability Art", art, "Ability tools look like their ability").apply {
                editMeta { it.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES) }
                // (The button is one of them: the Chicken Missile's. A plain axe for somebody without the pack, who would see a missing model.)
                if (ResourcePackService.hasPack(player)) setData(DataComponentTypes.ITEM_MODEL, AbilityArt.ICON)
            }) {
                set(id, Option.ABILITY_ART, !art); click(!art)
                // (The tools in their hands change now, mid-match too.)
                AbilityArt.refresh(player)
                openMenu(player)
            }
            // (The server's, not this player's: who writes the bots' chat, and its word filter. See [BotChatMenu].)
            set(BOT_CHAT_SLOT, BotChatMenu.button(player)) { BotChatMenu.open(player) }
            // (Anybody's to switch: the user, 2026-12-13. What it does is said in chat when it is clicked, not here.)
            val op = on(id, Option.OP_MODE)
            set(OP_MODE_SLOT, button(Material.NETHER_STAR, "OP Mode", op, "Every crystal and item, never used up,", "and endless double jumps")) {
                set(id, Option.OP_MODE, !op); click(!op)
                OpMode.switched(player, !op)
                openMenu(player)
            }
            // (It is opened with /settings now, from anywhere: there is no menu to go back to.)
            set(18, ItemStack.of(Material.REDSTONE_BLOCK).apply {
                editMeta { it.displayName(Component.text("Close", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false)) }
            }) { player.closeInventory() }
        })
    }
}
