package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain
import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.events.BrawlDamageEvent
import dev.betrix.superSmashMobsBrawl.events.Damager
import dev.betrix.superSmashMobsBrawl.gui.BrawlGui.Companion.openInventory
import dev.betrix.superSmashMobsBrawl.gui.brawlGui
import dev.betrix.superSmashMobsBrawl.items.ArenaItem
import dev.betrix.superSmashMobsBrawl.items.ItemService
import dev.betrix.superSmashMobsBrawl.models.brawlData.GameMapDef
import dev.betrix.superSmashMobsBrawl.services.OtherMode
import gg.flyte.twilight.event.event
import gg.flyte.twilight.scheduler.repeatingTask
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * Skywars and Survival Games: one life, no double jump, and the arena's items in the map's chests
 * instead of on the floor ([ChestRules] has the numbers).
 *
 * A chest is opened as a little menu of what is in it; a click takes a thing out, by the rules
 * the normal game has for picking one up (one item carried at a time). Skywars has blocks in its
 * chests too, which are placed and broken as in any Skywars, and its bots build with them: across
 * to the middle, and from there to whoever is left. In Survival Games the world border closes in
 * after a while, so that a map 700 blocks across still ends with everybody in one place.
 */
class ChestGame(private val game: BrawlMinigame, override val mode: OtherMode) : Manageable(), ModeGame {
    private val skywars = mode == OtherMode.SKYWARS
    override val objective get() = if (game.sides.isNotEmpty() || game.settings.allBotsVsPlayer) "Defeat the opposing team!" else "Last player alive wins!"

    /** One thing in a chest, and the slot of the chest's menu it lies in. */
    class Loot(val slot: Int, val item: ArenaItem? = null, val blocks: Material? = null, val count: Int = 1, val pearl: Boolean = false)
    class Chest(val x: Int, val y: Int, val z: Int, val loot: MutableList<Loot> = ArrayList()) {
        fun centre(world: World) = Location(world, x + .5, y + .5, z + .5)
    }

    /** A bridge a bot is building: the blocks still to put down, and the block it stands on to put the next one. */
    private class Bridge(val cells: List<ChestRules.Cell>, var standOn: ChestRules.Cell, val to: ChestRules.Cell) { var next = 0; var idle = 0 }

    private val chests = HashMap<Long, Chest>()
    private val seen = HashMap<UUID, MutableSet<Chest>>()
    private val bridges = HashMap<UUID, Bridge>()
    private val noBridgeUntil = HashMap<UUID, Int>()
    private val badLands = HashMap<UUID, MutableSet<ChestRules.Cell>>()
    private val islands = HashMap<UUID, Pair<Int, List<dev.betrix.superSmashMobsBrawl.bots.RouteNode>>>()
    private val chestGoals = HashMap<UUID, Chest>()
    /** Survival Games: the bots that run from the middle as the match starts, and the chest each is running to. */
    private val runners = HashMap<UUID, Chest>()
    /** ... and the ones that went for the chests in the middle, and whoever was there. */
    private val rushers = HashSet<UUID>()
    private var midX = 0.0
    private var midZ = 0.0
    private var steps = 0
    private var began = false
    private var fullBorder = 0.0
    private var buildTop = 0
    private lateinit var world: World
    private lateinit var map: GameMapDef
    private val plugin get() = Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")!!
    private val seconds get() = steps * STEP_TICKS / 20

    private fun key(x: Int, y: Int, z: Int) = (x.toLong() and 0x3ffffff shl 38) or (z.toLong() and 0x3ffffff shl 12) or (y.toLong() and 0xfff)
    private fun log(text: String) { if (BotManager.debug) plugin.logger.info("[chests] $text") }
    private fun fighters(): List<Player> = game.allPlayers().mapNotNull { it.player }.filter { it.isOnline && !game.connectionManager.isDisconnected(it) }
    private fun alive(): List<Player> = fighters().filter { it.world == world && it.gameMode == GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }
    private fun say(text: String) = fighters().forEach { it.sendMessage(Component.text("Game> ", NamedTextColor.BLUE).append(Component.text(text, NamedTextColor.WHITE))) }

    override fun setup() {
        val loaded = game.worldManager.getWorld() ?: return
        world = loaded.world
        map = loaded.data
        fullBorder = map.worldBorderSize
        world.worldBorder.setCenter(map.worldBorderCenterX, map.worldBorderCenterZ)
        world.worldBorder.size = fullBorder
        world.worldBorder.warningDistance = 0
        world.worldBorder.damageAmount = 0.0
        ArenaTerrain.wade(world)
        buildTop = (map.spawnPoints.maxOfOrNull { it.y } ?: 64.0).toInt() + BUILD_ROOM
        // (The middle of the ring everybody starts in, which is not always the middle of the map.)
        midX = map.spawnPoints.map { it.x }.average().takeIf { !it.isNaN() } ?: map.worldBorderCenterX
        midZ = map.spawnPoints.map { it.z }.average().takeIf { !it.isNaN() } ?: map.worldBorderCenterZ
        fill()
        // A chest is drawn by its block entity, and a downloaded map has one only for the chests
        // its downloader was sent (the user, 2026-11-30: "all chests are invisible"). The maps
        // were mended; this is for the next one that comes in without them: asking for a chest's
        // state makes the game give it what it lacks, before the chunk goes out to anybody.
        chests.values.forEach { c -> chestsByChunk.getOrPut(chunkKey(c.x shr 4, c.z shr 4)) { ArrayList() } += c }
        world.loadedChunks.forEach(::drawChests)
        // (A tick after it loads: asking for a block's state in the middle of its chunk's loading is asking for the chunk again.)
        listeners.add(event<org.bukkit.event.world.ChunkLoadEvent> {
            val loaded = chunk
            if (loaded.world == this@ChestGame.world && chestsByChunk.containsKey(chunkKey(loaded.x, loaded.z)))
                Bukkit.getScheduler().runTask(plugin, Runnable { if (loaded.isLoaded && game.worldManager.getWorld()?.world == loaded.world) drawChests(loaded) })
        })
        listeners.add(event<PlayerInteractEvent> {
            val block = clickedBlock ?: return@event
            if (action != Action.RIGHT_CLICK_BLOCK || block.world != world) return@event
            val chest = chests[key(block.x, block.y, block.z)] ?: return@event
            if (game.allPlayers().none { it.uniqueId == player.uniqueId }) return@event
            isCancelled = true
            if (game.getState() == MinigameState.IN_PROGRESS && player.gameMode == GameMode.SURVIVAL && hand == org.bukkit.inventory.EquipmentSlot.HAND) open(player, chest)
        })
    }

