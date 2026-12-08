package dev.betrix.superSmashMobsBrawl.minigames

import kotlin.math.hypot
import kotlin.math.max

/**
 * The numbers and the arithmetic of SSM Domination, apart from the game itself so that they can
 * be tried without a server.
 *
 * Two teams of ten have [TEAM_HEALTH] each. A beacon belongs to whoever has turned every block of
 * its platform their colour, and every beacon a team holds takes [DRAIN_PER_BEACON] health a second
 * off the other team. A team at nothing no longer comes back from its deaths.
 */
object DominationRules {
    const val TEAM_HEALTH = 20_000.0

    /**
     * Health a second one held beacon takes off the other team: three held empty a team in about
     * six minutes, all five in under four. (It was 6 until the user, 2026-12-01: "Make the health
     * drain 2x faster because the game is too long", and 12 until 2026-12-08: "i also found
     * domination games to last too long make them 30% shorter by increasing the health drain
     * rate". That is 1.55 times as fast, not 1/0.7 = 1.43: a match is not all drain. Nothing
     * drains until the first beacon is taken, less is held early on than later, and once a team is
     * at nothing its last fighters have still to be killed, most of a minute that no drain
     * shortens. Measured, three matches of twenty bots each way: 14.0 minutes at 12 (the user's
     * own match of 2026-12-06 was 14.0 too); the same three worked through again at 1.55 times,
     * 9.8.)
     */
    const val DRAIN_PER_BEACON = 18.6

    /** What it was until 2026-12-08, for a test to measure against ("bots polish domdrain old"). */
    const val DRAIN_BEFORE = 12.0

    /** Seconds one fighter alone takes to turn a platform their colour, a neutral one or the other side's. */
    const val CAPTURE_SECONDS = 8.0

    /** Blocks a second a platform nobody stands on goes back by: to its owner's colour, or to white if it has none. */
    const val SETTLE_RATE = 1.0

    /** Seconds from a death to being back at the base. */
    const val RESPAWN_SECONDS = 6

    /** How much faster [count] fighters of one side turn a platform than one alone: half as fast again for two, twice for three or more. */
    fun speed(count: Int): Double = when { count <= 0 -> 0.0; count == 1 -> 1.0; count == 2 -> 1.5; else -> 2.0 }

    /**
     * One beacon's platform: [cells] is the colour of each of its blocks, in the order they are
     * turned. That is two layers and no more (the user, 2026-12-01: "its supposed to be layer of
     * wool and then glass but its counting a 3rd layer of blocks so it takes longer"): the first
     * [wool] cells are the wool floor, the rest the glass over it, the block over the beacon last,
     * so the beam is the last thing to take a colour.
     *
     * Standing on it alone, a side turns the blocks its own colour one by one in that order,
     * whatever colour they were: the wool, then the glass. (Until that day the other side's blocks
     * went white first and were turned a second time, which was the same two layers gone over
     * twice.) It is the other side's until the last of their wool is gone, and this side's from the
     * moment every block is theirs. With both sides on it nothing moves.
     */
    class Point(val size: Int, val wool: Int = size) {
        val cells = arrayOfNulls<TeamSide>(size)
        var owner: TeamSide? = null
            private set
        /** Both sides were standing on it at the last step. */
        var contested = false
            private set
        /** The side that was turning it at the last step, if one was. */
        var taking: TeamSide? = null
            private set
        private var carry = 0.0

        fun held(side: TeamSide): Int = cells.count { it == side }

        /** How much of it is [side]'s colour, 0 to 1. */
        fun share(side: TeamSide): Double = if (size == 0) 0.0 else held(side).toDouble() / size

        /**
         * [seconds] go by with [blueOn] and [redOn] fighters standing on it. Returns the blocks
         * that changed colour (indexes into [cells]), in the order they did.
         */
        fun step(blueOn: Int, redOn: Int, seconds: Double): List<Int> {
            contested = blueOn > 0 && redOn > 0
            taking = null
            if (contested) return emptyList()
            val side = if (blueOn > 0) TeamSide.BLUE else if (redOn > 0) TeamSide.RED else null
            // (Nothing for its owner to do on a platform that is all theirs, and nothing to settle on a white one.)
            if (side != null && cells.all { it == side }) { carry = 0.0; return emptyList() }
            if (side == null && (owner?.let { o -> cells.all { it == o } } ?: cells.all { it == null })) { carry = 0.0; return emptyList() }
            if (side != null && side != owner) taking = side
            carry += seconds * if (side != null) size / CAPTURE_SECONDS * speed(max(blueOn, redOn)) else SETTLE_RATE
            val changed = ArrayList<Int>()
            while (carry >= 1.0) {
                carry -= 1.0
                val i = if (side != null) advance(side) else settle()
                if (i < 0) { carry = 0.0; break }
                changed += i
            }
            return changed
        }

        private fun advance(side: TeamSide): Int {
            val next = cells.indexOfFirst { it != side }
            if (next < 0) return -1
            cells[next] = side
            if (owner == side.other && (0 until wool.coerceAtMost(size)).none { cells[it] == side.other }) owner = null
            if (cells.all { it == side }) owner = side
            return next
        }

        /** Nobody on it: the last block turned goes back first, to its owner's colour or to white. */
        private fun settle(): Int {
            val o = owner
            return cells.indexOfLast { it != o }.also { if (it >= 0) cells[it] = o }
        }
    }

