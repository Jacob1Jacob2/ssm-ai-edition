package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.bots.ArenaChanges
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import org.bukkit.HeightMap
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World

/**
 * How a match of Skywars is brought to its end (the user, 2026-12-01): "instead of boarders
 * closing in the the entire map will start corrupting. This will start at the outer edges, and
 * work inwards - forcing players towards the center of the map to fight."
 *
 * The map is taken ring by ring, from [outer] blocks out from the middle down to [inner]: every
 * block of a ring turns dark a few rings before it goes, and then it is gone, and whoever was
 * standing on it has the void under them. [reach] is how far out there is still ground; the
 * numbers of when and how fast are [ChestRules].
 */
class Corruption(private val world: World, private val midX: Double, private val midZ: Double, private val outer: Double, private val inner: Double,
                 private val bottom: Int,
                 /**
                  * Everything built on the map, scenery beyond the last island included (min x, min z,
                  * max x, max z), or null when that is not known. All of it goes: what lies further
                  * out than [outer] is taken first, [OUTSKIRTS] rings a second, while the count from
                  * [outer] inwards runs as it always did. Until 2026-12-06 nothing beyond [outer] was
                  * ever taken, and the top of the temple at the rim of Aztec, a block and a half
                  * past it, was somewhere to stand for as long as the match lasted: the user's last
                  * duel there took three minutes and three quarters.
                  */
                 private val bounds: List<Int>? = null,
                 private val keeps: (Int, Int, Int) -> Boolean) {
    /** The columns of the map by how many whole blocks they are from the middle. */
    private val rings = HashMap<Int, MutableList<Long>>()
    private var darkened: Int
    private var gone: Int
    /** How far from the middle the map still stands. */
    var reach: Double = outer
        private set
    var started = false; private set
    val finished: Boolean get() = reach <= inner
    /** Has everything that is to go gone? ([finished] is the count; the last rings of the outskirts may be a second or two behind it.) */
    val cleared: Boolean get() = finished && gone <= maxOf(inner.toInt(), 0) + 1

    init {
        val x0 = floor(midX).toInt(); val z0 = floor(midZ).toInt()
        // As far out as the furthest corner of what is built.
        val edge = bounds?.takeIf { it.size == 4 }?.let { b ->
            listOf(b[0], b[2]).maxOf { x -> listOf(b[1], b[3]).maxOf { z -> hypot(x - midX, z - midZ) } } + 2
        }?.coerceAtLeast(outer) ?: outer
        val r = ceil(edge).toInt()
        for (dx in -r..r) for (dz in -r..r) {
            val far = hypot(dx + .5, dz + .5)
            if (far > edge || far < inner) continue
            if (far > outer && bounds != null && bounds.size == 4 && (x0 + dx < bounds[0] - 1 || x0 + dx > bounds[2] + 1 || z0 + dz < bounds[1] - 1 || z0 + dz > bounds[3] + 1)) continue
            rings.getOrPut(far.toInt()) { ArrayList() } += pack(x0 + dx, z0 + dz)
        }
        darkened = ceil(outer).toInt() + 1
        gone = r + 1
    }

    private fun pack(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)

    /**
     * The map now stands out to [to] blocks from the middle and no further. Returns how many
     * blocks went. (What stands on something that goes, goes with it: a column is taken whole.)
     */
    fun shrink(to: Double): Int {
        started = true
        reach = to.coerceIn(inner, outer)
        // A few rings ahead of where it is taken, the map turns: that is the warning.
        while (darkened - 1 >= reach - WARNING && darkened - 1 >= inner.toInt()) {
            darkened--
            rings[darkened]?.forEach { key -> column(key) { x, y, z ->
                val block = world.getBlockAt(x, y, z)
                // (Only what is a whole block: a fence turned to a block is not the same map any more.)
                if (block.type.isOccluding && !keeps(x, y, z)) block.setType(DARK, false)
            } }
        }
        var taken = 0
        // (No more than so many rings at a time: the outskirts are a few hundred of them wide on a map made twice the size.)
        var rounds = OUTSKIRTS
        while (gone - 1 >= reach && gone - 1 >= inner.toInt() && rounds-- > 0) {
            gone--
            val ring = rings[gone] ?: continue
            for (key in ring) taken += take(key)
            // A ring going is seen and heard from wherever it is.
            ring.filterIndexed { i, _ -> i % 9 == 0 }.forEach { key ->
                val x = (key shr 32).toInt(); val z = key.toInt()
                world.spawnParticle(Particle.PORTAL, x + .5, world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING) + 1.5, z + .5, 6, 0.4, 0.8, 0.4, 0.4)
            }
        }
        fall()
        return taken
    }

    /** Everything of one column goes. Returns how many blocks that was. */
    private fun take(key: Long): Int {
        var taken = 0
        var fromTop = 0
        column(key, downwards = true) { x, y, z ->
            val block = world.getBlockAt(x, y, z)
            if (!block.type.isAir) {
                // The top of every column and a block here and there under it are seen to fall: what the player is looking at.
                if (fromTop++ % FALL_EVERY == 0 && !block.isLiquid) falls += Triple(block.location.add(.5, 0.0, .5), block.blockData, 0)
                block.setType(Material.AIR, false)
                // (Bots have no eyes: their picture of the map is told.)
                ArenaChanges.changed(block)
                taken++
            }
        }
        return taken
    }

    /**
     * Whatever has been put up since round ([x], [z]) where the map has gone, goes as well: a
     * bridge built out over it, ice laid across it, a block from somebody's kit. A ring is taken
     * once, and what came after stood for good: the bot of the user's duel of 2026-12-06 built
     * out from the middle towards them while the map went under its bridge, and stood on the last
     * of it over nothing, a hundred blocks out, for two minutes. Returns how many blocks went.
     */
    fun sweep(x: Double, z: Double, radius: Int = SWEEP): Int {
        if (!started) return 0
        var taken = 0
        val x0 = floor(x).toInt(); val z0 = floor(z).toInt()
        val mx = floor(midX).toInt(); val mz = floor(midZ).toInt()
        for (dx in -radius..radius) for (dz in -radius..radius) {
            // (Measured as the rings are, from the block the middle is in: measured from the middle
            // itself a column could count as one ring further out than the ring it goes with, and
            // went from under whoever stood on it a second before its time.)
            val far = hypot(x0 + dx - mx + .5, z0 + dz - mz + .5)
            // (Only rings that have been taken: what is about to go is still to stand on, and the middle stays.)
            if (far.toInt() < gone || far < inner) continue
            taken += take(pack(x0 + dx, z0 + dz))
        }
        if (taken > 0) fall()
        return taken
    }

    /** For a test: how many blocks still stand where the map should be gone by now. */
    fun leftStanding(): Int {
        var left = 0
        for ((ring, columns) in rings) if (ring >= gone) for (key in columns) column(key) { x, y, z -> if (!world.getBlockAt(x, y, z).type.isAir) left++ }
        return left
    }
    /** For a test: how far out the furthest column that is to go is, and how many columns there are. */
    fun size(): String = "${rings.keys.maxOrNull() ?: 0} rings, ${rings.values.sumOf { it.size }} columns, taken down to ring $gone"

    /** What is about to be seen falling: where, and as what. */
    private val falls = ArrayList<Triple<org.bukkit.Location, org.bukkit.block.data.BlockData, Int>>()
    /** How many blocks were seen to fall the last time the map shrank (for the log). */
    var fell = 0
        private set

    /**
     * The map does not vanish, it falls (the user, 2026-12-01: "when the map crumbles on skywars
     * you gotta animate the blocks falling not just it disappearing"). The blocks themselves are
     * gone at once, so that nobody stands on what is going; in the place of the top of every
     * column, and of a block here and there under it, a falling block of the same kind drops into
     * the void, each a little differently. Never more than [FALL_MOST] at a time: a wide ring is a
     * couple of thousand blocks, and that many things falling at once is more than a player's game
     * draws smoothly. None of them lands as a block or drops as an item, and all are gone after
     * [FALL_TICKS] ticks.
     */
    private fun fall() {
        fell = 0
        if (falls.isEmpty()) return
        val plugin = org.bukkit.Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")
        val some = if (falls.size <= FALL_MOST) falls else falls.shuffled().take(FALL_MOST)
        val dropped = ArrayList<org.bukkit.entity.Entity>(some.size)
        for ((at, data, _) in some) runCatching {
            dropped += world.spawn(at, org.bukkit.entity.FallingBlock::class.java) { block ->
                block.blockData = data
                block.dropItem = false
                block.cancelDrop = true
                block.setHurtEntities(false)
                block.isPersistent = false
                block.velocity = org.bukkit.util.Vector(kotlin.random.Random.nextDouble(-.06, .06), kotlin.random.Random.nextDouble(-.25, .05), kotlin.random.Random.nextDouble(-.06, .06))
            }
        }
        falls.clear()
        fell = dropped.size
        if (plugin != null && dropped.isNotEmpty()) org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable { dropped.forEach { it.remove() } }, FALL_TICKS.toLong())
    }

    private inline fun column(key: Long, downwards: Boolean = false, each: (Int, Int, Int) -> Unit) {
        val x = (key shr 32).toInt(); val z = key.toInt()
        val top = world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE)
        if (downwards) for (y in top downTo bottom) each(x, y, z) else for (y in bottom..top) each(x, y, z)
    }

    /** Is a block at ([x], [z]) where the map no longer is? */
    fun taken(x: Double, z: Double): Boolean = started && hypot(x - midX, z - midZ) >= reach

    fun rumble() = world.players.forEach { it.playSound(it.location, Sound.BLOCK_SCULK_SPREAD, 0.6f, 0.6f) }

    companion object {
        /** Rings ahead of the one being taken that have turned dark already. */
        const val WARNING = 4.0
        val DARK = Material.SCULK
        /** Of a column that goes, the top block and every this-many-th under it are seen to fall. */
        const val FALL_EVERY = 3
        /** The most blocks seen to fall from one second's worth of the map, and how long each is there. */
        const val FALL_MOST = 320
        const val FALL_TICKS = 55
        /** The most rings taken in one second: how fast what lies beyond the last island goes when it starts. */
        const val OUTSKIRTS = 12
        /** How far round somebody standing where the map has gone, whatever is there is taken from under them. */
        const val SWEEP = 2
    }
}
