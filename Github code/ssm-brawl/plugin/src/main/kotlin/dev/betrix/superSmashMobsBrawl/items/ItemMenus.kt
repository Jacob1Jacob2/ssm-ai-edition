package dev.betrix.superSmashMobsBrawl.items

import dev.betrix.superSmashMobsBrawl.gui.brawlGui
import dev.betrix.superSmashMobsBrawl.gui.BrawlGui.Companion.openInventory
import dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
import dev.betrix.superSmashMobsBrawl.minigames.LootRules
import dev.betrix.superSmashMobsBrawl.services.GameSetupService
import dev.betrix.superSmashMobsBrawl.services.GuideMenus
import dev.betrix.superSmashMobsBrawl.services.SelectionIcons
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.NamedTextColor.*
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * The three item menus. They are one chest, laid out by [ItemMenuLayout]: a row for each rarity,
 * opened by its concrete block (which says what the rarity is) and a pane of glass, then that
 * rarity's items; the redstone block in the last slot goes back.
 */
object ItemMenus {
    private enum class Mode(val title: String) { GUIDE("Carl's Item Guide"), CHOOSE("Choose Items"), SPAWN("Spawn Items") }

    private fun plain(text: String, color: NamedTextColor) = Component.text(text, color).decoration(TextDecoration.ITALIC, false)
    private fun wrap(kind: ArenaItem): List<Component> = kind.descriptionLines.map { plain(it, GRAY) }

    /** Carl's Item Guide, or with [select] the Choose Items page of Game Settings. */
    fun open(player: Player, select: Boolean = false) = show(player, if (select) Mode.CHOOSE else Mode.GUIDE)
    /** The sandbox's item chest: every item there is, and a click puts it into the arena in front of the player. */
    /** With [more] it is what "/spawn item" opens: the same chest, and its last button goes on to the chest items of the other gamemodes. */
    fun spawner(player: Player, more: Boolean = false) = show(player, Mode.SPAWN, more)

