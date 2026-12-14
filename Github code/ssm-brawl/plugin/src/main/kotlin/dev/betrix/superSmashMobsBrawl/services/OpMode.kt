package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent
import dev.betrix.superSmashMobsBrawl.items.ArenaItem
import dev.betrix.superSmashMobsBrawl.items.DiamondHelmet
import dev.betrix.superSmashMobsBrawl.items.ItemService
import dev.betrix.superSmashMobsBrawl.minigames.BrawlMinigame
import dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
import dev.betrix.superSmashMobsBrawl.minigames.LootRules
import dev.betrix.superSmashMobsBrawl.minigames.MinigameState
import dev.betrix.superSmashMobsBrawl.smash.SmashItems
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import dev.betrix.superSmashMobsBrawl.smash.SmashTier
import gg.flyte.twilight.event.event
import java.util.UUID
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventPriority
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * What OP Mode hands out and where it lies, with nothing of the server in it.
 *
 * Everything is in the backpack (the three rows over the hotbar). It does not all fit: four
 * crystals and 37 items against 27 slots, and the chests of SSM Skywars and SSM Survival Games
 * hold more still. So the backpack has pages: 26 things a page, and a book in its last slot that
 * turns to the next one. A page never ends in the middle of a rarity unless the rarity alone is
 * more than a page.
 */
object OpRules {
    /** The backpack's slots that hold a page, and the one that turns it. */
    const val FIRST_SLOT = 9
    const val PAGE = 26
    const val TURN_SLOT = 35

    /**
     * The arena items nobody holds: an Ability Upgrade is on the kit's own tool and the Armor
     * Upgrade on the head. With OP Mode they are simply on, and do not wear off.
     */
    val WORN: Set<ArenaItem> = setOf(ArenaItem.DIAMOND_AXE, ArenaItem.DIAMOND_SHOVEL, ArenaItem.DIAMOND_SWORD, ArenaItem.DIAMOND_HELMET)

    /** The four crystals, as the keys of what is handed out. */
    val CRYSTALS: List<String> = (0..3).map { "star:$it" }

    /** The normal game, the sandbox and Domination: the crystals, then every item that is held, the rarest first. */
    fun arena(): List<List<String>> = listOf(CRYSTALS) +
        ArenaItem.entries.filter { it !in WORN }.groupBy { it.rarity }.toSortedMap(compareByDescending { it.ordinal }).values.map { row -> row.map { "item:${it.id}" } }

    /**
     * SSM Skywars and SSM Survival Games: the crystals, then what the chests hold, the rarest
     * first. Not the three finds that work while carried: those are simply carried (a page turned
     * would put them down and pick them up again).
     */
    fun chests(skywars: Boolean): List<List<String>> = listOf(CRYSTALS) +
        LootRules.Loot.entries.filter { it !in LootRules.UPGRADES && (skywars || !it.skywarsOnly) }
            .groupBy { it.rarity }.toSortedMap(compareByDescending { it.ordinal }).values.map { row -> row.map { "loot:${it.id}" } }

    /** [groups] laid out in pages of at most [PAGE]. */
    fun pages(groups: List<List<String>>): List<List<String>> {
        val pages = ArrayList<MutableList<String>>()
        for (group in groups) for (part in group.chunked(PAGE)) {
            if (pages.isEmpty() || pages.last().size + part.size > PAGE) pages += ArrayList<String>()
            pages.last() += part
        }
        return pages
    }
}

/**
 * OP Mode: a player's own switch in /settings (the user, 2026-12-13: "add a new option in settings
 * op mode and what that does is it lets you have unlimited smash crystals and items in your
 * inventory and unlimited double jumps"). What they decided when asked: anybody may switch it on;
 * with it on a player is handed all four crystals and the items when a match starts, and none of
 * it is used up; a match played with it does not count on the lobby's boards; it works in every
 * mode, for the player who switched it on and nobody else, never for a bot.
 *
 * Nothing of any kit is changed: a jump is the kit's own jump, only not spent by being made.
 */
object OpMode : KoinComponent {
    private val games: MinigameService by inject()
    private val plugin: org.bukkit.plugin.java.JavaPlugin by inject()

    /** On what was handed out: which thing it is (a key of [OpRules]). */
    val TAG = NamespacedKey("ssm", "op_supply")
    private val TURN = NamespacedKey("ssm", "op_page")

