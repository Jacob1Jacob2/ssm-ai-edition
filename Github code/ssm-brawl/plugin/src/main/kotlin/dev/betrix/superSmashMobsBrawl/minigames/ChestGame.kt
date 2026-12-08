package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain
import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.events.BrawlDamageEvent
import dev.betrix.superSmashMobsBrawl.events.Damager
import dev.betrix.superSmashMobsBrawl.extensions.isBrawlInventory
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
 * Skywars and Survival Games: one life, a weaker double jump, and things to find in the map's chests
 * ([LootRules] says what, [ChestRules] has the other numbers).
 *
 * A chest is a chest: opened, taken from and put into, and what is found is the finder's to carry,
 * wear, eat and use ([ChestLoot], [LootPlay]). Skywars has blocks in its chests, which are placed
 * and broken as in any Skywars, and its bots build with them: across to the middle, and from there
 * to whoever is left. The Smash Crystal comes as a supply drop ([SupplyDrop]). A match is brought
 * to its end by the world border closing in (Survival Games, on a map 700 blocks across) or by the
 * map itself going from the outside in (Skywars: [Corruption]).
 */
class ChestGame(private val game: BrawlMinigame, override val mode: OtherMode) : Manageable(), ModeGame {
    private val skywars = mode == OtherMode.SKYWARS
    override val objective get() = if (game.sides.isNotEmpty() || game.settings.allBotsVsPlayer) "Defeat the opposing team!" else "Last player alive wins!"

    /**
     * One chest of the map and what is in it: a chest like any other, opened, taken from and put
     * into (the user, 2026-12-01: "You cant hold more than 1 item ... You cant move any items in
     * your inventory you should be able to"). Until then it was a menu that handed one thing over
     * at a click, by the arena's rule of one item carried at a time.
     */
    class Chest(val x: Int, val y: Int, val z: Int) {
        val inventory: org.bukkit.inventory.Inventory = Bukkit.createInventory(null, 27, Component.text("Chest")).also { it.isBrawlInventory = true }
        val empty: Boolean get() = inventory.isEmpty
        fun centre(world: World) = Location(world, x + .5, y + .5, z + .5)
    }

    /** What the chest items do when they are used (see [LootPlay]). */
    private lateinit var play: LootPlay

    /** Those who are out, and whom they are watching (see [Watching]). */
    private val watching by lazy { Watching(plugin, game, { alive() }) { log(it) } }
    /** For a test: the same. */
    fun testWatching(): Watching = watching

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
    /** Something the bots may have a word to say about (the mode's own lines: see BotDialogue.modeEvent). */
    private fun talk(what: String, bot: Player? = null, detail: String = "") =
        dev.betrix.superSmashMobsBrawl.services.BotConversationService.modeEvent(game, what, bot, detail)

