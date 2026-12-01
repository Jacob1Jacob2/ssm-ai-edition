package dev.betrix.superSmashMobsBrawl.utils

/** The numbers of classic Super Smash Mobs hunger. A hunger bar is two points; a full bar is twenty. */
object HungerRules {
    /** Seconds for one point (half a bar) to go. */
    const val DRAIN_SECONDS = 6.25
    /** Seconds between hits of starvation on an empty bar. */
    const val STARVE_SECONDS = 1.0
    /**
     * The game client ends a sprint at this many points or fewer, unless the player may fly (which
     * here means: has the double jump in hand).
     */
    const val SPRINT_FLOOR = 6
    /** Damage dealt to another player for one point back. */
    const val DAMAGE_PER_POINT = 2.0
    /** Points at or under which a bot counts as hungry enough to stop being careful (three bars: sprinting stops here too). */
    const val HUNGRY = 6

    /**
     * The points a player's own game is told its bar holds, which is not always what it holds.
     * In the normal game being hungry stops nobody running, so while the double jump is out of
     * the player's hand ([jumpInHand] false) a bar of [SPRINT_FLOOR] or fewer is shown as one
     * point more than that (see HungerPassive.keepSprint). A [grounded] mode, Skywars or Survival
     * Games, has no double jump to do that for, and the bar there read three and a half bars all
     * the way down to starving. Asked whether to show the real bar there, the user (2026-12-01):
     * "Yes, show it". So there it is what it is, and running stops at three bars as in Minecraft.
     */
    fun shown(points: Int, jumpInHand: Boolean, grounded: Boolean): Int =
        if (!grounded && points <= SPRINT_FLOOR && !jumpInHand) SPRINT_FLOOR + 1 else points

    /**
     * May a fighter run with [points] on its bar? What a player's own game decides for a player,
     * said here for a bot, which has no game of its own to stop it: where the bar is shown as it
     * is ([grounded]) a bot at three bars walks like anybody else. [mayFly] is the game's own way
     * out (a Chicken with a flap left).
     */
    fun runs(points: Int, mayFly: Boolean, grounded: Boolean): Boolean = !grounded || mayFly || points > SPRINT_FLOOR

    /** Points one hit of [damage] gives back: one for every [perPoint] damage, and never less than one. */
    fun restored(damage: Double, perPoint: Double = DAMAGE_PER_POINT): Int =
        if (damage <= 0.0 || perPoint <= 0.0) 0 else maxOf(1, (damage / perPoint).toInt())

    /** How long a bar of [points] lasts with nobody hit, in seconds. */
    fun secondsUntilEmpty(points: Int, drainSeconds: Double = DRAIN_SECONDS): Double = points.coerceAtLeast(0) * drainSeconds
}