    /** Tests: bots that play as somebody with the switch on (`bots optest`). Nothing of it is saved. */
    val testers: MutableSet<UUID> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Who has what was handed out in their inventory just now, and the page their backpack is on. */
    private val supplied = HashSet<UUID>()
    private val page = HashMap<UUID, Int>()
    /**
     * What a player has fetched out of the backpack, and the slot it is in (the hotbar, the body,
     * the other hand). A new life wipes every item and crystal; with this they are back where the
     * player had put them, whatever page the backpack is on. Thrown away with the drop key, or
     * put back in the backpack, a thing is fetched no longer.
     */
    private val fetched = HashMap<UUID, MutableMap<String, Int>>()
    /** Who has played with the switch on in the match they are in: that match is not one for the boards. */
    private val played = HashMap<UUID, BrawlMinigame>()
    private val lastCrystal = HashMap<UUID, Int>()
    private var ticks = 0

    /** Is the switch on for [player]? Never for a bot. */
    fun on(player: Player): Boolean = player.uniqueId in testers ||
        (MiscSettings.on(player.uniqueId, MiscSettings.Option.OP_MODE) && !BotManager.isBot(player))

    /** Does what [id] does in the match they are in count on Most Wins and Most Kills? */
    fun counts(id: UUID): Boolean = !played.containsKey(id)

    /** Has [player] the inventory of a normal match to arrange? (What was handed out, and nothing else: see the click rules below.) */
    fun ownInventory(player: Player): Boolean = player.uniqueId in supplied && games.getMinigameForPlayer(player)?.mode?.weakened != true

    fun isSupply(item: ItemStack?): Boolean = item != null && !item.type.isAir && item.hasItemMeta() &&
        item.itemMeta.persistentDataContainer.has(TAG, PersistentDataType.STRING)

    private fun isTurn(item: ItemStack?): Boolean = item != null && item.type == Material.BOOK && item.hasItemMeta() &&
        item.itemMeta.persistentDataContainer.has(TURN, PersistentDataType.BYTE)

    /**
     * A crystal is used again no sooner than a second after the last: a held button clicks every
     * four ticks, and each click of a crystal that is not used up would start its power over.
     */
    fun crystalReady(player: Player): Boolean {
        val now = Bukkit.getCurrentTick()
        if (now - (lastCrystal[player.uniqueId] ?: -100) < CRYSTAL_GAP) return false
        lastCrystal[player.uniqueId] = now
        return true
    }
    const val CRYSTAL_GAP = 20

    /** The switch was clicked in /settings. In a match the change is there at once. */
    fun switched(player: Player, now: Boolean) {
        player.sendMessage(Component.text("OP Mode> ", NamedTextColor.BLUE).append(Component.text(
            if (now) "On. Wins and kills with it on do not count on the boards." else "Off.", NamedTextColor.GRAY)))
        // (A crystal's power in use keeps the hotbar one way or the other: it ends here, and the next one starts the new way.)
        if (games.getMinigameForPlayer(player) != null) SmashService.clear(player, true)
        if (!now) {
            fetched.remove(player.uniqueId)
            if (supplied.remove(player.uniqueId)) strip(player)
        }
    }

    // ------------------------------------------------------------------ what is handed out

    /** Which handed-out thing [item] is. In a normal match any crystal or arena item of the player's is one; in the chest modes only what carries the mark (the rest was found). */
    private fun keyOf(item: ItemStack?, chest: Boolean): String? {
        if (item == null || item.type.isAir || !item.hasItemMeta()) return null
        val data = item.itemMeta.persistentDataContainer
        data.get(SmashItems.STAR, PersistentDataType.INTEGER)?.let { return "star:$it" }
        if (!chest) return ItemService.kind(item)?.takeIf { it !in OpRules.WORN }?.let { "item:${it.id}" }
        return data.get(TAG, PersistentDataType.STRING)
    }

    private fun make(player: Player, key: String): ItemStack? {
        val id = key.substringAfter(':')
        val item = when (key.substringBefore(':')) {
            "star" -> SmashItems.star(SmashTier.entries[id.toInt()], KitService.getKitForPlayer(player)?.id)
            "item" -> ItemService.handed(player, ArenaItem.entries.firstOrNull { it.id == id } ?: return null)
            // (A whole stack of what stacks: it is topped up as it goes, and so never leaves the hand.)
            "loot" -> (LootRules.Loot.entries.firstOrNull { it.id == id } ?: return null).let { loot -> ChestLoot.stack(loot, if (LootRules.uses(loot) > 0) 1 else 64) }
            else -> return null
        }
        item.editMeta { it.persistentDataContainer.set(TAG, PersistentDataType.STRING, key) }
        return item
    }