    /**
     * The bar across the top of the screen of somebody standing on a point: what it says, how full
     * it is (0 to 1) and whose colour it has (nobody's: white).
     */
    data class Progress(val text: String, val share: Float, val side: TeamSide?)

    /**
     * What those standing on [point] (called [name]) are shown, with [blueOn] and [redOn] of them
     * there, or null for nothing: a point that is all theirs has nothing to show. The bar fills as
     * the blocks turn, so full is the moment it is taken. The side that holds it and is turning
     * its own blocks back is "securing" it; with both sides there it is "contested" and stands
     * still at what the side ahead has.
     */
    fun progress(point: Point, name: String, blueOn: Int, redOn: Int): Progress? {
        if (blueOn <= 0 && redOn <= 0) return null
        if (blueOn > 0 && redOn > 0) {
            val ahead = if (point.held(TeamSide.RED) > point.held(TeamSide.BLUE)) TeamSide.RED else TeamSide.BLUE
            return Progress("$name is contested", point.share(ahead).toFloat(), null)
        }
        val side = if (blueOn > 0) TeamSide.BLUE else TeamSide.RED
        if (point.held(side) == point.size) return null
        return Progress((if (point.owner == side) "Securing " else "Capturing ") + name, point.share(side).toFloat().coerceIn(0f, 1f), side)
    }

    /** What [beacons] beacons held take off the other team in [seconds]. */
    fun drain(beacons: Int, seconds: Double): Double = DRAIN_PER_BEACON * beacons * seconds

    /**
     * How much more often an item turns up at a team's base the further that team is behind: even
     * when the two are level, and five to one when it has nothing left and the other team everything.
     */
    fun itemWeight(own: Double, other: Double): Double = 1.0 + 4.0 * (max(0.0, other - own) / TEAM_HEALTH).coerceAtMost(1.0)

    /** The chance, 0 to 1, that the next item is for the base of a team with [own] health against [other]. */
    fun itemChance(own: Double, other: Double): Double = itemWeight(own, other).let { it / (it + itemWeight(other, own)) }

    // ------------------------------------------------------------------ what a team's bots do

    /** A fighter of the side being planned for: where it is, and the beacon it was last sent to. */
    data class Mover(val id: Any, val x: Double, val z: Double, val job: Int? = null, val bot: Boolean = true)

    /** A beacon as the side being planned for sees it. */
    data class Spot(val x: Double, val z: Double, val owner: TeamSide?, val foesNear: Int)

    /** How many of the side a beacon is worth sending: two to take one, more where it is defended, nobody to one that is theirs and quiet. */
    fun wanted(spot: Spot, side: TeamSide): Int = when {
        spot.owner == side -> if (spot.foesNear > 0) spot.foesNear + 1 else 0
        spot.owner == null -> 2 + spot.foesNear.coerceAtMost(2)
        else -> 3 + spot.foesNear.coerceAtMost(2)
    }

    /**
     * Which beacon each bot of [side] goes to. Beacons that are not theirs get two or three each,
     * the nearest fighters first; a beacon of theirs gets somebody back when the other side turns up
     * at it; whoever is left over goes along with the others rather than stand about. A fighter on
     * its way somewhere stays on it unless another beacon is a good deal better (no running back
     * and forth between two). A player counts towards a beacon they are near, and is sent nowhere.
     */
    fun assign(movers: List<Mover>, spots: List<Spot>, side: TeamSide): Map<Any, Int> {
        if (spots.isEmpty()) return emptyMap()
        val want = spots.map { wanted(it, side) }
        val sent = IntArray(spots.size)
        fun far(m: Mover, i: Int) = hypot(spots[i].x - m.x, spots[i].z - m.z)
        // A player is where they are: the beacon they are standing at has them already.
        for (m in movers.filter { !it.bot }) spots.indices.minByOrNull { far(m, it) }?.takeIf { far(m, it) < 12.0 }?.let { sent[it]++ }
        val jobs = HashMap<Any, Int>()
        val waiting = movers.filter { it.bot }.toMutableList()
        while (waiting.isNotEmpty()) {
            // The fighter and beacon that are the best match of all that are left, so the nearest get the nearest.
            var best: Mover? = null
            var bestSpot = -1
            var bestCost = Double.MAX_VALUE
            for (m in waiting) for (i in spots.indices) {
                val over = sent[i] - want[i] + 1
                // (A beacon nobody is wanted at is the last place to go: only once the others have more than enough.)
                val cost = far(m, i) + (if (over > 0) CROWD * over else 0.0) + (if (want[i] == 0) IDLE else 0.0) - (if (m.job == i) STICK else 0.0)
                if (cost < bestCost) { bestCost = cost; best = m; bestSpot = i }
            }
            val mover = best ?: break
            jobs[mover.id] = bestSpot
            sent[bestSpot]++
            waiting.remove(mover)
        }
        return jobs
    }

    /** Blocks of walking one fighter too many at a beacon is worth. */
    private const val CROWD = 40.0
    /** ... and what standing at a beacon that is theirs and quiet is worth, on top of that. */
    private const val IDLE = 120.0
    /** Blocks of walking a fighter would rather not turn round for. */
    private const val STICK = 12.0

    /** "20,000": a team's health as the sidebar has it. */
    fun healthText(health: Double): String = "%,d".format(java.util.Locale.US, kotlin.math.ceil(health.coerceAtLeast(0.0)).toInt())
}