    override fun setup() {
        val loaded = game.worldManager.getWorld() ?: return
        world = loaded.world
        map = loaded.data
        // A map made twice the size has its islands twice as far apart, and half the size half as far.
        spread = loaded.transform.scale.factor.coerceAtLeast(1.0)
        inner = (ChestRules.CORRUPT_INNER * loaded.transform.scale.factor).coerceAtLeast(8.0)
        homeChest = HOME_CHEST * loaded.transform.scale.factor.coerceAtLeast(1.0)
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
            if (game.allPlayers().none { it.uniqueId == player.uniqueId }) return@event
            if (supply?.clicked(player, block) == true) { isCancelled = true; return@event }
            val chest = chests[key(block.x, block.y, block.z)] ?: return@event
            isCancelled = true
            if (game.getState() == MinigameState.IN_PROGRESS && player.gameMode == GameMode.SURVIVAL && hand == org.bukkit.inventory.EquipmentSlot.HAND) open(player, chest)
        })
        // A chest's lid comes down again when the last of those looking into it has done.
        listeners.add(event<org.bukkit.event.inventory.InventoryCloseEvent> {
            val chest = chestOf[inventory] ?: return@event
            if (inventory.viewers.count { it != player } == 0) lid(chest, false)
        })
        play = LootPlay(game, skywars) { block -> block.type in KEPT || chests.containsKey(key(block.x, block.y, block.z)) || supply?.owns(block) == true }
        play.setup()
        // The crystal in a supply drop is taken by clicking it.
        listeners.add(event<org.bukkit.event.inventory.InventoryClickEvent>(priority = org.bukkit.event.EventPriority.HIGH) {
            val drop = supply ?: return@event
            val player = whoClicked as? Player ?: return@event
            if (clickedInventory == drop.inventory && drop.clickedInside(player, slot, currentItem)) isCancelled = true
        })
        // Kills and assists, for the sidebar: whoever hurt somebody in their last ten seconds and did not get the kill assisted in it.
        listeners.add(event<dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent>(priority = org.bukkit.event.EventPriority.LOWEST) {
            if (game.allPlayers().none { it.uniqueId == player.uniqueId }) return@event
            hurtBy[player.uniqueId] = dev.betrix.superSmashMobsBrawl.services.CombatLogService.recentAttackers(player, ASSIST_MS)
            // One life: whoever died is out, and watches the rest ([Watching]). A second and a half on,
            // so that what killed them, and whoever was watching them, is seen out first.
            val gone = player
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (!began || game.getState() != MinigameState.IN_PROGRESS || game.worldManager.getWorld()?.world != world) return@Runnable
                watching.died(gone)
                if (gone.isOnline && (!BotManager.isBot(gone) || gone.uniqueId in BotManager.standIns)) watching.begin(gone)
            }, 30L)
        })
        listeners.add(event<dev.betrix.superSmashMobsBrawl.events.BrawlKillEvent> {
            if (game.allPlayers().none { it.uniqueId == killer.uniqueId }) return@event
            kills.merge(killer.uniqueId, 1, Int::plus)
            hurtBy.remove(victim.uniqueId)?.filter { it != killer.uniqueId && it != victim.uniqueId }?.forEach { assists.merge(it, 1, Int::plus) }
        })
        // Survival Games' grace period: what one fighter (or what they threw, shot or summoned) would do to another is not done.
        listeners.add(event<BrawlDamageEvent>(priority = org.bukkit.event.EventPriority.LOWEST) {
            if (!grace || damager !is Damager.DamagerLivingEntity) return@event
            val hurt = victim as? Player ?: return@event
            if (game.allPlayers().any { it.uniqueId == hurt.uniqueId }) isCancelled = true
        })
        if (skywars) {
            // As far out as the furthest island, and a little: what is corrupted is the map, not the empty sky round it.
            corruptOuter = ((map.spawnPoints.map { hypot(it.x - midX, it.z - midZ) } + map.chests.map { hypot(it.x - midX, it.z - midZ) }).maxOrNull() ?: (fullBorder / 2)) + CORRUPT_MARGIN
            // (That is where the count starts. What is built further out than that goes too, first and fast: see [Corruption].)
            corruption = Corruption(world, midX, midZ, corruptOuter, inner, maxOf(world.minHeight, map.voidLevel.toInt() - 8),
                map.extent.takeIf { it.size == 4 && !oldCorruption }) { x, y, z ->
                supply?.owns(world.getBlockAt(x, y, z)) == true }
        }
    }

    /**
     * What the map modifiers of Other Gamemodes change of the mode's own distances: how much
     * further things are on a map made twice the size ([spread]: 2 there, else 1), how far out the
     * corruption of Skywars stops ([inner]), and how near a chest is its island's ([homeChest]).
     */
    private var spread = 1.0
    private var inner = ChestRules.CORRUPT_INNER
    private var homeChest = HOME_CHEST

    /** The chests by the inventory that is theirs, to know which lid to shut. */
    private val chestOf = HashMap<org.bukkit.inventory.Inventory, Chest>()

    private fun lid(chest: Chest, open: Boolean) {
        val state = world.getBlockAt(chest.x, chest.y, chest.z).state as? org.bukkit.block.Lidded ?: return
        if (open) state.open() else state.close()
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

    /**
     * Puts this match's loot into the map's chests: so many things a chest as the item setting
     * says ([LootRules.chestRange]), each a common, uncommon or rare one of the chest items
     * ([LootRules.roll]). In Skywars the chest on every island a fighter starts on has blocks to
     * build off it with whatever else is in it, and with items off blocks are all there is.
     */
    private fun fill() {
        val all = map.chests.map { Chest(it.x.toInt(), it.y.toInt(), it.z.toInt()) }
        all.forEach { chests[key(it.x, it.y, it.z)] = it; chestOf[it.inventory] = it }
        val random = kotlin.random.Random.Default
        val slots = HashMap<Chest, ArrayDeque<Int>>()
        fun put(chest: Chest, stack: ItemStack) = chest.inventory.setItem(slots.getOrPut(chest) { ArrayDeque((0 until 27).shuffled(random)) }.removeFirst(), stack)
        // (How full: the modes' own Chest Items if the match was started from Other Gamemodes, else the Items setting.)
        val picked = game.settings.chestSeconds
        val on = if (picked != null) picked > 0 else game.settings.items
        val interval = if (picked != null) picked else LootRules.interval(game.settings.itemIntervalSeconds, random)
        lootOn = on
        var items = 0
        if (on) for (chest in all) repeat(LootRules.chestItems(true, interval, random)) {
            val loot = LootRules.roll(skywars, random)
            put(chest, ChestLoot.stack(loot, LootRules.amount(loot, random))); items++
            // (A bow has its arrows beside it: one found is one that can be shot.)
            LootRules.comesWith(loot)?.let { put(chest, ChestLoot.stack(it, LootRules.amount(it, random))) }
        }
        var blocks = 0
        if (skywars) {
            // Everybody can build off the island they start on: the chest nearest each has a good stack.
            val home = map.spawnPoints.mapNotNull { s -> all.minByOrNull { c -> hypot(c.x + .5 - s.x, c.z + .5 - s.z) + abs(c.y - s.y) }
                ?.takeIf { c -> hypot(c.x + .5 - s.x, c.z + .5 - s.z) < homeChest } }.toSet()
            // (Twice as far to the next island: twice the blocks to get there, a full stack.)
            val islandBlocks = (ChestRules.ISLAND_BLOCKS * spread).toInt().coerceAtMost(64)
            for (chest in all) {
                if (chest in home) { put(chest, ChestLoot.stack(BLOCKS.random(random), islandBlocks)); blocks += islandBlocks }
                // (With items on, the other chests' blocks are the common items they are.)
                else if (!on && random.nextDouble() < ChestRules.BLOCK_CHANCE) { put(chest, ChestLoot.stack(BLOCKS.random(random), ChestRules.BLOCK_STACK)); blocks += ChestRules.BLOCK_STACK }
            }
        }
        noLoot = all.all { it.empty }
        val range = LootRules.chestRange(on, interval)
        log("${map.id}: ${all.size} chests, $items items (${range.first} to ${range.last} a chest), $blocks blocks besides; border ${fullBorder.toInt()}")
    }

    /**
     * Items are off and there is nothing in any chest. The chests are still where the bots of
     * Survival Games run to and go round as the match starts: with none worth a walk nobody ran,
     * and a match started from a lobby with items off was twenty-three bots in the ring for half
     * a minute (2026-11-30).
     */
    private var noLoot = false
    /** There are things in the chests this match (Chest Items is not off). */
    private var lootOn = false

    /** A stack of blocks to build with, marked as such: a bot counts these, and not a kit's pumpkin or an Ice Cube, as what it can bridge with. */
    private fun building(material: Material, count: Int) = ItemStack.of(material, count).apply {
        editMeta { it.persistentDataContainer.set(BUILDING, PersistentDataType.BYTE, 1) }
    }
    private fun isBuilding(item: ItemStack?) = item != null && !item.type.isAir && item.itemMeta?.persistentDataContainer?.has(BUILDING, PersistentDataType.BYTE) == true
    private fun blocksOf(p: Player): Int = p.inventory.contents.filter { isBuilding(it) }.sumOf { it!!.amount }

    private fun open(player: Player, chest: Chest) {
        seen.getOrPut(player.uniqueId) { HashSet() } += chest
        lid(chest, true)
        player.openInventory(chest.inventory)
    }

    private val ARMOR_SLOTS = listOf(org.bukkit.inventory.EquipmentSlot.HEAD, org.bukkit.inventory.EquipmentSlot.CHEST,
        org.bukkit.inventory.EquipmentSlot.LEGS, org.bukkit.inventory.EquipmentSlot.FEET)

    /**
     * Is this something [bot] would take if it found it: better armor than it has on, a better
     * weapon, food, blocks where they are of use, a special item? Since 2026-12-08 also what a
     * bot now uses as a player does: a bow if it has none and arrows for it, snowballs, and the
     * finds that last, a Recharge Clock and a Heart Charm. Not a Jump Charm: a bot's jumps are
     * worked out beforehand for the weaker jump these modes have, and it would overshoot them all.
     * Not a rod or a shield, which it has no use for.
     */
    private fun wants(bot: Player, item: ItemStack): Boolean {
        val loot = ChestLoot.of(item) ?: return skywars && isBuilding(item)
        fun carried(which: (LootRules.Loot) -> Boolean) = bot.inventory.contents.sumOf { stack -> if (ChestLoot.of(stack)?.let(which) == true) stack!!.amount else 0 }
        return when (loot.kind) {
            LootRules.Kind.BLOCK -> skywars
            LootRules.Kind.ARMOR -> LootRules.armorSlot(loot.material).let { it >= 0 && LootRules.betterArmor(loot.material, bot.inventory.getItem(ARMOR_SLOTS[it]).type.name) }
            LootRules.Kind.WEAPON -> if (loot in BOWS) carried { it in BOWS } == 0 else LootRules.weaponDamage(loot.material) > ChestLoot.weaponDamage(bot)
            LootRules.Kind.FOOD -> bot.inventory.contents.count { ChestLoot.of(it)?.kind == LootRules.Kind.FOOD } < 3
            LootRules.Kind.THROWN -> loot == LootRules.Loot.FIRE_CHARGE || (loot == LootRules.Loot.SNOWBALLS && carried { it == loot } < 32)
            LootRules.Kind.AMMO -> carried { it == loot } < 16
            LootRules.Kind.SPECIAL -> true
            LootRules.Kind.UPGRADE -> loot != LootRules.Loot.JUMP_CHARM && carried { it == loot } == 0
            else -> false
        }
    }

    /** [bot] takes [item] for its own: armor goes on (what it had on is handed back), anything else into its inventory. What it had no room for comes back too. */
    private fun absorb(bot: Player, item: ItemStack): ItemStack? {
        val loot = ChestLoot.of(item)
        if (loot?.kind == LootRules.Kind.ARMOR) {
            val slot = ARMOR_SLOTS[LootRules.armorSlot(loot.material)]
            val had = bot.inventory.getItem(slot).takeIf { !it.type.isAir }?.clone()
            bot.inventory.setItem(slot, item.clone())
            return had
        }
        return bot.inventory.addItem(item.clone()).values.firstOrNull()
    }

    /** Survival Games, its first seconds: nobody can hurt anybody yet ([ChestRules.GRACE_SECONDS]). */
    private val grace: Boolean get() = !skywars && began && !oldStart && time < ChestRules.GRACE_SECONDS
    /** Its second half: time to be out of the middle ([ChestRules.GRACE_LEAVE]). */
    private val leaving: Boolean get() = grace && time >= ChestRules.GRACE_LEAVE
    /** Bots that have been sent out of the middle once. */
    private val sentOut = HashSet<UUID>()

    /**
     * With the grace period half over, a bot that is still in the middle runs for a chest further
     * out the way it came from, as the ones that ran at the start did, and looks after chests and
     * nobody for a while after that: nobody is left standing in a crowd when the fighting starts.
     */
    private fun clearOut(bot: Player) {
        if (!leaving || bot.uniqueId in runners || bot.uniqueId in sentOut) return
        val at = bot.location
        if (hypot(at.x - midX, at.z - midZ) >= ChestRules.AWAY_NEAR) return
        sentOut += bot.uniqueId
        rushers -= bot.uniqueId
        earlyUntil[bot.uniqueId] = maxOf(earlyUntil[bot.uniqueId] ?: 0,
            ChestRules.GRACE_SECONDS + kotlin.random.Random.nextInt(ChestRules.GRACE_QUIET_FROM, ChestRules.GRACE_QUIET_TO + 1))
        chestGoals.remove(bot.uniqueId)
        val to = awayFor(bot)
        if (to != null) runners[bot.uniqueId] = to
        log("${BotManager.displayNameOf(bot)} leaves the middle ${seconds}s in" + (to?.let { " for the chest at ${it.x} ${it.y} ${it.z}" } ?: ": no chest out its way, it just gets clear"))
    }

    /** The bar across the top of everybody's screen that counts it down. */
    private var graceBar: net.kyori.adventure.bossbar.BossBar? = null

    private fun graceStep() {
        val bar = graceBar ?: return
        val left = ChestRules.GRACE_SECONDS - time
        if (left > 0) {
            bar.name(Component.text("Grace period: ", NamedTextColor.WHITE).append(Component.text("${kotlin.math.ceil(left).toInt()}s", NamedTextColor.GREEN)).decoration(TextDecoration.BOLD, true))
            bar.progress((left / ChestRules.GRACE_SECONDS).toFloat().coerceIn(0f, 1f))
            return
        }
        fighters().forEach { it.hideBossBar(bar); it.playSound(it.location, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 1.2f) }
        graceBar = null
        say("The grace period is over: fight!")
        talk("grace")
        log("the grace period is over ${seconds}s in: ${alive().size} of ${fighters().size} alive, ${chests.values.count { it.empty }} of ${chests.size} chests emptied")
    }

    override fun begin() {
        began = true
        if (!skywars && !oldStart) {
            say("Grace period: nobody can be hurt for the first ${ChestRules.GRACE_SECONDS} seconds.")
            graceBar = net.kyori.adventure.bossbar.BossBar.bossBar(Component.empty(), 1f, net.kyori.adventure.bossbar.BossBar.Color.GREEN,
                net.kyori.adventure.bossbar.BossBar.Overlay.PROGRESS).also { bar -> fighters().forEach { it.showBossBar(bar) } }
            graceStep()
        }
        if (skywars) truce() else opening()
        nextSupply = game.settings.crystalDelaySeconds()
        runnables.add(repeatingTask(STEP_TICKS.toLong()) { step() })
        runnables.add(repeatingTask(1) { if (game.getState() == MinigameState.IN_PROGRESS && game.worldManager.getWorld() != null) supplyTick() })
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
            startedAt.getOrPut(bot.uniqueId) { bot.location.clone() }
            val away = if (random.nextDouble() < ChestRules.RUSH_SHARE) null else awayFor(bot)
            if (away == null) rushers += bot.uniqueId else { runners[bot.uniqueId] = away; earlyUntil[bot.uniqueId] = ChestRules.earlyEnd(random) }
        }
        // (Whoever stays knows which chest it is going for from the first tick as well.)
        for (bot in bots) if (bot.uniqueId in rushers) nextChest(bot)?.let { chestGoals[bot.uniqueId] = it }
        log("the start: ${runners.size} of ${bots.size} bots run for the chests further out, the rest go for the middle: " +
            bots.filter { it.uniqueId in rushers }.joinToString(" ") { BotManager.displayNameOf(it) })
    }

    /**
     * Skywars, as it starts: every bot has its own island to see to first, as a player does. For
     * its first [ChestRules.TRUCE_FROM] to [ChestRules.TRUCE_TO] seconds (its own number) a bot
     * opens the chests of its island and leaves everybody else alone: no bridge yet, nothing
     * thrown or shot across at the island next door, unless somebody starts on it. Before this a
     * match of twelve bots was over in a minute and a half: they turned on their neighbours across
     * the gaps in the first ten seconds and built at once, and nine in ten of them went into the
     * void (17 of 55 deaths in five matches were inside forty seconds; the user, 2026-12-01, to
     * "make Skywars last longer": "start with the first 2").
     */
    private fun truce() {
        val random = kotlin.random.Random.Default
        val bots = alive().filter { BotManager.isBot(it) && it.uniqueId !in BotManager.standIns }
        if (opened || bots.isEmpty()) return
        opened = true
        for (bot in bots) { startedAt[bot.uniqueId] = bot.location.clone(); earlyUntil[bot.uniqueId] = ChestRules.truce(random) }
        log("the start: ${bots.size} bots see to their own islands first, for ${earlyUntil.values.minOrNull()} to ${earlyUntil.values.maxOrNull()} seconds")
    }

    /** Has somebody hit this bot in the last few seconds? Then whatever it was leaving alone, it is not leaving them alone. */
    private fun pressed(bot: Player) = dev.betrix.superSmashMobsBrawl.services.CombatLogService.recentAttackers(bot, PRESSED_MS).isNotEmpty()

    /** Where the bot stood when the match started, for as long as it is a runner: out is out from there, wherever it has got to. */
    private val startedAt = HashMap<UUID, Location>()

    private fun awayFor(bot: Player): Chest? {
        val from = startedAt.getOrPut(bot.uniqueId) { bot.location }
        val mine = seen[bot.uniqueId] ?: emptySet()
        val taken = runners.values.toSet()
        val all = chests.values.filter { c -> c !in mine && c !in taken && (noLoot || !c.empty) }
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
    private fun early(bot: Player) = seconds < (earlyUntil[bot.uniqueId] ?: 0) && !hungry(bot)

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
        if (!there && (noLoot || !chest.empty)) chestGoals[bot.uniqueId] = chest
    }

    private fun step() {
        if (game.getState() != MinigameState.IN_PROGRESS || game.worldManager.getWorld() == null) return
        steps++
        val standing = alive()
        graceStep()
        if (!opened) { if (skywars) truce() else opening() }
        // (Nobody is building a bridge who is no longer in the fight.)
        if (bridges.isNotEmpty()) bridges.keys.retainAll(standing.map { it.uniqueId }.toSet())
        chestGoals.keys.retainAll(standing.map { it.uniqueId }.toSet())
        runners.keys.retainAll(standing.map { it.uniqueId }.toSet())
        // (Not with the difficulty set to None: those bots stand where they start, and do not loot or build either.)
        for (bot in standing) if (BotManager.isBot(bot) && bot.uniqueId !in BotManager.standIns && !game.settings.botsIdle) {
            lootNear(bot)
            useItems(bot)
            supply?.takeIf { it.landed && bot.location.distanceSquared(it.at) < REACH * REACH && bot.uniqueId !in noSupply }?.let { drop ->
                if (drop.botTake(bot)) log("${BotManager.displayNameOf(bot)} took the ${drop.tier.title} out of the supply drop")
                for (slot in 0 until drop.inventory.size) {
                    val item = drop.inventory.getItem(slot)?.takeIf { !it.type.isAir && ChestLoot.of(it) != null && wants(bot, it) } ?: continue
                    drop.inventory.setItem(slot, absorb(bot, item))
                }
                noSupply += bot.uniqueId
            }
            // (A bot that has left its chest to go and eat is not failing to get to it.)
            (runners[bot.uniqueId] ?: chestGoals[bot.uniqueId]?.takeIf { !hungry(bot) })?.let { chest ->
                if (noNearer(bot, chest)) botCannotReach(bot, BotGoal(chest.centre(world), 0.0, "chest ${chest.x} ${chest.y} ${chest.z}"))
            }
            clearOut(bot)
            run(bot)
            if (bot.uniqueId in runners) continue
            // Which chest it is going for is looked at again twice a second (and at once when the one it had is empty or done with).
            val going = chestGoals[bot.uniqueId]
            if (going == null && steps % 2 == 0 || going != null && ((going.empty && !noLoot) || going in (seen[bot.uniqueId] ?: emptySet<Chest>()))) {
                val next = nextChest(bot)
                if (next == null) chestGoals.remove(bot.uniqueId) else chestGoals[bot.uniqueId] = next
            }
            if (skywars) build(bot, standing)
        }
        if (steps * STEP_TICKS % 20 == 0) {
            if (skywars) corrupt(standing) else border(standing)
            supplies(standing)
            watching.step()
        }
        if (BotManager.debug && steps * STEP_TICKS % 600 == 0) log(status())
    }

    // ------------------------------------------------------------------ the supply drop

    /** The supply drop that is falling or has landed, if there is one. */
    private var supply: SupplyDrop? = null
    /** The second the next one starts down. */
    private var nextSupply = 0
    /** Bots that have been to the one there is, or found no way to it. */
    private val noSupply = HashSet<UUID>()
    /** It is the Smash Crystal of these modes: there is one when crystals are on, as often as they were set to come. */
    private val supplied: Boolean get() = game.settings.crystals && game.settings.enabledCrystalTiers.isNotEmpty()

    private fun supplies(standing: List<Player>) {
        if (!supplied || supply != null || seconds < nextSupply || standing.size < 2) return
        val spot = supplySpot() ?: return
        val tier = dev.betrix.superSmashMobsBrawl.smash.SmashTier.random(game.settings.enabledCrystalTiers) ?: return
        // With items on there is something beside the crystal: two of the rare things.
        val random = kotlin.random.Random.Default
        val extras = if (lootOn) List(2) { LootRules.pool(skywars).filter { it.rarity == LootRules.Rarity.RARE }.random(random) }
            .map { ChestLoot.stack(it, LootRules.amount(it, random)) } else emptyList()
        supply = SupplyDrop(world, spot, tier, extras)
        noSupply.clear()
        say("A Supply Drop is coming down at ${spot.x}, ${spot.z}!")
        talk("supply")
        fighters().forEach { it.playSound(it.location, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.7f) }
        log("supply drop (${tier.title}${if (extras.isEmpty()) "" else " and " + extras.joinToString(", ") { ChestLoot.of(it)?.id ?: "?" }}) coming down at ${spot.x} ${spot.y} ${spot.z}")
    }

    /**
     * Somewhere for it to land: ground near the middle that can be walked to, inside whatever of
     * the map is left, under open sky if there is any such. (The first one of Skywars came down on
     * the roof of the dome in the middle of Domes, and nobody got to it: the highest block of a
     * column is not where anybody stands.)
     */
    private fun supplySpot(): Block? {
        val random = kotlin.random.Random.Default
        val out = if (skywars) minOf(SUPPLY_SKY, (corruption?.reach ?: SUPPLY_SKY) - 3.0) else minOf(SUPPLY_GAMES, world.worldBorder.size / 2 - 8)
        val level = map.spawnPoints.map { it.y }.average()
        // The ground that can be walked over from the middle, as the bots' own picture of the map has it.
        val nav = dev.betrix.superSmashMobsBrawl.bots.ArenaNav.of(world, map.voidLevel.toInt(), dev.betrix.superSmashMobsBrawl.bots.Mobility.CAREFUL)
        val start = (0..4).firstNotNullOfOrNull { up -> nav.nearest(Location(world, midX, level + up * 3 - 6, midZ), 10.0) }
        if (start != null) {
            val found = LinkedHashSet<dev.betrix.superSmashMobsBrawl.bots.RouteNode>()
            val queue = ArrayDeque<dev.betrix.superSmashMobsBrawl.bots.RouteNode>()
            found += start; queue += start
            while (queue.isNotEmpty() && found.size < SUPPLY_NODES) {
                val node = queue.removeFirst()
                for (edge in nav.base(node)) if (hypot(edge.node.x + .5 - midX, edge.node.z + .5 - midZ) <= out + 2 && found.add(edge.node)) queue += edge.node
            }
            val spots = found.map { world.getBlockAt(it.x, floor(it.y + 0.2).toInt(), it.z) }.filter { b ->
                b.isPassable && !b.isLiquid && b.getRelative(0, 1, 0).isPassable && b.getRelative(0, -1, 0).type.isSolid &&
                    !chests.containsKey(key(b.x, b.y, b.z)) && b.type !in KEPT && hypot(b.x + .5 - midX, b.z + .5 - midZ) <= out
            }
            val open = spots.filter { b -> world.getHighestBlockYAt(b.x, b.z, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES) < b.y }
            (open.ifEmpty { spots }).randomOrNull(random)?.let { return it }
        }
        repeat(40) {
            val angle = random.nextDouble() * 2 * Math.PI
            val far = random.nextDouble() * out.coerceAtLeast(1.0)
            val x = floor(midX + Math.cos(angle) * far).toInt(); val z = floor(midZ + Math.sin(angle) * far).toInt()
            val top = world.getHighestBlockAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES)
            val above = top.getRelative(0, 1, 0)
            if (!top.type.isSolid || !top.type.isOccluding || above.isLiquid || !above.isPassable || !above.getRelative(0, 1, 0).isPassable) return@repeat
            if (abs(above.y - level) > SUPPLY_RISE || chests.containsKey(key(above.x, above.y, above.z))) return@repeat
            return above
        }
        return null
    }

    private fun supplyTick() {
        val drop = supply ?: return
        val was = drop.landed
        if (!drop.step()) {
            supply = null
            nextSupply = seconds + game.settings.crystalDelaySeconds()
            log("the supply drop is gone; the next in ${nextSupply - seconds}s")
        } else if (!was && drop.landed) say("The Supply Drop has landed at ${drop.at.blockX}, ${drop.at.blockZ}!")
    }

    private fun supplyLine(): String {
        val drop = supply
        return when {
            drop == null -> ChestRules.clock((nextSupply - time).coerceAtLeast(0.0))
            drop.landed -> "Landed: ${drop.at.blockX}, ${drop.at.blockZ}"
            else -> "Falling: ${drop.at.blockX}, ${drop.at.blockZ}"
        }
    }

    // ------------------------------------------------------------------ kills, and what the sidebar says

    private val kills = HashMap<UUID, Int>()
    private val assists = HashMap<UUID, Int>()
    private val hurtBy = HashMap<UUID, Set<UUID>>()
    /** Seconds into the match, to the quarter second. */
    private val time: Double get() = steps * STEP_TICKS / 20.0

    override val sidebarTitle: String get() = mode.label.uppercase()

    /**
     * The sidebar as the user's picture of 2026-12-01 has it (`bot-testing\survival-games-sidebar-mockup.webp`):
     * how many are alive ("it just says how many people are alive not whos alive"), the viewer's
     * own kills and assists, when the supply drop comes, and the time until the end starts (the
     * border of Survival Games, the corruption of Skywars).
     */
    override fun sidebar(viewer: Player?): List<Component> {
        fun head(text: String, color: NamedTextColor) = Component.text(text, color).decoration(TextDecoration.BOLD, true)
        fun plain(text: String) = Component.text(text, NamedTextColor.WHITE)
        fun count(label: String, n: Int) = Component.text("$label: ", NamedTextColor.WHITE).append(Component.text(n.toString(), NamedTextColor.GREEN))
        val lines = ArrayList<Component>()
        lines += Component.empty()
        lines += head(if (skywars) "Players" else "Tributes", NamedTextColor.YELLOW)
        lines += plain("${alive().size} Alive")
        lines += Component.empty()
        // Whoever is out sees whose eyes they are looking through (the user, 2026-12-06).
        viewer?.takeIf { watching.isOut(it) }?.let { v ->
            lines += head("Watching", NamedTextColor.AQUA)
            lines += plain(watching.followed(v)?.let { BotManager.displayNameOf(it) } ?: "Left-click: next")
            lines += Component.empty()
        }
        lines += head("Stats", NamedTextColor.GOLD)
        lines += count("Kills", kills[viewer?.uniqueId] ?: 0)
        lines += count("Assists", assists[viewer?.uniqueId] ?: 0)
        lines += Component.empty()
        if (supplied) {
            lines += head("Supply Drop", NamedTextColor.RED)
            lines += plain(supplyLine())
            lines += Component.empty()
        }
        lines += head(if (skywars) "Corruption" else "Border", NamedTextColor.YELLOW)
        lines += plain(endLine())
        lines += Component.empty()
        return lines
    }

    private fun endLine(): String {
        if (skywars) {
            val from = ChestRules.corruptFrom(duelFrom)
            val c = corruption
            return when {
                time + hurried < from -> ChestRules.clock(from - time - hurried)
                c == null || c.finished -> "The middle is left"
                else -> "${c.reach.toInt()} blocks left"
            }
        }
        return if (time + hurried < ChestRules.BORDER_HOLDS) ChestRules.clock(ChestRules.BORDER_HOLDS - time - hurried) else "${world.worldBorder.size.toInt()} blocks wide"
    }

    /** The chests that still have something in them (a test opens one). */
    fun fullChests(): List<Block> = chests.values.filter { !it.empty }.map { world.getBlockAt(it.x, it.y, it.z) }

    /** For a test: what is in every chest, as counts of each thing, and how many things each chest holds. */
    fun lootCensus(): Pair<Map<String, Int>, List<Int>> {
        val kinds = java.util.TreeMap<String, Int>()
        val sizes = ArrayList<Int>()
        for (chest in chests.values) {
            val stacks = chest.inventory.contents.filterNotNull().filter { !it.type.isAir }
            sizes += stacks.size
            for (stack in stacks) kinds.merge(ChestLoot.of(stack)?.id ?: stack.type.name.lowercase(), 1, Int::plus)
        }
        return kinds to sizes
    }

    /** For a test: [player] may use a special item again at once. */
    fun testRest(player: Player) = play.rest(player)
    /** For a test: what the chest items do in this match. */
    fun testPlay(): LootPlay = play

    /** For a test: what happens late in a match happens now. */
    fun testHurry(what: String): String = when (what.lowercase()) {
        "supply" -> { supply?.close(); supply = null; nextSupply = 0; if (supplied) "the supply drop comes down at the next second" else "there are no supply drops: Smash Crystals are off" }
        "corrupt" -> if (skywars) { hurried = ChestRules.corruptFrom(duelFrom) - seconds; "the corruption starts at the next second" } else "that is Skywars'"
        "border" -> if (!skywars) { hurried = ChestRules.BORDER_HOLDS - seconds; "the border starts in at the next second" } else "that is Survival Games'"
        else -> "say supply, corrupt or border"
    }

    /** Seconds a test has put the clock of the border, or of the corruption, forward by. */
    private var hurried = 0

    /** For a test: how much of the map still stands further out than the corruption has come, over everything built on it. */
    fun testCorruptLeft(): String {
        val going = corruption ?: return "not Skywars"
        if (!going.started) return "the corruption has not started"
        val b = map.extent.takeIf { it.size == 4 } ?: return "the map says nothing of how far it is built"
        var left = 0; var far = 0.0; var where = ""
        for (x in b[0]..b[2]) for (z in b[1]..b[3]) {
            val out = hypot(x + .5 - midX, z + .5 - midZ)
            // (Two blocks clear of the edge: the ring that goes next is still standing, and rings are counted from the block the middle is in.)
            if (out < going.reach + 2.5) continue
            val top = world.getHighestBlockYAt(x, z, org.bukkit.HeightMap.WORLD_SURFACE)
            if (top < world.minHeight || world.getBlockAt(x, top, z).type.isAir) continue
            left++
            if (out > far) { far = out; where = "$x $top $z" }
        }
        return "the map stands ${going.reach.toInt()} blocks out (the count started at ${corruptOuter.toInt()}; built from ${b[0]} ${b[1]} to ${b[2]} ${b[3]}; ${going.size()}): " +
            "$left columns still stand further out" + if (left > 0) ", the furthest ${far.toInt()} blocks out at $where" else ""
    }

    /** For the log: who is left, what is left in the chests, how wide the border is. */
    fun status(): String = "${alive().size} alive of ${fighters().size}; ${seconds}s in; chests with something in them ${chests.values.count { !it.empty }} of ${chests.size}; " +
        chestsDrawn().let { (drawn, loaded) -> "chests drawn $drawn of the $loaded loaded; " } +
        "border ${world.worldBorder.size.toInt()}; bridges being built ${bridges.size}; running from the middle ${runners.size}; blocks held " +
        alive().filter { blocksOf(it) > 0 }.joinToString(" ") { "${BotManager.displayNameOf(it)}=${blocksOf(it)}" }

    /** A bot beside a chest takes what it can use out of it ([wants]), and picks up what lies about where somebody fell. */
    private fun lootNear(bot: Player) {
        val at = bot.location
        val mine = seen.getOrPut(bot.uniqueId) { HashSet() }
        for (chest in chests.values) {
            if (chest in mine || (chest.empty && !noLoot)) continue
            if (abs(chest.x + .5 - at.x) > REACH || abs(chest.z + .5 - at.z) > REACH || abs(chest.y - at.y) > REACH) continue
            mine += chest
            val took = ArrayList<String>()
            var rare: LootRules.Loot? = null
            for (slot in 0 until chest.inventory.size) {
                val item = chest.inventory.getItem(slot)?.takeIf { !it.type.isAir } ?: continue
                if (!wants(bot, item)) continue
                ChestLoot.of(item)?.takeIf { it.rarity == LootRules.Rarity.RARE }?.let { rare = it }
                took += (ChestLoot.of(item)?.id ?: item.type.name.lowercase()) + if (item.amount > 1) " x${item.amount}" else ""
                // (What it had on, or had no room for, is left in the chest in its place.)
                chest.inventory.setItem(slot, absorb(bot, item))
            }
            if (took.isNotEmpty()) {
                lid(chest, true)
                world.playSound(chest.centre(world), Sound.BLOCK_CHEST_OPEN, 0.6f, 1f); bot.swingMainHand()
                val shut = chest
                Bukkit.getScheduler().runTaskLater(plugin, Runnable { if (game.worldManager.getWorld()?.world == world && shut.inventory.viewers.isEmpty()) lid(shut, false) }, 30L)
            }
            // (Something rare, or a chest with nothing in it for this bot, is worth a word now and then.)
            // (Nothing in it at all, that is: a chest it wanted nothing out of was "empty" with six things in it.)
            if (lootOn) rare?.let { talk("loot", bot, it.title ?: it.material.lowercase().replace('_', ' ')) }
                ?: run { if (took.isEmpty() && chest.inventory.contents.none { it != null && !it.type.isAir }) talk("loot", bot) }
            log("${BotManager.displayNameOf(bot)} opened the chest at ${chest.x} ${chest.y} ${chest.z}: took ${if (took.isEmpty()) "nothing" else took.joinToString(", ")}; " +
                "left ${chest.inventory.contents.count { it != null && !it.type.isAir }}; blocks ${blocksOf(bot)}")
        }
        for (entity in world.getNearbyEntities(at, 1.8, 1.8, 1.8)) {
            val drop = entity as? org.bukkit.entity.Item ?: continue
            if (!drop.isValid || drop.pickupDelay > 0 || !wants(bot, drop.itemStack)) continue
            val back = absorb(bot, drop.itemStack)
            world.playSound(at, Sound.ENTITY_ITEM_PICKUP, 0.5f, 1.2f)
            if (back == null) drop.remove() else drop.itemStack = back
        }
    }

    // ------------------------------------------------------------------ the bots and what they found

    private val usedAt = HashMap<UUID, Int>()
    private fun slotOf(bot: Player, which: (LootRules.Loot) -> Boolean): Int? =
        (0 until bot.inventory.size).firstOrNull { slot -> ChestLoot.of(bot.inventory.getItem(slot))?.let(which) == true }
    private fun spend(bot: Player, slot: Int) { ChestLoot.spend(bot, slot) }

    /**
     * A bot uses what it has, as somebody would: eats when its bar is getting low (which is what
     * the food is for: with something to eat it need not go and find somebody to hit), a golden
     * apple when it is badly hurt, a Safe Teleport when it is falling with nothing under it, and
     * the rest on whoever is in reach of them. One thing every couple of seconds.
     */
    private fun useItems(bot: Player) {
        val id = bot.uniqueId
        val plain = { loot: LootRules.Loot -> loot == LootRules.Loot.RAW_BEEF || loot == LootRules.Loot.COOKED_BEEF }
        /** A bite of what is in [slot]: the hunger it fills and the health it gives back. */
        fun bite(slot: Int): LootRules.Loot {
            val loot = ChestLoot.of(bot.inventory.getItem(slot))!!
            spend(bot, slot)
            bot.foodLevel = (bot.foodLevel + LootRules.food(loot.material)).coerceAtMost(20)
            play.eaten(bot, loot)
            return loot
        }
        if (bot.foodLevel <= EAT_AT) slotOf(bot, plain)?.let { slot ->
            val loot = bite(slot)
            world.playSound(bot.location, Sound.ENTITY_GENERIC_EAT, 0.8f, 1f)
            log("${BotManager.displayNameOf(bot)} ate ${loot.id}: ${bot.foodLevel} points")
            return
        }
        if (steps - (usedAt[id] ?: -100) < USE_EVERY) return
        val max = bot.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
        if (bot.health < max * 0.45) slotOf(bot) { it == LootRules.Loot.GOLDEN_APPLE || it == LootRules.Loot.ENCHANTED_GOLDEN_APPLE }?.let { slot ->
            val before = bot.health
            bite(slot); usedAt[id] = steps
            world.playSound(bot.location, Sound.ENTITY_PLAYER_BURP, 0.8f, 1f)
            log("${BotManager.displayNameOf(bot)} ate a golden apple at ${"%.1f".format(before)} health")
            return
        }
        // Hurt, with something to eat and nobody near enough to stop it: a bite for the health in it, as a player
        // takes one (a bite every couple of seconds is what eating takes them, too).
        if (bot.health < max * EAT_HURT && play.enemies(bot).none { it.location.distanceSquared(bot.location) < EAT_CLEAR * EAT_CLEAR }) slotOf(bot, plain)?.let { slot ->
            val before = bot.health
            val loot = bite(slot); usedAt[id] = steps
            world.playSound(bot.location, Sound.ENTITY_GENERIC_EAT, 0.8f, 1f)
            log("${BotManager.displayNameOf(bot)} ate ${loot.id} for its health: ${"%.1f".format(before)} to ${"%.1f".format(bot.health)}")
            return
        }
        fun use(loot: LootRules.Loot, aim: org.bukkit.util.Vector? = null, target: Player? = null): Boolean {
            val slot = slotOf(bot) { it == loot } ?: return false
            if (!play.use(bot, loot, aim, target)) return false
            spend(bot, slot); usedAt[id] = steps; bot.swingMainHand()
            return true
        }
        val at = bot.location
        // Falling, a long way under where it last stood, and nothing below: back to where it stood.
        val ground = play.safeGround(bot)
        if (ground != null && !bot.isOnGround && bot.velocity.y < -0.5 && at.y < ground.y - 4 &&
            (1..24).none { solid(at.blockX, at.blockY - it, at.blockZ) } && use(LootRules.Loot.SAFE_TELEPORT)) return
        // (Leaving everybody alone, as the first half minute of Skywars and a runner's first minute of Survival Games are: nothing is used on anybody who has not started it.)
        // (Nor while nobody can be hurt: in the grace period bots held their staffs, tornadoes and magnets on each other, thirty uses a thing, for nothing.)
        if (grace || early(bot) && !pressed(bot)) return
        val foe = play.enemies(bot).minByOrNull { it.location.distanceSquared(at) } ?: return
        val far = foe.location.distance(at)
        // What is held (the staff, the tornado, the magnets) is held on them for a second and a half, as a player holds the button: LootPlay.hold.
        fun hold(loot: LootRules.Loot): Boolean {
            if (!play.hold(bot, loot, foe)) return false
            usedAt[id] = steps; bot.swingMainHand()
            log("${BotManager.displayNameOf(bot)} holds its ${loot.id} on ${BotManager.displayNameOf(foe)}, ${"%.1f".format(far)} blocks off")
            return true
        }
        if (far <= CLOSE_USE && bot.hasLineOfSight(foe)) { for (loot in CLOSE_ITEMS) if (hold(loot)) return }
        else if (far <= THROW_FAR && bot.hasLineOfSight(foe)) {
            // Thrown so as to come down where they are: the flat distance at a block a tick, and the arc that goes with it.
            val flat = hypot(foe.location.x - at.x, foe.location.z - at.z).coerceAtLeast(1.0)
            val time = flat / THROW_SPEED
            val rise = (foe.location.y + 0.5 - (at.y + 1.5) + 0.5 * THROW_GRAVITY * time * time) / time
            val lob = org.bukkit.util.Vector((foe.location.x - at.x) / flat * THROW_SPEED, rise, (foe.location.z - at.z) / flat * THROW_SPEED)
            if (use(LootRules.Loot.THROWABLE_TNT, lob)) return
            if (use(LootRules.Loot.FIRE_CHARGE, foe.location.add(0.0, 1.0, 0.0).toVector().subtract(bot.eyeLocation.toVector()).normalize())) return
            if (far >= MAGNET_FROM && hold(LootRules.Loot.MAGNET)) return
        }
        if (!bot.hasLineOfSight(foe)) return
        // What is shot and thrown by hand, since 2026-12-08 (a bot left every bow and snowball where it lay
        // until then): at where they are now, a little high for the way it drops, and a little off as a hand is.
        fun aim(speed: Double, gravity: Double): org.bukkit.util.Vector {
            val time = far / speed
            val to = foe.location.add(0.0, 1.0 + 0.5 * gravity * time * time, 0.0).toVector().subtract(bot.eyeLocation.toVector()).normalize()
            val random = java.util.concurrent.ThreadLocalRandom.current()
            return to.add(org.bukkit.util.Vector(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).multiply(AIM_OFF)).normalize()
        }
        if (far in SHOOT_FROM..SHOOT_FAR) {
            val bow = slotOf(bot) { it in BOWS }
            val arrows = slotOf(bot) { it == LootRules.Loot.ARROWS }
            if (bow != null && arrows != null) {
                val bolt = ChestLoot.of(bot.inventory.getItem(bow)) == LootRules.Loot.CROSSBOW
                if (play.shoot(bot, aim(if (bolt) LootPlay.BOLT_SPEED else LootPlay.ARROW_SPEED * LootPlay.BOT_DRAW, 0.05), bolt)) {
                    spend(bot, arrows); usedAt[id] = steps; bot.swingMainHand()
                    log("${BotManager.displayNameOf(bot)} shot at ${BotManager.displayNameOf(foe)}, ${"%.1f".format(far)} blocks off")
                    return
                }
            }
        }
        if (far in PELT_FROM..PELT_FAR) slotOf(bot) { it == LootRules.Loot.SNOWBALLS }?.let { slot ->
            if (!play.pelt(bot, aim(LootPlay.PELLET_SPEED, 0.03))) return@let
            // (A snowball takes no drawing back: the next one comes sooner than anything else a bot uses.)
            spend(bot, slot); usedAt[id] = steps - USE_EVERY + PELT_EVERY; bot.swingMainHand()
            log("${BotManager.displayNameOf(bot)} threw a snowball at ${BotManager.displayNameOf(foe)}, ${"%.1f".format(far)} blocks off")
        }
    }

    // ------------------------------------------------------------------ the border

    /** Skywars: the second from which only two were left (below zero: not yet). */
    private var duelFrom = -1
    /** For the log: the step at which each bot last said why it is not building. */
    private val digSaid = HashMap<UUID, Int>()

    /** Skywars: the map itself going, from the outside in ([Corruption]). */
    private var corruption: Corruption? = null

    private fun corrupt(standing: List<Player>) {
        val going = corruption ?: return
        // The last two: it does not wait the whole time for them.
        if (duelFrom < 0 && standing.size <= 2 && fighters().size > 2 && seconds >= ChestRules.DUEL_AFTER) {
            duelFrom = seconds
            if (seconds + ChestRules.DUEL_GRACE < ChestRules.CORRUPT_AFTER) say("Two left: the map starts corrupting in ${ChestRules.DUEL_GRACE} seconds!")
        }
        val from = ChestRules.corruptFrom(duelFrom)
        if (seconds + hurried < from) return
        if (!going.cleared) {
            if (!going.started) {
                say("The map is corrupting from the outside in: get to the middle!")
                talk("corrupt")
                fighters().forEach { it.playSound(it.location, Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.4f) }
                log("corruption starts ${seconds}s in, from ${corruptOuter.toInt()} blocks out (${going.size()})")
            }
            val taken = going.shrink(ChestRules.corruptReach(seconds + hurried - from, corruptOuter, inner))
            if (taken > 0 && seconds % 2 == 0) going.rumble()
            // A chest that went with its island is no chest any more.
            chests.values.removeIf { c -> going.taken(c.x + .5, c.z + .5).also { gone -> if (gone) { c.inventory.viewers.toList().forEach { it.closeInventory() }; chestOf.remove(c.inventory) } } }
            if (BotManager.debug && (seconds % 15 == 0 || (taken > 150 && seconds % 3 == 0))) log("corruption: the map stands ${going.reach.toInt()} blocks out, $taken blocks went this second (${going.fell} of them seen falling, ${world.getEntitiesByClass(org.bukkit.entity.FallingBlock::class.java).size} in the air now), ${chests.size} chests left; tick ${"%.1f".format(org.bukkit.Bukkit.getAverageTickTime())} ms")
            if (going.cleared) log("corruption done ${seconds}s in: ${if (BotManager.debug) going.leftStanding() else 0} blocks left standing where the map has gone")
        }
        // Nobody stands where the map has gone, on whatever has been put there since (see [Corruption.sweep]).
        if (!oldCorruption) for (p in standing) {
            val at = p.location
            if (!going.taken(at.x, at.z)) continue
            val swept = going.sweep(at.x, at.z)
            if (swept > 0) log("${BotManager.displayNameOf(p)} stood on something where the map has gone, ${hypot(at.x - midX, at.z - midZ).toInt()} blocks out: $swept blocks of it went")
        }
    }

    private var corruptOuter = 0.0

    /**
     * Is ([x], [z]) somewhere the corruption has taken, or will have in the next quarter of a
     * minute? No bot builds to such a place or over it. In the user's last duel on Aztec made
     * twice the size (2026-12-06) the bot had the middle and the Smash Crystal, and then built a
     * bridge of ninety blocks back out towards them as the map went under it: it stood on the end
     * of that, over nothing, until it was knocked off two minutes later.
     */
    private fun goingSoon(x: Double, z: Double): Boolean {
        val going = corruption?.takeIf { !oldCorruption } ?: return false
        val from = ChestRules.corruptFrom(duelFrom)
        // (Counted from when it is known to be coming: "Two left: the map starts corrupting in 30 seconds".)
        if (seconds + hurried + GOING_SOON < from) return false
        val then = ChestRules.corruptReach(seconds + hurried + GOING_SOON - from, corruptOuter, inner)
        // (The middle is what stays: all of that is somewhere to build to, to the last.)
        return hypot(x - midX, z - midZ) > maxOf(then - CORRUPT_KEEP, minOf(inner, then))
    }

    private fun border(standing: List<Player>) {
        val wide = ChestRules.borderAt(seconds + hurried, fullBorder)
        val border = world.worldBorder
        if (wide < border.size - 0.01) {
            if (border.size >= fullBorder - 0.01) {
                say("The border is closing in!")
                talk("border")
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
        // A fire lit with flint and steel is a fire in either mode; building is Skywars'.
        if (block.type == Material.FIRE) return true
        if (!skywars || block.y > buildTop) return false
        // (Not where the map has gone already.)
        if (corruption?.taken(block.x + .5, block.z + .5) == true) return false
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
        while (i <= minOf(length.toInt() + 6, (MAX_BRIDGE * spread).toInt() + 12)) {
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
            // (Not on out to where the map is going: the bridge is left, and the way from here is towards the middle.)
            if (goingSoon(cell.x + .5, cell.z + .5)) {
                bridges.remove(id); noBridgeUntil[id] = steps + 20; badLands.getOrPut(id) { HashSet() } += bridge.to
                log("${BotManager.displayNameOf(bot)} leaves its bridge ${bridge.cells.size - bridge.next} blocks short: the map is going where it leads")
                return
            }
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
        // (Its own island first: nothing is built off it while the match is that young. See [truce].)
        if (early(bot) && !pressed(bot)) return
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
            // With the map going, nothing is built to where it has gone or is about to, nor over it:
            // whoever is out there has to come in, and is waited for (see [goingSoon]).
            if (goingSoon(land.x + .5, land.z + .5) || cells.any { goingSoon(it.x + .5, it.z + .5) }) return@mapNotNull null
            if (cells.size < MIN_BRIDGE || cells.size > MAX_BRIDGE * spread || !overNothing(cells)) null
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
                // An Ice Bridge is a bridge that takes no blocks: laid over the shortest way there is, if it is short enough for one.
                val icy = plans.minByOrNull { it.first.first.size }?.first?.takeIf { it.first.size <= LootRules.ICE_LENGTH }
                val ice = if (icy != null) slotOf(bot) { it == LootRules.Loot.ICE_BRIDGE } else null
                if (icy != null && ice != null && play.iceOver(icy.first) > 0) {
                    spend(bot, ice)
                    bridges[id] = Bridge(icy.first, icy.second, icy.third)
                    log("${BotManager.displayNameOf(bot)} lays an Ice Bridge of ${icy.first.size} blocks to ${icy.third.x} ${icy.third.y} ${icy.third.z}")
                    return
                }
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
            far in 6.0..ISLAND_SEARCH * spread && hypot(centre.x - c.x, centre.z - c.z) < out - 4.0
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
        // (While nobody can be hurt, chests are all there is to do: every bot looks as far for the next one as a runner does.)
        val rushing = rushing(bot) || grace
        val reach = (if (skywars) SKY_CHESTS else if (early || grace) EARLY_CHESTS else GAMES_CHESTS) * spread
        // (Whoever ran from the middle does not go back to its chests while that minute lasts: the
        // nearest chest it had not looked in was one of those, and it walked back into the fight it had left.)
        val near = chests.values.filter { c -> c !in mine && ((noLoot && (early || rushing)) || !c.empty) &&
            abs(c.y - at.y) < CHEST_RISE && hypot(c.x + .5 - at.x, c.z + .5 - at.z) < reach &&
            (skywars || !(early || leaving) || hypot(c.x + .5 - midX, c.z + .5 - midZ) >= ChestRules.AWAY_NEAR) }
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
        // Skywars, with the map going: off whatever is about to go, towards the middle, as far as there is ground to walk on.
        corruption?.takeIf { it.started && hypot(at.x - midX, at.z - midZ) > it.reach - CORRUPT_KEEP }?.let {
            return BotGoal(middle(), maxOf(it.reach - CORRUPT_KEEP - 2, 3.0), "inside the corruption")
        }
        runners[bot.uniqueId]?.let { c -> return BotGoal(Location(world, c.x + .5, c.y.toDouble(), c.z + .5), REACH - 0.6, "chest ${c.x} ${c.y} ${c.z}", urgent = true) }
        // (Hungry: no chest is worth the walk now. With nothing the mode wants of it, it goes for whoever it knows of, or looks at its compass.)
        if (hungry(bot)) return null
        // A supply drop near enough to get to is what everybody near it goes for: a Smash Crystal is in it.
        supply?.takeIf { bot.uniqueId !in noSupply && !early(bot) && it.at.distanceSquared(at) < SUPPLY_PULL * SUPPLY_PULL &&
            !dev.betrix.superSmashMobsBrawl.smash.SmashService.hasStar(bot) }?.let { return BotGoal(it.at.clone(), REACH - 1.0, "supply") }
        chestGoals[bot.uniqueId]?.let { c -> return BotGoal(Location(world, c.x + .5, c.y.toDouble(), c.z + .5), REACH - 0.6, "chest ${c.x} ${c.y} ${c.z}", peaceful = early(bot) || rushing(bot) || grace) }
        // Survival Games, with nobody able to be hurt yet and no chest left to go for: out of the middle, not swinging at whoever is next to it.
        if (grace) startedAt[bot.uniqueId]?.takeIf { it.world == world }?.let { from ->
            val out = hypot(from.x - midX, from.z - midZ).coerceAtLeast(0.1)
            val at = Location(world, midX + (from.x - midX) / out * ChestRules.AWAY_CLEAR, from.y, midZ + (from.z - midZ) / out * ChestRules.AWAY_CLEAR)
            return BotGoal(at, 8.0, "clear of the middle", peaceful = true)
        }
        // Skywars, the first half minute, with the chests of its island seen to: it stays on its island and minds its own business ([truce]).
        if (skywars && early(bot)) startedAt[bot.uniqueId]?.takeIf { it.world == world }?.let { return BotGoal(it.clone(), ISLAND_STAY, "its island", peaceful = true) }
        return null
    }

    override fun noFighting(bot: Player) = grace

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
        else if (goal.key == "supply") noSupply += bot.uniqueId
    }

    override fun intro(): List<String> = if (skywars) listOf(
        "${game.allPlayers().size} players, one life each, a weaker double jump",
        "Loot the chests and build across with blocks",
        "The map corrupts from the outside in after ${ChestRules.CORRUPT_AFTER} seconds",
    ) else listOf(
        "${game.allPlayers().size} players, one life each, a weaker double jump",
        "Loot the chests all over the map",
        "Nobody can be hurt for the first ${ChestRules.GRACE_SECONDS} seconds",
        "The border closes in after ${ChestRules.BORDER_HOLDS} seconds",
    ).filter { !oldStart || "hurt" !in it }

    override fun teardown() {
        super<Manageable>.teardown()
        if (::play.isInitialized) play.teardown()
        supply?.close(); supply = null
        watching.close()
        graceBar?.let { bar -> Bukkit.getOnlinePlayers().forEach { it.hideBossBar(bar) } }; graceBar = null
        chests.values.forEach { c -> c.inventory.viewers.toList().forEach { it.closeInventory() } }
        chestOf.clear(); corruption = null; noSupply.clear(); usedAt.clear(); kills.clear(); assists.clear(); hurtBy.clear()
        chests.clear(); seen.clear(); bridges.clear(); noBridgeUntil.clear(); badLands.clear(); islands.clear(); chestGoals.clear(); runners.clear(); rushers.clear(); sentOut.clear(); startedAt.clear(); earlyUntil.clear(); walks.clear(); huntAt.clear(); hunting.clear()
    }

    companion object {
        /** The game looks at its bots four times a second. */
        const val STEP_TICKS = 5
        /** Test switch ("bots oldcorruption on"): Skywars ends as it did until 2026-12-06, with what is beyond the last island left standing and bridges built out over what has gone. */
        @Volatile var oldCorruption = false
        /** Test switch ("bots oldstart on"): Survival Games starts as it did until 2026-12-06, with no grace period. */
        @Volatile var oldStart = false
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
        private val BLOCKS = listOf(LootRules.Loot.OAK_PLANKS, LootRules.Loot.COBBLESTONE)
        /** A bot with food eats when its bar is down to this (above where one without goes hunting: [ChestRules.HUNT_TO]). */
        const val EAT_AT = 12
        /** Steps (a quarter second each) between two things a bot uses. */
        const val USE_EVERY = 8
        /** Within this of somebody a bot uses what works at arm's length; out to [THROW_FAR] what is thrown; a Magnet from [MAGNET_FROM]. */
        const val CLOSE_USE = 8.0
        const val THROW_FAR = 15.0
        const val MAGNET_FROM = 7.0
        private val CLOSE_ITEMS = listOf(LootRules.Loot.INFERNO_STAFF, LootRules.Loot.POCKET_TORNADO, LootRules.Loot.REVERSE_MAGNET)
        private val BOWS = setOf(LootRules.Loot.BOW, LootRules.Loot.CROSSBOW)
        /** A bot with a bow and arrows shoots at somebody this far off; with snowballs it throws them from this far. */
        const val SHOOT_FROM = 6.0
        const val SHOOT_FAR = 24.0
        const val PELT_FROM = 2.5
        const val PELT_FAR = 10.0
        /** Steps between two snowballs. */
        const val PELT_EVERY = 3
        /**
         * How far off a bot's shot is, as a share of the way to what it shoots at (a block in twenty,
         * give or take). It was a block in forty: in four test matches bots landed 163 of 350 arrows,
         * which is better than anybody shoots, and the bow made 10 of the 28 kills. At the distances
         * they shot from, a block in twenty is about one arrow in four.
         */
        const val AIM_OFF = 0.05
        /** Under this share of its health a bot eats for the health in the food, if nobody is within [EAT_CLEAR] blocks of it. */
        const val EAT_HURT = 0.7
        const val EAT_CLEAR = 7.0
        /** How a TNT flies: blocks a tick along where it was thrown, and what gravity takes off its rise every tick. */
        const val THROW_SPEED = 1.05
        const val THROW_GRAVITY = 0.045
        /** How far from the middle a supply drop may land (Skywars: on the middle island), how far above or below the places to start, and how far off a bot goes for one. */
        const val SUPPLY_SKY = 9.0
        const val SUPPLY_GAMES = 45.0
        const val SUPPLY_RISE = 14.0
        const val SUPPLY_PULL = 70.0
        /** The most places to stand that are looked through for one to land a supply drop on. */
        const val SUPPLY_NODES = 2500
        /** Blocks beyond the furthest island that the corruption starts from, and how far inside what is left a bot keeps. */
        const val CORRUPT_MARGIN = 14.0
        const val CORRUPT_KEEP = 9.0
        /** Seconds ahead a bot looks at where the corruption will be before it builds anywhere. */
        const val GOING_SOON = 15
        /** Whoever hurt somebody within this long of their death and did not kill them assisted. */
        const val ASSIST_MS = 10_000L
        /** A hit this recent is somebody on the bot now. */
        const val PRESSED_MS = 4_000L
        /** Skywars, the first half minute: how near where it started a bot with nothing to do stays. */
        const val ISLAND_STAY = 3.5
        /** Blocks that are not broken whatever the mode: what holds loot or has a use of its own. */
        private val KEPT = setOf(Material.CHEST, Material.TRAPPED_CHEST, Material.ENDER_CHEST, Material.ENCHANTING_TABLE, Material.BEDROCK, Material.BARRIER)
    }
}