    private fun show(player: Player, mode: Mode, more: Boolean = false) {
        val settings = GameSetupService.setupOf(player)
        val choosing = mode == Mode.CHOOSE
        fun choose(enabled: Set<ArenaItem>) { settings.enabledItems = enabled; GameSetupService.save(); click(player); show(player, mode, more) }
        player.openInventory(brawlGui(Component.text(mode.title), ItemMenuLayout.SIZE, selectionEffects = choosing) {
            onClick { isCancelled = true }
            for (rarity in ItemRarity.entries) {
                val row = ItemMenuLayout.inRow(rarity)
                val allOn = settings.enabledItems.containsAll(row)
                // The block is the rarity; hovering over it says which, and how often it turns up.
                val block = ItemStack.of(rarity.block).apply { editMeta {
                    it.displayName(plain(rarity.label, rarity.color))
                    it.lore(listOf(plain("${rarity.weight}% of drops", GRAY)) +
                        if (choosing) listOf(plain(if (allOn) "Click to disable the row" else "Click to enable the row", if (allOn) RED else GREEN)) else emptyList())
                } }
                if (choosing) SelectionIcons.mark(block, allOn)
                set(ItemMenuLayout.blockSlot(rarity), block) {
                    if (choosing) choose(if (allOn) settings.enabledItems - row.toSet() else settings.enabledItems + row)
                }
                // The glass is only there to look good.
                set(ItemMenuLayout.paneSlot(rarity), GuideMenus.item(rarity.pane, ""))
                for (kind in row) {
                    val enabled = kind in settings.enabledItems
                    val icon = ItemStack.of(ItemPresentation.material(kind, player)).apply { editMeta {
                        it.displayName(plain(kind.label, kind.rarity.color))
                        it.lore(listOf(plain("${kind.rarity.label} · ${kind.usesText()}", kind.rarity.color)) + wrap(kind) + when (mode) {
                            Mode.GUIDE -> emptyList()
                            Mode.CHOOSE -> listOf(plain(if (enabled) "Enabled — click to disable" else "Disabled — click to enable", if (enabled) GREEN else RED))
                            Mode.SPAWN -> listOf(plain("Click to spawn it in front of you", YELLOW))
                        })
                        it.setEnchantmentGlintOverride(kind == ArenaItem.SHOTBOW || (choosing && enabled))
                    } }
                    ItemPresentation.plainTooltip(icon)
                    // Intrinsic Shotbow glint is independent of the menu selection.
                    if (choosing) SelectionIcons.mark(icon, enabled)
                    set(ItemMenuLayout.slotOf(kind), icon) {
                        when (mode) {
                            Mode.GUIDE -> {}
                            Mode.CHOOSE -> choose(if (enabled) settings.enabledItems - kind else settings.enabledItems + kind)
                            Mode.SPAWN -> {
                                player.closeInventory()
                                player.sendMessage(dev.betrix.superSmashMobsBrawl.services.SandboxTools.notice(ItemService.spawnInFront(player, kind)))
                                click(player)
                            }
                        }
                    }
                }
            }
            // Carl's guide has a second page: what is in the chests of Skywars and Survival Games (the
            // user, 2026-12-01: "carl the item guide instead of the close button its the next page button").
            if (mode == Mode.GUIDE) set(ItemMenuLayout.BACK, ItemStack.of(Material.ARROW).apply { editMeta {
                it.displayName(plain("Next Page", YELLOW))
                it.lore(listOf(plain("SSM Skywars and", GRAY), plain("SSM Survival Games items", GRAY)))
            } }) { click(player); chestItems(player) }
            else if (mode == Mode.SPAWN && more) set(ItemMenuLayout.BACK, ItemStack.of(Material.ARROW).apply { editMeta {
                it.displayName(plain("Next Page", YELLOW))
                it.lore(listOf(plain("SSM Skywars and", GRAY), plain("SSM Survival Games items", GRAY)))
            } }) { click(player); chestItems(player, spawn = true) }
            else set(ItemMenuLayout.BACK, GuideMenus.item(Material.REDSTONE_BLOCK, "Back", color = RED)) {
                click(player)
                if (choosing) GameSetupService.openMenu(player) else player.closeInventory()
            }
        })
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug)
            ItemService.plugin.logger.info("[menu] ${player.name}: ${mode.title} open, ${settings.enabledItems.size}/${ArenaItem.entries.size} items enabled")
    }
    /** Where the page of chest items has the way back, and the glass that says what each pair of rows is. */
    const val CHEST_BACK = 45
    private val RARITY_GLASS = mapOf(
        LootRules.Rarity.COMMON to (Material.WHITE_STAINED_GLASS to Material.WHITE_STAINED_GLASS_PANE),
        LootRules.Rarity.UNCOMMON to (Material.LIME_STAINED_GLASS to Material.LIME_STAINED_GLASS_PANE),
        // (Cyan, as the word "Rare" is written: the user, 2026-12-01, "this glass stained glass should be cyan to match the text color". It was blue.)
        LootRules.Rarity.RARE to (Material.CYAN_STAINED_GLASS to null))

    private fun note(text: String) = Component.text("Item> ", BLUE).append(Component.text(text, GRAY))

    /** A click in "/spawn item gamemodes": [loot] into the player's own inventory, in a match where it can be used. */
    private fun take(player: Player, loot: LootRules.Loot) {
        if (!ChestLoot.freeInventory(player)) { player.sendMessage(note("These work in a match of SSM Skywars or SSM Survival Games.")); return }
        if (player.inventory.addItem(ChestLoot.stack(loot, loot.about)).isNotEmpty()) { player.sendMessage(note("Your inventory is full.")); return }
        player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, .65f, 1f)
    }

    /**
     * The second page of Carl's guide: what the chests of Skywars and Survival Games hold, laid out
     * as the user drew it (2026-12-01, `bot-testing\chest-items-mockup.webp`): two rows a rarity
     * behind its glass, the special items along the bottom, the redstone block to go back.
     *
     * With [spawn] it is what "/spawn item gamemodes" opens: the same page, and a click on a thing
     * takes it.
     */
    fun chestItems(player: Player, spawn: Boolean = false) {
        player.openInventory(brawlGui(Component.text(if (spawn) "Spawn Chest Items" else "Skywars & Survival Games Items"), 54) {
            onClick { isCancelled = true }
            for (rarity in LootRules.Rarity.entries) {
                val (block, pane) = RARITY_GLASS.getValue(rarity)
                val row = rarity.ordinal * 18
                set(row, ItemStack.of(block).apply { editMeta {
                    it.displayName(plain(rarity.label, ChestLoot.color(rarity)))
                    it.lore(listOf(plain("${rarity.weight}% of what is in a chest", GRAY)))
                } })
                if (pane != null) set(row + 9, GuideMenus.item(pane, ""))
            }
            for (loot in LootRules.Loot.entries) {
                val icon = ChestLoot.stack(loot, loot.about)
                icon.editMeta { meta ->
                    // (What is shown is a picture of it, not the thing: it has no mark to be used by.)
                    meta.persistentDataContainer.remove(ChestLoot.KEY)
                    if (loot.title == null) meta.displayName(plain(loot.id.split('_').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }, ChestLoot.color(loot.rarity)))
                    meta.lore((meta.lore() ?: emptyList()) +
                        (if (loot.about > 1) listOf(plain("${if (loot.about > LootRules.EXACT) "About " else ""}${loot.about} at a time", GRAY)) else emptyList()) +
                        (if (loot.skywarsOnly) listOf(plain("SSM Skywars only", YELLOW)) else emptyList()) +
                        (if (spawn) listOf(plain("Click to take it", YELLOW)) else emptyList()))
                }
                set(loot.guideSlot, icon) { if (spawn) take(player, loot) }
            }
            if (spawn) set(CHEST_BACK, GuideMenus.item(Material.REDSTONE_BLOCK, "Back", color = RED)) { click(player); spawner(player, more = true) }
            else set(CHEST_BACK, GuideMenus.item(Material.REDSTONE_BLOCK, "Back", color = RED)) { click(player); open(player) }
        })
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug)
            ItemService.plugin.logger.info("[menu] ${player.name}: chest items page open${if (spawn) " to take from" else ""}, ${LootRules.Loot.entries.size} things")
    }

    private fun click(player: Player) = player.playSound(player.location, Sound.BLOCK_WOODEN_BUTTON_CLICK_ON, .5f, 1f)
}
