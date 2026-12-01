package dev.betrix.superSmashMobsBrawl.services

import org.bukkit.Material

/**
 * The other games Super Smash Mobs is played as, picked in Other Gamemodes ([OtherGamemodes]):
 * the kits, items and settings of the normal game on another minigame's maps and rules. Each has
 * a number of players of its own, whatever Game Settings says.
 *
 * [id] is what a map says it is for (the `mode:` line of its "map info.txt") and what its folder
 * under worlds/ begins with.
 */
enum class OtherMode(val id: String, val label: String, val players: Int, val icon: Material, val about: List<String>) {
    /** Two teams of ten, beacons to capture, and a team's health to drain with them ([dev.betrix.superSmashMobsBrawl.minigames.DominationGame]). */
    DOMINATION("dom", "SSM Domination", 20, Material.BEACON, listOf("10v10: capture the beacons", "to drain the other team")),
    /** Twelve islands over the void, chests, blocks to bridge with. One life. */
    SKYWARS("sw", "Skywars", 12, Material.FEATHER, listOf("12 islands, loot the chests", "One life, no double jump")),
    /** Twenty-four round the middle of a big map, chests all over it. One life. */
    SURVIVAL_GAMES("sg", "Survival Games", 24, Material.DIAMOND_SWORD, listOf("24 players, loot the chests", "One life, no double jump"));

    /** One life and no more, whatever Select Lives says (the user, 2026-11-30: "Always one life"). */
    val oneLife: Boolean get() = this != DOMINATION

    /** Always two teams. (The other two are whatever mode Game Settings has: everybody for themselves unless teams were picked.) */
    val alwaysTeams: Boolean get() = this == DOMINATION

    /** No double jump here, and a Chicken gets two flaps (the user, 2026-11-30: "double jumping would break the gamemode"). */
    val grounded: Boolean get() = this != DOMINATION

    /** What an ability tool's name ends in here, in gold; nothing in Domination. */
    val toolTag: String? get() = when (this) { SKYWARS -> "[Skywars]"; SURVIVAL_GAMES -> "[Survival Games]"; DOMINATION -> null }

    companion object {
        fun of(id: String?): OtherMode? = entries.find { it.id.equals(id, ignoreCase = true) }
    }
}
