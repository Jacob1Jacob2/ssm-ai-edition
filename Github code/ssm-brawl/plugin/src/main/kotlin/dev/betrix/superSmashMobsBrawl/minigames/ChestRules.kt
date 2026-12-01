package dev.betrix.superSmashMobsBrawl.minigames

import kotlin.math.roundToInt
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
    /** No chest holds more of the arena's items than this. */
    const val MOST_IN_A_CHEST = 3

    /**
     * The arena's items a chest holds on average, for the item interval picked in Game Settings
     * ([seconds], or less than 0 for Random, which is one of the four drawn for the match).
     * None at all with items off.
     */
    fun itemsAChest(items: Boolean, seconds: Int, random: Random = Random.Default): Double {
        if (!items) return 0.0
        val picked = if (seconds < 0) listOf(3, 12, 30, 120).random(random) else seconds
        return when {
            picked <= 3 -> 2.0
            picked <= 12 -> 1.25
            picked <= 30 -> 0.75
            else -> 0.4
        }
    }

    /**
     * How many of [total] items go into each of [chests] chests: dealt out one at a time to a chest
     * picked by chance that is not full yet, so the map's total is what the setting says and where
     * they are is different every match. More than the chests can hold is left out.
     */
    fun spread(chests: Int, total: Int, random: Random = Random.Default): IntArray {
        val counts = IntArray(chests)
        if (chests == 0) return counts
        repeat(total.coerceAtMost(chests * MOST_IN_A_CHEST)) {
            val open = (0 until chests).filter { counts[it] < MOST_IN_A_CHEST }
            counts[open.random(random)]++
        }
        return counts
    }

    fun total(chests: Int, aChest: Double): Int = (chests * aChest).roundToInt()

    // ------------------------------------------------------------------ Skywars

    /** Blocks in the chest nearest each island a fighter starts on: enough to build to the next island and on. */
    const val ISLAND_BLOCKS = 32
    /** Blocks in a stack in any other chest that has them, and how often one has. */
    const val BLOCK_STACK = 16
    const val BLOCK_CHANCE = 0.6
    /** How often a chest away from the starting islands holds an ender pearl. */
    const val PEARL_CHANCE = 0.2

    /** Blocks a bot wants in hand before it sets out across the void: the gap ahead and a few to spare. */
    fun blocksFor(gap: Int): Int = gap + 3

    // ------------------------------------------------------------------ Survival Games

    /**
     * Seconds into a match of Survival Games before the world border starts to close. (Two and a
     * half minutes at first, with matches of bots over in three; the user, 2026-11-30: "yes
     * survival games should be longer". A match nobody ends is now over in twelve minutes.)
     */
    const val BORDER_HOLDS = 300
    /** Seconds it then takes to close to [BORDER_END] blocks across. */
    const val BORDER_CLOSES = 420
    const val BORDER_END = 50.0
    /** The share of a fighter's health the far side of the border takes every second. */
    const val BORDER_HURTS = 0.12

    /** Skywars: the same, later and quicker. It is only there so that a match nobody is ending ends: by then most are over. */
    const val SKY_BORDER_HOLDS = 300
    const val SKY_BORDER_CLOSES = 150
    const val SKY_BORDER_END = 44.0
    /** With two left the border of Skywars starts in at once, though not in the first minute of a match. */
    const val DUEL_AFTER = 60

    /** When the border of a match of Skywars starts to close: after [SKY_BORDER_HOLDS], or from the second only two were left ([duelFrom], below zero for not yet) if that came first. */
    fun skyHolds(duelFrom: Int): Int = if (duelFrom < 0) SKY_BORDER_HOLDS else minOf(duelFrom, SKY_BORDER_HOLDS)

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
