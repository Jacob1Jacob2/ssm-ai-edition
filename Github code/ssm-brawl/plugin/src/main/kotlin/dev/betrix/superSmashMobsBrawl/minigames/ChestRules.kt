package dev.betrix.superSmashMobsBrawl.minigames

import kotlin.random.Random

/**
 * The numbers of Skywars and Survival Games, apart from the game itself so that they can be tried
 * without a server.
 *
 * In these two the arena's items do not drop on the floor: they are in the map's chests, and the
 * item setting of Game Settings says how many there are in all (the user, 2026-11-30: "depending
 * on what you selected for the items, that chooses how many items will be in chests overall").
 * The quicker the items were set to come, the fuller the chests.
 */
object ChestRules {
    // (What is in a chest, and how much of it, is [LootRules]: the arena's own items were in them
    // until 2026-12-01, a handful to a map, and the user found "hardly any items in there".)

    /** A time as the sidebar of these modes says it, the way the server these kits come from did: "2.7 Minutes", "21.2 Seconds". */
    fun clock(seconds: Double): String = if (seconds >= 60) "%.1f Minutes".format(java.util.Locale.ROOT, seconds / 60) else "%.1f Seconds".format(java.util.Locale.ROOT, seconds.coerceAtLeast(0.0))

    // ------------------------------------------------------------------ Skywars

    /** Blocks in the chest nearest each island a fighter starts on: enough to build to the next island and on. */
    const val ISLAND_BLOCKS = 32
    /** With items off, blocks are all a chest of Skywars holds: a stack this big, this often. */
    const val BLOCK_STACK = 16
    const val BLOCK_CHANCE = 0.6

    /** Blocks a bot wants in hand before it sets out across the void: the gap ahead and a few to spare. */
    fun blocksFor(gap: Int): Int = gap + 3

    // ------------------------------------------------------------------ Survival Games

    /**
     * Seconds into a match of Survival Games before the world border starts to close: the timer
     * at the foot of its sidebar (the user, 2026-12-01: "the timer for when the boarders start
     * closing in which is 500 seconds"). It was two and a half minutes at first, then five.
     */
    const val BORDER_HOLDS = 500
    /** Seconds it then takes to close to [BORDER_END] blocks across. */
    const val BORDER_CLOSES = 420
    const val BORDER_END = 50.0
    /** The share of a fighter's health the far side of the border takes every second. */
    const val BORDER_HURTS = 0.12

    /**
     * Skywars ends another way (the same message): "instead of boarders closing in the the entire
     * map will start corrupting. This will start at the outer edges, and work inwards". It starts
     * after the same [CORRUPT_AFTER] seconds, takes [CORRUPT_SECONDS] to get from the edge of the
     * map to [CORRUPT_INNER] blocks from its middle, and stops there: the middle is what is left
     * to fight on. See [Corruption].
     */
    const val CORRUPT_AFTER = 500
    const val CORRUPT_SECONDS = 150
    const val CORRUPT_INNER = 11.0
    /**
     * With two left it does not wait: [DUEL_GRACE] seconds from then, though never in the first
     * [DUEL_AFTER] of a match. (Two bots on islands of their own with nothing to build with stood
     * there until the end came, 2026-11-30; two players would too.)
     */
    const val DUEL_AFTER = 60
    const val DUEL_GRACE = 30

    /** The second the corruption of a match of Skywars starts: [CORRUPT_AFTER], or [DUEL_GRACE] after only two were left ([duelFrom], below zero for not yet) if that comes first. */
    fun corruptFrom(duelFrom: Int): Int = if (duelFrom < 0) CORRUPT_AFTER else minOf(duelFrom + DUEL_GRACE, CORRUPT_AFTER)

    /** How far out from the middle the map still stands, [since] seconds after the corruption started on a map that reached [outer] blocks out. */
    fun corruptReach(since: Int, outer: Double, inner: Double = CORRUPT_INNER): Double = when {
        since <= 0 -> outer
        since >= CORRUPT_SECONDS -> minOf(outer, inner)
        else -> outer - (outer - minOf(outer, inner)) * since / CORRUPT_SECONDS
    }

    /** How wide the border of a match is [seconds] in, on a map whose border starts [full] wide. */
    fun borderAt(seconds: Int, full: Double, holds: Int = BORDER_HOLDS, closes: Int = BORDER_CLOSES, end: Double = BORDER_END): Double = when {
        seconds <= holds -> full
        seconds >= holds + closes -> minOf(full, end)
        else -> full - (full - minOf(full, end)) * (seconds - holds) / closes
    }