    private fun turner(at: Int, of: Int) = ItemStack.of(Material.BOOK).apply {
        editMeta {
            it.displayName(Component.text("Next Page", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false))
            it.lore(listOf(Component.text("Page ${at + 1} of $of", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)))
            it.persistentDataContainer.set(TURN, PersistentDataType.BYTE, 1)
        }
    }

    private fun pagesFor(game: BrawlMinigame): List<List<String>> = when {
        game.mode?.weakened == true -> OpRules.pages(OpRules.chests(game.mode == OtherMode.SKYWARS))
        else -> OpRules.pages(OpRules.arena())
    }

    /**
     * [player]'s inventory has what OP Mode hands out: one of everything on the page their
     * backpack is on, each where it belongs unless they have it somewhere else already; what
     * stacks is full again; and in a normal match the upgrades that are worn are on.
     */
    private fun restock(player: Player, game: BrawlMinigame) {
        // (Under a crystal's form the hands are the form's and the hotbar is put away: it comes back as it was.)
        if (SmashService.session(player)?.form() != null) return
        val chest = game.mode?.weakened == true
        val pages = pagesFor(game)
        val at = (page[player.uniqueId] ?: 0).mod(pages.size)
        val inv = player.inventory
        fun empty(slot: Int) = inv.getItem(slot).let { it == null || it.type.isAir }
        val seen = HashMap<String, MutableList<Int>>()
        for (slot in 0 until inv.size) keyOf(inv.getItem(slot), chest)?.let { seen.getOrPut(it) { ArrayList() } += slot }
        keyOf(player.itemOnCursor, chest)?.let { seen.getOrPut(it) { ArrayList() } += -1 }
        // One of each: a second one (a page turned back, a thrown trident picked up again) is one too many.
        for (slots in seen.values) if (slots.size > 1) {
            val keep = slots.firstOrNull { it == -1 || it in 0..8 || it >= 36 } ?: slots.first()
            slots.filter { it != keep && it >= 0 }.forEach { inv.setItem(it, null) }
        }
        // What is out of the backpack is remembered there, and what is back in it is not.
        val kept = fetched.getOrPut(player.uniqueId) { HashMap() }
        for ((key, slots) in seen) {
            val slot = slots.firstOrNull { it in 0..8 || it >= 36 }
            if (slot != null) kept[key] = slot else if (slots.none { it == -1 }) kept.remove(key)
        }
        // What had been fetched and is gone (a new life) is back where it was...
        for ((key, slot) in kept.toMap()) if (key !in seen) {
            if (empty(slot)) make(player, key)?.let { inv.setItem(slot, it); seen[key] = mutableListOf(slot) } else kept.remove(key)
        }
        // ...and the page: each thing where it belongs, or in the first free slot of the backpack.
        pages[at].forEachIndexed { index, key ->
            if (key in seen) return@forEachIndexed
            val home = OpRules.FIRST_SLOT + index
            val slot = if (empty(home)) home else (OpRules.FIRST_SLOT until OpRules.TURN_SLOT).firstOrNull(::empty) ?: return@forEachIndexed
            make(player, key)?.let { inv.setItem(slot, it) }
        }
        // What stacks and is used up by the game itself (a block placed, a bite eaten, a ball thrown) is a full stack again.
        if (chest) for (slot in 0 until inv.size) {
            val item = inv.getItem(slot) ?: continue
            if (keyOf(item, true)?.startsWith("loot:") == true && item.maxStackSize > 1 && item.amount < item.maxStackSize) { item.amount = item.maxStackSize; inv.setItem(slot, item) }
        }
        if (pages.size > 1 && !isTurn(inv.getItem(OpRules.TURN_SLOT))) {
            // (In the chest modes something of the player's own may be lying there: it moves over.)
            inv.getItem(OpRules.TURN_SLOT)?.takeIf { !it.type.isAir && keyOf(it, chest) == null }?.let { own ->
                (0..34).firstOrNull(::empty)?.let { inv.setItem(it, own) }
            }
            inv.setItem(OpRules.TURN_SLOT, turner(at, pages.size))
        }
        if (!chest) {
            ItemService.upgradeTools(player)
            if (DiamondHelmet.hitsRemaining(player) == 0) ItemService.give(player, ArenaItem.DIAMOND_HELMET, quiet = true)
            ItemService.shotbowAmmo(player)
        }
    }

