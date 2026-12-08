package dev.betrix.superSmashMobsBrawl.services

import org.bukkit.Material

/**
 * The other games Super Smash Mobs is played as, picked in Other Gamemodes ([OtherGamemodes]):
 * the kits, items and settings of the normal game on another minigame's maps and rules. Each has
 * a size of its own ([players], a full match), and the number of players picked in Game Settings
 * says how much of it is played ([playersFor]).
 *
 * [id] is what a map says it is for (the `mode:` line of its "map info.txt") and what its folder
 * under worlds/ begins with.
 */
enum class OtherMode(val id: String, val label: String, val players: Int, val icon: Material, val about: List<String>) {
    /** Two teams of ten, beacons to capture, and a team's health to drain with them ([dev.betrix.superSmashMobsBrawl.minigames.DominationGame]). */
    DOMINATION("dom", "SSM Domination", 20, Material.BEACON, listOf("Two teams: capture the beacons", "to drain the other team")),
    /** Twelve islands over the void, chests, blocks to bridge with. One life. */
    SKYWARS("sw", "SSM Skywars", 12, Material.FEATHER, listOf("Islands, chests and blocks", "One life, weaker double jump")),
    /** Twenty-four round the middle of a big map, chests all over it. One life. */
    SURVIVAL_GAMES("sg", "SSM Survival Games", 24, Material.DIAMOND_SWORD, listOf("A big map, chests all over it", "One life, weaker double jump"));

    /**
     * How many play a match of this for the number of players picked in Game Settings. These
     * modes are bigger than the sixteen that menu goes up to, so what is picked there is a share
     * of the mode's own size (the user, 2026-11-30, changing their mind about fixed numbers): 16 is
     * everybody, 8 three quarters, 4 half, 2 a quarter. Domination is two teams of the same size.
     */
    fun playersFor(picked: Int): Int {
        val wanted = Math.round(players * share(picked)).toInt()
        return (if (alwaysTeams) wanted + wanted % 2 else wanted).coerceIn(2, players)
    }

    /** One life and no more, whatever Select Lives says (the user, 2026-11-30: "Always one life"). */
    val oneLife: Boolean get() = this != DOMINATION

    /** Always two teams. (The other two are whatever mode Game Settings has: everybody for themselves unless teams were picked.) */
    val alwaysTeams: Boolean get() = this == DOMINATION

    /**
     * How strong an air jump is here: the push every kit's double jump, leap or pounce gives, and
     * each of a Chicken's flaps. Skywars and Survival Games had none at first (the user, 2026-11-30:
     * "double jumping would break the gamemode"), and have a weaker one since 2026-12-06 ("you
     * should be able to double jump but it should be less than normal same with the chicken flaps
     * and the amount of flaps will go back to normal"). "Less than normal" came with no number:
     * three quarters of the push is mine, which is a little over half as high and as far.
     */
    val jumpScale: Double get() = if (weakened) WEAK_JUMP else 1.0

    /**
     * The hunger bar is the real one here, so a player under three bars cannot run (the user,
     * 2026-12-01: "Yes, show it"). In the normal game and Domination the bar is kept just over
     * that. (A player's own game lets them run at any hunger while the double jump is in hand:
     * with the jump back in these modes, that is most of the time on the ground.)
     */
    val realHunger: Boolean get() = this != DOMINATION

    /**
     * Skywars and Survival Games play every kit weaker than the normal game does (the user,
     * 2026-12-01: "Cooldowns for sky wars and survival games should be 2x longer and deal 10% less
     * damage 20% less knockback ... XP bars take 2x longer to charge up"). It is the mode that is
     * weaker, not the kit: nothing of a kit's own numbers is changed, and the normal game and
     * Domination are as they were. The gold tool says so in its tooltip ([toolNotes]).
     */
    val weakened: Boolean get() = this != DOMINATION
    val cooldownScale: Double get() = if (weakened) 2.0 else 1.0
    val damageScale: Double get() = if (weakened) 0.9 else 1.0
    val knockbackScale: Double get() = if (weakened) 0.8 else 1.0
    /** How fast an XP bar that fills by itself (or by holding something) fills: half as fast. Not the bars that count something. */
    val chargeScale: Double get() = if (weakened) 0.5 else 1.0

    /** The lines an ability tool's tooltip ends in here: what the mode does to the kit. */
    val toolNotes: List<String> get() = if (weakened) listOf(SLOW_NOTE) + clockNotes else emptyList()

    /** The same on the tool of somebody carrying a Recharge Clock, which undoes the first of them: what is still so. */
    val clockNotes: List<String> get() = if (weakened) listOf("-10% damage, -20% knockback") else emptyList()

    /** What an ability tool's name ends in here, in gold; nothing in Domination. */
    val toolTag: String? get() = if (weakened) "[$label]" else null

    companion object {
        /** The push of an air jump in Skywars and Survival Games, as a share of the normal game's. */
        const val WEAK_JUMP = 0.75
        private const val SLOW_NOTE = "2x cooldown, XP bar fills 2x slower"

        fun of(id: String?): OtherMode? = entries.find { it.id.equals(id, ignoreCase = true) }

        /**
         * The share of a mode that the number of players picked in Game Settings stands for: a
         * quarter more each time the number doubles, from a quarter at 2 (and at "Just You") to
         * all of it at 16.
         */
        fun share(picked: Int): Double = (kotlin.math.ln(picked.coerceIn(2, 16).toDouble()) / kotlin.math.ln(2.0)) / 4.0

        /** The same as a whole percentage, for a menu to say: 25, 50, 75 or 100. */
        fun percent(picked: Int): Int = Math.round(share(picked) * 100).toInt()
    }
}