    /**
     * How a match of Survival Games opens. Everybody starts in a ring a few blocks apart round the
     * chests in the middle, and twenty-four bots that all turned on whoever stood next to them had
     * a match over in a minute (2026-11-30: fifteen dead in the first twenty-three seconds, all of
     * them inside the ring). Players do what players of Survival Games do: some go for the middle
     * and fight over it, most run for the chests further out and meet again later.
     */
    const val RUSH_SHARE = 0.25
    /** Seconds for which whoever went for the middle is going for its chests, and fights only somebody who is fighting them. */
    const val RUSH_SECONDS = 8
    /**
     * Survival Games starts with nobody able to hurt anybody for this many seconds (the user,
     * 2026-12-06, to "a short no-damage start of 20 to 30 seconds"; 25 is as long as whoever runs
     * from the middle is given to get clear of it, [AWAY_SECONDS]). In their two matches of that
     * evening the first kill came twelve seconds in, four were dead inside half a minute and half
     * of the twenty-four inside three, on a map whose border does not move for 500 seconds.
     * Skywars has none: everybody starts on an island of their own there.
     */
    const val GRACE_SECONDS = 25
    /**
     * From this second of it on, a bot that is still in the middle leaves: it has had its look in
     * the chests there, and whoever is standing in the middle when the grace period ends is in a
     * fight with everybody else who is. Without this ten bots a match looted the middle for the
     * whole of it and turned on each other the second it ended: 15 dead a minute in over four
     * matches, against 7 with no grace period at all. It then looks after its chests and nobody
     * for another [GRACE_QUIET_FROM] to [GRACE_QUIET_TO] seconds after the end.
     */
    const val GRACE_LEAVE = 12
    const val GRACE_QUIET_FROM = 15
    const val GRACE_QUIET_TO = 40
    /** A chest a runner makes for is this far from the middle, and no more than [AWAY_SPREAD] (radians) round from straight out. */
    const val AWAY_NEAR = 28.0
    const val AWAY_FAR = 60.0
    const val AWAY_SPREAD = 0.7
    /**
     * How far round and how far out a runner looks for its chest, nearest first: some maps have
     * a dozen chests between the middle and sixty blocks out and two hundred beyond (on Tropia
     * sixteen of twenty-four found none to run to, stayed, and the middle was as it had been).
     */
    val AWAY_TRIES = listOf(AWAY_SPREAD to AWAY_FAR, 1.0 to 130.0, 1.5 to 130.0)
    /** Seconds after which a runner who has not got clear is a runner no longer, and how far from the middle is clear. */
    const val AWAY_SECONDS = 25
    const val AWAY_CLEAR = 45.0
    /**
     * For about this long whoever ran is after chests and nobody: a fight is one somebody else
     * started. After it, they have what they came for and go looking for the others. Not the same
     * moment for everybody: with one time for all, the match was quiet for a minute and a half
     * and then over in thirty seconds. (75 to 165 seconds at first, and matches of two and a half
     * to five minutes; longer was asked for.)
     */
    const val EARLY_FROM = 120
    const val EARLY_TO = 420

    fun earlyEnd(random: Random = Random.Default): Int = random.nextInt(EARLY_FROM, EARLY_TO + 1)

    /**
     * Hunger is on in these two modes as in the normal game (the user, 2026-11-30: "Turn it back
     * on"): a full bar of twenty points is gone in about two minutes of hitting nobody, and then
     * the fighter starves. So a bot that is after chests goes to find somebody to hit when its
     * bar is down to somewhere between [HUNT_FROM] and [HUNT_TO] points (its own number, so that
     * they do not all set off in the same second), which leaves it most of a minute to find them;
     * and with [FED] points again it has had its meal.
     */
    const val HUNT_FROM = 6
    const val HUNT_TO = 10
    const val FED = 14

    fun huntAt(random: Random = Random.Default): Int = random.nextInt(HUNT_FROM, HUNT_TO + 1)

    /**
     * Skywars: the seconds a bot sees to its own island before it builds off it or turns on
     * anybody, its own number between these two, so that the islands do not all empty in the same
     * second. About what a player takes over the chests of an island.
     */
    const val TRUCE_FROM = 25
    const val TRUCE_TO = 40
    fun truce(random: Random = Random.Default): Int = random.nextInt(TRUCE_FROM, TRUCE_TO + 1)

    /**
     * Is ([x], [z]) somewhere a fighter who starts at ([fromX], [fromZ]) would run to from the
     * middle at ([midX], [midZ]): out the way their back is to it, and well clear of the ring.
     */
    fun away(midX: Double, midZ: Double, fromX: Double, fromZ: Double, x: Double, z: Double,
             spread: Double = AWAY_SPREAD, farthest: Double = AWAY_FAR): Boolean {
        val far = kotlin.math.hypot(x - midX, z - midZ)
        if (far < AWAY_NEAR || far > farthest) return false
        var round = kotlin.math.atan2(z - midZ, x - midX) - kotlin.math.atan2(fromZ - midZ, fromX - midX)
        while (round > Math.PI) round -= 2 * Math.PI
        while (round < -Math.PI) round += 2 * Math.PI
        return kotlin.math.abs(round) <= spread
    }

    // ------------------------------------------------------------------ a bridge of blocks

    /** One block of a bridge. */
    data class Cell(val x: Int, val y: Int, val z: Int)

    /**
     * The blocks to put down to walk from standing on ([fromX], [fromY], [fromZ]) to standing on
     * ([toX], [toY], [toZ]) (the blocks stood on, not the feet): a line in which every block shares
     * a side with the one before, so that there is always something underfoot, going up or down a
     * block at a time where the two ends are not level (up at once, since a climb at the far end
     * would be into the side of what is being built to; down only once the far end is near).
     * The first and last blocks, which are there already, are not in it.
     */
    fun bridge(fromX: Int, fromY: Int, fromZ: Int, toX: Int, toY: Int, toZ: Int): List<Cell> {
        val cells = ArrayList<Cell>()
        var x = fromX; var z = fromZ; var y = fromY
        val dx = toX - fromX; val dz = toZ - fromZ
        val steps = kotlin.math.abs(dx) + kotlin.math.abs(dz)
        var moved = 0
        // Along whichever of x and z is further behind where the straight line would have it.
        var doneX = 0; var doneZ = 0
        while (x != toX || z != toZ) {
            val alongX = if (dx == 0) Double.MAX_VALUE else (doneX + 1).toDouble() / kotlin.math.abs(dx)
            val alongZ = if (dz == 0) Double.MAX_VALUE else (doneZ + 1).toDouble() / kotlin.math.abs(dz)
            if (alongX <= alongZ) { x += Integer.signum(dx); doneX++ } else { z += Integer.signum(dz); doneZ++ }
            moved++
            val left = steps - moved
            if (y < toY) y++ else if (y > toY && left < y - toY) y--
            if (x != toX || z != toZ) cells += Cell(x, y, z)
        }
        return cells
    }
}
