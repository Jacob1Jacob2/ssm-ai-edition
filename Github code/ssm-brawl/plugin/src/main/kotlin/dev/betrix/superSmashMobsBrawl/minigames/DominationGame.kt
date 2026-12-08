package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.models.SpawnPoint
import dev.betrix.superSmashMobsBrawl.services.BotConversationService
import dev.betrix.superSmashMobsBrawl.services.KitService
import dev.betrix.superSmashMobsBrawl.services.OtherMode
import gg.flyte.twilight.event.event
import gg.flyte.twilight.scheduler.repeatingTask
import java.time.Duration
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.entity.Villager
import org.bukkit.event.player.PlayerInteractEntityEvent

/**
 * SSM Domination: two teams of ten, [DominationRules.TEAM_HEALTH] each, and beacons to hold.
 *
 * A beacon's platform (the glass over it and the wool round it) turns the colour of whoever stands
 * on it, a block at a time; all of it one colour is that team's beacon, and every beacon a team
 * holds drains the other team's health. Fighters come back at their own base for as long as their
 * team has health; after that a death is for good, and a team with nobody left has lost.
 *
 * The map marks its own places ([dev.betrix.superSmashMobsBrawl.services.ModeMaps]): ten places
 * to start in each of two corners, a villager's spot at each base where the kit can be changed,
 * and the beacons. Items lie at the bases, more of them at the base of the team that is behind.
 */
class DominationGame(private val game: BrawlMinigame) : Manageable(), ModeGame {
    override val mode = OtherMode.DOMINATION
    override val objective = "Hold the beacons to drain the other team!"
    override val respawnSeconds get() = DominationRules.RESPAWN_SECONDS

