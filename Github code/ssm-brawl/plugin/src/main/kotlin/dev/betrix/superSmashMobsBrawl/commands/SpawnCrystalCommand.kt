package dev.betrix.superSmashMobsBrawl.commands

import dev.betrix.superSmashMobsBrawl.smash.SmashService
import dev.betrix.superSmashMobsBrawl.smash.SmashTier
import dev.rollczi.litecommands.annotations.argument.Arg
import dev.rollczi.litecommands.annotations.command.Command
import dev.rollczi.litecommands.annotations.context.Context
import dev.rollczi.litecommands.annotations.execute.Execute
import org.bukkit.entity.Player

@Command(name = "spawn")
class SpawnCrystalCommand {
    private fun tier(name: String) = when (name.lowercase()) {
        "blue", "light" -> SmashTier.LIGHT
        "green", "regular" -> SmashTier.REGULAR
        "yellow", "super" -> SmashTier.SUPER
        "red", "ultra" -> SmashTier.ULTRA
        else -> null
    }
    @Execute(name = "crystal")
    fun spawn(@Context player: Player, @Arg("crystal-color") color: String) = run(player, color, false)

    @Execute(name = "crystal")
    fun item(@Context player: Player, @Arg("crystal-color") color: String, @Arg("crystal-mode") mode: String) {
        if (!mode.equals("item", true)) { usage(player); return }
        run(player, color, true)
    }
    // "/spawn item" by itself: the menu of every item, a click spawns one, and its last button goes on
    // to the chest items (the user, 2026-12-01: "when you do /spawn item it should take a menu like that
    // for the normal items instead of doing stuff like /spawn item rocket launcher").
    @Execute(name = "item")
    fun itemMenu(@Context player: Player) {
        if (!player.isOp) { player.sendMessage("Only operators can spawn items."); return }
        dev.betrix.superSmashMobsBrawl.items.ItemMenus.spawner(player, more = true)
    }
    @Execute(name = "item")
    fun arenaItem(@Context player: Player, @dev.rollczi.litecommands.annotations.join.Join("arena-item") name: String) {
        if (!player.isOp) { player.sendMessage("Only operators can spawn items."); return }
        // "/spawn item gamemodes": the list of what the chests of SSM Skywars and SSM Survival Games
        // hold, and a click there takes one (the user, 2026-12-01: "Add a new command when you do
        // /spawn item gamemodes and then youll see the list of the new items from the gamemode").
        if (name.trim().equals(GAMEMODES, true)) { dev.betrix.superSmashMobsBrawl.items.ItemMenus.chestItems(player, spawn = true); return }
        val kind = dev.betrix.superSmashMobsBrawl.items.ArenaItem.parse(name)
        if (kind == null) { player.sendMessage("Use /spawn item for the menu of items, or /spawn item $GAMEMODES for the chest items. By name: " + dev.betrix.superSmashMobsBrawl.items.ArenaItem.entries.joinToString { it.id }); return }
        player.sendMessage(dev.betrix.superSmashMobsBrawl.items.ItemService.spawnInFront(player, kind))
    }
    companion object {
        /** What is typed after "/spawn item" for the chest items of the other gamemodes. */
        const val GAMEMODES = "gamemodes"
    }
    private fun usage(player: Player) = player.sendMessage("Use /spawn crystal <blue|green|yellow|red> [item]")
    private fun run(player: Player, color: String, item: Boolean) {
        if (!player.isOp) { player.sendMessage("Only operators can spawn Smash Crystals."); return }
        val rarity = tier(color) ?: run { usage(player); return }
        val result=if (item) {
            if (SmashService.giveTestStar(player, rarity)) "You received ${rarity.title}. Right-click it during a match to activate it."
            else "Your inventory is full. Make room for the Smash Crystal first."
        } else SmashService.spawnCrystal(player, rarity)
        if(result.isNotBlank())player.sendMessage(result)
    }
}