    private val chestsByChunk = HashMap<Long, MutableList<Chest>>()
    private fun chunkKey(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
    private fun drawChests(chunk: org.bukkit.Chunk) {
        val list = chestsByChunk[chunkKey(chunk.x, chunk.z)] ?: return
        val have = chunk.getTileEntities(false).map { Triple(it.x, it.y, it.z) }.toSet()
        for (c in list) {
            if (Triple(c.x, c.y, c.z) in have) continue
            val block = chunk.getBlock(c.x and 15, c.y, c.z and 15)
            // (Its state makes the game give it one; putting the state back tells whoever has the chunk already.)
            if (block.type == Material.CHEST || block.type == Material.TRAPPED_CHEST) runCatching { block.state.update(true, false) }
        }
    }

    /** For the log: of the chests in the part of the map that is loaded, how many have the block entity they are drawn by. */
    private fun chestsDrawn(): Pair<Int, Int> {
        var loaded = 0; var drawn = 0
        for ((key, list) in chestsByChunk) {
            val cx = (key shr 32).toInt(); val cz = key.toInt()
            if (!world.isChunkLoaded(cx, cz)) continue
            val have = world.getChunkAt(cx, cz).getTileEntities(false).map { Triple(it.x, it.y, it.z) }.toSet()
            loaded += list.size; drawn += list.count { Triple(it.x, it.y, it.z) in have }
        }
        return drawn to loaded
    }

    /** Puts this match's loot into the map's chests: the arena's items as the item setting has them, and in Skywars blocks. */
    private fun fill() {
        val all = map.chests.map { Chest(it.x.toInt(), it.y.toInt(), it.z.toInt()) }
        all.forEach { chests[key(it.x, it.y, it.z)] = it }
        val random = kotlin.random.Random.Default
        val slots = HashMap<Chest, ArrayDeque<Int>>()
        fun slot(chest: Chest) = slots.getOrPut(chest) { ArrayDeque((0 until 27).shuffled(random)) }.removeFirst()
        val aChest = ChestRules.itemsAChest(game.settings.items, game.settings.itemIntervalSeconds, random)
        val counts = ChestRules.spread(all.size, ChestRules.total(all.size, aChest), random)
        var items = 0
        all.forEachIndexed { i, chest -> repeat(counts[i]) {
            ArenaItem.roll(game.settings.enabledItems, random)?.let { chest.loot += Loot(slot(chest), item = it); items++ } } }
        var blocks = 0
        if (skywars) {
            // Everybody can build off the island they start on: the chest nearest each has a good stack.
            val home = map.spawnPoints.mapNotNull { s -> all.minByOrNull { c -> hypot(c.x + .5 - s.x, c.z + .5 - s.z) + abs(c.y - s.y) }
                ?.takeIf { c -> hypot(c.x + .5 - s.x, c.z + .5 - s.z) < HOME_CHEST } }.toSet()
            for (chest in all) {
                if (chest in home) { chest.loot += Loot(slot(chest), blocks = BLOCKS.random(random), count = ChestRules.ISLAND_BLOCKS); blocks += ChestRules.ISLAND_BLOCKS }
                else {
                    if (random.nextDouble() < ChestRules.BLOCK_CHANCE) { chest.loot += Loot(slot(chest), blocks = BLOCKS.random(random), count = ChestRules.BLOCK_STACK); blocks += ChestRules.BLOCK_STACK }
                    if (random.nextDouble() < ChestRules.PEARL_CHANCE) chest.loot += Loot(slot(chest), pearl = true)
                }
            }
        }
        noLoot = all.none { it.loot.isNotEmpty() }
        log("${map.id}: ${all.size} chests, $items items (${"%.2f".format(aChest)} a chest), $blocks blocks; border ${fullBorder.toInt()}")
    }

    /**
     * Items are off and there is nothing in any chest. The chests are still where the bots of
     * Survival Games run to and go round as the match starts: with none worth a walk nobody ran,
     * and a match started from a lobby with items off was twenty-three bots in the ring for half
     * a minute (2026-11-30).
     */
    private var noLoot = false

    private fun icon(loot: Loot): ItemStack = when {
        loot.item != null -> ItemService.stack(loot.item)
        loot.blocks != null -> building(loot.blocks, loot.count)
        else -> ItemStack.of(Material.ENDER_PEARL)
    }

    /** A stack of blocks to build with, marked as such: a bot counts these, and not a kit's pumpkin or an Ice Cube, as what it can bridge with. */
    private fun building(material: Material, count: Int) = ItemStack.of(material, count).apply {
        editMeta { it.persistentDataContainer.set(BUILDING, PersistentDataType.BYTE, 1) }
    }
    private fun isBuilding(item: ItemStack?) = item != null && !item.type.isAir && item.itemMeta?.persistentDataContainer?.has(BUILDING, PersistentDataType.BYTE) == true
    private fun blocksOf(p: Player): Int = p.inventory.contents.filter { isBuilding(it) }.sumOf { it!!.amount }

    private fun open(player: Player, chest: Chest) {
        player.playSound(chest.centre(world), Sound.BLOCK_CHEST_OPEN, 0.6f, 1f)
        seen.getOrPut(player.uniqueId) { HashSet() } += chest
        player.openInventory(brawlGui(Component.text("Chest"), 27) {
            onClick { isCancelled = true }
            for (loot in chest.loot.toList()) set(loot.slot, icon(loot)) {
                if (take(player, chest, loot)) inventory.setItem(loot.slot, null)
            }
        })
    }

    /** [player] takes one thing out of a chest. False when it is gone already, or they have no room for it. */
    private fun take(player: Player, chest: Chest, loot: Loot): Boolean {
        if (loot !in chest.loot || game.getState() != MinigameState.IN_PROGRESS || player.gameMode != GameMode.SURVIVAL) return false
        when {
            loot.item != null -> if (!ItemService.give(player, loot.item)) {
                if (!BotManager.isBot(player)) player.sendMessage(Component.text("Item> ", NamedTextColor.BLUE).append(Component.text("Use the item you are holding first.", NamedTextColor.GRAY)))
                return false
            }
            loot.blocks != null -> {
                if (player.inventory.addItem(building(loot.blocks, loot.count)).isNotEmpty()) return false
                player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 0.65f, 1f)
            }
            else -> {
                if (player.inventory.addItem(ItemStack.of(Material.ENDER_PEARL)).isNotEmpty()) return false
                player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 0.65f, 1f)
            }
        }
        chest.loot.remove(loot)
        return true
    }

    override fun begin() {
        began = true
        if (!skywars) opening()
        runnables.add(repeatingTask(STEP_TICKS.toLong()) { step() })
    }

    /**
     * Survival Games, as it starts: who goes for the chests in the middle and who runs (see
     * [ChestRules.RUSH_SHARE]). A runner makes for a chest with something in it out the way its
     * back is to, past whoever is next to it.
     */
    private fun opening() {
        val random = kotlin.random.Random.Default
        val bots = alive().filter { BotManager.isBot(it) && it.uniqueId !in BotManager.standIns }
        if (opened || bots.isEmpty()) return
        opened = true
        for (bot in bots) {
            val away = if (random.nextDouble() < ChestRules.RUSH_SHARE) null else awayFor(bot)
            if (away == null) rushers += bot.uniqueId else { runners[bot.uniqueId] = away; earlyUntil[bot.uniqueId] = ChestRules.earlyEnd(random) }
        }
        // (Whoever stays knows which chest it is going for from the first tick as well.)
        for (bot in bots) if (bot.uniqueId in rushers) nextChest(bot)?.let { chestGoals[bot.uniqueId] = it }
        log("the start: ${runners.size} of ${bots.size} bots run for the chests further out, the rest go for the middle: " +
            bots.filter { it.uniqueId in rushers }.joinToString(" ") { BotManager.displayNameOf(it) })
    }

    /** Where the bot stood when the match started, for as long as it is a runner: out is out from there, wherever it has got to. */
    private val startedAt = HashMap<UUID, Location>()

    private fun awayFor(bot: Player): Chest? {
        val from = startedAt.getOrPut(bot.uniqueId) { bot.location }
        val mine = seen[bot.uniqueId] ?: emptySet()
        val taken = runners.values.toSet()
        val all = chests.values.filter { c -> c !in mine && c !in taken && (noLoot || c.loot.isNotEmpty()) }
        val open = all.filter { c -> abs(c.y - from.y) < AWAY_RISE }
        for ((spread, farthest) in ChestRules.AWAY_TRIES)
            open.filter { c -> ChestRules.away(midX, midZ, from.x, from.z, c.x + .5, c.z + .5, spread, farthest) }.randomOrNull()?.let { return it }
        // (Where everybody starts on a height, Shattered Kingdom, most of the chests further out are a
        // long way below it: thirteen of twenty-four found none at their own level and stayed in the middle.)
        val (widest, farthest) = ChestRules.AWAY_TRIES.last()
        return all.filter { c -> ChestRules.away(midX, midZ, from.x, from.z, c.x + .5, c.z + .5, widest, farthest) }.randomOrNull()
    }

    /**
     * Who does what is settled the moment the match starts, not a quarter of a second in: in that
     * quarter second every bot had turned on its neighbour and let fly, and whoever was hit then
     * took it for a fight that had been started on them.
     */
    private var opened = false

    /** Still the first minute or two of Survival Games for this bot: it ran, and is after chests and nobody. Not on an empty stomach ([hungry]). */
    private fun early(bot: Player) = !skywars && seconds < (earlyUntil[bot.uniqueId] ?: 0) && !hungry(bot)

    private val huntAt = HashMap<UUID, Int>()
    private val hunting = HashSet<UUID>()

    /**
     * Is this bot hungry enough to leave its chests and go for somebody ([ChestRules.HUNT_FROM])?
     * It stays that until it has hit enough to be fed again. Hitting people is the only food
     * there is, and a bot that went on looting starved two and a half minutes into the match.
     */
    private fun hungry(bot: Player): Boolean {
        val id = bot.uniqueId
        if (id in hunting) { if (bot.foodLevel >= ChestRules.FED) { hunting -= id; log("${BotManager.displayNameOf(bot)} has eaten (${bot.foodLevel} points): back to what it was doing") } }
        else if (bot.foodLevel <= huntAt.getOrPut(id) { ChestRules.huntAt() }) { hunting += id; log("${BotManager.displayNameOf(bot)} is hungry (${bot.foodLevel} points): off to find somebody to hit") }
        return id in hunting
    }

    /**
     * The first seconds of Survival Games for a bot that went for the middle: it is going for the
     * chests there, as whoever stays does, and not for the backs of the ones running off (five
     * that stayed killed four that ran inside ten seconds). Whoever is in the middle with it
     * when it gets there is another matter.
     */
    private fun rushing(bot: Player) = !skywars && seconds < ChestRules.RUSH_SECONDS && bot.uniqueId in rushers
    private val earlyUntil = HashMap<UUID, Int>()

    /** A bot on its way to a chest: how near it has been, and since when it has got no nearer. */
    private class Walk(val chest: Chest, var best: Double, var since: Int)
    private val walks = HashMap<UUID, Walk>()

    /**
     * Has [bot] been going for [chest] for [NO_NEARER_STEPS] without getting any nearer? Then there
     * is no way to it that the bot can find (a chest on the floor above: one stood under it for
     * three quarters of a minute, 2026-11-30), and it is given up like one there is no way to.
     */
    private fun noNearer(bot: Player, chest: Chest): Boolean {
        val at = bot.location
        val gap = hypot(chest.x + .5 - at.x, chest.z + .5 - at.z) + abs(chest.y - at.y)
        val walk = walks[bot.uniqueId]
        if (walk == null || walk.chest != chest) { walks[bot.uniqueId] = Walk(chest, gap, steps); return false }
        if (gap < walk.best - 1.0) { walk.best = gap; walk.since = steps; return false }
        return steps - walk.since > NO_NEARER_STEPS
    }

    /** A runner is one until it is at its chest, clear of the ring, or out of time. */
    private fun run(bot: Player) {
        val chest = runners[bot.uniqueId] ?: return
        val at = bot.location
        val there = chest in (seen[bot.uniqueId] ?: emptySet<Chest>())
        if (!there && seconds < ChestRules.AWAY_SECONDS && hypot(at.x - midX, at.z - midZ) < ChestRules.AWAY_CLEAR) return
        runners.remove(bot.uniqueId)
        // The rest of the way is an ordinary walk to a chest: it stops for a fight like any other.
        if (!there && (noLoot || chest.loot.isNotEmpty())) chestGoals[bot.uniqueId] = chest
    }

    private fun step() {
        if (game.getState() != MinigameState.IN_PROGRESS || game.worldManager.getWorld() == null) return
        steps++
        val standing = alive()
        if (!opened && !skywars) opening()
        // (Nobody is building a bridge who is no longer in the fight.)
        if (bridges.isNotEmpty()) bridges.keys.retainAll(standing.map { it.uniqueId }.toSet())
        chestGoals.keys.retainAll(standing.map { it.uniqueId }.toSet())
        runners.keys.retainAll(standing.map { it.uniqueId }.toSet())
        for (bot in standing) if (BotManager.isBot(bot) && bot.uniqueId !in BotManager.standIns) {
            lootNear(bot)
            // (A bot that has left its chest to go and eat is not failing to get to it.)
            (runners[bot.uniqueId] ?: chestGoals[bot.uniqueId]?.takeIf { !hungry(bot) })?.let { chest ->
                if (noNearer(bot, chest)) botCannotReach(bot, BotGoal(chest.centre(world), 0.0, "chest ${chest.x} ${chest.y} ${chest.z}"))
            }
            run(bot)
            if (bot.uniqueId in runners) continue
            // Which chest it is going for is looked at again twice a second (and at once when the one it had is empty or done with).
            val going = chestGoals[bot.uniqueId]
            if (going == null && steps % 2 == 0 || going != null && ((going.loot.isEmpty() && !noLoot) || going in (seen[bot.uniqueId] ?: emptySet<Chest>()))) {
                val next = nextChest(bot)
                if (next == null) chestGoals.remove(bot.uniqueId) else chestGoals[bot.uniqueId] = next
            }
            if (skywars) build(bot, standing)
        }
        if (steps * STEP_TICKS % 20 == 0) border(standing)
        if (BotManager.debug && steps * STEP_TICKS % 600 == 0) log(status())
    }

    /** The chests that still have something in them (a test opens one). */
    fun fullChests(): List<Block> = chests.values.filter { it.loot.isNotEmpty() }.map { world.getBlockAt(it.x, it.y, it.z) }

    /** For the log: who is left, what is left in the chests, how wide the border is. */
    fun status(): String = "${alive().size} alive of ${fighters().size}; ${seconds}s in; chests with something in them ${chests.values.count { it.loot.isNotEmpty() }} of ${chests.size}; " +
        chestsDrawn().let { (drawn, loaded) -> "chests drawn $drawn of the $loaded loaded; " } +
        "border ${world.worldBorder.size.toInt()}; bridges being built ${bridges.size}; running from the middle ${runners.size}; blocks held " +
        alive().filter { blocksOf(it) > 0 }.joinToString(" ") { "${BotManager.displayNameOf(it)}=${blocksOf(it)}" }

    /** A bot beside a chest takes what it can use out of it: the blocks, and an item if its hands are free. */
    private fun lootNear(bot: Player) {
        val at = bot.location
        val mine = seen.getOrPut(bot.uniqueId) { HashSet() }
        for (chest in chests.values) {
            if (chest in mine || (chest.loot.isEmpty() && !noLoot)) continue
            if (abs(chest.x + .5 - at.x) > REACH || abs(chest.z + .5 - at.z) > REACH || abs(chest.y - at.y) > REACH) continue
            mine += chest
            var took = 0
            for (loot in chest.loot.toList()) if (!loot.pearl && take(bot, chest, loot)) took++
            if (took > 0) { world.playSound(chest.centre(world), Sound.BLOCK_CHEST_OPEN, 0.6f, 1f); bot.swingMainHand() }
            log("${BotManager.displayNameOf(bot)} opened the chest at ${chest.x} ${chest.y} ${chest.z}: took $took, left ${chest.loot.size}; blocks ${blocksOf(bot)}")
        }
    }

    // ------------------------------------------------------------------ the border

    /** Skywars: the second from which only two were left (below zero: not yet). */
    private var duelFrom = -1
    /** For the log: the step at which each bot last said why it is not building. */
    private val digSaid = HashMap<UUID, Int>()

    private fun border(standing: List<Player>) {
        // Skywars, the last two: the border starts in at once. Two bots left on islands of their
        // own with no blocks to build with sat there until it came, five minutes later (hunger
        // used to end that, and is off here now).
        if (skywars && duelFrom < 0 && standing.size <= 2 && fighters().size > 2 && seconds >= ChestRules.DUEL_AFTER) duelFrom = seconds
        val wide = if (skywars) ChestRules.borderAt(seconds, fullBorder, ChestRules.skyHolds(duelFrom), ChestRules.SKY_BORDER_CLOSES, ChestRules.SKY_BORDER_END)
            else ChestRules.borderAt(seconds, fullBorder)
        val border = world.worldBorder
        if (wide < border.size - 0.01) {
            if (border.size >= fullBorder - 0.01) {
                say("The border is closing in!")
                fighters().forEach { it.playSound(it.location, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.6f) }
            }
            border.setSize(wide, 1L)
        }
        // Whoever is on the far side of it is hurt until they are back in (the game's own border damage is switched off with every other).
        val half = border.size / 2
        for (p in standing) {
            val at = p.location
            if (abs(at.x - border.center.x) <= half && abs(at.z - border.center.z) <= half) continue
            val max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
            BrawlDamageEvent(p, Damager.System, max * ChestRules.BORDER_HURTS, sourceName = "World Border", automaticKnockback = false, ignoreArmor = true).callEvent()
        }
    }

    /** Where a bot outside the border, or about to be, should be going: the middle of the map. */
    private fun middle(): Location = Location(world, map.worldBorderCenterX, map.spawnPoints.map { it.y }.average(), map.worldBorderCenterZ)

    // ------------------------------------------------------------------ Skywars: blocks

    override fun mayBreak(player: Player, block: Block): Boolean {
        if (!skywars || block.type in KEPT || chests.containsKey(key(block.x, block.y, block.z))) return false
        // What is broken goes into the hand that broke it, to build with (nothing lies on the ground in this game).
        if (block.type.isSolid && block.type.isOccluding && block.type.isItem) player.inventory.addItem(building(block.type, 1))
        return true
    }

    override fun mayPlace(player: Player, block: Block): Boolean {
        if (!skywars || block.y > buildTop) return false
        val border = world.worldBorder
        return abs(block.x + .5 - border.center.x) < border.size / 2 && abs(block.z + .5 - border.center.z) < border.size / 2
    }

    private fun solid(x: Int, y: Int, z: Int) = world.isChunkLoaded(x shr 4, z shr 4) && world.getBlockAt(x, y, z).type.isSolid

    /** The block a fighter with their feet at [at] is standing on, if there is one. */
    private fun under(at: Location): ChestRules.Cell? {
        val x = floor(at.x).toInt(); val z = floor(at.z).toInt(); val y = floor(at.y - 0.2).toInt()
        return if (solid(x, y, z)) ChestRules.Cell(x, y, z) else null
    }

    /**
     * From [from] in a straight line towards [to]: the last block with ground under the line before
     * it runs out over nothing, and the first block of ground it comes to again. Null when the
     * line never leaves the ground (no bridge needed) or never finds any again.
     */
    private fun gap(from: ChestRules.Cell, to: Location): Pair<ChestRules.Cell, ChestRules.Cell>? {
        val dx = to.x - (from.x + .5); val dz = to.z - (from.z + .5)
        val length = hypot(dx, dz)
        if (length < 3.0) return null
        var last = from
        var out = false
        var i = 1
        while (i <= minOf(length.toInt() + 6, MAX_BRIDGE + 12)) {
            val x = floor(from.x + .5 + dx / length * i).toInt(); val z = floor(from.z + .5 + dz / length * i).toInt()
            // Ground here is something solid within a few blocks of the height the line is at, with room over it.
            // (Once out over nothing, what it comes to may be a good deal higher than where it left: the island in the middle
            // of Domes stands six blocks over the ring round it, and with only two looked at nobody on the ring had anywhere
            // to build to. A bridge climbs a block at a time.)
            val ground = (last.y + (if (out) RISE else 2) downTo last.y - (if (out) DROP else 2)).firstOrNull { y -> solid(x, y, z) && !solid(x, y + 1, z) && !solid(x, y + 2, z) }
            if (ground != null) {
                val here = ChestRules.Cell(x, ground, z)
                if (out) return last to here
                last = here
            } else out = true
            i++
        }
        return null
    }

    /** A Skywars bot with blocks builds: a bridge planned from the edge it stands at, a block at a time as it gets to the end of what is built. */
    private fun build(bot: Player, standing: List<Player>) {
        val id = bot.uniqueId
        val bridge = bridges[id]
        if (bridge != null) {
            val at = bot.location
            val on = bridge.standOn
            val near = hypot(on.x + .5 - at.x, on.z + .5 - at.z) < 1.1 && abs(on.y + 1 - at.y) < 1.3
            if (!near) {
                // Knocked off it, or gone after somebody: a bridge nobody has stood at the end of for a while is given up.
                if (++bridge.idle > GIVE_UP_STEPS) {
                    // (Not to the same place again: whatever stopped it is still there.)
                    bridges.remove(id); noBridgeUntil[id] = steps + 20; badLands.getOrPut(id) { HashSet() } += bridge.to
                    log("${BotManager.displayNameOf(bot)} gives its bridge up, ${bridge.cells.size - bridge.next} blocks short")
                }
                return
            }
            bridge.idle = 0
            if (bridge.next >= bridge.cells.size) {
                bridges.remove(id)
                log("${BotManager.displayNameOf(bot)} finished a bridge of ${bridge.cells.size} blocks to ${bridge.to.x} ${bridge.to.y} ${bridge.to.z}; ${blocksOf(bot)} blocks left")
                return
            }
            val cell = bridge.cells[bridge.next]
            if (!solid(cell.x, cell.y, cell.z)) {
                val stack = bot.inventory.contents.firstOrNull { isBuilding(it) }
                if (stack == null) { bridges.remove(id); noBridgeUntil[id] = steps + 40; log("${BotManager.displayNameOf(bot)} ran out of blocks ${bridge.cells.size - bridge.next} short"); return }
                val block = world.getBlockAt(cell.x, cell.y, cell.z)
                block.type = stack.type
                stack.amount -= 1
                bot.swingMainHand()
                world.playSound(block.location, block.blockSoundGroup.placeSound, 0.8f, 0.9f)
            }
            bridge.standOn = cell
            bridge.next++
            return
        }
        if ((noBridgeUntil[id] ?: 0) > steps || !bot.isOnGround) return
        val have = blocksOf(bot)
        // Not while there is still a chest to open here, nor with somebody to fight at arm's length.
        val waiting = chestGoals[id]?.takeIf { !hungry(bot) }?.let { "has the chest at ${it.x} ${it.y} ${it.z} to go to" }
            ?: "has somebody within six blocks".takeIf { standing.any { it != bot && !game.arePlayersOnSameTeam(bot, it) && it.location.distanceSquared(bot.location) < 36.0 } }
        val island = if (waiting == null) ground(bot) else emptyList()
        if (waiting != null || island.isEmpty()) {
            if (steps - (digSaid[id] ?: -1000) > 80) { digSaid[id] = steps; log("${BotManager.displayNameOf(bot)} is not building: ${waiting ?: "no ground it knows under it"}") }
            return
        }
        // Every place worth building to, and the bridge to it.
        val refused = badLands[id] ?: emptySet()
        val plans = destinations(bot, standing).mapNotNull { (goal, worth) ->
            // From the block of the ground it can walk on that is nearest the place (a line from where it
            // stands goes through whatever is in between: the wall of a dome, a tree, a house).
            val nearest = island.minByOrNull { hypot(it.x + .5 - goal.x, it.z + .5 - goal.z) } ?: return@mapNotNull null
            // (Somewhere it can walk to needs no bridge.)
            if (hypot(nearest.x + .5 - goal.x, nearest.z + .5 - goal.z) < 3.0) return@mapNotNull null
            val from = ChestRules.Cell(nearest.x, floor(nearest.y - 0.2).toInt(), nearest.z)
            val (edge, land) = gap(from, goal) ?: return@mapNotNull null
            if (land in refused) return@mapNotNull null
            val cells = ChestRules.bridge(edge.x, edge.y, edge.z, land.x, land.y, land.z)
            if (cells.size < MIN_BRIDGE || cells.size > MAX_BRIDGE || !overNothing(cells)) null
            else Triple(cells, edge, land) to cells.size - worth
        }
        // The shortest of them that these blocks pay for.
        val plan = plans.filter { have >= ChestRules.blocksFor(it.first.first.size) }.minByOrNull { it.second }?.first
        if (plan == null) {
            // Somewhere to build to and not the blocks for it: what a player does then is dig some
            // out of the island. (Six bots with eight to thirty-six blocks each stood on six islands
            // for four minutes, 2026-11-30: the chests they could get to were empty, and until then
            // hunger had ended such a match before anybody saw it.)
            val said = steps - (digSaid[id] ?: -1000) > 80
            if (plans.isNotEmpty()) {
                val dug = steps % DIG_EVERY != 0 || dig(bot, standing)
                if (!dug) noBridgeUntil[id] = steps + 40
                if (said) { digSaid[id] = steps; log("${BotManager.displayNameOf(bot)} has $have blocks and wants ${plans.minOf { ChestRules.blocksFor(it.first.first.size) }} for the shortest of ${plans.size} bridges: ${if (dug) "digging some out of the island" else "nothing here to dig"}") }
            } else {
                // (Nowhere at all: a place it gave up on once is worth another look in a while.)
                if (said) { digSaid[id] = steps; log("${BotManager.displayNameOf(bot)} has $have blocks and nowhere to build to from ${bot.location.blockX} ${bot.location.blockY} ${bot.location.blockZ} (${refused.size} places given up, island of ${island.size} blocks)") }
                badLands.remove(id)
                noBridgeUntil[id] = steps + 40
            }
            return
        }
        val (cells, edge, land) = plan
        bridges[id] = Bridge(cells, edge, land)
        log("${BotManager.displayNameOf(bot)} starts a bridge of ${cells.size} blocks from ${edge.x} ${edge.y} ${edge.z} to ${land.x} ${land.y} ${land.z} with $have blocks")
    }

    /**
     * A bot digs one block out of the island round it to build with. Never out of the floor: the
     * first bots that dug took the ground from round their own feet, three blocks deep, and stood
     * on what was left with no way off it (2026-11-30). What goes is what stands on the island
     * (a wall of its dome, a tree's trunk) and what is under the floor with the floor still over
     * it. Not a chest, and nothing somebody is standing on. False when there is nothing to dig.
     */
    private fun dig(bot: Player, standing: List<Player>): Boolean {
        val at = bot.location
        val feet = floor(at.y + 0.2).toInt()
        var best: Block? = null
        var bestScore = Double.MAX_VALUE
        for (dx in -DIG_REACH..DIG_REACH) for (dz in -DIG_REACH..DIG_REACH) for (dy in -DIG_DEEP..DIG_HIGH) {
            // (feet - 1 is the floor it and everybody else walks on.)
            if (dy == -1) continue
            val block = world.getBlockAt(at.blockX + dx, feet + dy, at.blockZ + dz)
            val type = block.type
            if (!type.isSolid || !type.isOccluding || !type.isItem || type in KEPT || chests.containsKey(key(block.x, block.y, block.z))) continue
            // Under the floor only what is covered, so that the floor stays; and not the last thing between the floor and the void.
            if (dy < -1 && (!solid(block.x, block.y + 1, block.z) || !solid(block.x, block.y - 1, block.z))) continue
            if (standing.any { p -> abs(p.location.x - (block.x + .5)) < 0.9 && abs(p.location.z - (block.z + .5)) < 0.9 && p.location.y - block.y in 0.5..2.6 }) continue
            val score = dx * dx + dz * dz + abs(dy) + if (dy < 0) 8.0 else 0.0
            if (score < bestScore) { bestScore = score; best = block }
        }
        val block = best ?: return false
        val type = block.type
        world.playSound(block.location, block.blockSoundGroup.breakSound, 0.8f, 0.9f)
        block.type = Material.AIR
        bot.inventory.addItem(building(type, 1))
        bot.swingMainHand()
        islands.remove(bot.uniqueId)
        return true
    }

    /** The ground a bot can walk and hop over from where it stands (its island, and whatever has been bridged to it), looked at again every few seconds. */
    private fun ground(bot: Player): List<dev.betrix.superSmashMobsBrawl.bots.RouteNode> {
        islands[bot.uniqueId]?.takeIf { steps - it.first < ISLAND_STEPS }?.let { return it.second }
        val nav = dev.betrix.superSmashMobsBrawl.bots.ArenaNav.of(world, map.voidLevel.toInt(), dev.betrix.superSmashMobsBrawl.bots.Mobility.CAREFUL)
        val start = nav.nearest(bot.location, 3.0) ?: return emptyList()
        val found = LinkedHashSet<dev.betrix.superSmashMobsBrawl.bots.RouteNode>()
        val queue = ArrayDeque<dev.betrix.superSmashMobsBrawl.bots.RouteNode>()
        found += start; queue += start
        while (queue.isNotEmpty() && found.size < ISLAND_NODES) {
            val node = queue.removeFirst()
            for (edge in nav.base(node)) if (found.add(edge.node)) queue += edge.node
        }
        return found.toList().also { islands[bot.uniqueId] = steps to it }
    }

    /** Is this a bridge over a drop, and not a few blocks set down on a slope or round a tree? Most of it has nothing under it for a long way. */
    private fun overNothing(cells: List<ChestRules.Cell>): Boolean =
        cells.count { c -> (1..DEEP).none { solid(c.x, c.y - it, c.z) } } * 2 >= cells.size

    /**
     * Where a Skywars bot might build to, each with what getting there is worth in blocks of
     * bridge: until it is at the middle, the middle itself and every island on the way to it (a
     * chest stands on each, which is how they are known); from the middle, whoever is left. A
     * bridge straight to the middle takes more blocks than one island's chest holds: island by
     * island is how a player with one stack gets there too.
     */
    private fun destinations(bot: Player, standing: List<Player>): List<Pair<Location, Double>> {
        val at = bot.location
        val centre = middle()
        val out = hypot(centre.x - at.x, centre.z - at.z)
        if (out <= MIDDLE_NEAR) return standing.filter { it != bot && !game.arePlayersOnSameTeam(bot, it) && it.isOnGround }
            .sortedBy { it.location.distanceSquared(at) }.take(3).map { it.location to 0.0 }
        val islands = chests.values.map { it.centre(world) }.filter { c ->
            val far = hypot(c.x - at.x, c.z - at.z)
            far in 6.0..ISLAND_SEARCH && hypot(centre.x - c.x, centre.z - c.z) < out - 4.0
        }
        // (Nearer the middle is worth a longer bridge: half a block for every block gained.)
        return (islands + centre).map { it to (out - hypot(centre.x - it.x, centre.z - it.z)) * 0.5 }
    }

    // ------------------------------------------------------------------ the bots

    /**
     * The nearest chest worth this bot's walk: something in it that it can use, not one it has been
     * to, and (in Skywars, where the next island is across the void) one that stands on ground it
     * can walk to.
     */
    private fun nextChest(bot: Player): Chest? {
        val at = bot.location
        val mine = seen[bot.uniqueId] ?: emptySet()
        // (In the first minute of Survival Games it looks in every chest it comes by, whatever it is holding: it is what everybody is doing.)
        val early = early(bot)
        val rushing = rushing(bot)
        val carrying = !early && !rushing && bot.inventory.contents.any { ItemService.kind(it)?.let { k -> !k.tool } == true }
        val reach = if (skywars) SKY_CHESTS else if (early) EARLY_CHESTS else GAMES_CHESTS
        // (Whoever ran from the middle does not go back to its chests while that minute lasts: the
        // nearest chest it had not looked in was one of those, and it walked back into the fight it had left.)
        val near = chests.values.filter { c -> c !in mine && ((noLoot && (early || rushing)) || c.loot.any { it.blocks != null || (it.item != null && !carrying) }) &&
            abs(c.y - at.y) < CHEST_RISE && hypot(c.x + .5 - at.x, c.z + .5 - at.z) < reach &&
            (!early || hypot(c.x + .5 - midX, c.z + .5 - midZ) >= ChestRules.AWAY_NEAR) }
        if (near.isEmpty()) return null
        val island = if (skywars) ground(bot) else null
        return near.filter { c -> island == null || island.any { n -> abs(n.x - c.x) <= 2 && abs(n.z - c.z) <= 2 && abs(n.y - c.y) <= 3.0 } }
            .minByOrNull { c -> hypot(c.x + .5 - at.x, c.z + .5 - at.z) + abs(c.y - at.y) * 2 }
    }

    override fun botGoal(bot: Player): BotGoal? {
        if (!began) return null
        // Outside the border, or about to be: inside comes before anything else.
        val border = world.worldBorder
        val at = bot.location
        if (maxOf(abs(at.x - border.center.x), abs(at.z - border.center.z)) > border.size / 2 - BORDER_KEEP && border.size < fullBorder - 1)
            return BotGoal(middle(), border.size / 2 - BORDER_KEEP - 2, "inside the border")
        bridges[bot.uniqueId]?.let { b -> return BotGoal(Location(world, b.standOn.x + .5, b.standOn.y + 1.0, b.standOn.z + .5), 0.45, "bridge") }
        runners[bot.uniqueId]?.let { c -> return BotGoal(Location(world, c.x + .5, c.y.toDouble(), c.z + .5), REACH - 0.6, "chest ${c.x} ${c.y} ${c.z}", urgent = true) }
        // (Hungry: no chest is worth the walk now. With nothing the mode wants of it, it goes for whoever it knows of, or looks at its compass.)
        if (hungry(bot)) return null
        chestGoals[bot.uniqueId]?.let { c -> return BotGoal(Location(world, c.x + .5, c.y.toDouble(), c.z + .5), REACH - 0.6, "chest ${c.x} ${c.y} ${c.z}", peaceful = early(bot) || rushing(bot)) }
        return null
    }

    override fun botCannotReach(bot: Player, goal: BotGoal) {
        // A chest there is no way to (hung under an island, behind a wall) is not gone back to.
        if (goal.key.startsWith("chest ")) {
            val (x, y, z) = goal.key.removePrefix("chest ").split(' ').map { it.toInt() }
            val chest = chests[key(x, y, z)]
            chest?.let { seen.getOrPut(bot.uniqueId) { HashSet() } += it }
            log("${BotManager.displayNameOf(bot)} found no way to the chest at $x $y $z")
            // A runner whose chest it was runs for another one out the same way.
            if (chest != null && runners[bot.uniqueId] == chest) {
                runners.remove(bot.uniqueId)
                awayFor(bot)?.let { runners[bot.uniqueId] = it }
            }
            // (And one that was just walking to it has the next one in mind at once: with nothing
            // to go for it is a bot with somebody to fight, and in its first minutes it is not that.)
            if (chest != null && chestGoals[bot.uniqueId] == chest) {
                val next = nextChest(bot)
                if (next == null) chestGoals.remove(bot.uniqueId) else chestGoals[bot.uniqueId] = next
            }
        } else if (goal.key == "bridge") bridges.remove(bot.uniqueId)
    }

    override fun intro(): List<String> = if (skywars) listOf(
        "${game.allPlayers().size} players, one life each, no double jump",
        "Loot the chests and build across with blocks",
        "The border closes in after ${ChestRules.SKY_BORDER_HOLDS / 60} minutes, or on the last two",
    ) else listOf(
        "${game.allPlayers().size} players, one life each, no double jump",
        "Loot the chests all over the map",
        "The border closes in after ${ChestRules.BORDER_HOLDS / 60} minutes",
    )

    override fun teardown() {
        super<Manageable>.teardown()
        chests.clear(); seen.clear(); bridges.clear(); noBridgeUntil.clear(); badLands.clear(); islands.clear(); chestGoals.clear(); runners.clear(); rushers.clear(); startedAt.clear(); earlyUntil.clear(); walks.clear(); huntAt.clear(); hunting.clear()
    }

    companion object {
        /** The game looks at its bots four times a second. */
        const val STEP_TICKS = 5
        /** A bot this near a chest (along each axis) can open it. */
        const val REACH = 3.0
        /** How far a bot goes for a chest: about its own island in Skywars, further on the ground of Survival Games. */
        const val SKY_CHESTS = 22.0
        const val GAMES_CHESTS = 32.0
        /** ... and further still in its first minute, when the next chest is all anybody who ran is after. */
        const val EARLY_CHESTS = 140.0
        const val CHEST_RISE = 9.0
        /** A chest a runner makes for as Survival Games starts is no more than this far above or below the ring. */
        const val AWAY_RISE = 12.0
        /** The chest nearest a place to start counts as that island's if it is within this many blocks. */
        const val HOME_CHEST = 14.0
        /** Blocks a bot wants before it thinks of building, and the longest bridge it sets out on. */
        const val MIN_BLOCKS = 8
        const val MAX_BRIDGE = 64
        /** Fewer blocks than this is no bridge: a step down a slope, a way round a tree. */
        const val MIN_BRIDGE = 3
        /** With nothing solid this far under a block, it is over a drop. */
        const val DEEP = 8
        /** How far off an island may be to be built to. */
        const val ISLAND_SEARCH = 46.0
        /** The most blocks of ground a bot's own is followed over, and how many steps that reading is good for. */
        const val ISLAND_NODES = 700
        const val ISLAND_STEPS = 16
        /** How far below the line a bridge may come down onto ground. */
        const val DROP = 5
        /** Steps (a quarter second each) away from the end of its bridge after which a bot has given it up. */
        const val GIVE_UP_STEPS = 60
        /** A bot short of blocks digs one every this many steps (two a second), from within this many blocks of its feet. */
        /** How far above the line a bridge may come up onto ground. */
        const val RISE = 8
        const val DIG_EVERY = 2
        const val DIG_REACH = 5
        const val DIG_DEEP = 4
        const val DIG_HIGH = 3
        /** Steps on the way to a chest without getting a block nearer to it, after which there is no way to it. */
        const val NO_NEARER_STEPS = 40
        /** A bot within this many blocks of the middle is at it. */
        const val MIDDLE_NEAR = 16.0
        /** Blocks inside the border a bot keeps. */
        const val BORDER_KEEP = 6.0
        /** How far over the highest place to start blocks may be put. */
        const val BUILD_ROOM = 24
        val BUILDING = NamespacedKey("ssm", "building_block")
        private val BLOCKS = listOf(Material.OAK_PLANKS, Material.COBBLESTONE)
        /** Blocks that are not broken whatever the mode: what holds loot or has a use of its own. */
        private val KEPT = setOf(Material.CHEST, Material.TRAPPED_CHEST, Material.ENDER_CHEST, Material.ENCHANTING_TABLE, Material.BEDROCK, Material.BARRIER)
    }
}
