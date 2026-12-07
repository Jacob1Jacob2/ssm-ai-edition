package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.bots.BotManager
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

/**
 * Something to do after dying in a mode with one life (Skywars, Survival Games; the user,
 * 2026-12-06): whoever is out watches the rest of the match through the eyes of those still in
 * it. A left-click follows the next living player, sneaking lets go of them (that is the game's
 * own), and the bar over the hotbar says who is being watched and how many are left.
 *
 * It is the "spectator compass" of other servers without the compass: somebody who is out is in
 * the game's own spectator mode here, as they always were, which is what keeps them from being
 * seen, hit or walked into by anybody, and that mode shows no hotbar to hold a compass in. What it
 * does have is the click. In this version of the game a spectator's left-click at nothing is sent
 * to the server as a packet of its own ([ServerboundSpectatorActionPacket] with no entity in it;
 * the server does nothing with it and raises no event), and a click at somebody follows them
 * without anything done here. [SpectatorClicks] listens for the first kind.
 */
class Watching(private val plugin: Plugin, private val game: BrawlMinigame, private val alive: () -> List<Player>,
               private val log: (String) -> Unit) {
    /** Who is out and has been told how this works. */
    private val out = HashSet<UUID>()

    private fun watches(player: Player) = player.uniqueId in out && player.isOnline && player.gameMode == GameMode.SPECTATOR &&
        game.getState() == MinigameState.IN_PROGRESS && game.allPlayers().any { it.uniqueId == player.uniqueId }

    /** Whom [player] is following now, if anybody. */
    fun followed(player: Player): Player? = (player.spectatorTarget as? Player)?.takeIf { player.uniqueId in out }

    /** [player] is out of the match (a person, or the bot that stands in for one in a test). */
    fun begin(player: Player) {
        if (player.gameMode != GameMode.SPECTATOR || !out.add(player.uniqueId)) return
        player.sendMessage(Component.text("Game> ", NamedTextColor.BLUE).append(Component.text("Left-click to watch the next player, sneak to fly free.", NamedTextColor.WHITE)))
        SpectatorClicks.listen(player, plugin) { clicked -> click(clicked) }
        bar(player)
    }

    /** Is [player] out of this match and watching it? */
    fun isOut(player: Player) = watches(player)

    /** A click at nothing: on to the next of those still in it, in the order of their names. */
    fun click(player: Player) {
        if (!watches(player)) return
        val living = alive().filter { it != player }.sortedBy { BotManager.displayNameOf(it).lowercase() }
        if (living.isEmpty()) return
        val now = player.spectatorTarget as? Player
        val next = living[(living.indexOf(now) + 1) % living.size]
        follow(player, next)
    }

    private fun follow(player: Player, target: Player) {
        if (target.world != player.world) return
        // Somebody the watcher's game has not been shown yet (too far off) cannot be looked through:
        // the watcher is put behind them first, and takes their view once they are there.
        if (player in target.trackedBy || BotManager.isBot(player)) attach(player, target)
        else {
            val at = target.location
            val behind = at.clone().subtract(at.direction.setY(0).normalize().multiply(3.0)).add(0.0, 1.5, 0.0)
            behind.direction = at.toVector().subtract(behind.toVector())
            player.spectatorTarget = null
            player.teleport(if (behind.x.isFinite() && behind.z.isFinite()) behind else at)
            val watcher = player.uniqueId; val watched = target.uniqueId
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                val p = Bukkit.getPlayer(watcher) ?: return@Runnable
                val t = Bukkit.getPlayer(watched) ?: return@Runnable
                if (watches(p) && p.spectatorTarget == null && t.gameMode == GameMode.SURVIVAL && t.world == p.world) attach(p, t)
            }, ATTACH_TICKS)
        }
        log("${BotManager.displayNameOf(player)} watches ${BotManager.displayNameOf(target)} (${alive().size} left)")
    }

    private fun attach(player: Player, target: Player) {
        runCatching { player.spectatorTarget = target }
        bar(player)
    }

    /** [victim] is out: whoever was looking through their eyes goes on to the next of the living. */
    fun died(victim: Player) {
        for (id in out.toList()) {
            val p = Bukkit.getPlayer(id) ?: continue
            if (!watches(p) || p.spectatorTarget != victim) continue
            p.spectatorTarget = null
            click(p)
        }
    }

    /** Once a second: the bar over the hotbar of everybody who is watching. */
    fun step() {
        if (out.isEmpty()) return
        for (id in out.toList()) {
            val p = Bukkit.getPlayer(id)
            // (Gone back to the lobby, or off the server: their clicks are no longer anything to this match.)
            if (p == null || !watches(p)) { out -= id; SpectatorClicks.forget(id) } else bar(p)
        }
    }

    private fun bar(player: Player) {
        val left = alive().size
        val target = player.spectatorTarget as? Player
        val text = if (target != null) Component.text("Watching ", NamedTextColor.WHITE).append(Component.text(BotManager.displayNameOf(target), NamedTextColor.YELLOW))
            .append(Component.text("  $left left  ", NamedTextColor.GREEN)).append(Component.text("Click: next  Sneak: free", NamedTextColor.GRAY))
        else Component.text("$left left  ", NamedTextColor.GREEN).append(Component.text("Left-click to watch a player", NamedTextColor.WHITE))
        player.sendActionBar(text)
    }

    /** The match is over or torn down: everybody has their own eyes back, and nobody's clicks are listened to. */
    fun close() {
        for (id in out) {
            SpectatorClicks.forget(id)
            val p = Bukkit.getPlayer(id) ?: continue
            if (p.gameMode == GameMode.SPECTATOR && p.spectatorTarget != null) runCatching { p.spectatorTarget = null }
        }
        out.clear()
    }

    companion object {
        /** Ticks between putting a watcher behind somebody far off and giving them that fighter's view. */
        const val ATTACH_TICKS = 12L
    }
}