    /** The book in the backpack's last slot was clicked: the next page of what is handed out. */
    private fun turn(player: Player, game: BrawlMinigame) {
        // (Not under a crystal's form: nothing is handed out then, and the page would be left empty.)
        if (SmashService.session(player)?.form() != null) return
        val chest = game.mode?.weakened == true
        val pages = pagesFor(game)
        val next = ((page[player.uniqueId] ?: 0) + 1).mod(pages.size)
        page[player.uniqueId] = next
        val inv = player.inventory
        for (slot in OpRules.FIRST_SLOT until OpRules.TURN_SLOT) if (keyOf(inv.getItem(slot), chest) != null) inv.setItem(slot, null)
        inv.setItem(OpRules.TURN_SLOT, null)
        restock(player, game)
        player.playSound(player.location, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1f)
        player.updateInventory()
        if (BotManager.debug) plugin.logger.info("[op] ${BotManager.displayNameOf(player)} turned to page ${next + 1} of ${pages.size}")
    }

    /** Everything that was handed out is out of [player]'s inventory again. */
    private fun strip(player: Player) {
        val inv = player.inventory
        for (slot in 0 until inv.size) inv.getItem(slot)?.let { if (isSupply(it) || isTurn(it)) inv.setItem(slot, null) }
        if (isSupply(player.itemOnCursor) || isTurn(player.itemOnCursor)) player.setItemOnCursor(null)
        page.remove(player.uniqueId)
        // (The arrow a handed-out Shotbow was drawn with goes with the bow.)
        ItemService.shotbowAmmo(player)
    }

    private fun tick() {
        ticks++
        for (player in Bukkit.getOnlinePlayers()) {
            val id = player.uniqueId
            val wants = on(player)
            if (!wants && id !in supplied && !played.containsKey(id)) continue
            val game = games.getMinigameForPlayer(player)
            // (Another match is another kit and another hotbar: nothing of the last one is kept.)
            played[id]?.let { if (it !== game) { played.remove(id); fetched.remove(id); page.remove(id) } }
            val playing = wants && game != null && game.getState() == MinigameState.IN_PROGRESS && player.gameMode == GameMode.SURVIVAL &&
                !game.respawnManager.isRespawning(player) && KitService.getKitForPlayer(player) != null
            if (playing) {
                played[id] = game!!
                val fresh = supplied.add(id)
                if (fresh || ticks % RESTOCK_TICKS == 0) runCatching { restock(player, game) }
                    .onFailure { plugin.logger.warning("OP Mode could not hand ${player.name} their things: $it") }
                if (fresh && BotManager.debug) plugin.logger.info("[op] ${BotManager.displayNameOf(player)} was handed page ${(page[id] ?: 0) + 1} of ${pagesFor(game).size} in ${game.mode?.label ?: "a normal match"}")
            } else if (supplied.remove(id)) strip(player)
        }
    }
    private const val RESTOCK_TICKS = 5