    /**
     * One beacon: its name ("Aqua Station"; a letter on a map that names none), the middle of the
     * floor over it, its blocks in the order they turn (the wool floor, then the glass over it),
     * and whose it is. [trim] is wool of the platform that no glass lies over (the rim of a round
     * one): it is not counted, and takes the colour of whoever holds the beacon.
     */
    class Beacon(val name: String, val centre: Location, val blocks: List<Block>, val trim: List<Block>, val rule: DominationRules.Point,
        /**
         * The four posts: a block of wool on a pillar at each corner of the platform, in every one
         * of the twenty-five points of the five maps. They are no part of the count: white while
         * the point is nobody's and the colour of whoever holds it, so that whose it is can be
         * seen from far off, and they shed bits of colour while somebody is taking it.
         */
        val posts: List<Block> = emptyList()) {
        var announced: TeamSide? = null
        /** Steps since anybody was last turning it: "is being captured" is said when somebody starts, not at every block. */
        var quiet = QUIET_STEPS
        /**
         * The sides whose try at this point has been said, until the try is over: the point is
         * theirs, or it has settled back to what it was. One line a try, not one every time
         * somebody steps back onto it (143 of them in the user's match of 2026-12-06, in white).
         */
        val said = HashSet<TeamSide>()
        /** Steps since this point's last line: two sides taking turns on it are not a line each time either. */
        var sinceSaid = SAY_GAP_STEPS
        /** The bar across the top of the screen of whoever stands on it, and who has it up now. */
        val bar: BossBar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS)
        val watching = HashSet<UUID>()
        /** What the bar says now, for a test to read; null while it is down. */
        var shown: DominationRules.Progress? = null
    }

    val health = HashMap<TeamSide, Double>().apply { TeamSide.entries.forEach { put(it, DominationRules.TEAM_HEALTH) } }
    val beacons = ArrayList<Beacon>()
    private val bases = HashMap<TeamSide, List<Location>>()
    private val villagers = HashMap<Entity, TeamSide>()
    private val posts = HashMap<UUID, Int>()
    private val skipped = HashMap<UUID, Pair<Int, Long>>()
    private var ticks = 0L
    private var began = false
    /** How far from a platform's middle somebody still stands on it: [PLATFORM_REACH], or twice that on a map made twice the size. */
    private var reach = PLATFORM_REACH
    private lateinit var world: World
    private val plugin get() = Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")!!

    private fun say(text: Component) {
        val line = Component.text("Game> ", NamedTextColor.BLUE).append(text)
        fighters().forEach { it.sendMessage(line) }
        if (BotManager.debug) plugin.logger.info("[dom] " + net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(text))
    }

    /** Everybody of the match who is online, alive or not. */
    private fun fighters(): List<Player> = game.allPlayers().mapNotNull { it.player }.filter { it.isOnline && !game.connectionManager.isDisconnected(it) }

    /** Those of them who are in the fight right now. */
    private fun alive(): List<Player> = fighters().filter { it.world == world && it.gameMode == GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }

    override fun setup() {
        val loaded = game.worldManager.getWorld() ?: return
        world = loaded.world
        val map = loaded.data
        // The barrier walls these maps came with are gone: a world border holds everybody in.
        world.worldBorder.setCenter(map.worldBorderCenterX, map.worldBorderCenterZ)
        world.worldBorder.size = map.worldBorderSize
        world.worldBorder.warningDistance = 0
        world.worldBorder.damageAmount = 0.0
        // These maps have rivers through them: bots wade, where in an arena they keep out of water.
        dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain.wade(world)

        // The places to start are two bunches in opposite corners: one a team.
        val (first, second) = split(map.spawnPoints)
        bases[TeamSide.BLUE] = first.map { world.at(it) }
        bases[TeamSide.RED] = second.map { world.at(it) }
        val blueHome = middle(first)
        val redHome = middle(second)

        // Beacons go from the Blue base to the Red one. Each has the name its map gives it (the user,
        // 2026-12-01: "each beacon is supposed to have a name not just A B C D"), or a letter.
        val named = map.beacons.withIndex().associate { (i, b) -> Triple(b.x.toInt(), b.y.toInt(), b.z.toInt()) to (map.beaconNames.getOrNull(i) ?: "") }
        val along = map.beacons.sortedBy { b -> hypot(b.x - blueHome.first, b.z - blueHome.second) - hypot(b.x - redHome.first, b.z - redHome.second) }
        // On a map made twice the size (the 2× Bigger of Other Gamemodes) every block of a platform
        // is eight: the beacon two by two by two, the wool and the glass two layers each, ten by
        // ten, the posts six out and ten up. [s] is that two; on any other map it is one. (A map
        // made smaller has its platforms put back at their own size: MapResampler's stamps.)
        val s = if (loaded.transform.scale == dev.betrix.superSmashMobsBrawl.services.MapScale.BIG) 2 else 1
        reach = PLATFORM_REACH * s
        along.forEachIndexed { index, b ->
            val bx = b.x.toInt(); val by = b.y.toInt(); val bz = b.z.toInt()
            world.getChunkAt(bx shr 4, bz shr 4)
            // (A beacon's beam is drawn by its block entity, which a downloaded map may lack: asking for its state gives it one.)
            world.getBlockAt(bx, by, bz).takeIf { it.type == org.bukkit.Material.BEACON }?.state
            // Of the eight beacons a bigger map has there, one is kept: the others would stand on
            // each other with no beam. The block over it is clear glass for the beam, the rest wool.
            if (s == 2) for (dx in 0..1) for (dy in 0..1) for (dz in 0..1) {
                if (dx == 0 && dy == 0 && dz == 0) continue
                val extra = world.getBlockAt(bx + dx, by + dy, bz + dz)
                if (extra.type != org.bukkit.Material.BEACON) continue
                extra.setType(if (dx == 0 && dz == 0) Material.GLASS else Material.WHITE_WOOL, false)
                kept += extra
            }
            // The platform is two layers (all fifteen beacons of the five maps are built so): the glass
            // that is stood on, five by five, and under it the wool round the beacon. Those are what
            // is turned, the wool first and then the glass, each from the outside in, the glass over
            // the beacon last: the beam is the last to take a colour. Three of the beacons have more
            // wool on the beacon's level than the glass covers (a round floor under a square one),
            // hidden under the platform's frame: until 2026-12-01 that was counted too, so nothing
            // was seen to turn for the first second and a half there.
            val midX = bx + s / 2.0 - .5; val midZ = bz + s / 2.0 - .5
            val order = compareByDescending<Block> { maxOf(abs(it.x - midX), abs(it.z - midZ)) }.thenBy { it.y }.thenBy { it.x }.thenBy { it.z }
            val glass = ArrayList<Block>(); val wool = ArrayList<Block>(); val trim = ArrayList<Block>()
            val across = -3 * s..3 * s + s - 1
            for (dx in across) for (dz in across) for (dy in 0 until s)
                world.getBlockAt(bx + dx, by + s + dy, bz + dz).takeIf { it.type.name.endsWith("_STAINED_GLASS") }?.let(glass::add)
            val covered = glass.map { it.x to it.z }.toSet()
            for (dx in across) for (dz in across) for (dy in 0 until s) world.getBlockAt(bx + dx, by + dy, bz + dz).takeIf { it.type.name.endsWith("_WOOL") }?.let {
                if (glass.isEmpty() || (it.x to it.z) in covered) wool += it else trim += it
            }
            wool.sortWith(order); glass.sortWith(order)
            val cells = wool + glass
            val floor = if (glass.isNotEmpty()) by + 2.0 * s else by + 1.0 * s
            val name = named[Triple(bx, by, bz)]?.takeIf { it.isNotBlank() } ?: "Beacon ${'A' + index}"
            // The posts stand just outside the platform's corners, their wool four blocks over the
            // glass (looked at on 2026-12-01: all hundred of them are there, on walls, fences and
            // pillars of whatever the place is built of).
            val corners = POST_CORNERS.flatMap { (cx, cz) -> (0 until s * s * s).mapNotNull { n ->
                world.getBlockAt(bx + cx * s + (n and 1) % s, by + POST_HEIGHT * s + (n shr 1 and 1) % s, bz + cz * s + (n shr 2) % s).takeIf { it.type.name.endsWith("_WOOL") } } }.distinct()
            val beacon = Beacon(name, Location(world, bx + s / 2.0, floor, bz + s / 2.0), cells, trim, DominationRules.Point(cells.size, wool.size), corners)
            beacons += beacon
            kept += cells; kept += trim; kept += corners; kept += world.getBlockAt(bx, by, bz)
            repaint(beacon)
            if (BotManager.debug) plugin.logger.info("[dom] beacon ${beacon.name} at $bx $by $bz: ${wool.size} wool and ${glass.size} glass to turn, ${trim.size} more wool round them, ${corners.size} posts, floor ${floor.toInt()}")
        }

        // A villager at each base to change the kit with.
        for (spot in map.kitSpots) {
            val side = if (hypot(spot.x - blueHome.first, spot.z - blueHome.second) <= hypot(spot.x - redHome.first, spot.z - redHome.second)) TeamSide.BLUE else TeamSide.RED
            val at = world.at(spot)
            world.getChunkAt(at)
            val villager = world.spawn(at, Villager::class.java) {
                it.setAI(false); it.isInvulnerable = true; it.isSilent = true; it.isPersistent = false; it.isCollidable = false
                it.setGravity(false); it.removeWhenFarAway = false
                it.customName(Component.text("Change Kit", NamedTextColor.GREEN, TextDecoration.BOLD)); it.isCustomNameVisible = true
            }
            villagers[villager] = side
        }
        listeners.add(event<PlayerInteractEntityEvent> {
            if (rightClicked !in villagers || game.allPlayers().none { it.uniqueId == player.uniqueId }) return@event
            isCancelled = true
            if (player.gameMode == GameMode.SURVIVAL) KitService.openKitSelectionGui(player)
        })
        if (BotManager.debug) plugin.logger.info("[dom] ${map.id}: ${beacons.size} beacons, bases ${first.size} and ${second.size}, ${villagers.size} kit villagers, border ${map.worldBorderSize.toInt()}")
    }

    private fun World.at(p: SpawnPoint) = Location(this, p.x, p.y, p.z, p.yaw, p.pitch)
    private fun middle(points: List<SpawnPoint>) = points.map { it.x }.average() to points.map { it.z }.average()

    /** The two bunches of places to start: each goes with whichever of the two that are furthest apart it is nearer to. */
    private fun split(points: List<SpawnPoint>): Pair<List<SpawnPoint>, List<SpawnPoint>> {
        if (points.size < 2) return points to points
        var a = points[0]; var b = points[1]; var far = -1.0
        for (p in points) for (q in points) hypot(p.x - q.x, p.z - q.z).let { if (it > far) { far = it; a = p; b = q } }
        // (Always the same corner for the same team: the one further to the north-west is Blue's.)
        if (a.x + a.z > b.x + b.z) a = b.also { b = a }
        val (near, other) = points.partition { hypot(it.x - a.x, it.z - a.z) <= hypot(it.x - b.x, it.z - b.z) }
        return near to other
    }

    /** The block a cell of a platform is while it is [side]'s (white while nobody's): wool, or the glass over it. */
    private fun paint(block: Block, wool: Boolean, side: TeamSide?) {
        val colour = when (side) { TeamSide.BLUE -> "BLUE"; TeamSide.RED -> "RED"; null -> "WHITE" }
        val type = Material.valueOf(colour + if (wool) "_WOOL" else "_STAINED_GLASS")
        if (block.type != type) block.setType(type, false)
    }

    /**
     * Every block of [beacon]'s platform as the game has it, whatever has happened to it since. A
     * platform is the game's own: nothing takes a block out of it ([keeps]), and anything that
     * changes one all the same (an ability that puts its own block there and the old one back
     * later) is put right the next time the game looks, a quarter of a second on. Before that a
     * tile an item had blown out came back ten seconds later as it had been when it went, white
     * as often as not, and stayed so: the game only painted a block at the moment it turned.
     */
    private fun repaint(beacon: Beacon) {
        beacon.blocks.forEachIndexed { i, block -> paint(block, i < beacon.rule.wool, beacon.rule.cells[i]) }
        beacon.trim.forEach { paint(it, true, beacon.rule.owner) }
        beacon.posts.forEach { paint(it, true, beacon.rule.owner) }
    }

    /**
     * The bar of [beacon] for those of [on] who have a screen: up while there is something to show
     * (somebody taking it, its holder turning it back, both sides on it), down for whoever has
     * stepped off, died or left. The space over the hotbar is the energy bar's every tick, and a
     * line across the screen is how a point taken is said, so it is the bar at the top.
     */
    private fun showBar(beacon: Beacon, on: List<Player>, blue: Int, red: Int) {
        val progress = DominationRules.progress(beacon.rule, beacon.name, blue, red)
        if (BotManager.debug && progress?.text != beacon.shown?.text)
            plugin.logger.info("[dom] bar of ${beacon.name}: ${progress?.let { "'${it.text}' ${(it.share * 100).toInt()}%" } ?: "down"}")
        beacon.shown = progress
        val viewers = if (progress == null) emptyList() else on.filter { !BotManager.isBot(it) || it.uniqueId in BotManager.standIns }
        if (progress != null) {
            val colour = when (progress.side) { TeamSide.BLUE -> NamedTextColor.AQUA; TeamSide.RED -> NamedTextColor.RED; null -> NamedTextColor.WHITE }
            beacon.bar.name(Component.text(progress.text, colour, TextDecoration.BOLD))
            beacon.bar.progress(progress.share.coerceIn(0f, 1f))
            beacon.bar.color(when (progress.side) { TeamSide.BLUE -> BossBar.Color.BLUE; TeamSide.RED -> BossBar.Color.RED; null -> BossBar.Color.WHITE })
        }
        val now = viewers.map { it.uniqueId }.toSet()
        beacon.watching.filter { it !in now }.forEach { id -> Bukkit.getPlayer(id)?.hideBossBar(beacon.bar); beacon.watching.remove(id) }
        viewers.filter { beacon.watching.add(it.uniqueId) }.forEach { it.showBossBar(beacon.bar) }
    }

    /** The blocks of the platforms, and the beacons under them. */
    private val kept = HashSet<Block>()

    override fun keeps(block: Block): Boolean = block in kept

    override fun begin() {
        began = true
        runnables.add(repeatingTask(STEP_TICKS.toLong()) { step() })
    }

    private fun onPlatform(p: Player, beacon: Beacon): Boolean {
        val at = p.location
        return abs(at.x - beacon.centre.x) <= reach && abs(at.z - beacon.centre.z) <= reach &&
            at.y >= beacon.centre.y - 0.6 && at.y <= beacon.centre.y + 3.5
    }

    private fun step() {
        if (game.getState() != MinigameState.IN_PROGRESS || game.worldManager.getWorld() == null) return hideBars()
        ticks += STEP_TICKS
        val seconds = STEP_TICKS / 20.0
        val standing = alive()
        for (beacon in beacons) {
            val on = standing.filter { onPlatform(it, beacon) }
            val blue = on.count { game.sideOf(it) == TeamSide.BLUE }
            val red = on.count { game.sideOf(it) == TeamSide.RED }
            val changed = beacon.rule.step(blue, red, seconds)
            // All of this is as the user's video of 2026-12-01 has it (Domination on the server these
            // kits come from): a block that turns breaks into bits of its new colour, somebody starting
            // on a point is said in chat, and a point taken is a line across the screen and a firework.
            for (i in changed) {
                val to = beacon.rule.cells[i]
                world.playEffect(beacon.blocks[i].location, org.bukkit.Effect.STEP_SOUND,
                    when (to) { TeamSide.RED -> Material.REDSTONE_BLOCK; TeamSide.BLUE -> Material.LAPIS_BLOCK; null -> Material.WHITE_WOOL })
            }
            repaint(beacon)
            showBar(beacon, on, blue, red)
            val taking = beacon.rule.taking
            // The posts shed bits of the colour of whoever is taking the point, twice a second
            // (no sound to it: the floor's blocks are heard turning as it is).
            if (taking != null && ticks % 10 == 0L) {
                val bits = (if (taking == TeamSide.RED) Material.REDSTONE_BLOCK else Material.LAPIS_BLOCK).createBlockData()
                beacon.posts.forEach { world.spawnParticle(org.bukkit.Particle.BLOCK, it.location.add(0.5, 0.5, 0.5), 10, 0.4, 0.4, 0.4, bits) }
            }
            // Said once a try, in the colour of the side that is trying (the user, 2026-12-06).
            if (beacon.rule.cells.all { it == beacon.rule.owner }) beacon.said.clear()
            beacon.sinceSaid++
            if (taking != null && changed.isNotEmpty()) {
                // (Its owner turning its own blocks back is not somebody capturing it, and two sides
                // taking turns on one point are a line each, not one every ten seconds: 78 lines in
                // six minutes of a test match before that, 2026-12-06.)
                val say = if (oldChat) beacon.quiet >= QUIET_STEPS
                    else taking != beacon.rule.owner && taking !in beacon.said && beacon.sinceSaid >= SAY_GAP_STEPS
                if (say) {
                    val line = Component.text("${beacon.name} is being captured...", if (oldChat) NamedTextColor.WHITE else taking.color).decoration(TextDecoration.BOLD, true)
                    // Only the side that holds the point is told (the user, 2026-12-07, "Own points
                    // only"): a point changes hands every 20 to 40 seconds in a ten against ten, and
                    // a line for each of them was 13.7 a minute. A white point is nobody's to lose.
                    val holder = beacon.rule.owner
                    val told = if (oldChat || allCaptures) fighters() else fighters().filter { holder != null && game.sideOf(it) == holder }
                    told.forEach { it.sendMessage(line) }
                    // And one of the team that holds it may call it out to the others ("theyre on mill").
                    if (holder != null) BotConversationService.domEvent(game, "taking", beacon.name, holder.name)
                    beacon.said += taking; beacon.sinceSaid = 0
                    if (BotManager.debug) plugin.logger.info("[dom] ${beacon.name} is being captured by ${taking.label}, told ${told.size}")
                }
                beacon.quiet = 0
            } else beacon.quiet++
            val owner = beacon.rule.owner
            if (owner != beacon.announced) {
                val lost = beacon.announced
                beacon.announced = owner
                if (owner != null) {
                    val line = Component.text("${owner.label.substringBefore(' ')} captured ${beacon.name}", owner.color)
                    val title = Title.title(Component.empty(), line, Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(250)))
                    fighters().forEach { it.showTitle(title); it.playSound(it.location, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, if (game.sideOf(it) == owner) 1.3f else 0.7f) }
                    dev.betrix.superSmashMobsBrawl.utils.ClassicEffects.fireworkBurst(beacon.centre.clone().add(0.0, 2.5, 0.0),
                        if (owner == TeamSide.RED) org.bukkit.Color.RED else org.bukkit.Color.BLUE)
                    if (BotManager.debug) plugin.logger.info("[dom] ${owner.label} captured ${beacon.name}")
                    BotConversationService.domEvent(game, "took", beacon.name, owner.name)
                } else if (lost != null) {
                    fighters().forEach { it.playSound(it.location, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 1f) }
                    BotConversationService.domEvent(game, "lost", beacon.name, lost.name)
                    if (BotManager.debug) plugin.logger.info("[dom] ${lost.label} lost ${beacon.name}")
                }
            }
        }
        // Every beacon held takes health off the other team.
        for (side in TeamSide.entries) {
            val held = beacons.count { it.rule.owner == side }
            val before = health.getValue(side.other)
            if (held == 0 || before <= 0.0) continue
            val drained = DominationRules.drain(held, seconds) * if (oldDrain) DominationRules.DRAIN_BEFORE / DominationRules.DRAIN_PER_BEACON else 1.0
            val after = (before - drained).coerceAtLeast(0.0)
            health[side.other] = after
            if (after <= 0.0) outOfHealth(side.other)
            else for (mark in listOf(0.5, 0.25, 0.1)) if (before > DominationRules.TEAM_HEALTH * mark && after <= DominationRules.TEAM_HEALTH * mark) {
                say(Component.text(side.other.label, side.other.color).append(Component.text(" has ${DominationRules.healthText(after)} health left!", NamedTextColor.WHITE)))
                // One of the team that is behind may have a word about it, or one of the team that is ahead: whichever of the two it really is.
                val ahead = health.getValue(side) > after
                if (kotlin.random.Random.nextBoolean()) BotConversationService.domEvent(game, if (ahead) "behind" else "ahead", "", side.other.name)
                else BotConversationService.domEvent(game, if (ahead) "ahead" else "behind", "", side.name)
            }
        }
        if (ticks % 20 == 0L) keepInside(standing)
        if (ticks % 40 == 0L) planBots(standing)
        if (BotManager.debug && ticks % 600 == 0L) plugin.logger.info("[dom] ${status()}")
    }

    /** The villager of [side]'s base to change kit with (a test walks up to it). */
    fun villagerOf(side: TeamSide): Entity? = villagers.entries.firstOrNull { it.value == side }?.key

    /** For the log: the health of both teams and whose each beacon is. */
    fun status(): String = TeamSide.entries.joinToString(", ") { "${it.label} ${DominationRules.healthText(health.getValue(it))}" } + "; " +
        beacons.joinToString(" ") { b -> "${b.name}:${b.rule.owner?.name?.lowercase() ?: "-"}(${b.rule.held(TeamSide.BLUE)}b/${b.rule.held(TeamSide.RED)}r)" }

    private fun outOfHealth(side: TeamSide) {
        say(Component.text(side.label, side.color).append(Component.text(" is out of health and can no longer respawn!", NamedTextColor.WHITE)))
        val title = Title.title(Component.text("${side.label} is out of health", side.color),
            Component.text("No more respawns for them", NamedTextColor.WHITE), Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(500)))
        fighters().forEach { it.showTitle(title); it.playSound(it.location, Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f) }
    }

    /** Nobody is to end up on the far side of the border (thrown there, blinked there): back to the nearest place inside. */
    private fun keepInside(standing: List<Player>) {
        val border = world.worldBorder
        val half = border.size / 2 - 0.5
        for (p in standing) {
            val at = p.location
            val x = at.x.coerceIn(border.center.x - half, border.center.x + half)
            val z = at.z.coerceIn(border.center.z - half, border.center.z + half)
            if (x != at.x || z != at.z) p.teleport(Location(world, x, at.y, z, at.yaw, at.pitch))
        }
    }

    override fun keepsLife(player: Player): Boolean = game.sideOf(player)?.let { health.getValue(it) > 0.0 } ?: false

    override fun spawnFor(player: Player, respawn: Boolean): Location? {
        val side = game.sideOf(player) ?: return null
        val pads = bases[side]?.takeIf { it.isNotEmpty() } ?: return null
        if (!respawn) {
            // Everybody a pad of their own at the start.
            val mates = game.allPlayers().filter { game.sideOf(it) == side }
            return pads[mates.indexOfFirst { it.uniqueId == player.uniqueId }.coerceAtLeast(0) % pads.size].clone()
        }
        val others = alive().filter { it != player }
        return pads.maxByOrNull { pad -> others.minOfOrNull { it.location.distanceSquared(pad) } ?: 0.0 }?.clone()
    }

    /** The side whose base [at] is in. */
    private fun baseOf(at: Location): TeamSide =
        TeamSide.entries.minBy { side -> bases[side]?.minOfOrNull { it.distanceSquared(at) } ?: Double.MAX_VALUE }

    override fun itemPlace(places: List<Location>, free: List<Int>): Int? {
        if (free.isEmpty()) return null
        val blueChance = DominationRules.itemChance(health.getValue(TeamSide.BLUE), health.getValue(TeamSide.RED))
        val side = if (Math.random() < blueChance) TeamSide.BLUE else TeamSide.RED
        val place = free.filter { baseOf(places[it]) == side }.randomOrNull() ?: free.random()
        if (BotManager.debug) plugin.logger.info("[dom] item at the ${baseOf(places[place]).label} base (${(blueChance * 100).toInt()}% for Blue's)")
        return place
    }

    /**
     * The kit a fighter picked at the villager is theirs from now if they are standing by it (as
     * hurt as they were: changing kit is not a way to heal), and from their next life otherwise.
     */
    override fun kitPicked(player: Player): Boolean {
        if (game.getState() != MinigameState.IN_PROGRESS) return false
        (game.kitHandler as? DefaultKitHandler)?.forget(player)
        val side = game.sideOf(player)
        val near = villagers.any { (villager, whose) -> whose == side && villager.world == player.world && villager.location.distanceSquared(player.location) < 100.0 }
        if (!near || player.gameMode != GameMode.SURVIVAL || game.respawnManager.isRespawning(player)) {
            player.sendMessage(Component.text("Game> ", NamedTextColor.BLUE).append(Component.text("Your kit changes when you respawn.", NamedTextColor.GRAY)))
            return true
        }
        val max = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
        val share = (player.health / max).coerceIn(0.05, 1.0)
        game.kitHandler.removeKitFromPlayer(player)
        player.inventory.clear()
        game.kitHandler.assignKitToPlayer(player)
        KitService.getKitForPlayer(player)?.startPassives()
        val now = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
        player.health = (now * share).coerceIn(1.0, now)
        return true
    }

    // ------------------------------------------------------------------ the bots

    private fun planBots(standing: List<Player>) {
        for (side in TeamSide.entries) {
            val team = standing.filter { game.sideOf(it) == side }
            val foes = standing.filter { game.sideOf(it) == side.other }
            val spots = beacons.map { b -> DominationRules.Spot(b.centre.x, b.centre.z, b.rule.owner, foes.count { it.location.distanceSquared(b.centre) < FOE_NEAR * FOE_NEAR }) }
            val movers = team.map { p ->
                val bot = BotManager.isBot(p) && p.uniqueId !in BotManager.standIns
                // (A beacon it found no way to is left alone for a while: [botCannotReach].)
                DominationRules.Mover(p.uniqueId, p.location.x, p.location.z, posts[p.uniqueId], bot)
            }
            val plan = DominationRules.assign(movers, spots, side)
            for (p in team) {
                val job = plan[p.uniqueId]
                val barred = skipped[p.uniqueId]?.takeIf { it.second > ticks }?.first
                if (job == null || job == barred) posts.remove(p.uniqueId) else posts[p.uniqueId] = job
            }
        }
        if (BotManager.debug && ticks % 200 == 0L) plugin.logger.info("[dom] jobs: " + TeamSide.entries.joinToString("; ") { side ->
            "${side.label} " + beacons.indices.joinToString(" ") { i -> "${beacons[i].name}=${posts.count { (id, job) -> job == i && game.sides[id] == side }}" } })
    }

    override fun botGoal(bot: Player): BotGoal? {
        if (!began) return null
        val beacon = posts[bot.uniqueId]?.let(beacons::getOrNull) ?: return null
        val side = game.sideOf(bot) ?: return null
        // Nothing to do on a beacon that is all theirs with nobody of the other side about: it fights on from there.
        if (beacon.rule.owner == side && beacon.rule.held(side) == beacon.rule.size) return null
        // Not everybody on the same block of the platform.
        val spread = bot.uniqueId.hashCode()
        val dx = ((spread and 3) - 1.5) * 0.9
        val dz = (((spread shr 2) and 3) - 1.5) * 0.9
        return BotGoal(beacon.centre.clone().add(dx, 0.0, dz), 1.2, beacon.name)
    }

    override fun botCannotReach(bot: Player, goal: BotGoal) {
        val index = beacons.indexOfFirst { it.name == goal.key }
        if (index < 0) return
        skipped[bot.uniqueId] = index to ticks + 600
        posts.remove(bot.uniqueId)
        if (BotManager.debug) plugin.logger.info("[dom] ${BotManager.displayNameOf(bot)} found no way to Beacon ${goal.key}")
    }

    // ------------------------------------------------------------------ what is shown

    /**
     * The sidebar as the user's video of 2026-12-01 has it: what the match is played to, each
     * team's name with its number under it (here the health it has left), and the points by name,
     * each in the colour of the team that holds it and white while nobody does. One that somebody
     * is turning is in bold (the user, 2026-12-01: "the text should be bold of the place name if
     * its being taken over") and blinks between what it is and their colour. [viewer]'s own team
     * says so after its name ("it should say (Your team) next to whatever team you are on").
     */
    override fun sidebar(viewer: Player?): List<Component> {
        fun plain(text: String, color: NamedTextColor) = Component.text(text, color)
        val own = viewer?.let { game.sideOf(it) }
        val lines = ArrayList<Component>()
        lines += plain("First to 0 loses", NamedTextColor.WHITE)
        for (side in listOf(TeamSide.RED, TeamSide.BLUE)) {
            lines += Component.empty()
            val name = plain(side.label, if (side == TeamSide.BLUE) NamedTextColor.AQUA else NamedTextColor.RED)
            lines += if (side == own) name.append(plain(" (Your team)", NamedTextColor.WHITE)) else name
            lines += plain(kotlin.math.ceil(health.getValue(side).coerceAtLeast(0.0)).toInt().toString(), if (health.getValue(side) > 0.0) NamedTextColor.WHITE else NamedTextColor.DARK_GRAY)
        }
        lines += Component.empty()
        val blink = (ticks / 10) % 2 == 0L
        for (b in beacons) {
            val held = b.rule.owner?.let { if (it == TeamSide.BLUE) NamedTextColor.AQUA else NamedTextColor.RED } ?: NamedTextColor.WHITE
            val taking = b.rule.taking?.let { if (it == TeamSide.BLUE) NamedTextColor.AQUA else NamedTextColor.RED }
            lines += plain(b.name, if (taking != null && blink) taking else held).decoration(TextDecoration.BOLD, taking != null)
        }
        lines += Component.empty()
        return lines
    }

    override fun intro(): List<String> = listOf(
        "Two teams of 10 with ${DominationRules.healthText(DominationRules.TEAM_HEALTH)} health each",
        "Stand on a beacon's platform to capture it",
        "Every beacon you hold drains the other team",
        "A team at 0 health can no longer respawn",
    )

    override fun teardown() {
        super<Manageable>.teardown()
        villagers.keys.forEach { it.remove() }
        villagers.clear()
        posts.clear(); skipped.clear()
        hideBars()
    }

    /** Nobody is left with a point's bar up once the match is over. */
    private fun hideBars() {
        for (beacon in beacons) {
            beacon.watching.forEach { id -> Bukkit.getPlayer(id)?.hideBossBar(beacon.bar) }
            beacon.watching.clear(); beacon.shown = null
        }
    }

    companion object {
        /** The game looks at the beacons every quarter of a second. */
        const val STEP_TICKS = 5
        /** Half the width of a platform, and a little for a fighter standing on its edge. */
        const val PLATFORM_REACH = 2.8
        /** Somebody of the other side this near a beacon is at it. */
        const val FOE_NEAR = 12.0
        /** Steps (a quarter second each) with nobody turning a point after which the next to start on it is news. */
        const val QUIET_STEPS = 12
        /** A point says nothing again for this many steps (ten seconds) after its last line. */
        const val SAY_GAP_STEPS = 40
        /** Test switch ("bots domchat old"): the line as it was until 2026-12-06, white and at every new start. */
        @Volatile var oldChat = false
        /** Test switch ("bots polish domcaptures old"): the line to both sides, as it was until 2026-12-07. */
        @Volatile var allCaptures = false
        /** Test switch ("bots polish domdrain old"): a beacon drains what it did until 2026-12-08. */
        @Volatile var oldDrain = false
        /** Where a point's four posts stand from its beacon, and how far over the beacon their wool is. */
        val POST_CORNERS = listOf(-3 to -3, -3 to 3, 3 to -3, 3 to 3)
        const val POST_HEIGHT = 5
    }
}
