package dev.betrix.superSmashMobsBrawl.commands

import dev.betrix.superSmashMobsBrawl.services.MiscSettings
import dev.rollczi.litecommands.annotations.command.Command
import dev.rollczi.litecommands.annotations.context.Context
import dev.rollczi.litecommands.annotations.execute.Execute
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * /settings opens a player's own settings (Auto L, bot rage quits, the resource pack, bot chat).
 * They were the Misc Settings button of Game Settings until the user asked for that menu to be
 * hidden there and reached by a command instead (2026-12-01); every join says so in chat.
 */
@Command(name = "settings")
class SettingsCommand {
    @Execute
    fun open(@Context sender: CommandSender) {
        if (sender is Player) MiscSettings.openMenu(sender) else sender.sendMessage("Only players have settings.")
    }
}
