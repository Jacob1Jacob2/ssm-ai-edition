package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.services.OtherMode
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.entity.Player

/**
 * The rules one of the other modes (Domination, Skywars, Survival Games) adds to a match: where
 * its fighters start and come back, what a death costs, what its sidebar says, what there is for
 * a bot to do besides fighting. The match itself is still a [BrawlMinigame] of the normal game,
 * and asks this wherever the mode has a say.
 */
interface ModeGame {
    val mode: OtherMode

    /** The world is loaded and the fighters are known, before anybody is sent into it. */
    fun setup() {}

    /** The countdown is over. */
    fun begin() {}

    fun teardown() {}

    /** Where [player] starts the match ([respawn] false) or comes back into it, or null to leave that to the normal game. */
    fun spawnFor(player: Player, respawn: Boolean): Location? = null

    /** A death of [player] right now does not cost them a life. */
    fun keepsLife(player: Player): Boolean = false

    /** Seconds between a death and coming back, or null for the normal game's. */
    val respawnSeconds: Int? get() = null

    /** Water is somewhere to wade and swim, not the end of a life as it is in an arena. */
    val waterIsSafe: Boolean get() = true

    /**
     * The lines of the sidebar as [viewer] sees it (their own kills are on it), or null for the
     * normal one. A mode's sidebar is all its own: the settings lines are not over it (the user's
     * picture and video of 2026-12-01 have none).
     */
    fun sidebar(viewer: Player?): List<Component>? = null

    /** What the sidebar is headed, in capitals, or null for the game's own name. */
    val sidebarTitle: String? get() = null

    /** Which of the [free] pickup places (indexes into [places]) the next item should lie at, or null for any. */
    fun itemPlace(places: List<Location>, free: List<Int>): Int? = null

    /** Somewhere this bot should be for the mode's sake, with nobody to fight where it stands; null when there is nothing of the kind. */
    fun botGoal(bot: Player): BotGoal? = null

    /**
     * Nobody can hurt anybody right now (the grace period Survival Games starts with): a bot with
     * nowhere the mode wants it leaves whoever is next to it alone instead of swinging at them.
     */
    fun noFighting(bot: Player): Boolean = false

    /** May [player] break this block? (Skywars: yes, as in any Skywars.) What it gives them is the mode's own affair. */
    fun mayBreak(player: Player, block: org.bukkit.block.Block): Boolean = false

    /** A block of the map that is the mode's own and that nothing blows out or builds over (a Domination platform). */
    fun keeps(block: org.bukkit.block.Block): Boolean = false

    /** May [player] put a block here? */
    fun mayPlace(player: Player, block: org.bukkit.block.Block): Boolean = false

    /** [player] has picked another kit while the match is on. True when the mode saw to it. */
    fun kitPicked(player: Player): Boolean = false

    /** A bot found no way to the goal it was given: something else for it, for a while. */
    fun botCannotReach(bot: Player, goal: BotGoal) {}

    /** The lines the opening of the match says about the mode, under "Game -". */
    fun intro(): List<String> = emptyList()

    /** What the match is called at its opening. */
    val title: String get() = mode.label

    /** What it is won by, in a line. */
    val objective: String

    companion object {
        fun of(game: BrawlMinigame): ModeGame? = when (game.settings.mode) {
            OtherMode.DOMINATION -> DominationGame(game)
            OtherMode.SKYWARS, OtherMode.SURVIVAL_GAMES -> ChestGame(game, game.settings.mode!!)
            null -> null
        }
    }
}

/**
 * A place a mode wants a bot to go and stay: within [radius] of [at] counts as there. [key] says
 * which (a beacon's letter). [urgent] is one it goes to past anybody, a fight at hand included
 * (running clear of the middle as Survival Games starts); [peaceful] is one it goes to past
 * anybody who is leaving it alone (the first minute there, when everybody is after chests).
 */
data class BotGoal(val at: Location, val radius: Double, val key: String, val urgent: Boolean = false, val peaceful: Boolean = false)