    fun setup() {
        // In a normal match the inventory is locked (HotbarService). Somebody with OP Mode has things
        // in the backpack to fetch, so theirs is open: for what was handed out, about their own 36
        // slots, and for nothing else. The kit's tools and the compass stay where they are.
        event<InventoryClickEvent> {
            val player = whoClicked as? Player ?: return@event
            if (player.uniqueId !in supplied) return@event
            val game = games.getMinigameForPlayer(player) ?: return@event
            val swapped = when (click) {
                ClickType.NUMBER_KEY -> player.inventory.getItem(hotbarButton)
                ClickType.SWAP_OFFHAND -> player.inventory.itemInOffHand
                else -> null
            }
            if (isTurn(currentItem)) {
                isCancelled = true
                if (clickedInventory == player.inventory && (click == ClickType.LEFT || click == ClickType.RIGHT)) turn(player, game)
                return@event
            }
            if (isTurn(cursor) || isTurn(swapped)) { isCancelled = true; return@event }
            val own = view.topInventory.type == InventoryType.CRAFTING
            val chest = game.mode?.weakened == true
            val touched = listOfNotNull(currentItem, cursor, swapped).filter { !it.type.isAir }
            if (chest) {
                // (There the inventory is the player's own already: ChestLoot has its rules. This adds one: what was handed out goes into no chest.)
                if (!own && touched.any(::isSupply)) isCancelled = true
                return@event
            }
            val fine = own && clickedInventory == player.inventory && slot in 0..35 &&
                (click == ClickType.LEFT || click == ClickType.RIGHT || click == ClickType.NUMBER_KEY) &&
                touched.all { keyOf(it, false) != null }
            if (!fine) isCancelled = true
        }
        event<InventoryDragEvent> {
            val player = whoClicked as? Player ?: return@event
            if (player.uniqueId !in supplied) return@event
            val chest = games.getMinigameForPlayer(player)?.mode?.weakened == true
            val inOwn = rawSlots.all { raw -> view.getInventory(raw) == player.inventory && view.convertSlot(raw) in 0..34 }
            if (chest) { if (isSupply(oldCursor) && !inOwn) isCancelled = true; return@event }
            if (!inOwn || keyOf(oldCursor, false) == null || view.topInventory.type != InventoryType.CRAFTING) isCancelled = true
        }
        event<PlayerSwapHandItemsEvent> { if (ownInventory(player)) isCancelled = true }
        // Thrown away with the drop key, a thing that was handed out is gone (and back in the backpack a moment later): it is not left lying for somebody else.
        event<PlayerDropItemEvent>(priority = EventPriority.HIGHEST) {
            if (isTurn(itemDrop.itemStack)) { isCancelled = true; return@event }
            if (player.uniqueId !in supplied) return@event
            val chest = games.getMinigameForPlayer(player)?.mode?.weakened == true
            // (Thrown out of the hotbar, it is not put back in the hotbar: that slot is wanted for something else.)
            if (!isCancelled) keyOf(itemDrop.itemStack, chest)?.let { fetched[player.uniqueId]?.remove(it) }
            if (isSupply(itemDrop.itemStack) && chest) itemDrop.remove()
        }
        // Whatever way a handed-out thing would come to lie in the world (thrown away, a trident come down, room made for a tool), it does not.
        event<org.bukkit.event.entity.ItemSpawnEvent>(priority = EventPriority.HIGHEST) {
            if (isSupply(entity.itemStack) || isTurn(entity.itemStack)) isCancelled = true
        }
        // A trident thrown is out of the hand, as a trident is: the next one is in it a tick later.
        event<org.bukkit.event.entity.ProjectileLaunchEvent>(priority = EventPriority.MONITOR) {
            val trident = entity as? org.bukkit.entity.Trident ?: return@event
            val thrower = trident.shooter as? Player ?: return@event
            if (isCancelled || thrower.uniqueId !in supplied) return@event
            val key = trident.itemStack.takeIf(::isSupply)?.itemMeta?.persistentDataContainer?.get(TAG, PersistentDataType.STRING) ?: return@event
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (thrower.isOnline && thrower.uniqueId in supplied && thrower.inventory.itemInMainHand.type.isAir && held(thrower)[key] == null)
                    make(thrower, key)?.let { thrower.inventory.setItemInMainHand(it) }
            })
        }
        // Where what a fighter carried lies where they fell (the chest modes), what was handed out does not: it is gone first.
        event<BrawlDeathEvent>(priority = EventPriority.LOWEST) {
            if (player.uniqueId !in supplied) return@event
            SmashService.session(player)?.settle()
            strip(player)
            supplied.remove(player.uniqueId)
        }
        event<PlayerQuitEvent> {
            supplied.remove(player.uniqueId); page.remove(player.uniqueId); lastCrystal.remove(player.uniqueId); testers.remove(player.uniqueId)
            fetched.remove(player.uniqueId); played.remove(player.uniqueId)
        }
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable { tick() }, 1L, 1L)
    }

    /** Debug: what [player] has of what is handed out, by key, and the page (`bots optest`). */
    fun held(player: Player): Map<String, Int> {
        val chest = games.getMinigameForPlayer(player)?.mode?.weakened == true
        return (0 until player.inventory.size).mapNotNull { slot -> keyOf(player.inventory.getItem(slot), chest)?.let { it to slot } }.toMap()
    }
    fun pageOf(player: Player): Int = page[player.uniqueId] ?: 0
    fun pagesOf(player: Player): Int = games.getMinigameForPlayer(player)?.let { pagesFor(it).size } ?: 0
    /** Debug: turns [player]'s backpack to the next page, as a click on the book does. */
    fun turnNow(player: Player) { games.getMinigameForPlayer(player)?.let { turn(player, it) } }
    /** Debug: has [player] what is handed out just now? */
    fun supplied(player: Player): Boolean = player.uniqueId in supplied
}
