package dev.betrix.superSmashMobsBrawl.bots

import java.util.UUID
import org.bukkit.Bukkit

/**
 * Steps of a route that a bot found it could not take, kept for every bot of the same match.
 *
 * A bot that pushes at the next block of its way for two seconds and gets nowhere gives that
 * step up and plans round it ([BotBrain]'s blocked steps). That is its own knowledge and lasts ten
 * seconds. On the maps of the other modes, which are houses and stairs and shelves from end to end
 * and have twenty bots on them, the same step was then tried by the next bot, and by the first
 * again a little later. Here a step one bot gave up is not planned over by any of them for a
 * while: from the block it was standing on to the block it could not get onto, and no more than
 * that (the block may be easy to get onto from its other side).
 */
object SharedBlocks {
    /** Ticks a step given up by one bot is left alone by all of them. */
    const val TICKS = 2400

    private val worlds = HashMap<UUID, HashMap<Pair<RouteNode, RouteNode>, Int>>()

    fun of(world: UUID): Map<Pair<RouteNode, RouteNode>, Int> = worlds[world] ?: emptyMap()

    fun blocked(steps: Map<Pair<RouteNode, RouteNode>, Int>, from: RouteNode, to: RouteNode, tick: Int): Boolean =
        (steps[from to to] ?: return false) > tick

    fun add(world: UUID, from: RouteNode, to: RouteNode, tick: Int) {
        // (A match's world is gone when the match is: what was known of it goes too.)
        if (worlds.size > 8) worlds.keys.removeIf { Bukkit.getWorld(it) == null }
        val steps = worlds.getOrPut(world) { HashMap() }
        if (steps.size > 4000) steps.values.removeIf { it <= tick }
        steps[from to to] = tick + TICKS
    }

    /** For the log: how many steps are being left alone in this world right now. */
    fun count(world: UUID, tick: Int): Int = worlds[world]?.count { it.value > tick } ?: 0
}