/**
 * The left-click of a player in spectator mode at nothing in particular. The game's client sends
 * it (read off the 26.3 client: `Minecraft.startAttack` calls `MultiPlayerGameMode.spectatorNoAction`),
 * the server takes it and does nothing (`ServerGamePacketListenerImpl.handleSpectatorAction`), and
 * no event comes of it, so it is read where it arrives: one small listener on the player's own
 * connection, in front of the game's, that looks at this one packet and hands everything on
 * untouched whatever happens.
 */
object SpectatorClicks {
    private const val NAME = "ssm_spectator_clicks"
    private val listeners = ConcurrentHashMap<UUID, (Player) -> Unit>()
    /** For a test: how many clicks have been heard. */
    @Volatile var heard = 0

    class Reader(private val id: UUID, private val plugin: Plugin) : ChannelInboundHandlerAdapter() {
        override fun channelRead(ctx: ChannelHandlerContext, message: Any) {
            try {
                if (message is ServerboundSpectatorActionPacket && !message.spectateEntityId().isPresent && listeners.containsKey(id) && plugin.isEnabled)
                    Bukkit.getScheduler().runTask(plugin, Runnable { clicked(id) })
            } catch (_: Throwable) {
                // (Nothing that goes wrong here is worth a player's connection.)
            }
            super.channelRead(ctx, message)
        }
    }

    private fun clicked(id: UUID) {
        heard++
        val player = Bukkit.getPlayer(id) ?: return
        listeners[id]?.let { runCatching { it(player) } }
    }

    fun listen(player: Player, plugin: Plugin, onClick: (Player) -> Unit) {
        listeners[player.uniqueId] = onClick
        // (A bot has no connection to listen on: the one that stands in for a player in a test is clicked for by the test.)
        if (BotManager.isBot(player)) return
        runCatching {
            val channel = (player as CraftPlayer).handle.connection.connection.channel
            val id = player.uniqueId
            channel.eventLoop().execute {
                runCatching { if (channel.pipeline().get(NAME) == null && channel.pipeline().get("packet_handler") != null) channel.pipeline().addBefore("packet_handler", NAME, Reader(id, plugin)) }
            }
        }
    }

    fun forget(id: UUID) {
        listeners.remove(id)
        val player = Bukkit.getPlayer(id) ?: return
        runCatching {
            val channel = (player as CraftPlayer).handle.connection.connection.channel
            channel.eventLoop().execute { runCatching { if (channel.pipeline().get(NAME) != null) channel.pipeline().remove(NAME) } }
        }
    }

    /** For a test: what a click of [player] does when it comes in over a connection (a channel made for the purpose, with the same listener on it). */
    fun testClick(player: Player, plugin: Plugin): Boolean {
        val channel = io.netty.channel.embedded.EmbeddedChannel(Reader(player.uniqueId, plugin))
        val packet = ServerboundSpectatorActionPacket(java.util.OptionalInt.empty())
        channel.writeInbound(packet)
        // (Handed on untouched: the game's own listener would have had it next.)
        val passed = channel.readInbound<Any>() === packet
        channel.close()
        return passed
    }
}
