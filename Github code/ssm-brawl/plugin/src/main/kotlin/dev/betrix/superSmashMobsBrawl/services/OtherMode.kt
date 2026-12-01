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
    SKYWARS("sw", "Skywars", 12, Material.FEATHER, listOf("Islands, chests and blocks", "One life, no double jump")),
    /** Twenty-four round the middle of a big map, chests all over it. One life. */
    SURVIVAL_GAMES("sg", "Survival Games", 24, Material.DIAMOND_SWORD, listOf("A big map, chests all over it", "One life, no double jump"));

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

    /** No double jump here, and a Chicken gets two flaps (the user, 2026-11-30: "double jumping would break the gamemode"). */
    val grounded: Boolean get() = this != DOMINATION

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
    val toolNotes: List<String> get() = if (weakened) listOf("2x cooldown, XP bar fills 2x slower", "-10% damage, -20% knockback") else emptyList()

    /** What an ability tool's name ends in here, in gold; nothing in Domination. */
    val toolTag: String? get() = when (this) { SKYWARS -> "[Skywars]"; SURVIVAL_GAMES -> "[Survival Games]"; DOMINATION -> null }

    companion object {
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
