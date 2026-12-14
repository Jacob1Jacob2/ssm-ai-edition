package dev.betrix.superSmashMobsBrawl.commands

import dev.betrix.superSmashMobsBrawl.bots.BotDifficulty
import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.services.DataService
import dev.rollczi.litecommands.annotations.argument.Arg
import dev.rollczi.litecommands.annotations.command.Command
import dev.rollczi.litecommands.annotations.context.Context
import dev.rollczi.litecommands.annotations.description.Description
import dev.rollczi.litecommands.annotations.execute.Execute
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** /bots list | spawn <n> | clear | game <minigame> <n> [difficulty]  (ops/console only) */
@Command(name = "bots")
class BotsCommand : KoinComponent {
    private val dataService: DataService by inject()
    private val plugin: dev.betrix.superSmashMobsBrawl.SuperSmashMobsBrawl by inject()
    private val minigameService: dev.betrix.superSmashMobsBrawl.services.MinigameService by inject()

    private fun allowed(sender: CommandSender): Boolean {
        if (sender is Player && !sender.isOp) {
            sender.sendMessage("Only operators can manage bots.")
            return false
        }
        return true
    }

    @Execute(name = "list")
    @Description("List online AI bots")
    fun list(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val bots = BotManager.onlineBots()
        sender.sendMessage("${bots.size} bots online:")
        bots.forEach { p ->
            val profile = BotManager.profileOf(p)
            sender.sendMessage(
                " - ${p.name} [${profile?.difficulty?.name?.lowercase()}] " +
                    "${p.world.name} ${"%.1f %.1f %.1f".format(p.location.x, p.location.y, p.location.z)} " +
                    "hp=${"%.1f".format(p.health)} mode=${p.gameMode}"
            )
        }
    }

    @Execute(name = "spawn")
    @Description("Spawn some AI bots into the hub")
    fun spawn(@Context sender: CommandSender, @Arg count: Int) {
        if (!allowed(sender)) return
        val spawned = BotManager.spawnRandom(count.coerceIn(1, 20))
        sender.sendMessage("Spawned ${spawned.size} bots: ${spawned.joinToString { it.name }}")
    }

    @Execute(name = "perchtest")
    @Description("Debug: Sheep bots try the Wool Mine perch on any opponent well below them")
    fun perchTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.forcePerch = !BotManager.forcePerch
        sender.sendMessage("Forced Wool Mine perch ${if (BotManager.forcePerch) "ON" else "OFF"}.")
    }

    @Execute(name = "cubtest")
    @Description("Debug: an enemy bot punches every summoned mob (cubs etc.) six times; logs its health")
    fun cubTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val summons = dev.betrix.superSmashMobsBrawl.abilities.ClassicSummons.owners.toMap()
        plugin.logger.info("[cub] START ${summons.size} summons")
        summons.forEach { (id, owner) ->
            val mob = org.bukkit.Bukkit.getEntity(id) as? org.bukkit.entity.LivingEntity ?: return@forEach
            val hitter = BotManager.onlineBots().firstOrNull {
                it != owner && it.world == mob.world && it.gameMode == org.bukkit.GameMode.SURVIVAL
            } ?: run { plugin.logger.info("[cub] no enemy bot for ${mob.type}"); return@forEach }
            var n = 0
            object : org.bukkit.scheduler.BukkitRunnable() {
                override fun run() {
                    if (!mob.isValid) { plugin.logger.info("[cub] ${mob.type} of ${owner.name} DEAD after $n hits"); cancel(); return }
                    if (n >= 6) { plugin.logger.info("[cub] ${mob.type} of ${owner.name} SURVIVED health ${mob.health}"); cancel(); return }
                    val before = mob.health
                    hitter.attack(mob); n++
                    plugin.logger.info("[cub] ${hitter.name} hit ${mob.type} of ${owner.name}: $before -> ${if (mob.isValid) mob.health.toString() else "removed"}")
                }
            }.runTaskTimer(plugin, 1L, 12L)
        }
    }

    @Execute(name = "platform")
    @Description("Debug: puts a 3x3 stone platform in the running bots match, so that x y z is somewhere to stand")
    fun platform(@Context sender: CommandSender, @Arg x: Double, @Arg y: Double, @Arg z: Double) {
        if (!allowed(sender)) return
        val world = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }?.world
            ?: run { plugin.logger.info("[platform] no match world"); return }
        val bx = kotlin.math.floor(x).toInt(); val by = kotlin.math.floor(y).toInt() - 1; val bz = kotlin.math.floor(z).toInt()
        for (dx in -1..1) for (dz in -1..1) {
            world.getBlockAt(bx + dx, by, bz + dz).setType(org.bukkit.Material.STONE, false)
            for (up in 1..3) world.getBlockAt(bx + dx, by + up, bz + dz).setType(org.bukkit.Material.AIR, false)
        }
        dev.betrix.superSmashMobsBrawl.bots.ArenaNav.invalidateAll(world, bx, bz)
        plugin.logger.info("[platform] 3x3 stone at $bx,$by,$bz in ${world.key.value()}")
    }

    @Execute(name = "giveitem")
    @Description("Debug: hands an arena item to every bot in a running match that is not a passive stand-in")
    fun giveItem(@Context sender: CommandSender, @Arg item: String) {
        if (!allowed(sender)) return
        val kind = dev.betrix.superSmashMobsBrawl.items.ArenaItem.parse(item)
            ?: run { plugin.logger.info("[giveitem] no such item: $item"); return }
        val bots = BotManager.onlineBots().filter {
            it.world.key.value().startsWith("ssmbworld") && it.gameMode == org.bukkit.GameMode.SURVIVAL && BotManager.brainOf(it)?.passive != true
        }
        if (bots.isEmpty()) plugin.logger.info("[giveitem] no bots in a match")
        bots.forEach { plugin.logger.info("[giveitem] ${kind.label} -> ${it.name}: ${dev.betrix.superSmashMobsBrawl.items.ItemService.give(it, kind)}") }
    }

    @Execute(name = "dropitem")
    @Description("Debug: puts an arena item pickup at x y z in the running bots match")
    fun dropItem(@Context sender: CommandSender, @Arg item: String, @Arg x: Double, @Arg y: Double, @Arg z: Double) {
        if (!allowed(sender)) return
        val kind = dev.betrix.superSmashMobsBrawl.items.ArenaItem.parse(item)
            ?: run { plugin.logger.info("[dropitem] no such item: $item"); return }
        val bot = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") && it.gameMode == org.bukkit.GameMode.SURVIVAL }
            ?: run { plugin.logger.info("[dropitem] no match world"); return }
        val placed = dev.betrix.superSmashMobsBrawl.items.ItemService.spawnAt(bot, kind, org.bukkit.Location(bot.world, x, y, z))
        plugin.logger.info("[dropitem] ${kind.label} at $x $y $z: $placed")
    }

    @Execute(name = "snowcount")
    @Description("Debug: counts snow layers in the running bots match that are nowhere near a Snowman (left-over snow)")
    fun snowCount(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val bots = BotManager.onlineBots().filter { it.world.key.value().startsWith("ssmbworld") }
        val world = bots.firstOrNull()?.world ?: run { plugin.logger.info("[snow] no match world"); return }
        val snowmen = bots.filter { it.world == world && dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(it)?.id == "snowman" }
        val centre = bots.first { it.world == world }.location
        var total = 0; var stray = 0
        for (x in -70..70) for (z in -70..70) {
            if (!world.isChunkLoaded((centre.blockX + x) shr 4, (centre.blockZ + z) shr 4)) continue
            for (y in -40..40) {
                val block = world.getBlockAt(centre.blockX + x, centre.blockY + y, centre.blockZ + z)
                if (block.type != org.bukkit.Material.SNOW) continue
                total++
                if (snowmen.none { it.location.distanceSquared(block.location) < 15 * 15 }) stray++
            }
        }
        plugin.logger.info("[snow] total=$total stray=$stray snowmen=${snowmen.size}")
    }

    @Execute(name = "debug")
    @Description("Toggle logging of bot movement decisions")
    fun debug(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debug = !BotManager.debug
        sender.sendMessage("Bot debug logging ${if (BotManager.debug) "ON" else "OFF"}.")
    }

    @Execute(name = "olditems")
    @Description("Debug: bots play the Rain Staff, Crafty Bomb, Monster Egg clones and Shadow Walkers the way they did before November 2026 (to measure the difference); again to switch back")
    fun oldItems(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.oldItemPlay = !BotManager.oldItemPlay
        plugin.logger.info("[olditems] bots play the four items ${if (BotManager.oldItemPlay) "the old way" else "as they do now"}")
    }

    @Execute(name = "balancekits")
    @Description("Debug: kits the first fighters of every match of a balance run play (commas), the rest left to chance; 'none' for all left to chance")
    fun balanceKits(@Context sender: CommandSender, @Arg kits: String) {
        if (!allowed(sender)) return
        val list = if (kits == "none") emptyList() else kits.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val unknown = list.filter { dataService.getKit(it) == null }
        if (unknown.isNotEmpty()) { plugin.logger.info("[balancekits] no such kit: ${unknown.joinToString()}"); return }
        dev.betrix.superSmashMobsBrawl.bots.BalanceRunner.fixedKits = list
        plugin.logger.info("[balancekits] " + if (list.isEmpty()) "every kit left to chance" else "every match has ${list.joinToString()}, the rest left to chance")
    }

    @Execute(name = "kitgame")
    @Description("Debug: a bots-only game in which the bots play the kits given (commas, gone through again to fill the match), with no items and movement logging on")
    fun kitGame(@Context sender: CommandSender, @Arg count: Int, @Arg difficulty: String, @Arg map: String, @Arg kits: String) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val list = kits.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val unknown = list.filter { dataService.getKit(it) == null }
        if (list.isEmpty() || unknown.isNotEmpty()) { plugin.logger.info("[kitgame] no such kit: ${unknown.joinToString()}"); return }
        BotManager.debug = true
        val size = count.coerceIn(2, 16)
        val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty), players = size, items = false, crystals = false)
        val bots = BotManager.startBotGame(def, size, setup.difficulty, map, kits = List(size) { list[it % list.size] }, setup = setup)
        plugin.logger.info("[kitgame] ${bots.joinToString { it.name }} as ${list.joinToString()}")
    }

    @Execute(name = "oldkitplay")
    @Description("Debug: bots play Enderman, Phantom, Wither Skeleton, Cow and Magma Cube the way they did before they could work them (to measure the difference); again to switch back")
    fun oldKitPlay(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.oldKitPlay = !BotManager.oldKitPlay
        plugin.logger.info("[oldkitplay] bots play Enderman, Phantom, Wither Skeleton, Cow and Magma Cube ${if (BotManager.oldKitPlay) "the old way" else "as they do now"}")
    }

    @Execute(name = "nododge")
    @Description("Debug: bots take no notice of anything about to go off near them, as before they could dodge (to measure the difference); again to switch back")
    fun noDodge(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.noDodging = !BotManager.noDodging
        plugin.logger.info("[nododge] bots ${if (BotManager.noDodging) "take no notice of" else "get out of the way of"} what is about to go off")
    }

    @Execute(name = "plainpickups")
    @Description("Debug: bots go for the nearest pickup and keep whatever they have, as before they chose between them (to measure the difference); again to switch back")
    fun plainPickups(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.plainPickups = !BotManager.plainPickups
        plugin.logger.info("[plainpickups] bots ${if (BotManager.plainPickups) "take whatever is nearest" else "choose between the things lying about"}")
    }

    @Execute(name = "divecheck")
    @Description("Debug: a bot under a Submerge is held to where a player's own size fits, as a real player is (to try that check in matches); again to switch back")
    fun diveCheck(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.diveCheck = !BotManager.diveCheck
        plugin.logger.info("[divecheck] a bot under a Submerge ${if (BotManager.diveCheck) "is held to where there is room for it, as a real player is" else "goes wherever it fits"}")
    }

    @Execute(name = "stifflook")
    @Description("Debug: bots turn their heads the old way, at one speed to a dead stop (to measure the difference); again to switch back")
    fun stiffLook(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.stiffLook = !BotManager.stiffLook
        plugin.logger.info("[stifflook] bots turn their heads ${if (BotManager.stiffLook) "the old way, at one speed to a dead stop" else "as a hand does"}")
    }

    @Execute(name = "allseeing")
    @Description("Debug: bots know where every opponent is all the time, as before they had to see or hear them (to measure the difference); again to switch back")
    fun allSeeing(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.allSeeing = !BotManager.allSeeing
        plugin.logger.info("[allseeing] bots ${if (BotManager.allSeeing) "know where everybody is all the time" else "know of whoever they have seen, heard or been hit by"}")
    }

    @Execute(name = "noabilitydodge")
    @Description("Debug: bots take no notice of what kits throw at them, as before they could step out of its way (to measure the difference); again to switch back")
    fun noAbilityDodge(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.noAbilityDodge = !BotManager.noAbilityDodge
        plugin.logger.info("[noabilitydodge] bots ${if (BotManager.noAbilityDodge) "take no notice of" else "step out of the way of"} what kits throw at them")
    }

    @Execute(name = "noweave")
    @Description("Debug: bots come at an opponent in a straight line, as before they zigzagged at somebody facing them (to measure the difference); again to switch back")
    fun noWeave(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.noWeave = !BotManager.noWeave
        plugin.logger.info("[noweave] bots come at an opponent ${if (BotManager.noWeave) "in a straight line" else "in a zigzag when that opponent is facing them"}")
    }

    @Execute(name = "staleground")
    @Description("Debug: the bots' picture of the arena is not told when a block changes, as before (to measure the difference); again to switch back")
    fun staleGround(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.staleGround = !BotManager.staleGround
        plugin.logger.info("[staleground] the bots' picture of the arena ${if (BotManager.staleGround) "is not told" else "is told"} when a block changes")
    }

    @Execute(name = "ground")
    @Description("Debug: how many block changes the bots' picture of the arenas has been told of so far (by the arena's own code, and seen by bots), and how many blocks' steps were worked out again because of them")
    fun ground(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val c = dev.betrix.superSmashMobsBrawl.bots.ArenaChanges
        val nav = dev.betrix.superSmashMobsBrawl.bots.ArenaNav
        plugin.logger.info("[ground] block changes told by the arena ${c.told}, seen by bots and not told ${c.seen}, that changed nothing to stand on or bump into ${c.idle}; " +
            "steps of ${c.forgotten} blocks forgotten because of them; taking that in took %.0f ms in all. Steps of ${nav.computed} blocks worked out since the server started, in %.0f ms (%.1f microseconds a block)".format(
                c.nanos / 1e6, nav.computeNanos / 1e6, if (nav.computed > 0) nav.computeNanos / 1e3 / nav.computed else 0.0))
    }

    @Execute(name = "watchblasts")
    @Description("Debug: a bot that has run out of something winding up (a hissing Creeper) stands and watches until it has gone off, as before it fought on from there (to measure the difference); again to switch back")
    fun watchBlasts(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.watchBlasts = !BotManager.watchBlasts
        plugin.logger.info("[watchblasts] a bot waiting outside something that is winding up ${if (BotManager.watchBlasts) "stands and watches" else "fights on from where it stands"}")
    }

    @Execute(name = "tab")
    @Description("Debug: logs the line every online player has in the player list (Tab), with its colour codes, and the name over their head, as [tab]")
    fun tab(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val legacy = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand()
        val players = org.bukkit.Bukkit.getOnlinePlayers()
        plugin.logger.info("[tab] ${players.size} online")
        for (p in players) plugin.logger.info("[tab] ${p.name}: list '${legacy.serialize(p.playerListName())}', over the head '${
            dev.betrix.superSmashMobsBrawl.services.ClassicChatService.nameTag(p).replace('§', '&')}'")
    }

    @Execute(name = "lobbytest")
    @Description("Debug: a bot stands in for a player waiting in lobby 1 (personality: toxic, salty, chill, silent, random; players: the size of its match), so the lobby's bots turn up and talk; what they say is logged as [chatdbg] (lobby 1)")
    fun lobbyTest(@Context sender: CommandSender, @Arg personality: String, @Arg players: Int) {
        if (!allowed(sender)) return
        val mode = dev.betrix.superSmashMobsBrawl.bots.BotPersonality.entries.find { it.name.equals(personality, true) }
            ?: return sender.sendMessage("Personality is one of toxic, salty, chill, silent, random")
        BotManager.debug = true
        // (Not somebody off the roster: the lobby could then bring in a second one of the same name.)
        val bot = BotManager.spawn(BotManager.BotProfile("JacobTest", "none", BotDifficulty.EXPERT), "skeleton")
            ?: return sender.sendMessage("Could not spawn the stand-in (is one there already?)")
        BotManager.standIns.clear(); BotManager.lobbyStandIns.clear()
        BotManager.standIns += bot.uniqueId; BotManager.lobbyStandIns += bot.uniqueId
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(bot).apply {
            botPersonality = mode; this.players = players.coerceIn(2, 16); lives = 2; items = false; crystals = false; difficulty = null
        }
        plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(bot)} stands in for a player in lobby 1 (${mode.label}, matches of ${players.coerceIn(2, 16)})")
    }

    @Execute(name = "chatmodel")
    @Description("Debug: whether the language model that words the bots' chat is up, and how many lines it has been asked for, said, been refused and been too slow for")
    fun chatModel(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val status = "Chat model: ${dev.betrix.superSmashMobsBrawl.services.ChatModelService.status()}"
        plugin.logger.info("[chatai] $status")
        if (sender is Player) sender.sendMessage(status)
    }

    @Execute(name = "botchat")
    @Description("What Bot Chat in Misc Settings does, from the console: writer script|small|big|auto, filter on|off, word <a word to block>, unword <a word to let through again>")
    fun botChat(@Context sender: CommandSender, @Arg what: String, @dev.rollczi.litecommands.annotations.join.Join("value") value: String) {
        if (!allowed(sender)) return
        val chat = dev.betrix.superSmashMobsBrawl.services.ChatModelService
        val done = when (what.lowercase()) {
            "writer" -> dev.betrix.superSmashMobsBrawl.services.ChatModelService.Writer.entries.find { it.key == value.lowercase() }
                ?.let { if (chat.has(it)) { chat.pick(it); "writer ${it.key}" } else "${it.key} is not installed on this server" } ?: "a writer is one of script, small, big, auto"
            "filter" -> when (value.lowercase()) { "on" -> { chat.filtering(true); "word filter on" }; "off" -> { chat.filtering(false); "word filter off" }; else -> "filter on, or filter off" }
            "word" -> chat.addWord(value)?.let { "the bots will not say \"$it\"" } ?: "that cannot be added"
            "unword" -> { chat.removeWord(value.trim().lowercase()); "taken out of the filter" }
            else -> "writer, filter, word or unword"
        }
        plugin.logger.info("[chatai] Bot Chat: $done")
        if (sender is Player) sender.sendMessage("Bot Chat: $done")
    }

    @Execute(name = "lobbymode")
    @Description("Debug: the stand-in player of a lobby test sets its match mode (ffa, team_ups, bots_vs_you, teams) and lives, for the match it starts next")
    fun lobbyMode(@Context sender: CommandSender, @Arg mode: String, @Arg lives: Int) {
        if (!allowed(sender)) return
        val value = dev.betrix.superSmashMobsBrawl.services.MatchMode.entries.find { it.name.equals(mode, true) }
            ?: return sender.sendMessage("Mode is one of ffa, team_ups, bots_vs_you, teams")
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(host)
            setup.matchMode = value; setup.lives = lives.coerceIn(1, 8)
            plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} sets the mode to ${value.label(setup.players)} with ${setup.lives} lives")
        }
    }

    @Execute(name = "lobbydiff")
    @Description("Debug: the stand-in player of a lobby test sets the difficulty its bots play at (any for each its own)")
    fun lobbyDiff(@Context sender: CommandSender, @Arg difficulty: String) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(host)
            setup.difficulty = if (difficulty.equals("any", true)) null else BotDifficulty.parse(difficulty)
            plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} sets the difficulty to ${setup.difficulty?.name?.lowercase() ?: "each its own"}")
        }
    }

    @Execute(name = "lobbyrandom")
    @Description("Debug: the stand-in player of a lobby test picks Random players; the size rolled for its next match is logged, the lobby is not to show it")
    fun lobbyRandom(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(host)
            setup.playersRandom = true
            dev.betrix.superSmashMobsBrawl.services.GameSetupService.rollPlayers(host, setup)
            plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} picks Random players: the next match is rolled at ${setup.players}")
        }
    }

    @Execute(name = "lobbysay")
    @Description("Debug: the stand-in player of a lobby test says this in chat, in the lobby or in its match ({bot} stands for the name of one of the bots with it)")
    fun lobbySay(@Context sender: CommandSender, @dev.rollczi.litecommands.annotations.join.Join("text") text: String) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val game = minigameService.getMinigameForPlayer(host)
            val there = game?.allPlayers()?.mapNotNull { it.player }?.filter { it != host }
                ?: dev.betrix.superSmashMobsBrawl.services.LobbyBotService.botsIn(dev.betrix.superSmashMobsBrawl.services.LobbyService.lobbyOf(host))
            val bots = there.map { BotManager.displayNameOf(it) }
            val said = text.replace("{bot}", bots.firstOrNull() ?: "nobody")
            // (With the level each shows in chat: it is to be the same in the lobby and in the match.)
            plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} types \"$said\" (${if (game == null) "lobby" else "match"}; with " +
                there.joinToString { "${BotManager.displayNameOf(it)} ${BotManager.profileOf(it)?.level ?: "?"}" } + ")")
            dev.betrix.superSmashMobsBrawl.services.BotConversationService.say(host, said)
        }
    }

    @Execute(name = "lobbystart")
    @Description("Debug: the stand-in player of a lobby test starts its match on this map, against the bots standing in the lobby with it")
    fun lobbyStart(@Context sender: CommandSender, @Arg map: String) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            if (minigameService.isPlayerInMinigame(host)) { plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} is still in a match"); continue }
            val bots = dev.betrix.superSmashMobsBrawl.services.LobbyBotService.botsIn(dev.betrix.superSmashMobsBrawl.services.LobbyService.lobbyOf(host))
            dev.betrix.superSmashMobsBrawl.services.MapVoteService.setVote(host.uniqueId, map)
            plugin.logger.info("[lobbytest] ${BotManager.displayNameOf(host)} starts a match on $map; in the lobby: " +
                bots.joinToString { "${BotManager.displayNameOf(it)} ${BotManager.profileOf(it)?.level ?: "?"}" })
            dev.betrix.superSmashMobsBrawl.services.GameSetupService.startGame(host)
        }
    }

    @Execute(name = "misctest")
    @Description("Debug: opens Game Settings for a bot, goes into Misc Settings, clicks its switches, goes through Bot Chat as an operator would (and is kept out of it as anybody else), says no to the resource pack for it, and logs what the slots hold and what each click changed as [misctest]")
    fun miscTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val misc = dev.betrix.superSmashMobsBrawl.services.MiscSettings
        val pack = dev.betrix.superSmashMobsBrawl.services.ResourcePackService
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        fun log(text: String) = plugin.logger.info("[misctest] $text")
        fun top() = bot.openInventory.topInventory
        fun title() = plainText.serialize(bot.openInventory.title())
        fun describe(slot: Int): String {
            val item = top().getItem(slot) ?: return "-"
            val name = item.itemMeta?.displayName()?.let(plainText::serialize) ?: ""
            val lore = item.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""
            return "${item.type.name.lowercase()} '$name' [$lore]"
        }
        fun click(slot: Int) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        fun state() = "auto L ${dev.betrix.superSmashMobsBrawl.services.AutoL.on(bot.uniqueId)}, rage quits ${misc.on(bot.uniqueId, dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.RAGE_QUITS)}, " +
            "resource pack ${misc.on(bot.uniqueId, dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.RESOURCE_PACK)}, ability art ${misc.on(bot.uniqueId, dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.ABILITY_ART)}, " +
            "op mode ${misc.on(bot.uniqueId, dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.OP_MODE)}"
        runCatching {
            dev.betrix.superSmashMobsBrawl.services.GameSetupService.openMenu(bot)
            log("opened '${title()}'; slot 50: ${describe(50)}; slot 51: ${describe(51)}; slot 52: ${describe(52)}")
            log("before anything is clicked: ${state()}")
            // (Misc Settings is a command now: slot 52 of Game Settings is an empty pane. "bots settingscmd" types /settings.)
            misc.openMenu(bot); log("opened as /settings does -> '${title()}', ${top().size} slots")
            listOf(misc.AUTO_L_SLOT, misc.RAGE_QUITS_SLOT, misc.RESOURCE_PACK_SLOT, misc.ABILITY_ART_SLOT, misc.BOT_CHAT_SLOT, misc.OP_MODE_SLOT, 18).forEach { log("slot $it: ${describe(it)}") }
            // (OP Mode is anybody's to switch; for a bot the switch does nothing, on or off: OpMode.on.)
            click(misc.OP_MODE_SLOT); log("click OP Mode -> ${state()}; slot ${misc.OP_MODE_SLOT}: ${describe(misc.OP_MODE_SLOT)}; on for this bot: ${dev.betrix.superSmashMobsBrawl.services.OpMode.on(bot)}")
            click(misc.OP_MODE_SLOT); log("click OP Mode again -> ${state()}; slot ${misc.OP_MODE_SLOT}: ${describe(misc.OP_MODE_SLOT)}")
            click(misc.AUTO_L_SLOT); log("click Auto L -> ${state()}; slot ${misc.AUTO_L_SLOT}: ${describe(misc.AUTO_L_SLOT)}")
            click(misc.RAGE_QUITS_SLOT); log("click Bot Rage Quits -> ${state()}; slot ${misc.RAGE_QUITS_SLOT}: ${describe(misc.RAGE_QUITS_SLOT)}")
            click(misc.RESOURCE_PACK_SLOT); log("click Resource Pack -> ${state()}; slot ${misc.RESOURCE_PACK_SLOT}: ${describe(misc.RESOURCE_PACK_SLOT)}")
            click(misc.RESOURCE_PACK_SLOT); log("click Resource Pack again -> ${state()}; slot ${misc.RESOURCE_PACK_SLOT}: ${describe(misc.RESOURCE_PACK_SLOT)}")
            click(misc.ABILITY_ART_SLOT); log("click Ability Art -> ${state()}; slot ${misc.ABILITY_ART_SLOT}: ${describe(misc.ABILITY_ART_SLOT)}")
            click(misc.ABILITY_ART_SLOT); log("click Ability Art again -> ${state()}; slot ${misc.ABILITY_ART_SLOT}: ${describe(misc.ABILITY_ART_SLOT)}")
            click(misc.AUTO_L_SLOT); click(misc.RAGE_QUITS_SLOT); log("Auto L and Bot Rage Quits clicked back -> ${state()}")
            // Bot Chat is the server's: it does not open for somebody who is not an operator...
            click(misc.BOT_CHAT_SLOT); log("click Bot Chat, not an operator -> still '${title()}'")
            // ...and for one it does.
            val chat = dev.betrix.superSmashMobsBrawl.services.ChatModelService
            val menu = dev.betrix.superSmashMobsBrawl.services.BotChatMenu
            fun picked() = "picked ${chat.writer.key}, word filter ${if (chat.filtering) "on" else "off"}, own words ${chat.ownWords()}"
            val before = chat.writer
            menu.standIns += bot.uniqueId
            dev.betrix.superSmashMobsBrawl.services.MiscSettings.openMenu(bot)
            log("as an operator, slot ${misc.BOT_CHAT_SLOT}: ${describe(misc.BOT_CHAT_SLOT)}")
            click(misc.BOT_CHAT_SLOT); log("click Bot Chat -> '${title()}', ${top().size} slots; ${picked()}")
            listOf(4, 10, 11, 12, 13, 15, 16, 17, 18).forEach { log("slot $it: ${describe(it)}") }
            click(10); log("click Script -> ${picked()}; slot 10: ${describe(10)}; slot 4: ${describe(4)}")
            click(15); log("click Word Filter -> ${picked()}; slot 15: ${describe(15)}")
            click(15); log("click Word Filter again -> ${picked()}; slot 15: ${describe(15)}")
            click(16); log("click Add Word -> menu closed: ${title() != dev.betrix.superSmashMobsBrawl.services.BotChatMenu.TITLE}")
            menu.typed(bot, "Test Word"); log("typed \"Test Word\" -> '${title()}'; ${picked()}; slot 17: ${describe(17)}")
            menu.typed(bot, "no!"); log("typed \"no!\" (not a word) -> ${picked()}")
            click(17); log("click Your Words -> '${title()}'; slot 0: ${describe(0)}")
            click(0); log("click the word -> ${picked()}; slot 22: ${describe(22)}")
            click(45); log("click Back -> '${title()}'")
            if (chat.has(before)) chat.pick(before)
            click(18); log("click Back -> '${title()}'; ${picked()}")
            menu.standIns -= bot.uniqueId
            click(18); log("click Back -> '${title()}'")
            bot.closeInventory()
            // Saying no to the pack: no kick, and it is not asked for again until they turn it on.
            pack.debugAnswer(bot, org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.DECLINED)
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            log("after saying no to the pack: still on the server ${bot.isOnline}; ${state()}")
            misc.set(bot.uniqueId, dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.RESOURCE_PACK, true)
            BotManager.despawn(bot)
            log("done")
        }, 10L)
    }

    @Execute(name = "ragequit")
    @Description("Debug: in every match being played, one bot that still has lives says it has had enough and leaves, as a bot may once in a while when the host has Bot Rage Quits on (Misc Settings); logged as [chatdbg]")
    fun rageQuit(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debug = true
        plugin.logger.info("[chatdbg] forced rage quits: ${dev.betrix.superSmashMobsBrawl.services.BotConversationService.forceRageQuit()}")
    }

    @Execute(name = "leavesummons")
    @Description("Debug: bots leave alone what an opponent's kit has sent to fight for it (a Wither Image, a bear cub), as before they hit it back (to measure the difference); again to switch back")
    fun leaveSummons(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.leaveSummons = !BotManager.leaveSummons
        plugin.logger.info("[leavesummons] bots ${if (BotManager.leaveSummons) "leave alone" else "hit back at"} what an opponent's kit has sent to fight for it")
    }

    @Execute(name = "testhit")
    @Description("Debug: make one bot do a vanilla (client-style) attack on another")
    fun testHit(@Context sender: CommandSender, @Arg attacker: String, @Arg victim: String) {
        if (!allowed(sender)) return
        val auto = BotManager.onlineBots().filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") }
        val a = if (attacker == "auto") auto.getOrNull(0) else org.bukkit.Bukkit.getPlayerExact(attacker)
        val v = if (victim == "auto") auto.getOrNull(1) else org.bukkit.Bukkit.getPlayerExact(victim)
        if (a == null || v == null) {
            sender.sendMessage("Both players must be online.")
            return
        }
        val before = v.health
        (a as org.bukkit.craftbukkit.entity.CraftPlayer).handle.attack((v as org.bukkit.craftbukkit.entity.CraftPlayer).handle)
        org.bukkit.Bukkit.getScheduler().runTaskLater(
            org.bukkit.Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")!!,
            Runnable {
                sender.sendMessage(
                    "TESTHIT ${a.name} -> ${v.name}: health ${"%.1f".format(before)} -> ${"%.1f".format(v.health)}, " +
                        "velocity ${"%.2f".format(v.velocity.length())}"
                )
            },
            2L,
        )
    }

    @Execute(name = "borrowtest")
    @Description("Debug: in a running bots game, hands a bot every Mystery Ability in turn and clicks it once")
    fun borrowTest(@Context sender: CommandSender) = borrowAll(sender, null)

    @Execute(name = "borrowkit")
    @Description("Debug: as borrowtest, for the abilities of one kit only (a new kit's, say), so that they come up while the match is still on")
    fun borrowKit(@Context sender: CommandSender, @Arg kit: String) = borrowAll(sender, kit)

    private fun borrowAll(sender: CommandSender, onlyKit: String?) {
        if (!allowed(sender)) return
        val all = dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.everything().filter { onlyKit == null || it.first == onlyKit }
        plugin.logger.info("[borrow] START ${all.size} abilities")
        var index = 0
        object : org.bukkit.scheduler.BukkitRunnable() {
            override fun run() {
                if (index >= all.size) { plugin.logger.info("[borrow] DONE"); cancel(); return }
                val (sourceKit, id) = all[index++]
                val bot = BotManager.onlineBots().firstOrNull {
                    it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") &&
                        dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(it)?.let { kit -> id !in kit.abilityIds() } == true &&
                        (0..8).any { slot -> it.inventory.getItem(slot) == null }
                }
                if (bot == null) { plugin.logger.info("[borrow] SKIP $id: no bot free for it"); return }
                runCatching {
                    val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(bot)!!
                    bot.inventory.heldItemSlot = (0..8).first { slot -> bot.inventory.getItem(slot) == null }
                    check(dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.grant(bot, sourceKit to id)) { "not granted" }
                    val ability = kit.getAbility(id)!!
                    val tool = bot.inventory.itemInMainHand
                    val left = dataService.getAbility(id)?.usage == dev.betrix.superSmashMobsBrawl.models.brawlData.AbilityUsage.LEFT_CLICK
                    org.bukkit.event.player.PlayerInteractEvent(bot,
                        if (left) org.bukkit.event.block.Action.LEFT_CLICK_AIR else org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
                        tool, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND).callEvent()
                    val lent = ability.borrowed!!
                    plugin.logger.info("[borrow] OK $id from $sourceKit on ${bot.name} (${kit.id}): ${tool.type} uses ${lent.uses}/${lent.total} exp=${"%.2f".format(bot.exp)}")
                    org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable { kit.release(ability) }, 30L)
                }.onFailure { plugin.logger.warning("[borrow] FAIL $id from $sourceKit on ${bot.name}: $it") }
            }
        }.runTaskTimer(plugin, 20L, 40L)
    }

    @Execute(name = "borrowdrop")
    @Description("Debug: in a running bots game, hands a bot a Mystery Ability and has it press the drop key on the tool; the tool and its ability should both be gone")
    fun borrowDrop(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val bot = BotManager.onlineBots().firstOrNull {
            it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") && (0..8).any { slot -> it.inventory.getItem(slot) == null }
        } ?: run { plugin.logger.info("[borrow] DROP: no bot free for it"); return }
        val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(bot) ?: return
        val (sourceKit, id) = dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.everything().first { it.second !in kit.abilityIds() }
        val slot = (0..8).first { bot.inventory.getItem(it) == null }
        bot.inventory.heldItemSlot = slot
        if (!dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.grant(bot, sourceKit to id)) { plugin.logger.info("[borrow] DROP: not granted"); return }
        val before = bot.inventory.getItem(slot)?.type
        val dropped = bot.dropItem(false)
        val items = bot.world.getEntitiesByClass(org.bukkit.entity.Item::class.java).count { dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.isBorrowed(it.itemStack) }
        plugin.logger.info("[borrow] DROP $id on ${bot.name} (${kit.id}): held $before, drop went through=$dropped, slot now ${bot.inventory.getItem(slot)?.type ?: "empty"}, " +
            "ability ${if (id in kit.abilityIds()) "STILL ON THE KIT" else "gone"}, lying in the world: $items")
    }

    @Execute(name = "droptest")
    @Description("Debug: in a running bots game, hands a bot every item that can be thrown away, one a tick, and has it press the drop key; logs the sound each one makes and whether it left the hand")
    fun dropTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debug = true
        val kinds = dev.betrix.superSmashMobsBrawl.items.ArenaItem.entries.filter { !it.tool && it != dev.betrix.superSmashMobsBrawl.items.ArenaItem.DIAMOND_HELMET }
        var index = 0
        object : org.bukkit.scheduler.BukkitRunnable() {
            override fun run() {
                if (index >= kinds.size) { plugin.logger.info("[drop] DONE"); cancel(); return }
                val bot = BotManager.onlineBots().firstOrNull {
                    it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") &&
                        (0..8).any { slot -> it.inventory.getItem(slot) == null }
                } ?: return
                val kind = kinds[index++]
                val slot = (0..8).first { bot.inventory.getItem(it) == null }
                bot.inventory.heldItemSlot = slot
                bot.inventory.setItem(slot, dev.betrix.superSmashMobsBrawl.items.ItemService.stack(kind))
                val dropped = bot.dropItem(false)
                plugin.logger.info("[drop] ${kind.id} (${kind.material.name.lowercase()}): expected ${kind.dropFeel.name.lowercase()}, drop went through=$dropped, " +
                    "slot now ${bot.inventory.getItem(slot)?.type ?: "empty"}")
                bot.inventory.setItem(slot, null)
            }
        }.runTaskTimer(plugin, 1L, 2L)
    }

    @Execute(name = "shotbowtest")
    @Description("Debug: in a running bots game, a bot looses the Shotbow level down its longest clear line after holding it for 2, 3, 6, 10, 14 and 20 ticks; logs how fast each volley left and how far out it came down")
    fun shotbowTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debug = true
        val bot = BotManager.onlineBots().firstOrNull {
            it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") && it.isOnGround
        } ?: run { plugin.logger.info("[shotbow] no bot standing in a match"); return }
        val eye = bot.eyeLocation
        val yaw = (0 until 16).map { it * 22.5f }.maxByOrNull { turn ->
            val along = org.bukkit.Location(bot.world, 0.0, 0.0, 0.0, turn, 0f).direction
            bot.world.rayTraceBlocks(eye, along, 60.0, org.bukkit.FluidCollisionMode.NEVER, true)?.hitPosition?.distance(eye.toVector()) ?: 60.0
        }!!
        val handle = (bot as org.bukkit.craftbukkit.entity.CraftPlayer).handle
        handle.setYRot(yaw); handle.setYHeadRot(yaw); handle.setXRot(0f)
        for (ticks in listOf(2, 3, 6, 10, 14, 20)) {
            val loosed = dev.betrix.superSmashMobsBrawl.items.ItemService.debugShotbow(bot, ticks)
            plugin.logger.info("[shotbow] ${bot.name} held $ticks ticks: ${if (loosed) "loosed" else "nothing loosed"}, " +
                "worked out reach on flat ground %.1f blocks".format(dev.betrix.superSmashMobsBrawl.items.ShotbowRules.reach(dev.betrix.superSmashMobsBrawl.items.ShotbowRules.force(ticks))))
        }
    }

    @Execute(name = "itemmenus")
    @Description("Debug: opens the three item menus for a bot (the guide, Choose Items, the sandbox's Spawn Items), logs what every slot holds, and in Choose Items clicks a rarity block twice and an item twice")
    fun itemMenus(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debug = true
        val bot = BotManager.onlineBots().firstOrNull() ?: run { plugin.logger.info("[menu] no bot to open it for"); return }
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(bot)
        val before = setup.enabledItems
        fun top() = bot.openInventory.topInventory
        fun describe(slot: Int): String {
            val item = top().getItem(slot) ?: return "-"
            val name = item.itemMeta?.displayName()?.let(plainText::serialize) ?: ""
            val lore = item.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""
            return "${item.type.name.lowercase()} '$name' [$lore]"
        }
        fun click(slot: Int) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        runCatching {
            dev.betrix.superSmashMobsBrawl.items.ItemMenus.open(bot)
            plugin.logger.info("[menu] --- ${plainText.serialize(bot.openInventory.title())}")
            for (slot in 0 until top().size) plugin.logger.info("[menu] guide slot $slot: ${describe(slot)}")
            dev.betrix.superSmashMobsBrawl.items.ItemMenus.spawner(bot)
            plugin.logger.info("[menu] --- ${plainText.serialize(bot.openInventory.title())}: slot 7 ${describe(7)}; slot 52 ${describe(52)}; slot 53 ${describe(53)}")
            dev.betrix.superSmashMobsBrawl.items.ItemMenus.open(bot, true)
            plugin.logger.info("[menu] --- ${plainText.serialize(bot.openInventory.title())}: ${setup.enabledItems.size} enabled; slot 0 ${describe(0)}; slot 2 ${describe(2)}")
            click(0); plugin.logger.info("[menu] clicked the common block: ${setup.enabledItems.size} enabled, commons on: ${setup.enabledItems.count { it.rarity.ordinal == 0 }}; slot 0 ${describe(0)}")
            click(0); plugin.logger.info("[menu] clicked it again: ${setup.enabledItems.size} enabled, commons on: ${setup.enabledItems.count { it.rarity.ordinal == 0 }}")
            click(52); plugin.logger.info("[menu] clicked slot 52: ${setup.enabledItems.size} enabled; ${describe(52)}")
            click(52); plugin.logger.info("[menu] clicked it again: ${setup.enabledItems.size} enabled; ${describe(52)}")
            click(1); plugin.logger.info("[menu] clicked the glass: ${setup.enabledItems.size} enabled")
            click(53); plugin.logger.info("[menu] clicked the redstone block: now in '${plainText.serialize(bot.openInventory.title())}'")
        }.onFailure { plugin.logger.warning("[menu] FAILED: $it") }
        setup.enabledItems = before
        dev.betrix.superSmashMobsBrawl.services.GameSetupService.save()
        bot.closeInventory()
    }

    @Execute(name = "useitem")
    @Description("Debug: in a running bots game, puts an arena item in a bot's hand and has it use it there and then (bots decide for themselves with 'bots giveitem'); 'cage' cages the bot outright")
    fun useItem(@Context sender: CommandSender, @Arg item: String) {
        if (!allowed(sender)) return
        BotManager.debug = true
        val items = dev.betrix.superSmashMobsBrawl.items.ItemService
        val bot = BotManager.onlineBots().firstOrNull {
            it.gameMode == org.bukkit.GameMode.SURVIVAL && it.world.name.startsWith("ssmbworld_") && !it.isInsideVehicle
        } ?: run { plugin.logger.info("[useitem] no bot in a match"); return }
        if (item == "cage") {
            items.arena(bot)?.effects?.cage(bot)
            plugin.logger.info("[useitem] caged ${bot.name}")
            return
        }
        if (item == "unseen") {
            // What Shadow Walk does to the gear of a player with the pack (a bot has none, so it is done by hand here).
            val gear = dev.betrix.superSmashMobsBrawl.items.UnseenGear
            plugin.logger.info("[unseen] ${bot.name} as it is: ${gear.describe(bot)}")
            gear.wear(bot)
            plugin.logger.info("[unseen] ${bot.name} unseen:   ${gear.describe(bot)}")
            gear.wear(bot)
            gear.shed(bot)
            plugin.logger.info("[unseen] ${bot.name} seen again: ${gear.describe(bot)}")
            return
        }
        if (item == "drain") {
            // A Flying Car with a quarter of a tank, left standing: it should begin to fill after ten seconds.
            for (slot in 0..35) if (items.kind(bot.inventory.getItem(slot)) != null) bot.inventory.setItem(slot, null)
            val car = dev.betrix.superSmashMobsBrawl.items.ArenaItem.FLYING_CAR
            val given = items.give(bot, car)
            val slot = (0..8).firstOrNull { items.kind(bot.inventory.getItem(it)) == car } ?: return
            val left = items.charge(bot, slot, -(car.uses - 10))
            plugin.logger.info("[useitem] a Flying Car -> ${bot.name} (given=$given), drained to $left seconds of fuel")
            return
        }
        if (item == "parked") {
            // A Flying Car hanging still while its driver looks round, driven the way a player's is
            // (by the look the server holds for them, set here exactly as a look packet from a
            // player in a vehicle sets it). What is counted is what the server then tells the
            // driver's game about the way the minecart faces: first left to itself, then with the
            // plugin telling it every tick.
            for (slot in 0..35) if (items.kind(bot.inventory.getItem(slot)) != null) bot.inventory.setItem(slot, null)
            val car = dev.betrix.superSmashMobsBrawl.items.ArenaItem.FLYING_CAR
            items.give(bot, car)
            val slot = (0..8).firstOrNull { items.kind(bot.inventory.getItem(it)) == car } ?: return
            bot.inventory.heldItemSlot = slot
            val effects = dev.betrix.superSmashMobsBrawl.items.ItemEffects
            effects.handDriven += bot.uniqueId
            val driver = (bot as org.bukkit.craftbukkit.entity.CraftPlayer).handle
            var driven: dev.betrix.superSmashMobsBrawl.items.ItemEffects.Car? = null
            var cart: net.minecraft.world.entity.Entity? = null
            var stood = org.bukkit.util.Vector()
            var told = 0
            var waited = 0
            var tick = 0
            var look = bot.location.yaw
            var meddled = 0
            var wrong = 0
            val phase = 60
            val pending = java.util.concurrent.atomic.DoubleAdder()
            val keySteps = java.util.concurrent.atomic.AtomicInteger()
            var keyed = 0.0
            var lookAtKeys = 0f
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, java.util.function.Consumer { task ->
                val car = driven ?: run {
                    // Not in yet: an item just used leaves the hand busy for a moment, so it is tried until it takes.
                    val got = effects.cars[bot.uniqueId] ?: run { bot.inventory.heldItemSlot = slot; items.use(bot); effects.cars[bot.uniqueId] }
                    if (got == null) {
                        if (++waited > 80 || !bot.isOnline) {
                            effects.handDriven -= bot.uniqueId
                            plugin.logger.info("[cartest] ${bot.name} could not get into a Flying Car here")
                            task.cancel()
                        }
                        return@Consumer
                    }
                    driven = got
                    cart = (got.cart as org.bukkit.craftbukkit.entity.CraftEntity).handle
                    stood = got.at.clone()
                    look = bot.location.yaw
                    effects.explicitTurns = false
                    dev.betrix.superSmashMobsBrawl.bots.nms.FakeConnection.sniff = { connection, packet ->
                        if (connection === driver.connection.connection) {
                            if (packet is net.minecraft.network.protocol.game.ClientboundMoveEntityPacket &&
                                packet.hasRotation() && packet.getEntity(driver.level()) === cart) told++
                            // What A and D send: "look this much further round". (From the steering timer, not the game's thread.)
                            if (packet is net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket && packet.relativeY()) {
                                pending.add(packet.yRot().toDouble()); keySteps.incrementAndGet()
                            }
                        }
                    }
                    plugin.logger.info("[cartest] ${bot.name} in a Flying Car at %.1f %.1f %.1f after $waited ticks, standing, looking round at 6 degrees a tick".format(stood.x, stood.y, stood.z))
                    got
                }
                val driven = car
                val gone = effects.cars[bot.uniqueId] !== driven
                if (tick > 0 && !gone) {
                    // Is the look still what it was set to a tick ago, and did the car turn to it in the meantime?
                    if (kotlin.math.abs(net.minecraft.util.Mth.wrapDegrees(bot.location.yaw - look)) > .01f) meddled++
                    if (kotlin.math.abs(net.minecraft.util.Mth.wrapDegrees(driven.cart.location.yaw - (look - 90f))) > .01f) wrong++
                }
                if (tick == phase || tick == phase * 2 || gone) {
                    plugin.logger.info("[cartest] ${if (tick <= phase) "left to the server" else "told every tick"}: the driver's game was told the minecart had turned $told times in $phase ticks; " +
                        "cart facing %.0f for a look of %.0f (wants %.0f); wrong on $wrong ticks, look changed by something else on $meddled; the car moved %.2f blocks".format(
                            driven.cart.location.yaw, look, net.minecraft.util.Mth.wrapDegrees(look - 90f), driven.at.distance(stood)))
                    told = 0; wrong = 0; meddled = 0
                    effects.explicitTurns = true
                }
                // Then the D key, held for two seconds and let go: what the driver's game is told to
                // turn by is what a game does with it (looks that much further round, and says so).
                val hold = 40
                val settle = 10
                if (tick == phase * 2 && !gone) {
                    effects.heldTurn[bot.uniqueId] = dev.betrix.superSmashMobsBrawl.items.CarRules.turnWanted(left = false, right = true)
                    pending.reset(); keySteps.set(0); keyed = 0.0; lookAtKeys = look
                }
                if (tick == phase * 2 + hold) effects.heldTurn[bot.uniqueId] = 0.0
                if (tick >= phase * 2 + hold + settle || gone) {
                    if (!gone) plugin.logger.info(("[cartest] D held for $hold ticks: the driver's game was told to look further round ${keySteps.get()} times, %.0f degrees in all " +
                        "(wants about %.0f); the look went from %.0f to %.0f, cart facing %.0f (wants %.0f); wrong on $wrong ticks; the car moved %.2f blocks").format(
                        keyed, dev.betrix.superSmashMobsBrawl.items.CarRules.TURN * hold / 20, lookAtKeys, look, driven.cart.location.yaw,
                        net.minecraft.util.Mth.wrapDegrees(look - 90f), driven.at.distance(stood)))
                    dev.betrix.superSmashMobsBrawl.bots.nms.FakeConnection.sniff = null
                    effects.explicitTurns = true
                    effects.handDriven -= bot.uniqueId
                    effects.heldTurn -= bot.uniqueId
                    if (!gone) items.arena(bot)?.effects?.leaveCar(bot)
                    task.cancel()
                    return@Consumer
                }
                if (tick < phase * 2) look = net.minecraft.util.Mth.wrapDegrees(look + 6f)
                else pending.sumThenReset().let { by -> keyed += by; look = net.minecraft.util.Mth.wrapDegrees(look + by.toFloat()) }
                driver.absSnapTo(driver.x, driver.y, driver.z, look, 0f)
                tick++
            }, 1L, 1L)
            return
        }
        if (item == "trap") {
            // A trap set where the bot stands: it is on it, so it is who gets caged.
            items.arena(bot)?.effects?.cageTrap(bot.location)
            plugin.logger.info("[useitem] a cage trap set under ${bot.name}")
            return
        }
        val kind = dev.betrix.superSmashMobsBrawl.items.ArenaItem.parse(item) ?: run { plugin.logger.info("[useitem] no such item: $item"); return }
        for (slot in 0..35) if (items.kind(bot.inventory.getItem(slot)) != null) bot.inventory.setItem(slot, null)
        val given = items.give(bot, kind)
        val slot = (0..8).firstOrNull { items.kind(bot.inventory.getItem(it)) == kind }
        if (slot != null) bot.inventory.heldItemSlot = slot
        val health = bot.health
        val used = slot != null && items.use(bot, kind == dev.betrix.superSmashMobsBrawl.items.ArenaItem.SMASHER)
        plugin.logger.info("[useitem] ${kind.label} -> ${bot.name}: given=$given used=$used, health %.1f -> %.1f, hand now ${slot?.let { bot.inventory.getItem(it)?.type } ?: "empty"}, uses left ${slot?.let { items.uses(bot.inventory.getItem(it)) } ?: 0}"
            .format(health, bot.health))
    }

    @Execute(name = "clear")
    @Description("Remove all AI bots")
    fun clear(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val n = BotManager.onlineBots().size
        BotManager.despawnAll()
        sender.sendMessage("Removed $n bots.")
    }

    @Execute(name = "game")
    @Description("Start a bots-only game")
    fun game(@Context sender: CommandSender, @Arg minigame: String, @Arg count: Int) =
        startGame(sender, minigame, count, null)

    @Execute(name = "game")
    @Description("Start a bots-only game with one difficulty")
    fun gameWithDifficulty(
        @Context sender: CommandSender,
        @Arg minigame: String,
        @Arg count: Int,
        @Arg difficulty: String,
    ) = startGame(sender, minigame, count, if (difficulty == "any") null else BotDifficulty.parse(difficulty))

    @Execute(name = "game")
    @Description("Start a bots-only game on a specific map (difficulty 'any' for mixed)")
    fun gameOnMap(
        @Context sender: CommandSender,
        @Arg minigame: String,
        @Arg count: Int,
        @Arg difficulty: String,
        @Arg map: String,
    ) = startGame(sender, minigame, count, if (difficulty == "any") null else BotDifficulty.parse(difficulty), map)

    @Execute(name = "itemgame")
    @Description("Debug: a bots-only game with item drops every few seconds and movement logging on")
    fun itemGame(
        @Context sender: CommandSender,
        @Arg count: Int,
        @Arg difficulty: String,
        @Arg map: String,
        @Arg seconds: Int,
    ) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        BotManager.debug = true
        val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty),
            players = count, items = true, crystals = false, itemIntervalSeconds = seconds.coerceAtLeast(1))
        val bots = BotManager.startBotGame(def, count.coerceIn(2, 16), setup.difficulty, map, setup = setup)
        sender.sendMessage("Item game: ${bots.joinToString { it.name }}")
    }

    @Execute(name = "balance")
    @Description("Debug: a long run of bots-only free-for-alls with items on, several at a time, recorded for an item balance report. drops is 'real' (by rarity) or 'equal' (every item as often as any other); without is 'none' or item ids with commas. Progress and the end are logged as [balance]")
    fun balance(
        @Context sender: CommandSender,
        @Arg run: String,
        @Arg matches: Int,
        @Arg concurrent: Int,
        @Arg players: Int,
        @Arg difficulty: String,
        @Arg drops: String,
        @Arg seconds: Int,
        @Arg lives: Int,
        @Arg without: String,
    ) {
        if (!allowed(sender)) return
        val left = if (without.equals("none", true)) emptySet() else without.split(',').mapNotNull { dev.betrix.superSmashMobsBrawl.items.ArenaItem.parse(it.trim()) }.toSet()
        sender.sendMessage(dev.betrix.superSmashMobsBrawl.bots.BalanceRunner.start(dev.betrix.superSmashMobsBrawl.bots.BalanceRunner.Plan(
            run.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "run" }, matches.coerceIn(1, 5000), concurrent.coerceIn(1, 5),
            players.coerceIn(2, 16), if (difficulty == "any") null else BotDifficulty.parse(difficulty), drops.equals("equal", true),
            seconds.coerceAtLeast(1), lives.coerceIn(1, 8), left)))
    }

    @Execute(name = "balancestop")
    @Description("Debug: ends a balance run where it stands (matches still being played are not counted)")
    fun balanceStop(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        dev.betrix.superSmashMobsBrawl.bots.BalanceRunner.stop("stopped by hand")
    }

    @Execute(name = "itemreport")
    @Description("Debug: adds up the records of one or more balance runs (run names with commas, from this server's item-stats folder) into <name>.md and <name>.csv there")
    fun itemReport(@Context sender: CommandSender, @Arg asked: String, @Arg runs: String, @dev.rollczi.litecommands.annotations.join.Join("title") title: String) {
        if (!allowed(sender)) return
        val runner = dev.betrix.superSmashMobsBrawl.bots.BalanceRunner
        val report = dev.betrix.superSmashMobsBrawl.items.ItemReport
        // A report named after one of its own runs would write its table over that run's record
        // (both are <name>.csv, in the one folder): it is given a name of its own.
        val name = dev.betrix.superSmashMobsBrawl.items.ItemReport.fileName(asked, runs.split(','))
        if (name != asked) plugin.logger.info("[itemreport] '$asked' is the name of a run: the report is written as '$name', and the run's record is left as it is")
        val rows = runs.split(',').filter { it.isNotBlank() }.flatMapIndexed { index, run ->
            val file = runner.file(run.trim())
            if (!file.exists()) { plugin.logger.info("[itemreport] no record of a run called ${run.trim()} (${file.path})"); emptyList() }
            else file.useLines { report.parse(it, "$index:") }
        }
        val built = report.build(rows)
        val folder = runner.file("x").parentFile
        java.io.File(folder, "$name.md").writeText(report.markdown(title, built))
        java.io.File(folder, "$name.csv").writeText(report.csv(built))
        plugin.logger.info("[itemreport] $name: ${rows.size} events of ${built.totals.matches} matches -> ${java.io.File(folder, "$name.md").path}")
    }

    @Execute(name = "crystalgame")
    @Description("Debug: a bots-only game where a Smash Crystal of one rarity falls every few seconds (kit 'any' for mixed)")
    fun crystalGame(
        @Context sender: CommandSender,
        @Arg count: Int,
        @Arg difficulty: String,
        @Arg map: String,
        @Arg seconds: Int,
        @Arg kit: String,
        @Arg rarity: String,
    ) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val tier = dev.betrix.superSmashMobsBrawl.smash.SmashTier.entries.find { it.name.equals(rarity, true) }
            ?: return sender.sendMessage("Rarity is one of light, regular, super, ultra")
        BotManager.debug = true
        val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty),
            players = count, items = false, crystals = true, crystalIntervalSeconds = seconds.coerceAtLeast(1),
            enabledCrystalTiers = setOf(tier))
        val size = count.coerceIn(2, 16)
        val bots = BotManager.startBotGame(def, size, setup.difficulty, map,
            kits = if (kit == "any") emptyList() else List(size) { kit }, setup = setup)
        sender.sendMessage("Crystal game: ${bots.joinToString { it.name }}")
    }

    @Execute(name = "chatgame")
    @Description("Debug: a bots-only game with a chat personality (toxic, salty, chill, silent, random); the chat is written to the log")
    fun chatGame(
        @Context sender: CommandSender,
        @Arg count: Int,
        @Arg difficulty: String,
        @Arg map: String,
        @Arg personality: String,
    ) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val mode = dev.betrix.superSmashMobsBrawl.bots.BotPersonality.entries.find { it.name.equals(personality, true) }
            ?: return sender.sendMessage("Personality is one of toxic, salty, chill, silent, random")
        BotManager.debug = true
        val setup = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty),
            players = count, items = false, crystals = false, botPersonality = mode)
        val bots = BotManager.startBotGame(def, count.coerceIn(2, 16), setup.difficulty, map, setup = setup)
        sender.sendMessage("Chat game (${mode.label}): ${bots.joinToString { it.name }}")
    }

    @Execute(name = "teamgame")
    @Description("Debug: a bots-only Team-Ups game with a chat personality (toxic, salty, chill, silent, random); the first bot stands in for a player, and what the lobby has against it, the team-ups and the chat are written to the log")
    fun teamGame(
        @Context sender: CommandSender,
        @Arg count: Int,
        @Arg difficulty: String,
        @Arg map: String,
        @Arg personality: String,
    ) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val mode = dev.betrix.superSmashMobsBrawl.bots.BotPersonality.entries.find { it.name.equals(personality, true) }
            ?: return sender.sendMessage("Personality is one of toxic, salty, chill, silent, random")
        BotManager.debug = true
        // (The map may be given in one of its layouts, as for a chase test: desert@rev, aviation@small.)
        val setup = dev.betrix.superSmashMobsBrawl.bots.BotNavGen.shapeOf(map).apply(dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty),
            players = count, items = false, crystals = false, botPersonality = mode, teamUps = true))
        val bots = BotManager.startBotGame(def, count.coerceIn(3, 16), setup.difficulty, map.substringBefore('@'), setup = setup)
        BotManager.standIns.clear()
        bots.firstOrNull()?.let { BotManager.standIns += it.uniqueId }
        plugin.logger.info("[teamups] game (${mode.label}): ${bots.firstOrNull()?.name} stands in for the player against ${bots.drop(1).joinToString { it.name }}")
        sender.sendMessage("Team-Ups game (${mode.label}): ${bots.joinToString { it.name }}")
    }

    @Execute(name = "sidegame")
    @Description("Debug: a bots-only game of two teams (4 bots 2v2, 8 4v4, 16 8v8); the sides, every life lost and the side that wins are written to the log as [sides]")
    fun sideGame(@Context sender: CommandSender, @Arg count: Int, @Arg difficulty: String, @Arg map: String, @Arg personality: String, @Arg lives: Int) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val mode = dev.betrix.superSmashMobsBrawl.bots.BotPersonality.entries.find { it.name.equals(personality, true) }
            ?: return sender.sendMessage("Personality is one of toxic, salty, chill, silent, random")
        BotManager.debug = true
        val size = count.coerceIn(4, 16)
        val plain = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            difficulty = if (difficulty == "any") null else BotDifficulty.parse(difficulty),
            players = size, items = false, crystals = false, teams = true, lives = lives.coerceIn(1, 8), botPersonality = mode)
        // (The map may be "@random", for a match too big for the map one would have named.)
        val setup = if (map.startsWith("@")) plain else dev.betrix.superSmashMobsBrawl.bots.BotNavGen.shapeOf(map).apply(plain)
        val bots = BotManager.startBotGame(def, size, setup.difficulty, if (map.startsWith("@")) map else map.substringBefore('@'), setup = setup)
        sender.sendMessage("Two teams game: ${bots.joinToString { it.name }}")
    }

    @Execute(name = "modegame")
    @Description("Debug: a bots-only match of one of the other modes (dom, sw, sg) on one of its maps, or @random; items every <seconds> (0 for none). What the mode does is written to the log ([dom] for Domination)")
    fun modeGame(@Context sender: CommandSender, @Arg mode: String, @Arg map: String, @Arg difficulty: String, @Arg seconds: Int) =
        startModeGame(sender, mode, map, difficulty, seconds, 16)

    /** Seconds between Smash Crystals in the matches "bots modegame" starts; 0 for none (as it always was). */
    private var modeCrystals = 0

    @Execute(name = "modecrystals")
    @Description("Debug: the matches 'bots modegame' starts from now on have Smash Crystals this many seconds apart (in Skywars and Survival Games: the supply drop); 0 for none")
    fun modeCrystalsEvery(@Context sender: CommandSender, @Arg seconds: Int) {
        if (!allowed(sender)) return
        modeCrystals = seconds.coerceAtLeast(0)
        sender.sendMessage("Mode test matches: Smash Crystals ${if (modeCrystals > 0) "every $modeCrystals seconds" else "off"}")
    }

    /** The map modifiers of the matches "bots modegame" and "bots otherstart" start (the four eyes of Other Gamemodes); none unless "bots modemods" named some. */
    private var modeMods = dev.betrix.superSmashMobsBrawl.services.OtherGamemodes.Choice()

    @Execute(name = "modemods")
    @Description("Debug: the map modifiers of the matches 'bots modegame' and 'bots otherstart' start from now on: any of rev, left, right, big, small joined with + (rev+left+big), or off")
    fun modeModifiers(@Context sender: CommandSender, @Arg mods: String) {
        if (!allowed(sender)) return
        val parts = mods.lowercase().split('+', ',').map { it.trim() }.toSet()
        modeMods = dev.betrix.superSmashMobsBrawl.services.OtherGamemodes.Choice(
            reverse = if ("rev" in parts || "reverse" in parts) dev.betrix.superSmashMobsBrawl.services.ReverseMode.ON else dev.betrix.superSmashMobsBrawl.services.ReverseMode.OFF,
            reflect = if ("left" in parts) dev.betrix.superSmashMobsBrawl.services.ReflectMode.LEFT else if ("right" in parts) dev.betrix.superSmashMobsBrawl.services.ReflectMode.RIGHT
                else dev.betrix.superSmashMobsBrawl.services.ReflectMode.OFF,
            scale = if ("big" in parts) dev.betrix.superSmashMobsBrawl.services.MapScale.BIG else if ("small" in parts) dev.betrix.superSmashMobsBrawl.services.MapScale.SMALL
                else dev.betrix.superSmashMobsBrawl.services.MapScale.NORMAL)
        sender.sendMessage("Mode test matches: reverse ${modeMods.reverse.label}, reflect ${modeMods.reflect.label}, size ${modeMods.scale.label}")
    }

    @Execute(name = "modcheck")
    @Description("Debug: in every match of one of the other modes, whether what the map has is where the match thinks it is under its map modifiers: a floor under every place to start, a chest at every chest, the border, the beacons; logged as [modcheck]")
    fun modCheck(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames().filter { it.mode != null }) {
            val loaded = game.worldManager.getWorld() ?: continue
            val map = loaded.data; val world = loaded.world
            fun log(text: String) = plugin.logger.info("[modcheck] ${map.id} [${loaded.transform.key.ifEmpty { "as built" }}]: $text")
            runCatching {
                val border = world.worldBorder
                log("${game.mode?.label}; border ${"%.1f".format(border.center.x)} ${"%.1f".format(border.center.z)} size ${border.size.toInt()} (the map says ${map.worldBorderCenterX} ${map.worldBorderCenterZ} ${map.worldBorderSize.toInt()}); void ${map.voidLevel}; height ${world.minHeight}..${world.maxHeight}")
                // A place to start: something to stand on within two blocks under it, room for a body, inside the border.
                var floors = 0; var room = 0; var inside = 0
                val bad = ArrayList<String>()
                for (s in map.spawnPoints) {
                    val x = kotlin.math.floor(s.x).toInt(); val y = kotlin.math.floor(s.y).toInt(); val z = kotlin.math.floor(s.z).toInt()
                    val floor = (1..3).any { world.getBlockAt(x, y - it, z).type.isSolid }
                    val clear = !world.getBlockAt(x, y, z).type.isSolid && !world.getBlockAt(x, y + 1, z).type.isSolid
                    val within = border.isInside(org.bukkit.Location(world, s.x, s.y, s.z))
                    if (floor) floors++; if (clear) room++; if (within) inside++
                    if (!(floor && clear && within) && bad.size < 6) bad += "$x $y $z${if (!floor) " no floor" else ""}${if (!clear) " no room" else ""}${if (!within) " outside" else ""}"
                }
                val apart = map.spawnPoints.minOfOrNull { a -> map.spawnPoints.filter { it !== a }.minOfOrNull { kotlin.math.hypot(it.x - a.x, it.z - a.z) + kotlin.math.abs(it.y - a.y) } ?: 99.0 } ?: 0.0
                log("${map.spawnPoints.size} places to start: $floors with a floor, $room with room, $inside inside the border; the nearest two are ${"%.1f".format(apart)} apart${if (bad.isEmpty()) "" else "; wrong: $bad"}")
                if (map.chests.isNotEmpty()) {
                    var blocks = 0; var drawn = 0; var doubles = 0; var within = 0
                    val missing = ArrayList<String>()
                    for (c in map.chests) {
                        val block = world.getBlockAt(c.x.toInt(), c.y.toInt(), c.z.toInt())
                        val chest = block.type == org.bukkit.Material.CHEST || block.type == org.bukkit.Material.TRAPPED_CHEST
                        if (chest) blocks++ else if (missing.size < 6) missing += "${block.x} ${block.y} ${block.z} is ${block.type.name.lowercase()}"
                        if (chest && block.state is org.bukkit.block.Chest) drawn++
                        if (chest && (block.blockData as? org.bukkit.block.data.type.Chest)?.type != org.bukkit.block.data.type.Chest.Type.SINGLE) doubles++
                        if (border.isInside(block.location.add(.5, 0.0, .5))) within++
                    }
                    // (Twice the size a chest must not be eight: the seven blocks round each are counted.)
                    val extra = if (loaded.transform.scale != dev.betrix.superSmashMobsBrawl.services.MapScale.BIG) 0 else map.chests.sumOf { c ->
                        (0..7).count { n -> n != 0 && world.getBlockAt(c.x.toInt() + (n and 1), c.y.toInt() + (n shr 1 and 1), c.z.toInt() + (n shr 2)).type.name.endsWith("CHEST") } }
                    log("${map.chests.size} chests: $blocks are chest blocks, $drawn with what draws them, $doubles halves of a double chest, $within inside the border" +
                        (if (loaded.transform.scale == dev.betrix.superSmashMobsBrawl.services.MapScale.BIG) ", $extra more chest blocks beside them" else "") + if (missing.isEmpty()) "" else "; wrong: $missing")
                }
                (game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame)?.let { dom ->
                    log("${dom.beacons.size} beacons: " + dom.beacons.joinToString("; ") { b ->
                        "${b.name} at ${b.centre.blockX} ${b.centre.blockY} ${b.centre.blockZ}, ${b.rule.wool} wool and ${b.rule.size - b.rule.wool} glass, ${b.posts.size} posts" +
                            ", beacon block ${if ((-1..1).any { dy -> world.getBlockAt(b.centre.blockX, b.centre.blockY - 2 + dy, b.centre.blockZ).type == org.bukkit.Material.BEACON } ||
                                world.getBlockAt(b.centre.blockX - 1, b.centre.blockY - 4, b.centre.blockZ - 1).type == org.bukkit.Material.BEACON) "there" else "MISSING"}" })
                    log("kit villagers: ${map.kitSpots.size} spots, " + map.kitSpots.joinToString { s ->
                        val under = (1..3).any { world.getBlockAt(kotlin.math.floor(s.x).toInt(), kotlin.math.floor(s.y).toInt() - it, kotlin.math.floor(s.z).toInt()).type.isSolid }
                        "${s.x} ${s.y} ${s.z}${if (under) "" else " NO FLOOR"}" } + "; ${dom.status()}")
                }
                // Ways: everywhere a fighter gets to on foot and by jumping (the bots' own rules, the
                // mode's own jump) from each place to start. Half the size a doorway three blocks
                // high is one and a half: a base can be a room nobody leaves.
                val weak = (game.mode?.jumpScale ?: 1.0) < 1.0
                val terrain = dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain(world, map.voidLevel.toInt(),
                    if (weak) dev.betrix.superSmashMobsBrawl.bots.Mobility.WEAK_JUMPER else dev.betrix.superSmashMobsBrawl.bots.Mobility.JUMPER, loadChunks = true)
                val cap = if (game.mode == dev.betrix.superSmashMobsBrawl.services.OtherMode.SURVIVAL_GAMES) 20000 else 150000
                fun flood(from: dev.betrix.superSmashMobsBrawl.bots.RouteNode): Set<dev.betrix.superSmashMobsBrawl.bots.RouteNode> {
                    val seen = hashSetOf(from); val queue = ArrayDeque(listOf(from))
                    while (queue.isNotEmpty() && seen.size < cap) for (e in terrain.neighbours(queue.removeFirst())) if (seen.add(e.node)) queue.addLast(e.node)
                    return seen
                }
                fun near(set: Set<dev.betrix.superSmashMobsBrawl.bots.RouteNode>, x: Double, y: Double, z: Double, reach: Double) =
                    set.any { kotlin.math.hypot(it.x + .5 - x, it.z + .5 - z) <= reach && kotlin.math.abs(it.y - y) <= reach }
                val starts = map.spawnPoints.map { s -> terrain.surface(kotlin.math.floor(s.x).toInt(), kotlin.math.floor(s.z).toInt(), s.y, 1.5, 3.0) }
                val dom = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame
                if (dom != null) {
                    // (One flood for each base: the first place to start of each half of the list.)
                    val text = listOf(0, map.spawnPoints.size / 2).mapNotNull { i -> starts.getOrNull(i)?.let { i to flood(it) } }.joinToString("; ") { (i, set) ->
                        val got = dom.beacons.filter { b -> near(set, b.centre.x, b.centre.y, b.centre.z, if (loaded.transform.scale == dev.betrix.superSmashMobsBrawl.services.MapScale.BIG) 6.0 else 3.0) }
                        "from start ${i + 1}: ${set.size} blocks, ${got.size} of ${dom.beacons.size} points${if (got.size == dom.beacons.size) "" else " (NOT ${dom.beacons.filter { it !in got }.joinToString { it.name }})"}, " +
                            "${starts.count { it != null && it in set }} of ${starts.size} places to start, ${map.kitSpots.count { near(set, it.x, it.y, it.z, 4.0) }} of ${map.kitSpots.size} kit villagers" }
                    log("ways: $text")
                } else {
                    // (Each place to start by itself: how far it gets, and whether to a chest.)
                    val floods = starts.map { it?.let(::flood) ?: emptySet() }
                    val sizes = floods.map { it.size }.sorted()
                    val chestless = floods.count { set -> map.chests.none { c -> near(set, c.x + .5, c.y, c.z + .5, 2.5) } }
                    log("ways: from each place to start ${sizes.firstOrNull()} to ${sizes.lastOrNull()} blocks (the cap is $cap); ${starts.count { it == null }} with nothing to stand on; $chestless that get to no chest")
                }
            }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        }
    }

    @Execute(name = "modegameof")
    @Description("Debug: as modegame, with the number of players picked in Game Settings (2, 4, 8 or 16): a share of the mode's own size")
    fun modeGameOf(@Context sender: CommandSender, @Arg mode: String, @Arg map: String, @Arg difficulty: String, @Arg seconds: Int, @Arg players: Int) =
        startModeGame(sender, mode, map, difficulty, seconds, players)

    @Execute(name = "flaptest")
    @Description("Debug: in every Skywars or Survival Games match a fighter is made a Chicken, put in the air and flaps as often as the game lets it; the bar before and after each flap is logged as [mode]")
    fun flapTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val def = dataService.getKit("chicken") ?: return sender.sendMessage("No chicken kit")
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        for (game in minigameService.activeMinigames().filter { it.mode?.weakened == true && it.getState() == dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS }) {
            val fighter = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            fun log(text: String) = plugin.logger.info("[mode] flap test, ${BotManager.displayNameOf(fighter)}: $text")
            runCatching {
                kits.playerSelectKit(fighter, def)
                (game.kitHandler as? dev.betrix.superSmashMobsBrawl.minigames.DefaultKitHandler)?.forget(fighter)
                game.kitHandler.removeKitFromPlayer(fighter)
                fighter.inventory.clear()
                game.kitHandler.assignKitToPlayer(fighter)
                kits.getKitForPlayer(fighter)?.startPassives()
                val flap = kits.getKitForPlayer(fighter)?.jumpPassive() as? dev.betrix.superSmashMobsBrawl.passives.FlapPassive
                    ?: return@runCatching log("is ${kits.getKitForPlayer(fighter)?.id} with ${kits.getKitForPlayer(fighter)?.jumpPassive()?.let { it::class.simpleName }}: no flaps to try")
                fighter.exp = 1f
                fun bar() = "bar ${"%.0f".format(fighter.exp * 100)}%, flaps left ${flap.flapsLeft()} of ${flap.capacity()}"
                log("a Chicken in ${game.mode?.label}: ${bar()}")
                var flaps = 0
                while (flaps < 10 && flap.flapNow()) { flaps++; log("flap $flaps -> ${bar()}") }
                log("no more after $flaps flaps: ${bar()}")
            }.onFailure { log("failed: $it") }
        }
    }

    @Execute(name = "optest")
    @Description("Debug: in every match that is on, one bot stands in for a player with OP Mode 'on' (or 'off': the same things with the switch off). Every kind of air jump is pressed ten times without landing, each Smash Crystal and some items are used three times, the backpack's page is turned and its clicks tried; what was made, kept and used up is logged as [op]")
    fun opTest(@Context sender: CommandSender, @Arg how: String) {
        if (!allowed(sender)) return
        val on = how.equals("on", true)
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val op = dev.betrix.superSmashMobsBrawl.services.OpMode
        val smash = dev.betrix.superSmashMobsBrawl.smash.SmashService
        val items = dev.betrix.superSmashMobsBrawl.items.ItemService
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        val starKey = dev.betrix.superSmashMobsBrawl.smash.SmashItems.STAR
        val integer = org.bukkit.persistence.PersistentDataType.INTEGER
        val string = org.bukkit.persistence.PersistentDataType.STRING
        val abilityKey = org.bukkit.NamespacedKey(plugin, "abilityId")
        val inProgress = dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS
        BotManager.debug = true
        for (game in minigameService.activeMinigames().filter { it.getState() == inProgress }) {
            val fighter = game.allPlayers().mapNotNull { it.player }
                .firstOrNull { BotManager.isBot(it) && it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            val id = fighter.uniqueId
            val inv = fighter.inventory
            val chest = game.mode?.weakened == true
            val where = "${game.mode?.label ?: if (game.sandbox) "the sandbox" else "a normal match"}, OP Mode ${if (on) "on" else "off"}, ${BotManager.displayNameOf(fighter)}"
            fun log(text: String) = plugin.logger.info("[op] test, $where: $text")
            val firstKit = kits.getKitForPlayer(fighter)?.id ?: continue
            val home = fighter.location.clone()
            BotManager.brainOf(fighter)?.passive = true
            if (on) op.testers += id else op.testers -= id
            op.switched(fighter, on)

            // One thing after another, so many ticks after the last; all of it stops if the match does.
            var at = 0L
            var over = false
            fun then(wait: Long, run: () -> Unit) {
                at += wait
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    if (over) return@Runnable
                    if (!fighter.isOnline || minigameService.getMinigameForPlayer(fighter) !== game || game.getState() != inProgress) {
                        over = true; op.testers -= id
                        log("stopped early: the match is over, or the fighter is out of it")
                        return@Runnable
                    }
                    runCatching(run).onFailure { log("FAILED: $it"); it.printStackTrace() }
                }, at)
            }
            // (Nothing the other bots do ends the test: the fighter is patched up every tick.)
            object : org.bukkit.scheduler.BukkitRunnable() {
                override fun run() {
                    if (over || !fighter.isOnline) return cancel()
                    if (fighter.gameMode != org.bukkit.GameMode.SURVIVAL) return
                    fighter.health = fighter.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
                    fighter.foodLevel = 20
                }
            }.runTaskTimer(plugin, 0L, 1L)

            fun open(slot: Int) = inv.getItem(slot).let { it == null || it.type.isAir }
            /** The thing in [from] is in the hand, as a number key puts it there; the hotbar slot it is in now. */
            fun toHand(from: Int): Int? {
                // (A full hotbar: it changes places with what is in the last slot, as a number key does.)
                val hand = if (from <= 8) from else (0..8).firstOrNull(::open) ?: 8
                if (hand != from) { val there = inv.getItem(hand); inv.setItem(hand, inv.getItem(from)); inv.setItem(from, there) }
                inv.heldItemSlot = hand
                return hand
            }
            fun putBack(hand: Int, from: Int) { if (hand != from && !open(hand) && open(from)) { inv.setItem(from, inv.getItem(hand)); inv.setItem(hand, null) } }
            fun rightClick() = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerInteractEvent(fighter, org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
                inv.itemInMainHand.takeIf { !it.type.isAir }, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND))
            fun become(kit: String): dev.betrix.superSmashMobsBrawl.kits.BrawlKit? {
                val def = dataService.getKit(kit) ?: return null
                smash.clear(fighter)
                kits.playerSelectKit(fighter, def)
                (game.kitHandler as? dev.betrix.superSmashMobsBrawl.minigames.DefaultKitHandler)?.forget(fighter)
                game.kitHandler.removeKitFromPlayer(fighter)
                inv.clear()
                game.kitHandler.assignKitToPlayer(fighter)
                return kits.getKitForPlayer(fighter)?.also { it.startPassives() }
            }
            /** A crystal's power is over, as it is when its time or its uses are up (a form gives the hotbar back). */
            fun endPowers() {
                smash.session(fighter)?.let { s ->
                    s.powers.values.toList().forEach { p -> s.moves.end(p); p.summons.toList().forEach { it.remove() }; s.powers.remove(p.spec.key) }
                    s.rebuild()
                }
            }
            /** The backpack is turned to the page [key] is on. */
            fun find(key: String) { var turns = 0; while (op.held(fighter)[key] == null && turns++ < op.pagesOf(fighter)) op.turnNow(fighter) }

            // ---- the air jump of every kind of kit: the jump key pressed ten times, 4 ticks apart, high over the map
            val jumpKits = listOf("double_jump", "flap", "spider_leap", "goated_leap", "wolf_jump", "villager_jump").mapNotNull { passive ->
                dataService.getAllKits().firstOrNull { it.userFacing && it.passives.any { p -> p.id == passive } }?.let { passive to it.id }
            }
            for ((passive, kitId) in jumpKits) {
                var jump: dev.betrix.superSmashMobsBrawl.passives.DoubleJumpPassive? = null
                var before = 0; var worst = 0.0; var refused = 0
                then(8) {
                    val kit = become(kitId) ?: return@then log("air jump $passive: no kit $kitId")
                    jump = kit.jumpPassive() ?: return@then log("air jump $passive: $kitId has none")
                    fighter.teleport(home.clone().add(0.0, 60.0, 0.0).also { it.y = it.y.coerceAtMost(fighter.world.maxHeight - 12.0) })
                    fighter.velocity = org.bukkit.util.Vector()
                    if (passive == "flap") fighter.exp = 1f
                    before = jump!!.jumpsMade
                }
                repeat(10) {
                    then(4) {
                        val made = jump ?: return@then
                        // (A real game's jump key does nothing in the air unless the server has allowed flight: that is how the game asks for an air jump.)
                        if (!fighter.allowFlight) { refused++; return@then }
                        val want = made.launchVelocity(fighter.location.direction)
                        val count = made.jumpsMade
                        org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerToggleFlightEvent(fighter, true))
                        if (made.jumpsMade > count) worst = maxOf(worst, fighter.velocity.distance(want)) else refused++
                    }
                }
                then(2) {
                    val made = jump ?: return@then
                    log("air jump $passive (as $kitId): ${made.jumpsMade - before} of 10 presses made a jump without landing, $refused did nothing; " +
                        "each jump off the kit's own by at most ${"%.3f".format(java.util.Locale.US, worst)}" + (if (passive == "flap") "; bar ${"%.0f".format(fighter.exp * 100)}%" else "") +
                        "; ${"%.0f".format(fighter.location.y - home.y)} blocks over where it started")
                    fighter.teleport(home); fighter.velocity = org.bukkit.util.Vector()
                }
            }

            // ---- what is handed out
            then(8) { become(firstKit); fighter.teleport(home) }
            then(14) {
                val held = op.held(fighter)
                log("as $firstKit: ${held.size} things handed out, page ${op.pageOf(fighter) + 1} of ${op.pagesOf(fighter)}: ${held.entries.sortedBy { it.value }.joinToString { "${it.value} ${it.key}" }}; " +
                    "hotbar ${(0..8).joinToString(" ") { inv.getItem(it)?.type?.name?.lowercase() ?: "-" }}; slot 35 ${inv.getItem(35)?.type?.name?.lowercase() ?: "-"}; " +
                    "helmet ${inv.helmet?.type?.name?.lowercase() ?: "-"}; carried that lasts ${dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.of(fighter).map { it.id }}")
            }
            // The clicks a player makes in their own inventory: what may be picked up, and the book that turns the page.
            then(4) {
                fun allowedClick(raw: Int): Boolean {
                    val click = org.bukkit.event.inventory.InventoryClickEvent(fighter.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, raw,
                        org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL)
                    org.bukkit.Bukkit.getPluginManager().callEvent(click)
                    return !click.isCancelled
                }
                fun said(free: Boolean) = if (free) "can be picked up" else "is locked"
                val handed = (9..34).firstOrNull { op.isSupply(inv.getItem(it)) }
                val tool = (0..8).firstOrNull { inv.getItem(it)?.let { item -> chestLoot.of(item) == null && item.itemMeta?.persistentDataContainer?.has(abilityKey, string) == true } == true }
                val page = op.pageOf(fighter)
                val first = op.held(fighter).keys
                val book = if (inv.getItem(35)?.type == org.bukkit.Material.BOOK) said(allowedClick(35)) else "is not there"
                log("clicks in the inventory: a handed-out thing in the backpack ${handed?.let { said(allowedClick(it)) } ?: "(there is none)"}; " +
                    "the kit's tool in the hotbar ${tool?.let { said(allowedClick(36 + it)) } ?: "(there is none)"}; the page book $book, and its click turned page ${page + 1} to ${op.pageOf(fighter) + 1} of ${op.pagesOf(fighter)}; " +
                    "on that page ${op.held(fighter).keys.count { it !in first }} things that were not on the first")
            }
            // What is worn rather than held does not wear off (the normal game; with the switch on).
            if (!chest && on) then(4) {
                val tools = (0..8).mapNotNull { inv.getItem(it) }.filter { it.itemMeta?.persistentDataContainer?.has(abilityKey, string) == true }
                val ids = tools.filter { it.type.name.startsWith("DIAMOND_") }.mapNotNull { it.itemMeta?.persistentDataContainer?.get(abilityKey, string) }
                ids.forEach { ability -> repeat(6) { items.beginCast(fighter, ability) } }
                repeat(6) { dev.betrix.superSmashMobsBrawl.items.DiamondHelmet.hit(fighter) }
                log("upgrades after six casts with each tool and six hits taken: tools ${(0..8).mapNotNull { inv.getItem(it) }.filter { it.itemMeta?.persistentDataContainer?.has(abilityKey, string) == true }.map { it.type.name.lowercase() }}, " +
                    "next cast ${ids.map { items.nextCastScale(fighter, it) }} times the kit's own, Armor Upgrade hits left ${dev.betrix.superSmashMobsBrawl.items.DiamondHelmet.hitsRemaining(fighter)}")
            }

            // ---- each Smash Crystal: in the hand, clicked, its power ended, clicked again, three times
            for (tier in dev.betrix.superSmashMobsBrawl.smash.SmashTier.entries) {
                var hand = -1; var from = -1; var used = 0; var again = "not tried"
                fun stars() = (0 until inv.size).count { inv.getItem(it)?.itemMeta?.persistentDataContainer?.get(starKey, integer) == tier.ordinal }
                fun spec() = kits.getKitForPlayer(fighter)?.id?.takeIf { kit -> dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.specs.any { it.kit == kit } }
                    ?.let { dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.get(it, tier) }
                then(6) {
                    endPowers()
                    if (spec() == null) return@then log("crystal ${tier.name.lowercase()}: $firstKit has no crystals")
                    // (With the switch off there is none in the inventory: one is given, as a crystal that is picked up.)
                    if (!on) { smash.clear(fighter); smash.giveStar(fighter, tier) } else find("star:${tier.ordinal}")
                    from =(0..35).firstOrNull { inv.getItem(it)?.itemMeta?.persistentDataContainer?.get(starKey, integer) == tier.ordinal } ?: -1
                    if (from < 0) return@then log("crystal ${tier.name.lowercase()}: not in the inventory")
                    hand = toHand(from) ?: return@then log("crystal ${tier.name.lowercase()}: no free slot in the hotbar")
                }
                repeat(3) { round ->
                    then(if (round == 0) 2 else 24) {
                        val power = spec() ?: return@then
                        if (hand < 0) return@then
                        endPowers()
                        inv.heldItemSlot = hand
                        rightClick()
                        if (smash.has(fighter, power.key)) used++
                    }
                    // (A held button clicks again four ticks later: that is not the power started over.)
                    if (round == 0 && on) then(4) {
                        val power = spec() ?: return@then
                        if (hand < 0 || smash.session(fighter)?.form() != null) return@then
                        val running = smash.session(fighter)?.powers?.get(power.key)
                        inv.heldItemSlot = hand
                        rightClick()
                        again = if (smash.session(fighter)?.powers?.get(power.key) === running) "did not start it over" else "started it over"
                    }
                }
                then(24) {
                    val power = spec() ?: return@then
                    if (hand < 0) return@then
                    endPowers()
                    log("crystal ${tier.name.lowercase()} (${power.name}, ${power.kind.name.lowercase()}): $used of 3 clicks started its power; a click 4 ticks after the first $again; " +
                        "of that crystal in the inventory afterwards: ${stars()}")
                    if (on) putBack(hand, from)
                }
            }
            then(4) { endPowers(); smash.clear(fighter) }

            // ---- arena items (the normal game, the sandbox, Domination): in the hand and clicked three times
            if (!chest) for (kind in listOf(dev.betrix.superSmashMobsBrawl.items.ArenaItem.SPEED, dev.betrix.superSmashMobsBrawl.items.ArenaItem.JETPACK,
                dev.betrix.superSmashMobsBrawl.items.ArenaItem.FIRST_AID_KIT, dev.betrix.superSmashMobsBrawl.items.ArenaItem.FRAG_GRENADE)) {
                var hand = -1; var from = -1; var before = 0
                val after = ArrayList<String>()
                then(10) {
                    if (on) find("item:${kind.id}") else if (!items.give(fighter, kind)) log("item ${kind.id}: could not be given")
                    from = (0..35).firstOrNull { items.kind(inv.getItem(it)) == kind } ?: -1
                    if (from < 0) return@then log("item ${kind.id}: not in the inventory")
                    hand = toHand(from) ?: return@then log("item ${kind.id}: no free slot in the hotbar")
                    before = items.uses(inv.getItem(hand))
                }
                repeat(3) {
                    then(12) {
                        if (hand < 0) return@then
                        inv.heldItemSlot = hand
                        val had = items.kind(inv.itemInMainHand) == kind
                        rightClick()
                        after += if (!had) "nothing in the hand" else (if (items.coolingDown(fighter)) "used" else "not used") + ", " +
                            (if (items.kind(inv.getItem(hand)) == kind) "${items.uses(inv.getItem(hand))} uses left" else "gone")
                    }
                }
                then(2) {
                    if (hand < 0) return@then
                    log("item ${kind.id} ($before uses to begin with): three clicks -> $after; of it in the inventory afterwards: ${(0..35).count { items.kind(inv.getItem(it)) == kind }}")
                    if (on) putBack(hand, from) else (0..35).forEach { if (items.kind(inv.getItem(it)) == kind) inv.setItem(it, null) }
                }
            }

            // ---- chest items (Skywars and Survival Games): one that is thrown, one that is held, one that stacks
            if (chest) for (thing in listOf(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.THROWABLE_TNT, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.INFERNO_STAFF,
                dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.SAFE_TELEPORT)) {
                var hand = -1; var from = -1
                val seen = ArrayList<String>()
                fun left(slot: Int) = inv.getItem(slot)?.takeIf { chestLoot.of(it) == thing }?.let { if (chestLoot.usesLeft(it) > 0) "${chestLoot.usesLeft(it)} uses" else "x${it.amount}" } ?: "gone"
                then(10) {
                    if (on) find("loot:${thing.id}") else (9..34).firstOrNull(::open)?.let { inv.setItem(it, chestLoot.stack(thing, 2)) }
                    from = (0..35).firstOrNull { chestLoot.of(inv.getItem(it)) == thing } ?: -1
                    if (from < 0) return@then log("chest item ${thing.id}: not in the inventory")
                    hand = toHand(from) ?: return@then log("chest item ${thing.id}: no free slot in the hotbar")
                    seen += left(hand)
                }
                repeat(3) { then(12) { if (hand >= 0) { inv.heldItemSlot = hand; rightClick(); seen += left(hand) } } }
                then(8) {
                    if (hand < 0) return@then
                    log("chest item ${thing.id}: to begin with, then after each of three clicks -> $seen")
                    if (on) putBack(hand, from) else (0..35).forEach { if (chestLoot.of(inv.getItem(it)) == thing) inv.setItem(it, null) }
                }
            }
            if (chest && on) {
                var slot = -1
                then(6) {
                    find("loot:snowballs")
                    slot = op.held(fighter)["loot:snowballs"] ?: return@then log("snowballs: not handed out")
                    inv.getItem(slot)?.let { it.amount = 3; inv.setItem(slot, it) }
                }
                then(8) { if (slot >= 0) log("snowballs: 3 left in the stack, and 8 ticks later ${inv.getItem(slot)?.amount ?: 0}") }
            }

            // ---- a new life, and the end
            if (on) {
                var key = ""; var hand = -1
                then(6) {
                    // (Something fetched into the hotbar is there again after a death.)
                    key = if (chest) "loot:diamond_sword" else "item:speed"
                    find(key)
                    val from = op.held(fighter)[key] ?: return@then log("a new life: $key is not handed out")
                    hand = toHand(from) ?: return@then
                }
                then(8) { dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent.call(fighter, dev.betrix.superSmashMobsBrawl.events.DeathReason.Damage) }
                then(2) { log("the tick after a death: ${(0 until inv.size).count { op.isSupply(inv.getItem(it)) }} handed-out things in the inventory, " +
                    "${fighter.world.getEntitiesByClass(org.bukkit.entity.Item::class.java).count { op.isSupply(it.itemStack) }} lying in the world") }
                // (Ten seconds on: a new life where the match has one, out of it where it has not.)
                then(200) {
                    val back = fighter.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(fighter)
                    log("ten seconds after the death: ${if (back) "alive again" else "out of the match"}, ${op.held(fighter).size} things handed out on page ${op.pageOf(fighter) + 1}; " +
                        "$key had been fetched into slot $hand, and there now: ${if (hand >= 0) op.held(fighter).entries.firstOrNull { it.value == hand }?.key ?: inv.getItem(hand)?.type?.name?.lowercase() ?: "nothing" else "-"}")
                }
            }
            then(10) { log("counts for the lobby's boards: ${op.counts(id)}") }
            then(2) { op.testers -= id }
            then(8) {
                log("with the switch off again: ${(0 until inv.size).count { op.isSupply(inv.getItem(it)) || inv.getItem(it)?.type == org.bukkit.Material.BOOK }} handed-out things left in the inventory; test over")
                over = true
                BotManager.brainOf(fighter)?.passive = false
            }
        }
    }

    @Execute(name = "opstate")
    @Description("Debug: for every fighter that has something of OP Mode's in the inventory, what and where; logged as [op]")
    fun opState(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val op = dev.betrix.superSmashMobsBrawl.services.OpMode
        for (game in minigameService.activeMinigames()) for (fighter in game.allPlayers().mapNotNull { it.player }) {
            val held = op.held(fighter)
            if (!op.supplied(fighter) && fighter.inventory.contents.none { op.isSupply(it) }) continue
            plugin.logger.info("[op] ${BotManager.displayNameOf(fighter)} in ${game.mode?.label ?: "a normal match"}: handed out ${op.supplied(fighter)}, page ${op.pageOf(fighter) + 1} of ${op.pagesOf(fighter)}, " +
                "${held.size} things: ${held.entries.sortedBy { it.value }.joinToString { "${it.value} ${it.key}" }}; hotbar ${(0..8).joinToString(" ") { fighter.inventory.getItem(it)?.type?.name?.lowercase() ?: "-" }}")
        }
    }

    @Execute(name = "cardtest")
    @Description("Debug: a bot in the lobby is given a kit's tools as a player there has them and clicks each; the chat card each click prints (struck-through text marked ~so~, bold *so*) is logged as [menu]. Kit 'squid', 'blaze' and so on, or 'all' for every kit a player can pick, with a count of the cards that are too long at the end")
    fun cardTest(@Context sender: CommandSender, @Arg kit: String) {
        if (!allowed(sender)) return
        val defs = if (kit == "all") dataService.getAllKits().filter { it.userFacing }
            else listOf(dataService.getKit(kit) ?: return sender.sendMessage("No such kit"))
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val presentation = dev.betrix.superSmashMobsBrawl.services.KitPresentation
        val was = BotManager.debug
        BotManager.debug = true
        val long = ArrayList<String>()
        var cards = 0
        for (def in defs) runCatching {
            presentation.clearPreview(bot)
            presentation.equipPreview(bot, def)
            fun shown(line: net.kyori.adventure.text.Component): String = (listOf(line) + line.children()).joinToString("") { part ->
                val text = (part as? net.kyori.adventure.text.TextComponent)?.content() ?: ""
                val bold = part.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD) == net.kyori.adventure.text.format.TextDecoration.State.TRUE
                val struck = part.decoration(net.kyori.adventure.text.format.TextDecoration.STRIKETHROUGH) == net.kyori.adventure.text.format.TextDecoration.State.TRUE
                if (text.isEmpty()) "" else if (struck) "~${text.take(6)}.. x${text.length}~" else if (bold) "*$text*" else text
            }
            for (entry in def.abilities) {
                val slot = dataService.getAbility(entry.id)?.itemSlot ?: continue
                val tool = bot.inventory.getItem(slot)
                bot.inventory.heldItemSlot = slot
                val click = org.bukkit.event.player.PlayerInteractEvent(bot, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, tool, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND)
                org.bukkit.Bukkit.getPluginManager().callEvent(click)
                // (A second click at once is the same click arriving twice: nothing more is said.)
                org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerInteractEvent(bot, org.bukkit.event.block.Action.LEFT_CLICK_AIR, tool, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND))
                val lines = presentation.cardLines(bot, def.id, entry.id)
                cards++
                // (Ten lines is what the chat shows without being opened: two bars, the name, five of text, a gap, the cooldown.)
                if (lines.size > dev.betrix.superSmashMobsBrawl.utils.CardText.TEXT_LINES + 5) long += entry.id
                plugin.logger.info("[menu] card test, ${def.id} slot ${slot + 1} (${tool?.type?.name?.lowercase()}, '${tool?.itemMeta?.customName()?.let(plainText::serialize)}'): the click was ${if (click.useItemInHand() == org.bukkit.event.Event.Result.DENY) "taken" else "let through"}; the card, ${lines.size} lines: " +
                    lines.joinToString(" | ") { shown(it) })
            }
        }.onFailure { plugin.logger.info("[menu] card test FAILED: $it"); it.printStackTrace() }
        plugin.logger.info("[menu] card test, ${if (kit == "all") "all ${defs.size} kits" else kit}: $cards cards; ${long.size} of them longer than ten lines of chat${if (long.isEmpty()) "" else " (${long.joinToString()})"}")
        BotManager.debug = was
        presentation.clearPreview(bot)
        BotManager.despawn(bot)
    }

    @Execute(name = "slottest")
    @Description("Debug: in every Skywars or Survival Games match one fighter is made a Skeleton and another a Magma Cube, each with things found in chests where the kit used to write by slot number; arrows coming back and a kill's armor are tried, and what was lost or overwritten is logged as [mode]")
    fun slotTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        for (game in minigameService.activeMinigames()) {
            if (game.modeGame !is dev.betrix.superSmashMobsBrawl.minigames.ChestGame || game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) continue
            val living = game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }
            fun become(fighter: org.bukkit.entity.Player, kit: String): dev.betrix.superSmashMobsBrawl.kits.BrawlKit? {
                val def = dataService.getKit(kit) ?: return null
                kits.playerSelectKit(fighter, def)
                (game.kitHandler as? dev.betrix.superSmashMobsBrawl.minigames.DefaultKitHandler)?.forget(fighter)
                game.kitHandler.removeKitFromPlayer(fighter)
                fighter.inventory.clear()
                game.kitHandler.assignKitToPlayer(fighter)
                return kits.getKitForPlayer(fighter)?.also { it.startPassives() }
            }
            fun what(item: org.bukkit.inventory.ItemStack?): String = if (item == null || item.type.isAir) "-" else
                (if (chestLoot.of(item) != null) "found " else "") + item.type.name.lowercase() + if (item.amount > 1) " x${item.amount}" else ""
            living.getOrNull(0)?.let { fighter -> runCatching {
                fun log(text: String) = plugin.logger.info("[mode] slot test, ${game.mode?.label}, ${BotManager.displayNameOf(fighter)} as a Skeleton: $text")
                val kit = become(fighter, "skeleton") ?: return@runCatching log("no kit")
                val arrows = kit.getPassive("arrow_recharge") as? dev.betrix.superSmashMobsBrawl.passives.ArrowRechargePassive ?: return@runCatching log("no arrows")
                val inv = fighter.inventory
                fun piles() = (0..35).mapNotNull { slot -> inv.getItem(slot)?.takeIf { it.type == org.bukkit.Material.ARROW }?.let { "slot ${slot + 1} ${what(it)}" } }
                log("as given: ${piles()}")
                // The kit's arrows into the backpack with one left, steak where they were, found arrows beside it.
                val was = (0..8).first { inv.getItem(it)?.type == org.bukkit.Material.ARROW }
                inv.setItem(25, org.bukkit.inventory.ItemStack.of(org.bukkit.Material.ARROW, 1)); inv.setItem(was, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, 4))
                inv.setItem(7, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.ARROWS, 8))
                repeat(4) { arrows.recharge() }
                log("its arrows moved to slot 26 with one left, steak in slot ${was + 1}, 8 found arrows in slot 8; four arrows came back: ${piles()}; slot ${was + 1} holds ${what(inv.getItem(was))}")
                inv.setItem(25, null)
                arrows.recharge()
                log("its own arrows all shot, one came back: ${piles()}; slot ${was + 1} holds ${what(inv.getItem(was))}")
            }.onFailure { plugin.logger.info("[mode] slot test FAILED: $it"); it.printStackTrace() } }
            living.getOrNull(1)?.let { fighter -> runCatching {
                fun log(text: String) = plugin.logger.info("[mode] slot test, ${game.mode?.label}, ${BotManager.displayNameOf(fighter)} as a Magma Cube: $text")
                val kit = become(fighter, "magma_cube") ?: return@runCatching log("no kit")
                val inv = fighter.inventory
                fun worn() = "boots ${what(inv.boots)}, leggings ${what(inv.leggings)}, chestplate ${what(inv.chestplate)} = ${kit.getArmor()} armor"
                log("as given: ${worn()}")
                inv.setBoots(chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_BOOTS))
                log("found diamond boots on: ${worn()}")
                val victim = living.getOrNull(2) ?: return@runCatching log("nobody to kill")
                repeat(2) { dev.betrix.superSmashMobsBrawl.events.BrawlKillEvent(fighter, victim).callEvent() }
                log("two kills later: ${worn()} (each kill is worth half an icon)")
            }.onFailure { plugin.logger.info("[mode] slot test FAILED: $it"); it.printStackTrace() } }
        }
    }

    @Execute(name = "itemtest")
    @Description("Debug: in every Skywars or Survival Games match (best with idle bots) one fighter uses each special item on another put in front of it, a step every two or three seconds: the staff, the tornado and the two magnets held as a bot holds them and as a player's held button does, a thrown TNT, a fireball, an Ice Bridge; what each did is logged as [mode]")
    fun itemTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val rules = dev.betrix.superSmashMobsBrawl.minigames.LootRules
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            if (game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) continue
            val living = game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }
            val user = living.getOrNull(0) ?: continue
            val victim = living.getOrNull(1) ?: continue
            val play = mode.testPlay()
            val world = user.world
            fun log(text: String) = plugin.logger.info("[mode] item test, ${game.mode?.label}: $text")
            // The middle of the map is flat ground in sight of where a fighter starts: the victim is put that way.
            val centre = world.worldBorder.center
            val base = user.location.clone()
            val way = org.bukkit.util.Vector(centre.x - base.x, 0.0, centre.z - base.z).let { if (it.lengthSquared() < 1.0) org.bukkit.util.Vector(1, 0, 0) else it.normalize() }
            fun face() { val l = user.location.clone(); l.direction = way; user.teleport(l) }
            fun put(far: Double) {
                val x = base.x + way.x * far; val z = base.z + way.z * far
                val y = world.getHighestBlockYAt(kotlin.math.floor(x).toInt(), kotlin.math.floor(z).toInt(), org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1.0
                victim.teleport(org.bukkit.Location(world, x, y, z)); victim.velocity = org.bukkit.util.Vector(0, 0, 0); victim.fireTicks = 0
                victim.health = victim.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
                victim.noDamageTicks = 0
            }
            fun give(loot: dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot, amount: Int = 1) { user.inventory.setItem(0, chestLoot.stack(loot, amount)); user.inventory.heldItemSlot = 0; mode.testRest(user) }
            fun left() = chestLoot.usesLeft(user.inventory.getItem(0))
            fun flat(a: org.bukkit.Location, b: org.bukkit.Location) = kotlin.math.hypot(a.x - b.x, a.z - b.z)
            var when_ = 0L
            fun step(after: Long, what: () -> Unit) { when_ += after; org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable { runCatching(what).onFailure { log("FAILED: $it"); it.printStackTrace() } }, when_) }
            val names = "${BotManager.displayNameOf(user)} on ${BotManager.displayNameOf(victim)}"
            var healthWas = 0.0; var highest = 0.0; var farWas = 0.0
            step(1) { face(); put(4.0); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.INFERNO_STAFF); healthWas = victim.health
                log("$names, 4 blocks in front. The staff as found: ${user.inventory.getItem(0)?.itemMeta?.lore()?.joinToString(" / ") { net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(it) }}, ${left()} uses")
                play.hold(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.INFERNO_STAFF, victim, 40) }
            step(50) { log("Inferno Staff held for 2 seconds as a bot holds it: ${rules.HELD_USES - left()} uses gone, the one in front lost ${"%.1f".format(healthWas - victim.health)} health and burns for ${victim.fireTicks} more ticks") }
            step(10) { put(4.0); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.POCKET_TORNADO); highest = victim.location.y; farWas = flat(victim.location, base); play.hold(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.POCKET_TORNADO, victim, 16) }
            for (i in 1..6) step(4) { highest = maxOf(highest, victim.location.y) }
            step(20) { log("Pocket Tornado held for under a second: ${rules.HELD_USES - left()} uses gone, the one in front went up to ${"%.1f".format(highest - (base.y))} blocks over the user's feet and is ${"%.1f".format(flat(victim.location, base) - farWas)} blocks further off") }
            step(10) { put(12.0); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.MAGNET); farWas = flat(victim.location, base); play.hold(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.MAGNET, victim, 24) }
            step(34) { log("Magnet held for a second on one 12 blocks off: ${rules.HELD_USES - left()} uses gone, they are ${"%.1f".format(farWas - flat(victim.location, base))} blocks nearer") }
            step(10) { put(2.5); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.REVERSE_MAGNET); farWas = flat(victim.location, base); play.hold(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.REVERSE_MAGNET, victim, 12) }
            step(30) { log("Reverse Magnet held for half a second on one 2.5 blocks off: ${rules.HELD_USES - left()} uses gone, they are ${"%.1f".format(flat(victim.location, base) - farWas)} blocks further off") }
            // As a player: a right click, and then the button kept down (the item raised) for a second.
            step(10) { put(30.0); face(); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.INFERNO_STAFF); BotManager.standIns.add(user.uniqueId)
                val click = org.bukkit.event.player.PlayerInteractEvent(user, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, user.inventory.itemInMainHand, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND)
                org.bukkit.Bukkit.getPluginManager().callEvent(click)
                val after = rules.HELD_USES - left()
                (user as org.bukkit.craftbukkit.entity.CraftPlayer).handle.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND)
                log("as a player: one right click with the staff took $after use; the game lets the item be raised: ${click.useItemInHand()}; raised now: ${user.isHandRaised}") }
            step(21) { log("the button kept down for a second more: ${rules.HELD_USES - left()} uses gone in all (nobody in front: it shoots all the same)")
                (user as org.bukkit.craftbukkit.entity.CraftPlayer).handle.stopUsingItem(); BotManager.standIns.remove(user.uniqueId) }
            step(5) { give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.MAGNET); BotManager.standIns.add(user.uniqueId)
                org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerInteractEvent(user, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, user.inventory.itemInMainHand, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND))
                BotManager.standIns.remove(user.uniqueId)
                log("a Magnet clicked with nobody in front: ${rules.HELD_USES - left()} uses gone") }
            step(10) { put(9.0); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.THROWABLE_TNT, 2); healthWas = victim.health
                val to = victim.location; val from = user.location
                val far = flat(to, from).coerceAtLeast(1.0); val time = far / dev.betrix.superSmashMobsBrawl.minigames.ChestGame.THROW_SPEED
                val rise = (to.y + 0.5 - (from.y + 1.5) + 0.5 * dev.betrix.superSmashMobsBrawl.minigames.ChestGame.THROW_GRAVITY * time * time) / time
                val lob = org.bukkit.util.Vector((to.x - from.x) / far * dev.betrix.superSmashMobsBrawl.minigames.ChestGame.THROW_SPEED, rise, (to.z - from.z) / far * dev.betrix.superSmashMobsBrawl.minigames.ChestGame.THROW_SPEED)
                val threw = play.use(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.THROWABLE_TNT, lob)
                log("a TNT thrown at one 9 blocks off: thrown $threw; lit TNT in the air now: ${world.getEntitiesByClass(org.bukkit.entity.TNTPrimed::class.java).size}") }
            step(40) { log("two seconds on: lit TNT left ${world.getEntitiesByClass(org.bukkit.entity.TNTPrimed::class.java).size}, the one it was thrown at lost ${"%.1f".format(healthWas - victim.health)} health") }
            step(10) { put(9.0); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.FIRE_CHARGE, 2); healthWas = victim.health; mode.testRest(user)
                val threw = play.use(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.FIRE_CHARGE, victim.location.add(0.0, 1.0, 0.0).toVector().subtract(user.eyeLocation.toVector()).normalize())
                val ball = world.getEntitiesByClass(org.bukkit.entity.ItemDisplay::class.java).firstOrNull { it.itemStack.type == org.bukkit.Material.FIRE_CHARGE }
                log("a fireball at one 9 blocks off: shot $threw; drawn ${ball?.transformation?.scale?.x()} times the size of an item in a frame") }
            step(30) { log("a second and a half on: the one it was shot at lost ${"%.1f".format(healthWas - victim.health)} health and burns for ${victim.fireTicks} ticks") }
            step(10) { put(40.0); face(); give(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.ICE_BRIDGE, 2); mode.testRest(user)
                log("an Ice Bridge: laid ${play.use(user, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.ICE_BRIDGE)}; ice within 26 blocks a tick later counted below") }
            fun ice() = (-26..26).sumOf { dx -> (-26..26).count { dz -> (-3..1).any { dy -> world.getBlockAt(base.blockX + dx, base.blockY + dy, base.blockZ + dz).type == org.bukkit.Material.ICE } } }
            step(5) { log("a quarter second on: ${ice()} columns of ice") }
            step(15) { log("a second on: ${ice()} columns of ice") }
            step(40) { log("three seconds on: ${ice()} columns of ice (it lasts ${rules.ICE_SECONDS} seconds)") }
            step(rules.ICE_SECONDS * 20L) { log("${rules.ICE_SECONDS + 3} seconds on: ${ice()} columns of ice; item test done") }
        }
    }

    @Execute(name = "reworktest")
    @Description("Debug: in every Skywars or Survival Games match (best with idle bots) one fighter is given each reworked chest item in turn: the Recharge Clock (cooldown and how the tools look, with it and after it is gone), the Jump Charm, the Heart Charm, food and both apples eaten when hurt, a snowball, an arrow and a fishing rod's hook on another put in front of it; what each did is logged as [mode]")
    fun reworkTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val rules = dev.betrix.superSmashMobsBrawl.minigames.LootRules
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        val upgrades = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades
        val art = dev.betrix.superSmashMobsBrawl.services.AbilityArt
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            if (game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) continue
            val living = game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }
            val user = living.getOrNull(0) ?: continue
            val victim = living.getOrNull(1) ?: continue
            val play = mode.testPlay()
            val world = user.world
            fun log(text: String) = plugin.logger.info("[mode] rework test, ${game.mode?.label}: $text")
            val centre = world.worldBorder.center
            val base = user.location.clone()
            val way = org.bukkit.util.Vector(centre.x - base.x, 0.0, centre.z - base.z).let { if (it.lengthSquared() < 1.0) org.bukkit.util.Vector(1, 0, 0) else it.normalize() }
            fun face() { val l = base.clone(); l.direction = way; user.teleport(l) }
            fun maxOf(p: Player) = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
            fun put(far: Double) {
                val x = base.x + way.x * far; val z = base.z + way.z * far
                val y = world.getHighestBlockYAt(kotlin.math.floor(x).toInt(), kotlin.math.floor(z).toInt(), org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1.0
                victim.teleport(org.bukkit.Location(world, x, y, z)); victim.velocity = org.bukkit.util.Vector(0, 0, 0); victim.fireTicks = 0
                victim.health = maxOf(victim); victim.noDamageTicks = 0
            }
            fun flat(a: org.bukkit.Location, b: org.bukkit.Location) = kotlin.math.hypot(a.x - b.x, a.z - b.z)
            fun aimAt(): org.bukkit.util.Vector = victim.location.add(0.0, 1.0, 0.0).toVector().subtract(user.eyeLocation.toVector()).normalize()
            val spare = 20
            fun carry(loot: dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot?) { user.inventory.setItem(spare, loot?.let { chestLoot.stack(it) }) }
            fun tools(): String = (0..35).mapNotNull { user.inventory.getItem(it) }.filter { art.abilityOf(it) != null }
                .joinToString("; ") { "${it.type.name.lowercase()} \"${it.itemMeta?.customName()?.let(plainText::serialize)}\" [${it.itemMeta?.lore()?.joinToString(" / ") { line -> plainText.serialize(line) }}]" }
            fun state(): String {
                val kit = kits.getKitForPlayer(user)
                val ability = kit?.abilityIds()?.firstOrNull()?.let { kit.getAbility(it) }
                return "carries ${upgrades.of(user).map { it.id }}; ${ability?.id} cooldown ${ability?.cooldownNow()} s; XP bar speed ${upgrades.chargeScale(user, game.mode)}, jump ${upgrades.jumpScale(user, game.mode)}; " +
                    "health ${"%.1f".format(user.health)} of ${"%.1f".format(maxOf(user))}; tools ${kit?.modeLooks()}, not found by their ability: ${kit?.toolsUnknown()}"
            }
            var when_ = 0L
            fun step(after: Long, what: () -> Unit) { when_ += after; org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable { runCatching(what).onFailure { log("FAILED: $it"); it.printStackTrace() } }, when_) }
            var healthWas = 0.0; var farWas = 0.0
            step(1) { face(); put(30.0); carry(null); user.health = maxOf(user)
                log("${BotManager.displayNameOf(user)} (${kits.getKitForPlayer(user)?.id}) as the match has them: ${state()}")
                log("the tools: ${tools()}")
                carry(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.RECHARGE_CLOCK) }
            step(15) { log("a Recharge Clock in the backpack: ${state()}"); log("the tools: ${tools()}"); carry(null) }
            step(15) { log("the Clock gone again: ${state()}"); log("the tools: ${tools()}"); carry(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.JUMP_CHARM) }
            step(15) { log("a Jump Charm: ${state()}"); user.health = 10.0; carry(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.HEART_CHARM) }
            step(15) { log("a Heart Charm, found at 10.0 health: ${state()}"); carry(null) }
            step(15) { log("the Heart Charm gone: ${state()}"); carry(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.HEART_CHARM) }
            step(15) { log("the same Heart Charm picked up again (the two hearts come empty this time): ${state()}"); carry(null) }
            // Food: what a bite gives back, and whether the game lets it be eaten with the bar full.
            step(15) {
                for (food in listOf(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.RAW_BEEF, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF,
                    dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.GOLDEN_APPLE, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.ENCHANTED_GOLDEN_APPLE)) {
                    user.health = 5.0; user.absorptionAmount = 0.0
                    val stack = chestLoot.stack(food)
                    play.eaten(user, food)
                    log("${food.id} eaten at 5.0 health: ${"%.1f".format(user.health)} health, ${"%.1f".format(user.absorptionAmount)} over the bar; eaten with the hunger bar full: " +
                        "${stack.getData(io.papermc.paper.datacomponent.DataComponentTypes.FOOD)?.canAlwaysEat()}; tooltip ${stack.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) }}")
                }
                user.health = maxOf(user); user.clearActivePotionEffects()
            }
            step(10) { face(); put(6.0); healthWas = victim.health; farWas = flat(victim.location, base); log("a snowball at one 6 blocks off: thrown ${play.pelt(user, aimAt())}") }
            step(25) { log("a second on: they lost ${"%.1f".format(healthWas - victim.health)} health and are ${"%.1f".format(flat(victim.location, base) - farWas)} blocks further off") }
            step(5) { put(12.0); healthWas = victim.health; farWas = flat(victim.location, base); log("an arrow as a bot shoots one, at one 12 blocks off: shot ${play.shoot(user, aimAt(), false)}") }
            step(25) { log("a second on: they lost ${"%.1f".format(healthWas - victim.health)} health and are ${"%.1f".format(flat(victim.location, base) - farWas)} blocks further off") }
            step(5) { put(12.0); healthWas = victim.health; log("a crossbow's: shot ${play.shoot(user, aimAt(), true)}") }
            step(25) { log("a second on: they lost ${"%.1f".format(healthWas - victim.health)} health") }
            step(5) { put(10.0); healthWas = victim.health; farWas = flat(victim.location, base)
                user.inventory.setItem(0, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.FISHING_ROD)); user.inventory.heldItemSlot = 0
                val hook = user.launchProjectile(org.bukkit.entity.FishHook::class.java, aimAt().multiply(1.6).add(org.bukkit.util.Vector(0.0, 0.12, 0.0)))
                log("a fishing rod cast at one 10 blocks off: hook in the air ${hook.isValid}") }
            step(30) { log("a second and a half on: they lost ${"%.1f".format(healthWas - victim.health)} health and are ${"%.1f".format(farWas - flat(victim.location, base))} blocks nearer (${"%.1f".format(flat(victim.location, base))} off); " +
                "the rod can be cast again in ${user.getCooldown(org.bukkit.Material.FISHING_ROD)} ticks; hooks left in the world ${world.getEntitiesByClass(org.bukkit.entity.FishHook::class.java).size}")
                user.inventory.setItem(0, null)
                log("a shield up takes ${"%.1f".format(10.0 - rules.shielded(10.0, true, 20.0))} of a hit of 10 from in front; a chest's stacks: " +
                    listOf("SNOWBALLS", "FIRE_CHARGE", "THROWABLE_TNT", "SAFE_TELEPORT", "ICE_BRIDGE", "COOKED_BEEF", "ARROWS").joinToString(", ") { name ->
                        val loot = dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.valueOf(name); val got = List(40) { rules.amount(loot) }; "${loot.id} ${got.min()}-${got.max()}" } + "; rework test done") }
        }
    }

    @Execute(name = "villagertest")
    @Description("Debug: in every match that is on a fighter is made a Villager and changes art, in Skywars and Survival Games with found armor on and its dye moved; where its compass and dye are, what it wears and what that counts for are logged as [mode]")
    fun villagerTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val def = dataService.getKit("villager") ?: return sender.sendMessage("No villager kit")
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        val art = org.bukkit.NamespacedKey("ssm", "villager_art")
        val byte = org.bukkit.persistence.PersistentDataType.BYTE
        for (game in minigameService.activeMinigames().filter { it.getState() == dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS }) {
            val fighter = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            val chests = game.mode?.weakened == true
            fun log(text: String) = plugin.logger.info("[mode] villager test, ${game.mode?.label ?: "the normal game"}, ${BotManager.displayNameOf(fighter)}: $text")
            runCatching {
                kits.playerSelectKit(fighter, def)
                (game.kitHandler as? dev.betrix.superSmashMobsBrawl.minigames.DefaultKitHandler)?.forget(fighter)
                game.kitHandler.removeKitFromPlayer(fighter)
                fighter.inventory.clear()
                game.kitHandler.assignKitToPlayer(fighter)
                val kit = kits.getKitForPlayer(fighter) ?: return@runCatching log("no kit")
                kit.startPassives()
                val arts = kit.getAbility("villager_arts") as? dev.betrix.superSmashMobsBrawl.abilities.VillagerArtsAbility ?: return@runCatching log("is ${kit.id}: no arts")
                val inv = fighter.inventory
                fun what(item: org.bukkit.inventory.ItemStack?): String = if (item == null || item.type.isAir) "-" else
                    (if (chestLoot.of(item) != null) "found " else if (item.itemMeta?.persistentDataContainer?.has(art, byte) == true) "art's " else "") + item.type.name.lowercase()
                fun slotOf(test: (org.bukkit.inventory.ItemStack) -> Boolean) = (0..35).filter { slot -> inv.getItem(slot)?.let { !it.type.isAir && test(it) } == true }.map { it + 1 }
                fun state() = "art ${arts.activeArt.title}; compass in slot ${slotOf { it.type == org.bukkit.Material.COMPASS }}, dye in slot ${slotOf { it.type.name.endsWith("_DYE") }} " +
                    "(${(0..35).mapNotNull { inv.getItem(it)?.takeIf { i -> i.type.name.endsWith("_DYE") }?.type?.name?.lowercase() }}); slot 4 holds ${what(inv.getItem(3))}; " +
                    "wears boots ${what(inv.boots)}, leggings ${what(inv.leggings)}, chestplate ${what(inv.chestplate)}, helmet ${what(inv.helmet)} = ${kit.getArmor()} armor"
                log("as the kit is given: ${state()}")
                arts.activateFromSmash()
                log("an art prepared (${arts.preparedArt.title}): ${state()}")
                if (chests) {
                    // As a player might have it: the dye in the backpack, something found in its slot, a found helmet and chestplate on.
                    (0..35).firstOrNull { inv.getItem(it)?.type?.name?.endsWith("_DYE") == true }?.let { slot -> inv.setItem(22, inv.getItem(slot)); inv.setItem(slot, null) }
                    inv.setItem(3, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, 4))
                    inv.setHelmet(chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_HELMET))
                    inv.setChestplate(chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_CHESTPLATE))
                    log("the dye moved to slot 23, steak in slot 4, a found diamond helmet and chestplate on: ${state()}")
                }
                arts.applyPreparedArt()
                log("the art used: ${state()}")
                if (chests) {
                    // What the game lets a player do with the art's own leggings (asked, not done), then one taken off by hand.
                    val view = fighter.openInventory
                    fun asks(raw: Int, type: org.bukkit.event.inventory.InventoryType.SlotType, click: org.bukkit.event.inventory.ClickType, action: org.bukkit.event.inventory.InventoryAction) =
                        org.bukkit.event.inventory.InventoryClickEvent(view, type, raw, click, action).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                    val armorSlot = org.bukkit.event.inventory.InventoryType.SlotType.ARMOR
                    val left = org.bukkit.event.inventory.ClickType.LEFT
                    val takeOff = asks(7, armorSlot, left, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL)
                    val dropIt = asks(7, armorSlot, org.bukkit.event.inventory.ClickType.DROP, org.bukkit.event.inventory.InventoryAction.DROP_ONE_SLOT)
                    view.setCursor(inv.leggings?.clone())
                    val backOn = asks(7, armorSlot, left, org.bukkit.event.inventory.InventoryAction.PLACE_ALL)
                    val away = asks(-999, org.bukkit.event.inventory.InventoryType.SlotType.OUTSIDE, left, org.bukkit.event.inventory.InventoryAction.DROP_ALL_CURSOR)
                    val pack = asks(20, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, left, org.bukkit.event.inventory.InventoryAction.PLACE_ALL)
                    view.setCursor(null)
                    log("the art's leggings: may be taken off $takeOff, dropped from the body $dropIt; on the cursor: back on $backOn, into the backpack $pack, thrown away $away; may be dropped as an item ${chestLoot.free(inv.leggings).not().not()}")
                    inv.setItem(23, inv.leggings); inv.setLeggings(null)
                    log("the art's leggings taken off into slot 24: ${state()}; slot 24 holds ${what(inv.getItem(23))}")
                }
                arts.perfection()
                log("Perfection (the ultra crystal's): ${state()}${if (chests) "; slot 24 holds ${what(inv.getItem(23))}" else ""}")
            }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        }
    }

    private fun startModeGame(sender: CommandSender, mode: String, map: String, difficulty: String, seconds: Int, picked: Int) {
        if (!allowed(sender)) return
        val which = dev.betrix.superSmashMobsBrawl.services.OtherMode.of(mode) ?: return sender.sendMessage("Mode is one of dom, sw, sg")
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        val maps = dataService.getModeMaps(which.id)
        val chosen = if (map.startsWith("@")) null
            else maps.firstOrNull { it.id.equals(map, true) || it.id.equals("${which.id}_$map", true) }
                ?: return sender.sendMessage("Maps of ${which.label}: ${maps.joinToString { it.id }.ifEmpty { "none installed" }}")
        BotManager.debug = true
        // (Smash Crystals, which in Skywars and Survival Games are the supply drop: off unless "bots modecrystals <seconds>" said how often.)
        // ("idle" for bots that stand where they start and do nothing, as the None of Game Settings: to watch the map and not the fight.)
        val idle = difficulty.equals("idle", true)
        val base = dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            players = picked, difficulty = if (difficulty == "any" || idle) null else BotDifficulty.parse(difficulty), botsIdle = idle,
            items = seconds > 0, crystals = modeCrystals > 0, crystalIntervalSeconds = modeCrystals.coerceAtLeast(1), itemIntervalSeconds = seconds.coerceAtLeast(1))
        val setup = dev.betrix.superSmashMobsBrawl.services.OtherGamemodes.setupFor(base, which, chosen?.id, modifiers = modeMods)
        // (Anybody on the roster, at that difficulty: one difficulty alone has too few names for a match of twenty.)
        val bots = BotManager.startBotGame(def, setup.players, setup.difficulty, null, setup = setup, anyProfile = true)
        plugin.logger.info("[mode] ${which.label} on ${chosen?.id ?: "a random map"}: ${bots.size} bots ($picked picked of 16); reverse ${setup.reverseMode.label}, reflect ${setup.reflectMode.label}, size ${setup.mapScale.label}")
        sender.sendMessage("${which.label} game: ${bots.size} bots")
    }

    @Execute(name = "modestatus")
    @Description("Debug: how every match of one of the other modes stands, written to the log as [mode] (Domination: both teams' health, whose each beacon is, where every fighter is)")
    fun modeStatus(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames().filter { it.mode != null }) {
            val world = game.worldManager.getWorld()
            plugin.logger.info("[mode] ${game.mode?.label} on ${world?.data?.id}, ${game.getState()}, tick time ${"%.1f".format(org.bukkit.Bukkit.getAverageTickTime())} ms")
            (game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame)?.let { plugin.logger.info("[mode] ${it.status()}") }
            (game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame)?.let { chests ->
                plugin.logger.info("[mode] ${chests.status()}")
                // What one fighter holds, as its game shows it: the gold tools and their names, whether it can double jump.
                val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL }.take(2).forEach { p ->
                    val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(p)
                    plugin.logger.info("[mode] ${BotManager.displayNameOf(p)} plays ${kit?.id}: air jump ${kit?.jumpPassive()?.let { it::class.simpleName } ?: "none"}, may fly ${p.allowFlight}, hotbar " +
                        (0..8).mapNotNull { slot -> p.inventory.getItem(slot)?.let { "${it.type.name.lowercase()}${if (it.amount > 1) " x${it.amount}" else ""} '${it.itemMeta?.customName()?.let(plainText::serialize) ?: it.itemMeta?.displayName()?.let(plainText::serialize) ?: ""}'" } })
                    // What its first tool's tooltip says, what it has found, and how long its abilities take to come back here against what they take in the normal game.
                    plugin.logger.info("[mode] ${BotManager.displayNameOf(p)}: first tool's tooltip [${p.inventory.getItem(0)?.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""}]; armor " +
                        "${kit?.getArmor()} icons in ${p.inventory.armorContents.map { it?.type?.name?.lowercase() ?: "-" }}; hits for ${kit?.getMeleeDamage()}; hunger ${p.foodLevel}; carries " +
                        "${p.inventory.storageContents.filterNotNull().mapNotNull { dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.of(it)?.let { loot -> loot.id + if (it.amount > 1) " x${it.amount}" else "" } }}; cooldowns " +
                        (kit?.abilityIds()?.mapNotNull { id -> kit.getAbility(id)?.let { a ->
                            val left = a.rechargeSecondsLeft(); val done = a.rechargeProgress()
                            "$id ${if (done >= 1.0) "ready" else "%.1fs left of %.1f".format(left, left / (1 - done).coerceAtLeast(0.01))} (normal ${dataService.getAbility(id)?.cooldown})" } } ?: emptyList<String>()))
                }
            }
            game.allPlayers().mapNotNull { it.player }.forEach { p ->
                val goal = game.modeGame?.botGoal(p)
                plugin.logger.info("[mode] ${BotManager.displayNameOf(p)} ${game.sideOf(p)?.name?.lowercase() ?: ""} ${p.gameMode.name.lowercase()} at " +
                    "%.0f %.0f %.0f".format(p.location.x, p.location.y, p.location.z) + (goal?.let { ", going for ${it.key}" } ?: "") +
                    (BotManager.brainOf(p)?.targetId?.let { id -> org.bukkit.Bukkit.getPlayer(id) }?.let { ", on ${BotManager.displayNameOf(it)}" } ?: ""))
            }
        }
    }

    @Execute(name = "domhealth")
    @Description("Debug: sets a team's health (blue or red) in every Domination match that is on, to see a team run out without playing twenty minutes")
    fun domHealth(@Context sender: CommandSender, @Arg side: String, @Arg amount: Int) {
        if (!allowed(sender)) return
        val team = dev.betrix.superSmashMobsBrawl.minigames.TeamSide.entries.find { it.name.equals(side, true) } ?: return sender.sendMessage("Side is blue or red")
        for (game in minigameService.activeMinigames()) (game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame)?.let {
            it.health[team] = amount.toDouble().coerceAtLeast(1.0)
            plugin.logger.info("[mode] ${team.label} set to $amount: ${it.status()}")
        }
    }

    @Execute(name = "domcheck")
    @Description("Debug: in every Domination match, the sidebar as a fighter of each team sees it (bold marked *so*), and what is left of each beacon's platform after a blast in the middle of it and after a block of it is taken out by hand; logged as [mode]")
    fun domCheck(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        for (game in minigameService.activeMinigames()) {
            val dom = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame ?: continue
            val where = game.worldManager.getWorld()?.data?.id
            fun shown(line: net.kyori.adventure.text.Component): String {
                val bold = line.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD) == net.kyori.adventure.text.format.TextDecoration.State.TRUE
                return plainText.serialize(line).let { if (bold) "*$it*" else it }
            }
            for (side in dev.betrix.superSmashMobsBrawl.minigames.TeamSide.entries) game.allPlayers().mapNotNull { it.player }.firstOrNull { game.sideOf(it) == side }?.let { viewer ->
                plugin.logger.info("[mode] dom check on $where, the sidebar of ${BotManager.displayNameOf(viewer)} (${side.label}): " + dom.sidebar(viewer).joinToString(" | ") { shown(it) })
            }
            // What every block of a platform is, against what the game has it as.
            fun wrong(beacon: dev.betrix.superSmashMobsBrawl.minigames.DominationGame.Beacon): Int {
                fun name(wool: Boolean, side: dev.betrix.superSmashMobsBrawl.minigames.TeamSide?) =
                    (side?.name ?: "WHITE") + if (wool) "_WOOL" else "_STAINED_GLASS"
                return beacon.blocks.withIndex().count { (i, block) -> block.type.name != name(i < beacon.rule.wool, beacon.rule.cells[i]) } +
                    beacon.trim.count { it.type.name != name(true, beacon.rule.owner) } +
                    beacon.posts.count { it.type.name != name(true, beacon.rule.owner) }
            }
            val arena = dev.betrix.superSmashMobsBrawl.smash.SmashService.arena(game)
            for (beacon in dom.beacons) {
                val before = wrong(beacon)
                val changedBefore = arena.originalBlocks.size
                arena.destroy(beacon.centre.clone().add(0.0, -1.0, 0.0), 4.0)
                val blasted = wrong(beacon)
                val took = arena.originalBlocks.size - changedBefore
                // And a block of it changed behind the game's back, as an ability that keeps its own count of blocks would.
                val victim = beacon.blocks.first(); val glass = beacon.blocks.last()
                victim.setType(org.bukkit.Material.AIR, false); glass.setType(org.bukkit.Material.WHITE_STAINED_GLASS, false)
                val byHand = wrong(beacon)
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                    plugin.logger.info("[mode] dom check on $where, ${beacon.name} (${beacon.rule.owner?.label ?: "nobody's"}, ${beacon.rule.wool} wool + ${beacon.rule.size - beacon.rule.wool} glass, ${beacon.trim.size} trim): " +
                        "blocks not as the game has them: $before before; $blasted after a blast of 4 blocks in the middle of it (which took $took blocks round it); " +
                        "$byHand with two changed by hand; ${wrong(beacon)} half a second later")
                }, 10L)
            }
        }
    }

    @Execute(name = "domposts")
    @Description("Debug: in every Domination match, each point's holder, its four posts and the bar of those standing on it; a stand-in player in the match (bots lobbytest, bots otherstart dom) is put on a point that is not its team's and what it is shown is logged over the next ten seconds; logged as [mode]")
    fun domPosts(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val dom = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame ?: continue
            val where = game.worldManager.getWorld()?.data?.id
            fun line(beacon: dev.betrix.superSmashMobsBrawl.minigames.DominationGame.Beacon): String =
                "${beacon.name} (${beacon.rule.owner?.label ?: "nobody's"}, ${beacon.rule.held(dev.betrix.superSmashMobsBrawl.minigames.TeamSide.BLUE)} blue and " +
                    "${beacon.rule.held(dev.betrix.superSmashMobsBrawl.minigames.TeamSide.RED)} red of ${beacon.rule.size}): posts " +
                    beacon.posts.joinToString(" ") { it.type.name.lowercase() }.ifEmpty { "none" } + "; bar " +
                    (beacon.shown?.let { "'${it.text}' ${(it.share * 100).toInt()}% ${it.side?.name?.lowercase() ?: "white"}" } ?: "down") + ", up for " +
                    beacon.watching.mapNotNull { org.bukkit.Bukkit.getPlayer(it) }.joinToString { BotManager.displayNameOf(it) }.ifEmpty { "nobody" }
            dom.beacons.forEach { plugin.logger.info("[mode] dom posts on $where, ${line(it)}") }
            val host = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.uniqueId in BotManager.standIns && it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            val side = game.sideOf(host) ?: continue
            val beacon = dom.beacons.filter { it.rule.owner != side }.minByOrNull { b -> game.allPlayers().mapNotNull { it.player }.count { it != host && it.world == b.centre.world && it.location.distanceSquared(b.centre) < 400.0 } } ?: continue
            host.teleport(beacon.centre)
            plugin.logger.info("[mode] dom posts on $where, ${BotManager.displayNameOf(host)} (${side.label}) is put on ${beacon.name}")
            // (A stand-in fights like anybody and walks off after whoever it sees: it is kept there for the ten seconds.)
            for (after in 5L..215L step 5) org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (game.modeGame === dom && host.isOnline && host.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(host) && host.world == beacon.centre.world) host.teleport(beacon.centre)
            }, after)
            for (after in listOf(10L, 40L, 100L, 180L, 220L)) org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (game.modeGame === dom) plugin.logger.info("[mode] dom posts on $where, ${after / 20.0} s on: ${line(beacon)}; ${BotManager.displayNameOf(host)} is " +
                    (if (host.gameMode != org.bukkit.GameMode.SURVIVAL || game.respawnManager.isRespawning(host)) "dead" else "%.1f blocks from its middle".format(host.location.distance(beacon.centre))))
            }, after)
        }
    }

    @Execute(name = "otherstart")
    @Description("Debug: the stand-in player of a lobby test (bots lobbytest) picks a mode (dom, sw, sg) and a map of it (or @random) in Other Gamemodes and presses Play; who was in the lobby and who went into the match is logged as [othermenu]")
    fun otherStart(@Context sender: CommandSender, @Arg mode: String, @Arg map: String) {
        if (!allowed(sender)) return
        val which = dev.betrix.superSmashMobsBrawl.services.OtherMode.of(mode) ?: return sender.sendMessage("Mode is one of dom, sw, sg")
        val menu = dev.betrix.superSmashMobsBrawl.services.OtherGamemodes
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            if (minigameService.isPlayerInMinigame(host)) { plugin.logger.info("[othermenu] ${BotManager.displayNameOf(host)} is still in a match"); continue }
            val lobby = dev.betrix.superSmashMobsBrawl.services.LobbyService.lobbyOf(host)
            val before = dev.betrix.superSmashMobsBrawl.services.LobbyBotService.botsIn(lobby).size
            val chosen = if (map.startsWith("@")) null else menu.mapsOf(which).firstOrNull { it.id.equals(map, true) || it.id.equals("${which.id}_$map", true) }?.id
            menu.pick(host, which, chosen)
            host.closeInventory()
            // (The map modifiers "bots modemods" named, as if the stand-in had clicked the four eyes.)
            menu.choiceOf(host.uniqueId).let { it.reverse = modeMods.reverse; it.reflect = modeMods.reflect; it.scale = modeMods.scale }
            plugin.logger.info("[othermenu] ${BotManager.displayNameOf(host)} picked ${which.label} on ${chosen ?: "a random map"} and presses Play; $before bots stood in lobby $lobby")
            menu.start(host)
            val game = minigameService.getMinigameForPlayer(host)
            plugin.logger.info("[othermenu] in the match: ${game?.allPlayers()?.size ?: 0} fighters (${game?.mode?.label ?: "no match"}); the stand-in's own setup still says ${dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(host).players} players")
        }
    }

    @Execute(name = "domkit")
    @Description("Debug: in every Domination match a fighter walks up to their base's villager, right-clicks it and picks this kit; what opened, the kit before and after and their health are logged as [mode]")
    fun domKit(@Context sender: CommandSender, @Arg kit: String) {
        if (!allowed(sender)) return
        val def = dataService.getKit(kit) ?: return sender.sendMessage("No kit called $kit")
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        for (game in minigameService.activeMinigames()) {
            val dom = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.DominationGame ?: continue
            val fighter = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            val villager = game.sideOf(fighter)?.let(dom::villagerOf) ?: continue
            fun state() = "kit ${kits.getKitForPlayer(fighter)?.id}, health ${"%.1f".format(fighter.health)} of ${"%.1f".format(fighter.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 0.0)}"
            fighter.teleport(villager.location.clone().add(1.0, 0.0, 0.0))
            fighter.health = (fighter.health * 0.5).coerceAtLeast(1.0)
            plugin.logger.info("[mode] ${BotManager.displayNameOf(fighter)} at the ${game.sideOf(fighter)?.label} villager: ${state()}")
            org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerInteractEntityEvent(fighter, villager))
            plugin.logger.info("[mode] right-clicked the villager -> '${plainText.serialize(fighter.openInventory.title())}'")
            fighter.closeInventory()
            kits.playerSelectKit(fighter, def)
            plugin.logger.info("[mode] picked ${def.id} -> ${state()}, hotbar ${(0..8).mapNotNull { fighter.inventory.getItem(it)?.type?.name?.lowercase() }}")
            // And away from the villager: the kit waits for the next life.
            val other = game.allPlayers().mapNotNull { it.player }.firstOrNull { it != fighter && it.gameMode == org.bukkit.GameMode.SURVIVAL && game.sideOf(it) == game.sideOf(fighter) &&
                it.location.distanceSquared(villager.location) > 400.0 } ?: continue
            val was = kits.getKitForPlayer(other)?.id
            kits.playerSelectKit(other, def)
            plugin.logger.info("[mode] ${BotManager.displayNameOf(other)}, ${"%.0f".format(other.location.distance(villager.location))} blocks from the villager, picked ${def.id}: still ${kits.getKitForPlayer(other)?.id} (was $was)")
        }
    }

    @Execute(name = "chesttest")
    @Description("Debug: in every Skywars or Survival Games match a fighter does what a player would with a chest and with blocks (right-clicks the nearest full chest, clicks what is in it, breaks a block, puts one down, tries a chest and a block out of bounds); what the game allowed is logged as [mode]")
    fun chestTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            val world = game.worldManager.getWorld() ?: continue
            val fighter = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) } ?: continue
            fun log(text: String) = plugin.logger.info("[mode] chest test, ${BotManager.displayNameOf(fighter)} on ${world.data.id}: $text")
            fun hotbar() = (0..8).mapNotNull { slot -> fighter.inventory.getItem(slot)?.let { "${it.type.name.lowercase()}${if (it.amount > 1) " x${it.amount}" else ""}" } }
            runCatching {
                // The nearest chest of the map that is still a chest in the world.
                val chest = mode.fullChests().minByOrNull { it.location.distanceSquared(fighter.location) } ?: return@runCatching log("no chest with anything in it")
                if (chest.type != org.bukkit.Material.CHEST && chest.type != org.bukkit.Material.TRAPPED_CHEST) log("the block at ${chest.x} ${chest.y} ${chest.z} is ${chest.type.name.lowercase()}, not a chest")
                fighter.closeInventory()
                val click = org.bukkit.event.player.PlayerInteractEvent(fighter, org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, fighter.inventory.itemInMainHand,
                    chest, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND)
                org.bukkit.Bukkit.getPluginManager().callEvent(click)
                val view = fighter.openInventory
                val top = view.topInventory
                val inside = (0 until top.size).mapNotNull { slot -> top.getItem(slot)?.let { slot to "${it.type.name.lowercase()}${if (it.amount > 1) " x${it.amount}" else ""} '${it.itemMeta?.customName()?.let(plainText::serialize) ?: ""}'" } }
                log("right-clicked the chest at ${chest.x} ${chest.y} ${chest.z} -> '${plainText.serialize(view.title())}' (${top.size} slots) holding ${inside.map { it.second }}; hotbar before ${hotbar()}")
                // What the game lets a player's click do (a click made here moves nothing by itself: the game is asked, and the answer logged).
                fun allowed(raw: Int, type: org.bukkit.event.inventory.InventoryType.SlotType, click: org.bukkit.event.inventory.ClickType, action: org.bukkit.event.inventory.InventoryAction, key: Int = -1) =
                    (if (key < 0) org.bukkit.event.inventory.InventoryClickEvent(view, type, raw, click, action) else org.bukkit.event.inventory.InventoryClickEvent(view, type, raw, click, action, key))
                        .also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                val container = org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER
                val quick = org.bukkit.event.inventory.InventoryType.SlotType.QUICKBAR
                val left = org.bukkit.event.inventory.ClickType.LEFT
                val pick = org.bukkit.event.inventory.InventoryAction.PICKUP_ALL
                val tool = (0..8).firstOrNull { fighter.inventory.getItem(it)?.itemMeta?.persistentDataContainer?.has(org.bukkit.NamespacedKey(plugin, "abilityId")) == true } ?: 0
                log("may take each thing out of the chest: ${inside.map { (slot, _) -> allowed(slot, container, left, pick) }}; " +
                    "may pick up its own ability tool (hotbar ${tool + 1}): ${allowed(top.size + 27 + tool, quick, left, pick)}; " +
                    "may swap a chest item onto that tool with key ${tool + 1}: ${inside.firstOrNull()?.let { allowed(it.first, container, org.bukkit.event.inventory.ClickType.NUMBER_KEY, org.bukkit.event.inventory.InventoryAction.HOTBAR_SWAP, tool) }}; " +
                    "may pick up its chestplate: ${allowed(top.size + 27 + 9 + 0, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, left, pick)}")
                // With its ability tool on the cursor: back into its own inventory, and nowhere else.
                val place = org.bukkit.event.inventory.InventoryAction.PLACE_ALL
                val shift = org.bukkit.event.inventory.ClickType.SHIFT_LEFT
                fighter.inventory.getItem(tool)?.let { item ->
                    val shiftInChest = allowed(top.size + 27 + tool, quick, shift, org.bukkit.event.inventory.InventoryAction.MOVE_TO_OTHER_INVENTORY)
                    val dropKey = allowed(top.size + 27 + tool, quick, org.bukkit.event.inventory.ClickType.DROP, org.bukkit.event.inventory.InventoryAction.DROP_ONE_SLOT)
                    view.setCursor(item.clone())
                    val emptyChestSlot = (0 until top.size).firstOrNull { top.getItem(it) == null } ?: 0
                    log("with the ability tool on the cursor: may put it in another slot of its own: ${allowed(top.size + 5, container, left, place)}; in the chest: ${allowed(emptyChestSlot, container, left, place)}; " +
                        "may throw it out of the window: ${allowed(-999, org.bukkit.event.inventory.InventoryType.SlotType.OUTSIDE, left, org.bukkit.event.inventory.InventoryAction.DROP_ALL_CURSOR)}; " +
                        "may drag it over its own slots: ${org.bukkit.event.inventory.InventoryDragEvent(view, null, item.clone(), false, mapOf(top.size + 5 to item.clone())).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                        "over a chest slot: ${org.bukkit.event.inventory.InventoryDragEvent(view, null, item.clone(), false, mapOf(emptyChestSlot to item.clone())).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                        "shift-click it with the chest open: $shiftInChest; the drop key on it: $dropKey")
                    view.setCursor(null)
                }
                fighter.closeInventory()
                // In its own inventory, no chest open: a shift-click sends the tool to the other half; it does not go on the head or into the other hand.
                run {
                    val own = fighter.openInventory
                    val toolRaw = 36 + tool
                    log("in its own inventory ('${own.type.name.lowercase()}'): may pick up the ability tool: ${org.bukkit.event.inventory.InventoryClickEvent(own, quick, toolRaw, left, pick).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                        "shift-click it: ${org.bukkit.event.inventory.InventoryClickEvent(own, quick, toolRaw, shift, org.bukkit.event.inventory.InventoryAction.MOVE_TO_OTHER_INVENTORY).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                        "press F on it: ${org.bukkit.event.inventory.InventoryClickEvent(own, quick, toolRaw, org.bukkit.event.inventory.ClickType.SWAP_OFFHAND, org.bukkit.event.inventory.InventoryAction.HOTBAR_SWAP).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                        "use the crafting squares: ${org.bukkit.event.inventory.InventoryClickEvent(own, org.bukkit.event.inventory.InventoryType.SlotType.CRAFTING, 1, left, place).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}")
                    fighter.inventory.getItem(tool)?.let { item ->
                        own.setCursor(item.clone())
                        log("with the tool on the cursor there: may put it on the head: ${org.bukkit.event.inventory.InventoryClickEvent(own, org.bukkit.event.inventory.InventoryType.SlotType.ARMOR, 5, left, place).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                            "in the other hand: ${org.bukkit.event.inventory.InventoryClickEvent(own, quick, 45, left, place).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}; " +
                            "in the backpack: ${org.bukkit.event.inventory.InventoryClickEvent(own, container, 20, left, place).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()}")
                        own.setCursor(null)
                    }
                }
                // A found sword does what the kit's own does: written into it for a player (this bot is one for a moment), plain again for a bot.
                run {
                    val spare = (9 until 36).firstOrNull { fighter.inventory.getItem(it) == null } ?: 35
                    val key = org.bukkit.NamespacedKey(plugin, "abilityId")
                    fun says(slot: Int) = fighter.inventory.getItem(slot)?.let { "${it.type.name.lowercase()} for '${it.itemMeta?.persistentDataContainer?.get(key, org.bukkit.persistence.PersistentDataType.STRING) ?: "nothing"}' " +
                        "[${it.itemMeta?.lore()?.joinToString(" / ") { line -> plainText.serialize(line) } ?: ""}]${if (it.hasData(io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS)) " (can be raised)" else ""}" }
                    val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(fighter)
                    val kinds = listOf("SWORD", "AXE", "PICKAXE").associateWith { kit?.abilityOn(it)?.id }
                    val results = ArrayList<String>()
                    for (found in listOf(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.IRON_SWORD, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_AXE)) {
                        fighter.inventory.setItem(spare, dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.stack(found))
                        BotManager.standIns.add(fighter.uniqueId)
                        dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.stampTools(fighter)
                        val asPlayer = says(spare)
                        val droppable = fighter.inventory.getItem(spare)?.let { dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.free(it) }
                        // Right-clicked, as a player would: does the kit's ability take it for its own tool?
                        val before = kit?.abilityOn(dev.betrix.superSmashMobsBrawl.minigames.LootRules.toolKind(found.material) ?: "")?.rechargeProgress()
                        val heldWas = fighter.inventory.itemInMainHand.clone()
                        fighter.inventory.setItemInMainHand(fighter.inventory.getItem(spare)?.clone())
                        org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.player.PlayerInteractEvent(fighter, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, fighter.inventory.itemInMainHand, null,
                            org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND))
                        val after = kit?.abilityOn(dev.betrix.superSmashMobsBrawl.minigames.LootRules.toolKind(found.material) ?: "")?.rechargeProgress()
                        val hits = kit?.getMeleeDamage()
                        fighter.inventory.setItemInMainHand(heldWas)
                        BotManager.standIns.remove(fighter.uniqueId)
                        dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.stampTools(fighter)
                        results += "${found.id}: in a player's inventory $asPlayer, may still be dropped: $droppable, right-clicked: its ability's recharge went from $before to $after, hits for $hits in the hand; in a bot's ${says(spare)}"
                        fighter.inventory.setItem(spare, null)
                    }
                    log("${kit?.id} has abilities on $kinds. ${results.joinToString(". ")}")
                }
                // "/spawn item gamemodes" in a match: a click on a thing takes it.
                run {
                    dev.betrix.superSmashMobsBrawl.items.ItemMenus.chestItems(fighter, spawn = true)
                    val page = fighter.openInventory
                    val bridge = dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.ICE_BRIDGE
                    fun has() = fighter.inventory.contents.sumOf { if (dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.of(it) == bridge) it!!.amount else 0 }
                    val had = has()
                    org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(page, container, bridge.guideSlot, left, pick))
                    log("the page of /spawn item gamemodes ('${plainText.serialize(page.title())}'): clicked the Ice Bridge -> ${has() - had} more in the inventory")
                    fighter.closeInventory()
                    fighter.inventory.contents.forEachIndexed { slot, item -> if (dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.of(item) == bridge) fighter.inventory.setItem(slot, null) }
                }
                // Thrown away and picked up again: a chest item may be, an ability's tool may not.
                val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
                fun drops(stack: org.bukkit.inventory.ItemStack): Boolean {
                    val entity = fighter.world.dropItem(fighter.location, stack)
                    val ok = org.bukkit.event.player.PlayerDropItemEvent(fighter, entity).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                    entity.remove(); return ok
                }
                fun picksUp(stack: org.bukkit.inventory.ItemStack): Boolean {
                    val entity = fighter.world.dropItem(fighter.location, stack)
                    val ok = org.bukkit.event.entity.EntityPickupItemEvent(fighter, entity, 0).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                    entity.remove(); return ok
                }
                log("may drop a chest sword: ${drops(chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.IRON_SWORD))}; may drop its ability tool: ${fighter.inventory.getItem(tool)?.let { drops(it.clone()) }}; " +
                    "may pick up chest steak: ${picksUp(chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, 4))}; may pick up a plain diamond: ${picksUp(org.bukkit.inventory.ItemStack.of(org.bukkit.Material.DIAMOND))}")
                // Armor is what is worn, a weapon what is held.
                val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(fighter)
                val chestSlot = org.bukkit.inventory.EquipmentSlot.CHEST
                val worn = fighter.inventory.getItem(chestSlot).clone()
                val armorWas = kit?.getArmor()
                fighter.inventory.setItem(chestSlot, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_CHESTPLATE)); val armorDiamond = kit?.getArmor()
                fighter.inventory.setItem(chestSlot, org.bukkit.inventory.ItemStack.empty()); val armorBare = kit?.getArmor()
                fighter.inventory.setItem(chestSlot, worn)
                val held = fighter.inventory.itemInMainHand.clone()
                val hitWas = kit?.getMeleeDamage()
                val free = (9 until 36).firstOrNull { fighter.inventory.getItem(it) == null } ?: 35
                fighter.inventory.setItem(free, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_SWORD)); val hitSword = kit?.getMeleeDamage()
                fighter.inventory.setItem(free, null)
                fighter.inventory.setItemInMainHand(held)
                log("${kit?.id}: armor $armorWas icons in its own ${worn.type.name.lowercase()}, $armorDiamond in a diamond chestplate, $armorBare with none; hits for $hitWas, $hitSword with a diamond sword")
                // The special items, one after another, as a right click with each in the hand.
                val before = fighter.location.clone()
                for (special in dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.entries.filter { it.kind == dev.betrix.superSmashMobsBrawl.minigames.LootRules.Kind.SPECIAL || it == dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.FIRE_CHARGE }) {
                    fighter.inventory.setItemInMainHand(chestLoot.stack(special, 2))
                    val event = org.bukkit.event.player.PlayerInteractEvent(fighter, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, fighter.inventory.itemInMainHand, null,
                        org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND)
                    org.bukkit.Bukkit.getPluginManager().callEvent(event)
                    log("right-clicked with ${special.title ?: special.id}: ${if (special in dev.betrix.superSmashMobsBrawl.minigames.LootRules.HELD) "${dev.betrix.superSmashMobsBrawl.minigames.LootRules.HELD_USES - chestLoot.usesLeft(fighter.inventory.itemInMainHand)} of its ${dev.betrix.superSmashMobsBrawl.minigames.LootRules.HELD_USES} uses gone" else "${2 - fighter.inventory.itemInMainHand.amount} used"}, moved ${"%.1f".format(fighter.location.distance(before))} blocks, " +
                        "ice within 6 blocks ${(-6..6).sumOf { dx -> (-6..6).count { dz -> (-3..1).any { dy -> fighter.location.clone().add(dx.toDouble(), dy.toDouble(), dz.toDouble()).block.type == org.bukkit.Material.ICE } } }}")
                    mode.testRest(fighter)
                }
                fighter.inventory.setItemInMainHand(held)
                // What one fighter does to another here: ten points of damage past armor, as the game applies it.
                game.allPlayers().mapNotNull { it.player }.firstOrNull { it != fighter && it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }?.let { other ->
                    val health = other.health
                    other.health = other.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
                    val hit = dev.betrix.superSmashMobsBrawl.events.BrawlDamageEvent(other, dev.betrix.superSmashMobsBrawl.events.Damager.DamagerLivingEntity(fighter), 10.0,
                        damageType = dev.betrix.superSmashMobsBrawl.events.BrawlDamageType.Projectile, sourceName = "Test", ignoreArmor = true)
                    hit.callEvent()
                    val own = dev.betrix.superSmashMobsBrawl.events.BrawlDamageEvent(other, dev.betrix.superSmashMobsBrawl.events.Damager.System, 10.0, sourceName = "Test", automaticKnockback = false, ignoreArmor = true)
                    other.health = other.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
                    own.callEvent()
                    other.health = health.coerceAtLeast(1.0)
                    log("10 damage dealt to ${BotManager.displayNameOf(other)} by a fighter: ${hit.appliedDamage} applied; by the game itself: ${own.appliedDamage} applied")
                }
                // And something to eat, for a bot to find it has when its bar is low.
                fighter.inventory.setItem(free, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.RAW_BEEF, 3)); fighter.foodLevel = 8
                log("given 3 raw beef at 8 hunger points: what it does with it is in the [chests] lines that follow")
                // A block of the island underfoot, the chest itself, and a block put down beside the fighter and far over the build limit.
                val ground = fighter.location.clone().add(0.0, -0.5, 0.0).block
                fun breaks(block: org.bukkit.block.Block) = org.bukkit.event.block.BlockBreakEvent(block, fighter).also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                fun places(block: org.bukkit.block.Block) = org.bukkit.event.block.BlockPlaceEvent(block, block.state, block.getRelative(org.bukkit.block.BlockFace.DOWN),
                    org.bukkit.inventory.ItemStack.of(org.bukkit.Material.OAK_PLANKS), fighter, true, org.bukkit.inventory.EquipmentSlot.HAND)
                    .also { org.bukkit.Bukkit.getPluginManager().callEvent(it) }.isCancelled.not()
                log("may break the ${ground.type.name.lowercase()} underfoot: ${breaks(ground)}; may break the chest: ${breaks(chest)}; " +
                    "may put a block beside it: ${places(fighter.location.clone().add(1.0, 0.0, 0.0).block)}; 200 blocks up: ${places(fighter.location.clone().add(0.0, 200.0, 0.0).block)}; hotbar after breaking ${hotbar()}")
            }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        }
    }

    @Execute(name = "crystaltest")
    @Description("Debug: in every Skywars or Survival Games match each living bot's inventory is arranged as a player might have it (a found sword and steak in the hotbar, its first ability tool in the backpack), then each of its kit's four Smash Crystals is used and ended in turn, with the steak moved and one eaten and something new put in the hotbar meanwhile; what was lost, copied or out of place afterwards is logged as [mode]. 'old' as the mode: the hotbar kept by slot, as it was")
    fun crystalTest(@Context sender: CommandSender, @Arg how: String) {
        if (!allowed(sender)) return
        val smash = dev.betrix.superSmashMobsBrawl.smash.SmashService
        val chestLoot = dev.betrix.superSmashMobsBrawl.minigames.ChestLoot
        val key = org.bukkit.NamespacedKey(plugin, "abilityId")
        val string = org.bukkit.persistence.PersistentDataType.STRING
        dev.betrix.superSmashMobsBrawl.smash.SmashSession.strictHotbar = how.equals("old", true)
        try {
            for (game in minigameService.activeMinigames()) {
                if (game.modeGame !is dev.betrix.superSmashMobsBrawl.minigames.ChestGame || game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) continue
                val where = "${game.mode?.label} on ${game.worldManager.getWorld()?.data?.id}${if (how.equals("old", true)) " (the hotbar kept by slot, as it was)" else ""}"
                var used = 0; var wrong = 0
                val kinds = java.util.TreeMap<String, Int>()
                for (fighter in game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }) runCatching {
                    val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(fighter) ?: return@runCatching
                    val inv = fighter.inventory
                    smash.clear(fighter)
                    // What a thing is, for counting: a found thing by its name, a tool by its ability, a crystal's tool by its power.
                    fun what(item: org.bukkit.inventory.ItemStack): String {
                        val data = item.itemMeta?.persistentDataContainer
                        return chestLoot.of(item)?.let { "found ${it.id}" } ?: data?.get(dev.betrix.superSmashMobsBrawl.smash.SmashItems.POWER, string)?.let { "crystal tool $it" }
                            ?: data?.get(key, string)?.let { "tool $it" } ?: item.type.name.lowercase()
                    }
                    fun layout(): Map<Int, org.bukkit.inventory.ItemStack> = (0..35).mapNotNull { slot -> inv.getItem(slot)?.takeIf { !it.type.isAir }?.let { slot to it.clone() } }.toMap()
                    fun totals(of: Map<Int, org.bukkit.inventory.ItemStack>) = of.values.groupBy(::what).mapValues { (_, items) -> items.sumOf { it.amount } }
                    // As a player might have it: four slots cleared for the test, then a sword and steak in the hotbar and the first tool in the backpack.
                    for (slot in listOf(5, 6, 7, 20, 21)) inv.getItem(slot)?.takeIf { !it.type.isAir }?.let { item ->
                        val to = (9..35).firstOrNull { it != 20 && it != 21 && inv.getItem(it).let { i -> i == null || i.type.isAir } } ?: return@runCatching
                        inv.setItem(to, item); inv.setItem(slot, null)
                    }
                    inv.setItem(5, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.DIAMOND_SWORD))
                    (0..8).firstOrNull { slot -> inv.getItem(slot)?.let { chestLoot.of(it) == null && it.itemMeta?.persistentDataContainer?.has(key, string) == true } == true }
                        ?.let { slot -> inv.setItem(20, inv.getItem(slot)); inv.setItem(slot, null) }
                    for (tier in dev.betrix.superSmashMobsBrawl.smash.SmashTier.entries) {
                        (0..35).forEach { slot -> if (chestLoot.of(inv.getItem(slot)) in setOf(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.SNOWBALLS)) inv.setItem(slot, null) }
                        if (inv.getItem(6).let { it != null && !it.type.isAir }) continue
                        inv.setItem(6, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, 4))
                        val before = layout()
                        if (!smash.activate(fighter, tier)) continue
                        val session = smash.session(fighter) ?: continue
                        val spec = dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.get(kit.id, tier)
                        used++; kinds.merge(spec.kind.name.lowercase(), 1, Int::plus)
                        val during = layout()
                        // Meanwhile: the steak, if it is to be seen, goes to the backpack with one of it eaten; and something new comes into the hotbar.
                        val expected = HashMap(totals(before))
                        (0..35).firstOrNull { chestLoot.of(inv.getItem(it)) == dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF }?.let { slot ->
                            inv.setItem(slot, null); inv.setItem(21, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.COOKED_BEEF, 3)); expected["found cooked_beef"] = 3
                        }
                        // (Into the compass's slot if a form has emptied it, so that the compass has to come back to a slot that is taken; else any free one.)
                        fun open(slot: Int) = inv.getItem(slot).let { i -> i == null || i.type.isAir }
                        val newAt = before.entries.firstOrNull { it.value.type == org.bukkit.Material.COMPASS }?.key?.takeIf { it in 0..8 && open(it) } ?: (0..8).firstOrNull(::open)
                        if (newAt != null) { inv.setItem(newAt, chestLoot.stack(dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.SNOWBALLS, 3)); expected["found snowballs"] = 3 }
                        // The power ends, as it does when its time or its uses are up.
                        session.powers.values.toList().forEach { power -> session.moves.end(power); power.summons.toList().forEach { it.remove() }; session.powers.remove(power.spec.key) }
                        session.rebuild()
                        val after = layout()
                        val now = totals(after)
                        val lost = expected.filter { (thing, count) -> (now[thing] ?: 0) < count }.map { (thing, count) -> "$thing ${now[thing] ?: 0} of $count" }
                        val extra = now.filter { (thing, count) -> count > (expected[thing] ?: 0) }.map { (thing, count) -> "$thing $count for ${expected[thing] ?: 0}" }
                        // The kit's own things are where the player had them.
                        val moved = before.filter { (slot, item) -> chestLoot.of(item) == null && after[slot]?.let(::what) != what(item) }.map { (slot, item) -> "${what(item)} not in slot $slot" }
                        if (lost.isNotEmpty() || extra.isNotEmpty() || moved.isNotEmpty()) {
                            wrong++
                            plugin.logger.info("[mode] crystal test, $where: ${BotManager.displayNameOf(fighter)} (${kit.id}) after its ${tier.name.lowercase()} crystal (${spec.name}, ${spec.kind.name.lowercase()}): " +
                                "lost $lost; too many $extra; out of place $moved; hotbar while it lasted ${(0..8).map { during[it]?.let(::what) ?: "-" }}")
                        } else if (used <= 4) plugin.logger.info("[mode] crystal test, $where: ${BotManager.displayNameOf(fighter)} (${kit.id}), ${tier.name.lowercase()} crystal (${spec.name}, ${spec.kind.name.lowercase()}): " +
                            "hotbar before ${(0..8).map { before[it]?.let(::what) ?: "-" }}, while it lasted ${(0..8).map { during[it]?.let(::what) ?: "-" }}, after ${(0..8).map { after[it]?.let(::what) ?: "-" }}; backpack after ${after.filterKeys { it > 8 }.map { (slot, item) -> "$slot ${what(item)}${if (item.amount > 1) " x${item.amount}" else ""}" }}")
                    }
                    smash.clear(fighter)
                }.onFailure { plugin.logger.info("[mode] crystal test, $where: FAILED for ${BotManager.displayNameOf(fighter)}: $it"); it.printStackTrace() }
                plugin.logger.info("[mode] crystal test, $where: $used crystals used and ended ($kinds); $wrong of them left something lost, copied or out of place")
            }
        } finally { dev.betrix.superSmashMobsBrawl.smash.SmashSession.strictHotbar = false }
    }

    @Execute(name = "settingscmd")
    @Description("Debug: a bot in the lobby types /settings; what is open half a second later, and the line a player is told when they join, are logged as [misctest]")
    fun settingsCommand(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val known = org.bukkit.Bukkit.getCommandMap().getCommand("settings")
        plugin.logger.info("[misctest] the server knows /settings: ${known != null}; at a join a player is told: \"${plainText.serialize(dev.betrix.superSmashMobsBrawl.services.MiscSettings.JOIN_LINE)}\"")
        val ran = org.bukkit.Bukkit.dispatchCommand(bot, "settings")
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            plugin.logger.info("[misctest] ${bot.name} typed /settings (ran: $ran) -> '${plainText.serialize(bot.openInventory.title())}', ${bot.openInventory.topInventory.size} slots; " +
                "slot 18: ${bot.openInventory.topInventory.getItem(18)?.let { "${it.type.name.lowercase()} '${it.itemMeta?.displayName()?.let(plainText::serialize)}'" }}")
            bot.closeInventory()
            BotManager.despawn(bot)
        }, 10L)
    }

    @Execute(name = "tooltest")
    @Description("Debug: what an ability tool is made of for a Buffed and for a Nerfed kit, with the resource pack and without, and in Skywars; logged as [mode]")
    fun toolTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val stats = dev.betrix.superSmashMobsBrawl.services.KitStatsService
        val verdicts = dev.betrix.superSmashMobsBrawl.kits.KitVerdict.entries
        fun say(item: org.bukkit.inventory.ItemStack) = "${item.type.name.lowercase()}" +
            (item.getData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL)?.takeIf { it.namespace() == "ssm" }?.let { " drawn as $it" } ?: "") +
            " '${item.itemMeta?.customName()?.let(plainText::serialize) ?: ""}' [${item.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""}]"
        for ((kit, ability) in listOf("skeleton" to "bone_blast", "iron_golem" to "fissure", "skeleton" to "roped_arrow")) {
            val tool = dev.betrix.superSmashMobsBrawl.services.KitPresentation.abilityItem(kit, ability, true)
            for (verdict in verdicts) for (pack in listOf(true, false))
                plugin.logger.info("[mode] tool test, $ability (${tool.type.name.lowercase()}) ${verdict.label.ifBlank { "normal" }}, ${if (pack) "with" else "without"} the pack: ${say(stats.look(tool.clone(), verdict, pack))}")
            for (mode in dev.betrix.superSmashMobsBrawl.services.OtherMode.entries)
                plugin.logger.info("[mode] tool test, $ability in ${mode.label}: ${say(dev.betrix.superSmashMobsBrawl.services.ModeTools.dress(mode, tool.clone()))}")
        }
    }

    @Execute(name = "arttest")
    @Description("Debug: Ability Art. Every picture a tool can show is looked up in the resource pack as it is served; a bot in the lobby carries each kit's tools with the switch on, off and on again; every tool a Buffed or Nerfed kit, a chest mode, a Mystery Ability and a Smash Crystal can make is named with the picture it shows. In every match being played, a fighter's tools, a Mystery Ability and a Smash Crystal, with the switch flipped off and on mid-match, and whether every ability still knows its tool afterwards. Logged as [art]")
    fun artTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val art = dev.betrix.superSmashMobsBrawl.services.AbilityArt
        val rules = dev.betrix.superSmashMobsBrawl.services.AbilityArtRules
        val misc = dev.betrix.superSmashMobsBrawl.services.MiscSettings
        val option = dev.betrix.superSmashMobsBrawl.services.MiscSettings.Option.ABILITY_ART
        val presentation = dev.betrix.superSmashMobsBrawl.services.KitPresentation
        val json = kotlinx.serialization.json.Json
        fun log(text: String) = plugin.logger.info("[art] $text")
        val kits = dataService.getAllKits().filter { it.userFacing && it.id in dev.betrix.superSmashMobsBrawl.services.KitMenuLayout.slots }
        runCatching {
            // ---- what there is a picture of
            val abilities = kits.flatMap { kit -> kit.abilities.map { it.id } }.distinct()
            val without = abilities.filter { it !in art.tools }
            val wrongTool = abilities.filter { id -> art.tools[id]?.let { it != rules.toolOf(dataService.getAbility(id)?.hotbarItem ?: "") } == true }
            log("${art.tools.size} abilities have a picture (${art.tools.values.groupingBy { it }.eachCount().toSortedMap()}), ${art.pictures.size} pictures with the handles and the bows' pulls; " +
                "the ${kits.size} kits of the menu have ${abilities.size} abilities: ${without.size} without a picture $without, ${wrongTool.size} drawn on another tool than the ability's own $wrongTool")

            // ---- the pack as it is served
            val files = dev.betrix.superSmashMobsBrawl.services.ResourcePackService.served {
                it.startsWith("assets/minecraft/items/") || it.contains("/ability/") || it.startsWith("assets/ssm/items/ruby_") ||
                    it.startsWith("assets/ssm/items/unseen_minecraft_") || it.contains("ability_art")
            }
            if (files == null) log("no resource pack has been built yet")
            else {
                fun tree(path: String) = files[path]?.let { (json.parseToJsonElement(it.decodeToString()) as kotlinx.serialization.json.JsonObject)["model"] as? kotlinx.serialization.json.JsonObject }
                fun models(of: kotlinx.serialization.json.JsonElement): List<String> = when (of) {
                    is kotlinx.serialization.json.JsonObject -> of.entries.flatMap { (key, value) -> if (key == "model" && value is kotlinx.serialization.json.JsonPrimitive) listOf(value.content) else models(value) }
                    is kotlinx.serialization.json.JsonArray -> of.flatMap(::models)
                    else -> emptyList()
                }
                // A model of the pack's -> the picture it draws, if model and picture are both really in the pack.
                fun pictureOf(model: String): String? {
                    val name = model.removePrefix("ssm:item/ability/")
                    if (name == model) return null
                    val file = files["assets/ssm/models/item/ability/$name.json"] ?: return null
                    val texture = (((json.parseToJsonElement(file.decodeToString()) as kotlinx.serialization.json.JsonObject)["textures"] as? kotlinx.serialization.json.JsonObject)
                        ?.get("layer0") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return null
                    return texture.removePrefix("ssm:item/ability/").takeIf { files.containsKey("assets/ssm/textures/item/ability/$it.png") }
                }
                fun case(of: kotlinx.serialization.json.JsonObject, ability: String) = (of["cases"] as? kotlinx.serialization.json.JsonArray)
                    ?.map { it as kotlinx.serialization.json.JsonObject }?.firstOrNull { (it["when"] as? kotlinx.serialization.json.JsonPrimitive)?.content == ability }?.get("model")
                var looked = 0
                val bad = ArrayList<String>()
                fun check(path: String, material: String, ruby: Boolean, own: String) {
                    val definition = tree(path) ?: run { bad += "no $path"; return }
                    val fallback = definition["fallback"]?.let(::models).orEmpty()
                    if (fallback.isEmpty() || fallback.any { !it.startsWith(own) }) bad += "$path: with nothing written on the item it draws $fallback, not the item's own"
                    for (ability in art.tools.keys) {
                        looked++
                        val want = rules.picture(material, ruby, ability, art.tools, art.pictures)
                        val drawn = case(definition, ability)?.let(::models).orEmpty()
                        val got = drawn.map(::pictureOf)
                        if (material == "BOW" && want != null) { if (got.size != 4 || got.any { it == null } || got.first() != want) bad += "$path $ability: a bow and its three pulls should be drawn, the pack has $drawn" }
                        else if (got.singleOrNull() != want && !(want == null && drawn.isEmpty())) bad += "$path $ability: should show $want, the pack shows $drawn"
                    }
                }
                for (made in rules.HANDLES.keys) for (tool in rules.TOOLS)
                    check("assets/minecraft/items/${made}_$tool.json", "${made}_$tool".uppercase(), false, "minecraft:item/${made}_$tool")
                for (tool in rules.TOOLS) check("assets/ssm/items/ruby_$tool.json", "IRON_${tool.uppercase()}", true, "minecraft:item/iron_$tool")
                check("assets/minecraft/items/bow.json", "BOW", false, "minecraft:item/bow")
                val unseen = (rules.HANDLES.keys.flatMap { made -> rules.TOOLS.map { "${made}_$it" } } + "bow").map { "assets/ssm/items/unseen_minecraft_$it.json" }
                val unseenWith = unseen.count { files[it]?.decodeToString()?.contains("custom_model_data") == true }
                val icons = listOf("assets/ssm/items/ability_art.json", "assets/ssm/items/selected_ssm_ability_art.json").count { it in files }
                log("the pack as served: ${files.keys.count { it.startsWith("assets/ssm/textures/item/ability/") }} pictures, ${files.keys.count { it.startsWith("assets/ssm/models/item/ability/") }} models; " +
                    "$looked tool-and-ability pairs looked up in ${rules.HANDLES.size * rules.TOOLS.size + rules.TOOLS.size + 1} definitions, ${bad.size} wrong${if (bad.isEmpty()) "" else ": ${bad.take(12)}"}; " +
                    "$unseenWith of ${unseen.size} unseen (invisible fighter's) models show the picture too; $icons of 2 icons of the switch")
            }

            // ---- every tool that can be made, and what it shows
            // (In a match of sixteen the first of the roster is playing: whoever is free walks the lobby, and with nobody free only this part is skipped.)
            val bot = BotManager.rosterProfiles().firstNotNullOfOrNull { BotManager.spawn(it) }
            if (bot == null) log("no bot is free to walk the lobby: that part is skipped")
            else {
            dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
            dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
            val was = misc.on(bot.uniqueId, option)
            try {
                for (state in listOf(true, false, true)) {
                    misc.set(bot.uniqueId, option, state)
                    var tools = 0
                    val drawn = ArrayList<String>()
                    for (def in kits) {
                        presentation.clearPreview(bot); presentation.equipPreview(bot, def)
                        for (entry in def.abilities) { tools++; if (art.shown(bot.inventory.getItem(dataService.getAbility(entry.id)?.itemSlot ?: continue)) == entry.id) drawn += entry.id }
                    }
                    log("lobby, the switch ${if (state) "on" else "off"}: ${drawn.size} of $tools tools of ${kits.size} kits carried about the lobby show their own picture")
                }
                // The switch flipped while the tools are in the hotbar: they change where they are.
                val skeleton = kits.first { it.id == "skeleton" }
                presentation.clearPreview(bot); presentation.equipPreview(bot, skeleton)
                fun hotbar() = (0..8).mapNotNull { bot.inventory.getItem(it)?.takeIf { item -> !item.type.isAir } }.joinToString { "${it.type.name.lowercase()}=${art.shown(it) ?: "plain"}" }
                val first = hotbar()
                misc.set(bot.uniqueId, option, false); art.refresh(bot); val off = hotbar()
                misc.set(bot.uniqueId, option, true); art.refresh(bot)
                log("lobby, a Skeleton's tools in the hotbar: [$first]; the switch flipped off: [$off]; and on again: [${hotbar()}]")
                presentation.clearPreview(bot)

                val stats = dev.betrix.superSmashMobsBrawl.services.KitStatsService
                val wrong = ArrayList<String>()
                val samples = ArrayList<String>()
                for ((ability, tool) in art.tools) {
                    val kit = kits.firstOrNull { k -> k.abilities.any { it.id == ability } }?.id ?: continue
                    fun made(change: (org.bukkit.inventory.ItemStack) -> org.bukkit.inventory.ItemStack) =
                        art.shown(art.dress(bot, change(presentation.abilityItem(kit, ability)), ability))
                    val bow = tool == "bow"
                    val looks = linkedMapOf(
                        "normal" to (made { it } to ability),
                        "Nerfed" to (made { stats.look(it, dev.betrix.superSmashMobsBrawl.kits.KitVerdict.NERFED, true) } to if (bow) ability else "${ability}_gold"),
                        "Buffed" to (made { stats.look(it, dev.betrix.superSmashMobsBrawl.kits.KitVerdict.BUFFED, true) } to if (bow) ability else "${ability}_ruby"),
                        "Buffed, holder without the pack" to (made { stats.look(it, dev.betrix.superSmashMobsBrawl.kits.KitVerdict.BUFFED, false) } to if (bow) ability else "${ability}_ruby"),
                        "Skywars" to (made { dev.betrix.superSmashMobsBrawl.services.ModeTools.dress(dev.betrix.superSmashMobsBrawl.services.OtherMode.SKYWARS, it) } to if (bow) ability else "${ability}_gold"),
                        "Mystery Ability" to (made { dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.tool(dev.betrix.superSmashMobsBrawl.abilities.Borrowed(kit, 7, 7, 0.5, 0), ability) } to if (bow) ability else "${ability}_copper"),
                        // (The Ability Upgrade makes the tool diamond where it lies; there is none for a bow.)
                        "Ability Upgrade" to (made { stack -> if (!bow) stack.type = org.bukkit.Material.valueOf("DIAMOND_${tool.uppercase()}"); stack } to if (bow) ability else "${ability}_diamond"))
                    looks.forEach { (how, pair) -> if (pair.first != pair.second) wrong += "$ability $how shows ${pair.first}, not ${pair.second}" }
                    if (ability in setOf("chicken_missile", "egg_blaster", "roped_arrow", "trade_scatter")) samples += "$ability: " + looks.entries.joinToString { "${it.key} ${it.value.first}" }
                }
                log("every way a kit's tool is made (normal, Nerfed, Buffed, Buffed without the pack, Skywars, Mystery Ability, Ability Upgrade) for ${art.tools.size} abilities: ${wrong.size} show the wrong picture${if (wrong.isEmpty()) "" else " ${wrong.take(10)}"}")
                samples.forEach { log("for example, $it") }

                // A Buffed kit's tool is drawn in ruby by the pack: with the Ability Upgrade it is diamond for its uses, and ruby again after them.
                run {
                    val items = dev.betrix.superSmashMobsBrawl.items.ItemService
                    val upgrade = dev.betrix.superSmashMobsBrawl.items.ArenaItem.DIAMOND_AXE
                    bot.inventory.clear()
                    bot.inventory.setItem(0, art.dress(bot, stats.look(presentation.abilityItem("chicken", "chicken_missile"), dev.betrix.superSmashMobsBrawl.kits.KitVerdict.BUFFED, true), "chicken_missile"))
                    fun look() = bot.inventory.getItem(0).let { "${it?.type?.name?.lowercase()}=${art.shown(it) ?: "plain"}" }
                    val before = look()
                    val given = items.give(bot, upgrade)
                    val during = look()
                    repeat(upgrade.uses + 1) { items.beginCast(bot, "chicken_missile") }
                    log("a Buffed kit's tool (ruby) and the Ability Upgrade: [$before]; upgraded${if (given) "" else " (NOT given)"}: [$during]; used up: [${look()}]")
                    bot.inventory.clear()
                }

                // A Smash Crystal's tool: the picture of the ability it powers up, with the dark handle; a tool of another kind than the ability's own stays as it is.
                val crystals = dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.specs.filter { it.kind == dev.betrix.superSmashMobsBrawl.smash.SmashKind.TOOL }
                val plain = ArrayList<String>()
                val crystalWrong = ArrayList<String>()
                for (spec in crystals) {
                    val item = art.dress(bot, dev.betrix.superSmashMobsBrawl.smash.SmashItems.tool(dev.betrix.superSmashMobsBrawl.smash.SmashPower(spec, 0L)), spec.ability)
                    val shown = art.shown(item)
                    val want = spec.ability?.let { rules.picture(spec.material.name, false, it, art.tools, art.pictures) }
                    if (shown != want) crystalWrong += "${spec.key} shows $shown, not $want"
                    if (shown == null) plain += "${spec.name} (${spec.material.name.lowercase()} for ${spec.ability}, drawn on a ${art.tools[spec.ability]})"
                }
                val enchanted = crystals.count { dev.betrix.superSmashMobsBrawl.smash.SmashItems.tool(dev.betrix.superSmashMobsBrawl.smash.SmashPower(it, 0L)).getData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE) == true }
                log("Smash Crystal tools: ${crystals.size - plain.size} of ${crystals.size} show their ability's picture with the dark handle, ${crystalWrong.size} wrong $crystalWrong; left as they are: $plain; $enchanted of ${crystals.size} look enchanted")
                misc.set(bot.uniqueId, option, false)
                val offCrystals = crystals.count { art.shown(art.dress(bot, dev.betrix.superSmashMobsBrawl.smash.SmashItems.tool(dev.betrix.superSmashMobsBrawl.smash.SmashPower(it, 0L)), it.ability)) != null }
                val offTools = art.tools.keys.count { ability -> kits.firstOrNull { k -> k.abilities.any { it.id == ability } }?.let { art.shown(art.dress(bot, presentation.abilityItem(it.id, ability), ability)) } != null }
                log("with the switch off: $offTools kit tools and $offCrystals crystal tools show a picture (none should)")
            } finally {
                misc.set(bot.uniqueId, option, was)
                BotManager.despawn(bot)
            }
            }

            // ---- in a match
            val smash = dev.betrix.superSmashMobsBrawl.smash.SmashService
            for (game in minigameService.activeMinigames()) {
                if (game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) continue
                val where = "${game.mode?.label ?: "the normal game"} on ${game.worldManager.getWorld()?.data?.id}"
                val living = game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && !game.respawnManager.isRespawning(it) }
                val everybody = living.flatMap { fighter -> (0..40).mapNotNull { fighter.inventory.getItem(it) }.filter { art.abilityOf(it) != null } }
                log("$where: ${living.size} fighters alive hold ${everybody.size} ability tools, ${everybody.count { art.shown(it) != null }} of them drawn as their ability (${everybody.groupingBy { it.type.name.lowercase().substringBefore('_') }.eachCount().toSortedMap()})")
                val fighter = living.firstOrNull { f -> (0..8).any { f.inventory.getItem(it).let { i -> i == null || i.type.isAir } } } ?: continue
                val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(fighter) ?: continue
                val whose = game.host ?: fighter.uniqueId
                val before = misc.on(whose, option)
                fun tools() = (0..40).mapNotNull { fighter.inventory.getItem(it) }.filter { art.abilityOf(it) != null }
                    .joinToString { "${it.type.name.lowercase()}=${art.shown(it) ?: "plain"}${if (it.getData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE) == true) " (enchanted)" else ""}" }
                fun unknown() = kit.toolsUnknown().let { if (it.isEmpty()) "every ability knows its tool" else "abilities that no longer know their tool: $it" }
                runCatching {
                    smash.clear(fighter, true)
                    log("$where, ${BotManager.displayNameOf(fighter)} (${kit.id}): [${tools()}]; ${unknown()}")
                    // A Mystery Ability of another kit, and the first of the kit's crystals that is a tool.
                    val lend = dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.everything().firstOrNull { it.first != kit.id && it.second !in kit.abilityIds() && art.tools[it.second] != "bow" }
                    fighter.inventory.heldItemSlot = (0..8).first { fighter.inventory.getItem(it).let { i -> i == null || i.type.isAir } }
                    val lent = lend != null && dev.betrix.superSmashMobsBrawl.abilities.MysteryAbility.grant(fighter, lend)
                    val tier = dev.betrix.superSmashMobsBrawl.smash.SmashTier.entries.firstOrNull { dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.get(kit.id, it).kind == dev.betrix.superSmashMobsBrawl.smash.SmashKind.TOOL }
                    val crystal = tier != null && smash.activate(fighter, tier)
                    log("$where, with ${if (lent) "the Mystery Ability ${lend?.second}" else "no Mystery Ability"} and ${if (crystal) "the crystal ${dev.betrix.superSmashMobsBrawl.smash.SmashCatalog.get(kit.id, tier!!).name}" else "no crystal"}: [${tools()}]")
                    misc.set(whose, option, false); art.redraw(fighter)
                    log("$where, the switch flipped off mid-match: [${tools()}]")
                    smash.clear(fighter, true)
                    log("$where, the crystal ended with the switch off: [${tools()}]; ${unknown()}")
                    if (tier != null) smash.activate(fighter, tier)
                    misc.set(whose, option, true); art.redraw(fighter)
                    log("$where, the crystal used again and the switch flipped on: [${tools()}]")
                    smash.clear(fighter, true)
                    if (lend != null) kit.getAbility(lend.second)?.takeIf { it.borrowed != null }?.let(kit::release)
                    log("$where, crystal ended and Mystery Ability handed back: [${tools()}]; ${unknown()}")
                    // The Ability Upgrade: the tool is diamond for four uses, and drawn as its ability tinted diamond blue.
                    val items = dev.betrix.superSmashMobsBrawl.items.ItemService
                    val upgrade = dev.betrix.superSmashMobsBrawl.items.ArenaItem.DIAMOND_AXE
                    val given = items.give(fighter, upgrade)
                    val upgraded = (0..8).mapNotNull { fighter.inventory.getItem(it) }.firstOrNull { it.type.name.startsWith("DIAMOND_") && art.abilityOf(it) != null }
                    log("$where, ${if (given) "an Ability Upgrade picked up" else "no Ability Upgrade could be given"}: [${tools()}]")
                    if (upgraded != null) {
                        val id = art.abilityOf(upgraded)!!
                        misc.set(whose, option, false); art.redraw(fighter)
                        val off = tools()
                        misc.set(whose, option, true); art.redraw(fighter)
                        log("$where, the switch flipped off with the upgrade on: [$off]; and on again: [${tools()}]")
                        // (Its four uses, and one more cast after them: what an ability does each time it is used.)
                        repeat(upgrade.uses + 1) { items.beginCast(fighter, id) }
                        log("$where, the upgrade used up: [${tools()}]")
                    }
                }.onFailure { log("$where: FAILED for ${BotManager.displayNameOf(fighter)}: $it"); it.printStackTrace() }
                misc.set(whose, option, before)
                art.redraw(fighter)
            }
            log("done")
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
    }

    @Execute(name = "loot")
    @Description("Debug: what is in the chests of every Skywars or Survival Games match right now: how many things a chest holds (fewest, most, average), how many of each rarity, and the count of every kind, logged as [mode]")
    fun loot(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            val (kinds, sizes) = mode.lootCensus()
            val total = kinds.values.sum().coerceAtLeast(1)
            val byRarity = dev.betrix.superSmashMobsBrawl.minigames.LootRules.Rarity.entries.joinToString(", ") { r -> "${r.label} ${kinds.filterKeys { dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.of(it)?.rarity == r }.values.sum() * 100 / total}%" }
            plugin.logger.info("[mode] loot on ${game.worldManager.getWorld()?.data?.id} (items ${if (game.settings.items) "${game.settings.itemIntervalSeconds}s" else "off"}): ${sizes.size} chests holding " +
                "${sizes.minOrNull()} to ${sizes.maxOrNull()} things, ${"%.1f".format(sizes.average())} on average; $byRarity; $kinds")
        }
    }

    @Execute(name = "modeend")
    @Description("Debug: in every Skywars or Survival Games match, what happens late happens now: 'supply' sends the supply drop down, 'corrupt' starts the corruption of Skywars, 'border' the border of Survival Games")
    fun modeEnd(@Context sender: CommandSender, @Arg what: String) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            plugin.logger.info("[mode] ${game.mode?.label} on ${game.worldManager.getWorld()?.data?.id}: ${mode.testHurry(what)}")
        }
    }

    @Execute(name = "polish")
    @Description("Debug: switches one of the changes of 2026-12-06 back to how it was, to measure it against: 'domchat' (Domination's kill and capture lines), 'domdrain' (what a beacon drained until 2026-12-08), 'corruption' (what Skywars takes at the end), 'start' (Survival Games' grace period); old or new")
    fun polish(@Context sender: CommandSender, @Arg what: String, @Arg how: String) {
        if (!allowed(sender)) return
        val old = how.equals("old", true)
        when (what.lowercase()) {
            "domchat" -> { dev.betrix.superSmashMobsBrawl.minigames.DominationGame.oldChat = old; dev.betrix.superSmashMobsBrawl.services.CombatLogService.allKills = old }
            "domcaptures" -> dev.betrix.superSmashMobsBrawl.minigames.DominationGame.allCaptures = old
            "domdrain" -> dev.betrix.superSmashMobsBrawl.minigames.DominationGame.oldDrain = old
            "corruption" -> dev.betrix.superSmashMobsBrawl.minigames.ChestGame.oldCorruption = old
            "start" -> dev.betrix.superSmashMobsBrawl.minigames.ChestGame.oldStart = old
            else -> return sender.sendMessage("One of domchat, domcaptures, domdrain, corruption, start")
        }
        plugin.logger.info("[polish] $what: ${if (old) "as it was" else "as it is now"}")
    }

    /** What the chat of each bot that stands in for a player has had in it since "bots chatmeter" was last called: all of it, and by kind. */
    private val chatCounts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicIntegerArray>()
    private var chatSince = 0L
    private val CHAT_TAP = Regex("Game - |^Death>|1st Place|You have left|RETURN TO LOBBY|race period|Left-click|is being captured|corrupt|Supply Drop is coming|border is closing")
    private var chatTask: org.bukkit.scheduler.BukkitTask? = null

    @Execute(name = "chatmeter")
    @Description("Debug: counts the lines that reach the chat of every bot standing in for a player (bots lobbytest), by kind, and logs them every minute as [chatmeter]; called again it logs the totals and starts over")
    fun chatMeter(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        fun report(label: String) {
            val minutes = ((System.currentTimeMillis() - chatSince) / 60000.0).coerceAtLeast(0.01)
            for ((name, c) in chatCounts) plugin.logger.info("[chatmeter] $name $label: ${c.get(0)} lines in ${"%.1f".format(minutes)} min (${"%.1f".format(c.get(0) / minutes)} a minute): " +
                "kills ${c.get(1)}, captures ${c.get(2)}, players' and bots' chat ${c.get(3)}, the rest ${c.get(0) - c.get(1) - c.get(2) - c.get(3)}")
        }
        if (chatSince > 0) report("in all")
        chatCounts.clear(); chatSince = System.currentTimeMillis()
        val byConnection = HashMap<Any, String>()
        for (id in BotManager.standIns) {
            val p = org.bukkit.Bukkit.getPlayer(id) ?: continue
            byConnection[(p as org.bukkit.craftbukkit.entity.CraftPlayer).handle.connection.connection] = p.name
            chatCounts[p.name] = java.util.concurrent.atomic.AtomicIntegerArray(4)
        }
        dev.betrix.superSmashMobsBrawl.bots.nms.FakeConnection.sniff = { connection, packet ->
            val name = byConnection[connection]
            val text = when {
                name == null -> null
                packet is net.minecraft.network.protocol.game.ClientboundSystemChatPacket -> if (packet.overlay()) null else packet.content().string
                packet is net.minecraft.network.protocol.game.ClientboundPlayerChatPacket || packet is net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket -> "1 chat"
                else -> null
            }
            if (name != null && text != null) chatCounts[name]?.let { c ->
                c.incrementAndGet(0)
                // (The lines whose order and wording a test is after are written out as they come.)
                if (CHAT_TAP.containsMatchIn(text)) plugin.logger.info("[chattap] $name: ${text.take(120)}")
                when {
                    text.startsWith("Death>") -> c.incrementAndGet(1)
                    text.contains("is being captured") -> c.incrementAndGet(2)
                    Regex("^\\d+ ").containsMatchIn(text) -> c.incrementAndGet(3)
                }
            }
        }
        chatTask?.cancel()
        chatTask = org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, Runnable { report("so far") }, 1200L, 1200L)
        plugin.logger.info("[chatmeter] counting the chat of ${byConnection.values.joinToString().ifEmpty { "nobody (no stand-in)" }}")
    }

    @Execute(name = "corruptcheck")
    @Description("Debug: in every Skywars match whose map is going, how much of everything built on it still stands further out than the corruption has come, logged as [mode]")
    fun corruptCheck(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            val data = game.worldManager.getWorld()?.data
            plugin.logger.info("[mode] ${data?.id}${data?.layout?.takeIf { it.isNotEmpty() }?.let { " [$it]" } ?: ""}: ${mode.testCorruptLeft()}")
        }
    }

    @Execute(name = "perch")
    @Description("Debug: puts the bot standing in for a player in a match of the other modes at x y z, once, and roots it there (it fights back from where it stands and falls if the ground goes): somebody keeping away on a high place")
    fun perch(@Context sender: CommandSender, @Arg x: Double, @Arg y: Double, @Arg z: Double) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val bot = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val game = minigameService.getMinigameForPlayer(bot) ?: continue
            if (game.modeGame == null) continue
            BotManager.brainOf(bot)?.rooted = true
            bot.teleport(org.bukkit.Location(bot.world, x, y, z))
            // (It has eaten, as somebody who means to sit a match out up there has: with nothing in it the first one starved two and a half minutes in.)
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, java.util.function.Consumer { task ->
                if (!bot.isOnline || minigameService.getMinigameForPlayer(bot) !== game || bot.gameMode != org.bukkit.GameMode.SURVIVAL) { task.cancel(); return@Consumer }
                bot.foodLevel = 20; bot.saturation = 5f
            }, 20L, 20L)
            plugin.logger.info("[perch]${bot.name} stands at $x $y $z in ${game.mode?.label} on ${game.worldManager.getWorld()?.data?.id}")
        }
    }

    @Execute(name = "spectest")
    @Description("Debug: in every Skywars or Survival Games match the bot standing in for a player dies, and then clicks three times as somebody watching does; whom it is shown, the bar's count and what leaving does are logged as [spectate]")
    fun specTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val mode = game.modeGame as? dev.betrix.superSmashMobsBrawl.minigames.ChestGame ?: continue
            val standIn = game.allPlayers().mapNotNull { it.player }.firstOrNull { it.uniqueId in BotManager.standIns } ?: continue
            val watching = mode.testWatching()
            fun state() = "mode ${standIn.gameMode}, out ${watching.isOut(standIn)}, watching ${(standIn.spectatorTarget as? org.bukkit.entity.Player)?.let { BotManager.displayNameOf(it) } ?: "nobody"}, " +
                "at ${"%.0f %.0f %.0f".format(standIn.x, standIn.y, standIn.z)}; ${mode.status().substringBefore(';')}"
            plugin.logger.info("[spectate] ${standIn.name} before: ${state()}")
            if (!watching.isOut(standIn)) dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent.call(standIn, dev.betrix.superSmashMobsBrawl.events.DeathReason.Damage)
            val clicks =dev.betrix.superSmashMobsBrawl.minigames.SpectatorClicks
            var step = 0
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, java.util.function.Consumer { task ->
                step++
                if (!standIn.isOnline || minigameService.getMinigameForPlayer(standIn) !== game && step < 6) { plugin.logger.info("[spectate] ${standIn.name} is no longer in the match (${game.getState()})"); task.cancel(); return@Consumer }
                when (step) {
                    1 -> plugin.logger.info("[spectate] ${standIn.name} two seconds after dying: ${state()}; sidebar: " +
                        (mode.sidebar(standIn).joinToString(" | ") { net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(it) }))
                    2, 3, 4 -> {
                        val passed = clicks.testClick(standIn, plugin)
                        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable { plugin.logger.info("[spectate] ${standIn.name} click ${step - 1} (packet handed on: $passed, heard ${clicks.heard}): ${state()}") }, 15L)
                    }
                    5 -> {
                        // Whoever it is watching dies: it should be shown the next one.
                        (standIn.spectatorTarget as? org.bukkit.entity.Player)?.let { seen ->
                            plugin.logger.info("[spectate] ${BotManager.displayNameOf(seen)}, whom it is watching, dies")
                            dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent.call(seen, dev.betrix.superSmashMobsBrawl.events.DeathReason.Damage)
                        }
                    }
                    6 -> plugin.logger.info("[spectate] ${standIn.name} after that: ${state()}")
                    7 -> {
                        org.bukkit.Bukkit.dispatchCommand(standIn, "hub")
                        plugin.logger.info("[spectate] ${standIn.name} after /hub: in a match ${minigameService.getMinigameForPlayer(standIn) != null}, mode ${standIn.gameMode}, world ${standIn.world.name}, " +
                            "watching ${if (standIn.gameMode == org.bukkit.GameMode.SPECTATOR) standIn.spectatorTarget?.name else null}; the match goes on: ${game.getState()}")
                        task.cancel()
                    }
                }
            }, 40L, 40L)
        }
    }

    @Execute(name = "guidetest")
    @Description("Debug: opens Carl's Item Guide for a bot, clicks Next Page and logs what every slot of the Skywars and Survival Games page holds as [menu], then clicks Back")
    fun guideTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        fun log(text: String) = plugin.logger.info("[menu] guide test: $text")
        fun click(slot: Int) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        fun title() = plainText.serialize(bot.openInventory.title())
        runCatching {
            dev.betrix.superSmashMobsBrawl.items.ItemMenus.open(bot)
            val last = dev.betrix.superSmashMobsBrawl.items.ItemMenuLayout.BACK
            log("opened '${title()}'; slot $last: ${bot.openInventory.topInventory.getItem(last)?.let { "${it.type.name.lowercase()} '${it.itemMeta?.displayName()?.let(plainText::serialize)}'" }}")
            click(last)
            val top = bot.openInventory.topInventory
            log("clicked it -> '${title()}', ${top.size} slots")
            for (row in 0 until 6) log("row ${row + 1}: " + (0 until 9).joinToString(" | ") { column ->
                top.getItem(row * 9 + column)?.let { item ->
                    val name = (item.itemMeta?.customName() ?: item.itemMeta?.displayName())?.let(plainText::serialize) ?: ""
                    "${item.type.name.lowercase()}${if (item.amount > 1) " x${item.amount}" else ""}${if (name.isBlank()) "" else " '$name'"}"
                } ?: "-" })
            listOf(2, 26, 47, 52).forEach { slot -> log("slot $slot tooltip: ${top.getItem(slot)?.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) }}") }
            click(dev.betrix.superSmashMobsBrawl.items.ItemMenus.CHEST_BACK)
            log("clicked Back -> '${title()}'")
            log("the glass of the three rarities: " + listOf(0, 18, 36).joinToString { slot -> top.getItem(slot)?.let { "${it.itemMeta?.displayName()?.let(plainText::serialize)} ${it.type.name.lowercase()}" } ?: "-" })
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        bot.closeInventory()
        // "/spawn item gamemodes", typed by an operator: the same page to take from. (What a command opens is there a moment later.)
        val wasOp = bot.isOp
        bot.isOp = true
        val ran = org.bukkit.Bukkit.dispatchCommand(bot, "spawn item gamemodes")
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            runCatching {
                val top = bot.openInventory.topInventory
                val sword = dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.IRON_SWORD.guideSlot
                val had = bot.inventory.contents.count { it != null }
                log("an operator typed /spawn item gamemodes (ran: $ran) -> '${title()}', ${top.size} slots; the iron sword's tooltip: ${top.getItem(sword)?.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) }}; " +
                    "slot ${dev.betrix.superSmashMobsBrawl.items.ItemMenus.CHEST_BACK}: '${top.getItem(dev.betrix.superSmashMobsBrawl.items.ItemMenus.CHEST_BACK)?.itemMeta?.displayName()?.let(plainText::serialize)}'")
                click(sword)
                log("clicked the iron sword in the lobby: ${bot.inventory.contents.count { it != null } - had} things more in the inventory (they are for a match)")
                click(dev.betrix.superSmashMobsBrawl.items.ItemMenus.CHEST_BACK)
                log("clicked its Back -> '${title()}'")
            }.onFailure { log("FAILED: $it"); it.printStackTrace() }
            bot.closeInventory()
            // "/spawn item" by itself: the menu of the normal items, and on from it to the chest items.
            val ranMenu = org.bukkit.Bukkit.dispatchCommand(bot, "spawn item")
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                runCatching {
                    val last = dev.betrix.superSmashMobsBrawl.items.ItemMenuLayout.BACK
                    val top = bot.openInventory.topInventory
                    log("an operator typed /spawn item (ran: $ranMenu) -> '${title()}', ${top.size} slots, ${(0 until top.size).count { top.getItem(it)?.itemMeta?.lore()?.any { line -> plainText.serialize(line).contains("Click to spawn") } == true }} things to click; " +
                        "slot $last: ${top.getItem(last)?.let { "${it.type.name.lowercase()} '${it.itemMeta?.displayName()?.let(plainText::serialize)}'" }}")
                    click(last)
                    log("clicked it -> '${title()}'")
                }.onFailure { log("FAILED: $it"); it.printStackTrace() }
                bot.isOp = wasOp
                bot.closeInventory()
                BotManager.despawn(bot)
            }, 10L)
        }, 10L)
    }

    @Execute(name = "othermenu")
    @Description("Debug: opens Other Gamemodes for a bot, logs what every slot holds as [othermenu], clicks a mode, a map and the random eye of each row and logs what was picked")
    fun otherMenu(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val menu = dev.betrix.superSmashMobsBrawl.services.OtherGamemodes
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        fun log(text: String) = plugin.logger.info("[othermenu] $text")
        fun top() = bot.openInventory.topInventory
        fun title() = plainText.serialize(bot.openInventory.title())
        fun describe(slot: Int): String {
            val item = top().getItem(slot) ?: return "-"
            if (item.type.name.endsWith("_PANE")) return item.type.name.substringBefore("_STAINED").lowercase() + " pane"
            val model = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL)?.let { " <${it.asString()}>" } ?: ""
            val name = item.itemMeta?.displayName()?.let(plainText::serialize) ?: ""
            // (A map's picture is one glyph of the pack's font and a run of blank lines: said, not printed.)
            val lore = item.itemMeta?.lore()?.map { plainText.serialize(it) }?.filter { it.isNotBlank() }
                ?.joinToString(" / ") { if (it.length == 1 && it[0].code >= 0xE000) "(picture)" else it } ?: ""
            return "${item.type.name.lowercase()}$model '$name' [$lore]"
        }
        fun click(slot: Int) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        fun state() = menu.choiceOf(bot.uniqueId).let { "mode=${it.mode.id} maps=${it.maps.mapKeys { e -> e.key.id }}" }
        runCatching {
            dev.betrix.superSmashMobsBrawl.services.GameSetupService.openMenu(bot)
            log("Game Settings slot 51: ${describe(51)}; slot 52: ${describe(52)}")
            click(51)
            log("clicked slot 51 -> '${title()}', ${top().size} slots; ${state()}")
            (0..53).forEach { log("slot $it: ${describe(it)}") }
            for (mode in dev.betrix.superSmashMobsBrawl.services.OtherMode.entries) {
                val row = menu.rowOf(mode)
                click(row + menu.FIRST_MAP_COLUMN + 1); log("${mode.label}: clicked its second map -> ${state()}; that slot: ${describe(row + menu.FIRST_MAP_COLUMN + 1)}")
                click(row + menu.RANDOM_COLUMN); log("${mode.label}: clicked the eye -> ${state()}; the eye: ${describe(row + menu.RANDOM_COLUMN)}")
                click(row + menu.MODE_COLUMN); log("${mode.label}: clicked the mode -> ${state()}; the mode: ${describe(row + menu.MODE_COLUMN)}; play: ${describe(menu.PLAY_SLOT)}")
            }
            // The four eyes right of the chest: each clicked until it is back where it began, and what a match would be played with at every step.
            fun mods() = menu.choiceOf(bot.uniqueId).let { c ->
                val s = menu.setupFor(dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(bot), c.mode, null, modifiers = c)
                "kept as '${menu.store(c)}'; a match: reverse=${s.reverseMode} reflect=${s.reflectMode} scale=${s.mapScale}" }
            for ((slot, clicks) in listOf(menu.REVERSE_SLOT to 3, menu.REFLECT_SLOT to 3, menu.BIGGER_SLOT to 1, menu.SMALLER_SLOT to 2, menu.BIGGER_SLOT to 2)) repeat(clicks) {
                click(slot); log("clicked slot $slot -> ${describe(slot)}; ${mods()}")
            }
            // (The normal game's own modifiers are another thing: what Choose Map has is not touched.)
            val own = dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(bot)
            log("the bot's Game Settings still say reverse=${own.reverseMode} reflect=${own.reflectMode} scale=${own.mapScale}")
            val setup = menu.setupFor(dev.betrix.superSmashMobsBrawl.services.GameSetupService.setupOf(bot), menu.choiceOf(bot.uniqueId).mode, null)
            log("a match from here: mode=${setup.mode?.id} players=${setup.players} lives=${setup.lives} matchMode=${setup.matchMode} reverse=${setup.reverseMode} scale=${setup.mapScale}")
            click(menu.BACK_SLOT); log("clicked the redstone block -> '${title()}'")
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        BotManager.despawn(bot)
        log("done")
    }

    @Execute(name = "sidebar")
    @Description("Debug: writes the sidebar of every match that is on to the log as [sidebar], line by line (a gap between two columns shows as the pixel the second one starts at)")
    fun sidebar(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames().filter { it.getState() == dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS }) {
            val lines = dev.betrix.superSmashMobsBrawl.services.ScoreboardService.describe(game)
            plugin.logger.info("[sidebar] ${game.allPlayers().size} fighters, ${lines.size} lines")
            lines.forEachIndexed { i, line -> plugin.logger.info("[sidebar] ${"%2d".format(i + 1)} | $line") }
        }
    }

    @Execute(name = "sidehost")
    @Description("Debug: in every bots-only game of two teams, makes the first Blue bot stand in for a player (it is talked to as one and the Blue bots take what it says as coming from their teammate)")
    fun sideHost(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.standIns.clear()
        for (game in minigameService.activeMinigames().filter { it.sides.isNotEmpty() }) {
            val host = game.allPlayers().mapNotNull { it.player }.firstOrNull { game.sideOf(it) == dev.betrix.superSmashMobsBrawl.minigames.TeamSide.BLUE } ?: continue
            BotManager.standIns += host.uniqueId
            plugin.logger.info("[team] ${BotManager.displayNameOf(host)} stands in for the player on the Blue Team")
        }
    }

    @Execute(name = "sidesay")
    @Description("Debug: the stand-in player of a two teams game says this in chat (bots sidehost first); what its teammates make of it is logged as [team], with how far each is from it every two seconds")
    fun sideSay(@Context sender: CommandSender, @dev.rollczi.litecommands.annotations.join.Join("text") text: String) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val host = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val game = minigameService.getMinigameForPlayer(host) ?: continue
            // ({foe} and {mate} stand for the name of an opponent and of a teammate: a test cannot know them beforehand.)
            fun someone(same: Boolean) = game.allPlayers().mapNotNull { it.player }
                .firstOrNull { it != host && (game.sideOf(it) == game.sideOf(host)) == same }?.let { BotManager.displayNameOf(it) } ?: "nobody"
            val said = text.replace("{foe}", someone(false)).replace("{mate}", someone(true))
            plugin.logger.info("[team] ${BotManager.displayNameOf(host)} types \"$said\"")
            dev.betrix.superSmashMobsBrawl.services.BotConversationService.say(host, said)
            // How far its teammates are from it for the next half minute: the proof that they came (or stayed away).
            var left = 15
            object : org.bukkit.scheduler.BukkitRunnable() {
                override fun run() {
                    if (left-- <= 0 || !host.isOnline || game.getState() != dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS) return cancel()
                    val mates = game.allPlayers().mapNotNull { it.player }.filter { it != host && game.sideOf(it) == game.sideOf(host) }
                    plugin.logger.info("[team] from ${BotManager.displayNameOf(host)}: " + mates.joinToString { mate ->
                        val order = dev.betrix.superSmashMobsBrawl.services.BotConversationService.orderFor(game, mate.uniqueId)
                        val target = BotManager.brainOf(mate)?.targetId?.let { id -> org.bukkit.Bukkit.getPlayer(id) }?.let { BotManager.displayNameOf(it) } ?: "nobody"
                        "${BotManager.displayNameOf(mate)} ${if (mate.gameMode != org.bukkit.GameMode.SURVIVAL) "dead" else "%.0f blocks".format(mate.location.distance(host.location))}" +
                            ", on $target" + (order?.let { ", asked to ${it.ask.name.lowercase()}" } ?: "")
                    })
                }
            }.runTaskTimer(plugin, 40L, 40L)
        }
    }

    @Execute(name = "menutest")
    @Description("Debug: opens Game Settings for a bot, clicks through the player counts, the modes, Your Team and Choose Opponents, and logs what the slots hold and what every click changed as [menutest]")
    fun menuTest(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val setups = dev.betrix.superSmashMobsBrawl.services.GameSetupService
        val s = setups.setupOf(bot)
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        fun log(text: String) = plugin.logger.info("[menutest] $text")
        fun top() = bot.openInventory.topInventory
        fun title() = plainText.serialize(bot.openInventory.title())
        fun describe(slot: Int): String {
            val item = top().getItem(slot) ?: return "-"
            if (item.type.name.endsWith("_PANE")) return item.type.name.substringBefore("_STAINED").lowercase() + " pane"
            val model = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL)?.let { " <${it.asString()}>" } ?: ""
            val name = item.itemMeta?.displayName()?.let(plainText::serialize) ?: ""
            val lore = item.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""
            return "${item.type.name.lowercase()}${if (item.amount > 1) " x${item.amount}" else ""}$model '$name' [$lore]"
        }
        fun dump(what: String, slots: Iterable<Int>) = slots.forEach { log("$what slot $it: ${describe(it)}") }
        fun click(slot: Int, right: Boolean = false) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            if (right) org.bukkit.event.inventory.ClickType.RIGHT else org.bukkit.event.inventory.ClickType.LEFT,
            org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        fun state() = "players=${s.players} random=${s.playersRandom} mode=${s.matchMode} label=${s.modeLabel} " +
            "teammates=${s.teammates} effective=${s.effectiveTeammates} opponents=${s.selectedBotNames} effective=${s.effectiveOpponents} kits=${s.botKits}"
        runCatching {
            setups.openMenu(bot)
            log("opened '${title()}', ${top().size} slots; ${state()}")
            dump("menu", 0..53)
            click(1); log("click No Players -> ${state()}"); dump("sandbox", listOf(0, 9, 18, 27, 36, 1, 10, 11, 12, 13, 14, 16, 17, 37, 38, 39, 40, 41, 45))
            click(12); log("click a dark difficulty -> difficulty=${s.difficulty} idle=${s.botsIdle}")
            click(27); log("click a dark personality -> personality=${s.botPersonality}")
            click(17); log("click the dark Choose Opponents -> '${title()}'")
            click(2); log("click 2 players -> ${state()}"); dump("duel", listOf(0, 27, 2, 10, 11, 16, 17, 37, 39, 40, 41, 45))
            click(4); log("click 8 players -> ${state()}")
            click(40); log("click two teams -> ${state()}"); dump("teams", listOf(4, 39, 40, 41, 43, 45))
            click(41); log("click Your Team -> '${title()}'"); dump("team menu", listOf(0, 1, 2, 45, 47, 49, 51, 53))
            // The team colour button: blue, red, random, and blue again.
            repeat(3) { click(47); log("clicked the team colour -> ${s.teamColor}; slot 47: ${describe(47)}") }
            click(0); click(1); log("put two on the team -> '${title()}'; ${state()}"); dump("team menu", listOf(0, 1, 2))
            click(2, right = true); log("right-click a third -> '${title()}'")
            click(1); log("picked the kit in slot 1 -> '${title()}'; ${state()}"); dump("team menu", listOf(0, 1, 2, 3, 49))
            click(3); log("a fourth for three seats -> ${state()}")
            click(0); log("took the first off again -> ${state()}")
            click(45); log("back -> '${title()}'"); dump("teams", listOf(17, 41))
            click(17); log("click Choose Opponents -> '${title()}'"); dump("opponents", listOf(0, 1, 2, 3, 49))
            click(1); log("a teammate made an opponent -> ${state()}"); dump("opponents", listOf(1))
            click(45); log("back -> '${title()}'")
            click(7); log("click Random players -> ${state()}"); dump("random", listOf(7, 39, 40, 41, 45))
            click(5); log("click 16 players -> ${state()}"); dump("sixteen", listOf(5, 39, 40))
            click(37); log("click FFA -> ${state()}"); dump("ffa", listOf(37, 40, 41))
            click(39); log("click bots vs you -> ${state()}"); dump("vs", listOf(39))
            click(38); log("click Team-Ups -> ${state()}"); dump("team-ups", listOf(38))
            click(49); log("click Close -> top inventory is now '${title()}' (${top().type})")
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        BotManager.despawn(bot)
        log("done")
    }

    @Execute(name = "kitmenu")
    @Description("Debug: opens the kit menu for a bot and logs every kit in it as [kitmenu] (slot, icon, name with its colour codes, what its tooltip says), then right-clicks the given kit for its stats page and left-clicks it to select it")
    fun kitMenu(@Context sender: CommandSender, @Arg kit: String) {
        if (!allowed(sender)) return
        val profile = BotManager.rosterProfiles().firstOrNull() ?: return sender.sendMessage("The roster is empty")
        val bot = BotManager.spawn(profile) ?: return sender.sendMessage("Could not spawn ${profile.name}")
        dev.betrix.superSmashMobsBrawl.services.LobbyService.assign(bot, 1)
        dev.betrix.superSmashMobsBrawl.services.HubService.tryTeleportToDefaultHub(bot)
        val kits = dev.betrix.superSmashMobsBrawl.services.KitService
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        // (With the colours in it, as codes: the kit's colour is part of what is being looked at.)
        val coded = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.builder().character('&').hexColors().build()
        fun log(text: String) = plugin.logger.info("[kitmenu] $text")
        fun top() = bot.openInventory.topInventory
        fun title() = plainText.serialize(bot.openInventory.title())
        fun describe(slot: Int): String? {
            val item = top().getItem(slot) ?: return null
            if (item.type.name.endsWith("_PANE")) return null
            val model = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL)?.let { " <${it.asString()}>" } ?: ""
            val name = item.itemMeta?.displayName()?.let(coded::serialize) ?: ""
            val lore = item.itemMeta?.lore()?.joinToString(" / ") { plainText.serialize(it) } ?: ""
            return "${item.type.name.lowercase()}$model '$name' [$lore]"
        }
        fun dump(what: String) = (0 until top().size).forEach { slot -> describe(slot)?.let { log("$what slot $slot: $it") } }
        fun click(slot: Int, right: Boolean = false) = org.bukkit.Bukkit.getPluginManager().callEvent(org.bukkit.event.inventory.InventoryClickEvent(
            bot.openInventory, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            if (right) org.bukkit.event.inventory.ClickType.RIGHT else org.bukkit.event.inventory.ClickType.LEFT,
            org.bukkit.event.inventory.InventoryAction.PICKUP_ALL))
        runCatching {
            kits.openKitSelectionGui(bot)
            log("opened '${title()}', ${top().size} slots; selected: ${kits.currentSelectedKitForPlayer(bot).id}")
            dump("menu")
            val slot = dev.betrix.superSmashMobsBrawl.services.KitMenuLayout.slots[kit] ?: error("$kit is not in the kit menu")
            click(slot, right = true); log("right-click slot $slot ($kit) -> '${title()}', ${top().size} slots"); dump("stats")
            click(18); log("back -> '${title()}'")
            click(slot); log("left-click slot $slot -> selected: ${kits.currentSelectedKitForPlayer(bot).id}; slot $slot: ${describe(slot)}")
        }.onFailure { log("FAILED: $it"); it.printStackTrace() }
        BotManager.despawn(bot)
        log("done")
    }

    @Execute(name = "lobbykits")
    @Description("Debug: every kit selector standing in every lobby, as [lobbykits]: where it stands, which way it faces and what its podium is made of")
    fun lobbyKits(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val hubs = dev.betrix.superSmashMobsBrawl.services.LobbyService.allHubs()
        // (A lobby nobody is standing in has none of its chunks loaded, and a chunk's mobs arrive a moment after it.)
        hubs.forEach { hub -> for (cx in -5..4) for (cz in -5..4) hub.world.addPluginChunkTicket(cx, cz, plugin) }
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            hubs.forEach { hub ->
                val world = hub.world
                val kits = world.entities.mapNotNull { e ->
                    e.persistentDataContainer.get(dev.betrix.superSmashMobsBrawl.services.LobbyBuildService.KIT_KEY, org.bukkit.persistence.PersistentDataType.STRING)?.let { it to e } }
                plugin.logger.info("[lobbykits] ${world.name}: ${kits.size} kit selectors")
                kits.sortedBy { dev.betrix.superSmashMobsBrawl.services.GuideMenus.kitOrder.indexOf(it.first) }.forEach { (kit, e) ->
                    val at = e.location
                    val top = world.getBlockAt(at.blockX, kotlin.math.floor(at.y - 0.01).toInt(), at.blockZ)
                    fun layer(dy: Int) = (-1..1).flatMap { dz -> (-1..1).map { dx -> top.getRelative(dx, dy, dz).type } }
                        .groupingBy { it.name.lowercase() }.eachCount().entries.joinToString(" ") { "${it.value}x${it.key}" }
                    plugin.logger.info("[lobbykits] ${world.name}: $kit ${e.type.name.lowercase()} at %.1f %.2f %.1f facing %.0f; under it (3x3 at y=${top.y}): ${layer(0)}; below that: ${layer(-1)}".format(at.x, at.y, at.z, at.yaw))
                }
                for (cx in -5..4) for (cz in -5..4) world.removePluginChunkTicket(cx, cz, plugin)
            }
            plugin.logger.info("[lobbykits] done")
        }, 60L)
    }

    @Execute(name = "lobbyblocks")
    @Description("Debug: the blocks of a box in lobby 1, layer by layer from the top, as [lobbyblocks] rows of short codes with a key")
    fun lobbyBlocks(@Context sender: CommandSender, @Arg x1: Int, @Arg y1: Int, @Arg z1: Int, @Arg x2: Int, @Arg y2: Int, @Arg z2: Int) {
        if (!allowed(sender)) return
        val hubs = dev.betrix.superSmashMobsBrawl.services.LobbyService.allHubs()
        val world = (hubs.firstOrNull { it.world.name == "ssm_lobby" } ?: hubs.firstOrNull())?.world ?: return
        val codes = LinkedHashMap<org.bukkit.Material, String>()
        fun code(m: org.bukkit.Material) = codes.getOrPut(m) { if (m.isAir) " ." else "%2s".format(('A' + codes.count { !it.key.isAir } % 26).toString() + if (codes.size >= 26) "'" else "") }
        val xs = minOf(x1, x2)..maxOf(x1, x2)
        val zs = minOf(z1, z2)..maxOf(z1, z2)
        plugin.logger.info("[lobbyblocks] ${world.name}: x ${xs.first}..${xs.last} left to right, z ${zs.first}..${zs.last} top to bottom")
        for (y in maxOf(y1, y2) downTo minOf(y1, y2)) {
            plugin.logger.info("[lobbyblocks] y=$y")
            for (z in zs) plugin.logger.info("[lobbyblocks]   z=%4d %s".format(z, xs.joinToString("") { x -> code(world.getBlockAt(x, y, z).type) }))
        }
        plugin.logger.info("[lobbyblocks] key: " + codes.filter { !it.key.isAir }.entries.joinToString(", ") { "${it.value.trim()}=${it.key.name.lowercase()}" })
    }

    @Execute(name = "sandboxgame")
    @Description("Debug: one bot alone in a sandbox match (nobody to fight, nothing to win or lose); 'bots sandboxkill' takes a life off it to show the match goes on")
    fun sandboxGame(@Context sender: CommandSender, @Arg map: String) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame("super_smash_mobs") ?: return
        BotManager.debug = true
        val setup = dev.betrix.superSmashMobsBrawl.bots.BotNavGen.shapeOf(map).apply(dev.betrix.superSmashMobsBrawl.services.GameSetupService.Setup(
            players = 1, items = false, crystals = false))
        val bots = BotManager.startBotGame(def, 1, null, map.substringBefore('@'), setup = setup)
        sender.sendMessage("Sandbox game: ${bots.joinToString { it.name }}")
    }

    @Execute(name = "sandboxkill")
    @Description("Debug: kills the fighter of every sandbox match once, and logs what the match and its hotbar look like")
    fun sandboxKill(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames().filter { it.sandbox }) {
            for (fighter in game.allPlayers().mapNotNull { it.player }) {
                val hotbar = (0..8).joinToString(" ") { slot -> fighter.inventory.getItem(slot)?.type?.name?.lowercase() ?: "-" }
                plugin.logger.info("[sandbox] ${fighter.name}: state ${game.getState()}, lives ${game.teamManager.findTeamOf(fighter)?.metadata?.get("stocks")}, food ${fighter.foodLevel}, hotbar $hotbar")
                dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent.call(fighter, dev.betrix.superSmashMobsBrawl.events.DeathReason.Damage)
            }
        }
    }

    @Execute(name = "standin")
    @Description("Debug: puts the stand-in player of a Team-Ups test game at x y z and keeps it there (it still fights back), to see what the lobby does about a camper")
    fun standIn(@Context sender: CommandSender, @Arg x: Double, @Arg y: Double, @Arg z: Double) {
        if (!allowed(sender)) return
        for (id in BotManager.standIns) {
            val bot = org.bukkit.Bukkit.getPlayer(id) ?: continue
            val spot = org.bukkit.Location(bot.world, x, y, z)
            BotManager.brainOf(bot)?.rooted = true
            // A camper nobody can shift: put back and patched up every tick, for as long as it stands in.
            object : org.bukkit.scheduler.BukkitRunnable() {
                override fun run() {
                    val camper = org.bukkit.Bukkit.getPlayer(id)
                    if (camper == null || !camper.isOnline || id !in BotManager.standIns || camper.world != spot.world) return cancel()
                    if (camper.gameMode != org.bukkit.GameMode.SURVIVAL) return
                    if (camper.location.distanceSquared(spot) > 0.25) camper.teleport(spot)
                    camper.health = camper.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0
                    camper.foodLevel = 20
                }
            }.runTaskTimer(plugin, 0L, 1L)
            plugin.logger.info("[teamups] ${bot.name} is camping at $x $y $z")
        }
    }

    @Execute(name = "heat")
    @Description("Debug: in every Team-Ups game, counts this much against each player (or stand-in) as camping, spam, farming or mouth")
    fun heat(@Context sender: CommandSender, @Arg amount: Double, @Arg reason: String) {
        if (!allowed(sender)) return
        val why = dev.betrix.superSmashMobsBrawl.bots.TeamUps.Reason.entries.find { it.name.equals(reason, true) }
            ?: return sender.sendMessage("Reason is one of camping, spam, farming, mouth")
        for (game in minigameService.activeMinigames().filterIsInstance<dev.betrix.superSmashMobsBrawl.minigames.BrawlMinigame>()) {
            if (!game.settings.teamUps) continue
            val players = game.allPlayers().mapNotNull { it.player }.filter { !BotManager.isBot(it) || it.uniqueId in BotManager.standIns }
            players.forEach { dev.betrix.superSmashMobsBrawl.services.BotConversationService.heat(game, it.uniqueId, amount, why) }
            plugin.logger.info("[teamups] +${amount.toInt()} ${why.name.lowercase()} for ${players.joinToString { it.name }}")
        }
    }

    @Execute(name = "chasetest")
    @Description("Debug: measure whether bots can reach a still opponent all over a map")
    fun chaseTest(
        @Context sender: CommandSender,
        @Arg map: String,
        @Arg kit: String,
        @Arg difficulty: String,
        @Arg pairs: Int,
        @Arg samples: Int,
        @Arg seconds: Int,
        @Arg seed: Int,
    ) {
        if (!allowed(sender)) return
        sender.sendMessage(dev.betrix.superSmashMobsBrawl.bots.BotChaseTest.start(map, kit, BotDifficulty.parse(difficulty), pairs, samples, seconds, seed))
    }

    @Execute(name = "column")
    @Description("Debug: what the route planner sees in one column of the running match's arena, and the blocks themselves")
    fun column(@Context sender: CommandSender, @Arg x: Int, @Arg z: Int, @Arg fromY: Int, @Arg toY: Int) {
        if (!allowed(sender)) return
        val world = org.bukkit.Bukkit.getWorlds().lastOrNull { it.key.value().startsWith("ssmbworld") } ?: return sender.sendMessage("No arena is loaded.")
        val terrain = dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain(world, world.minHeight, dev.betrix.superSmashMobsBrawl.bots.Mobility.JUMPER, loadChunks = true)
        plugin.logger.info("[column] $x,$z in ${world.name}: stand ${terrain.describe(x, z)}")
        for (y in maxOf(fromY, toY) downTo minOf(fromY, toY)) {
            val block = world.getBlockAt(x, y, z)
            plugin.logger.info("[column] y=$y ${block.blockData.asString} boxes=" + block.collisionShape.boundingBoxes.joinToString(";") {
                "%.2f-%.2f,%.2f-%.2f,%.2f-%.2f".format(it.minX, it.maxX, it.minY, it.maxY, it.minZ, it.maxZ) })
        }
    }

    @Execute(name = "chasespot")
    @Description("Debug: one bot chases a still opponent at exact coordinates, with movement logging on")
    fun chaseSpot(
        @Context sender: CommandSender,
        @Arg map: String,
        @Arg kit: String,
        @Arg difficulty: String,
        @Arg x: Double,
        @Arg y: Double,
        @Arg z: Double,
        @Arg seconds: Int,
    ) {
        if (!allowed(sender)) return
        BotManager.debug = true
        sender.sendMessage(dev.betrix.superSmashMobsBrawl.bots.BotChaseTest.start(map, kit, BotDifficulty.parse(difficulty), 1, 1, seconds, 1, Triple(x, y, z)))
    }

    @Execute(name = "area")
    @Description("Debug: where one can stand in every column of a rectangle of the running match's arena (height^room above)")
    fun area(@Context sender: CommandSender, @Arg x1: Int, @Arg z1: Int, @Arg x2: Int, @Arg z2: Int) {
        if (!allowed(sender)) return
        val world = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }?.world
            ?: run { plugin.logger.info("[area] no match world"); return }
        val terrain = dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain(world, world.minHeight, dev.betrix.superSmashMobsBrawl.bots.Mobility.JUMPER, loadChunks = true)
        for (x in minOf(x1, x2)..maxOf(x1, x2)) for (z in minOf(z1, z2)..maxOf(z1, z2)) {
            val stand = terrain.describe(x, z)
            if (stand.isNotEmpty()) plugin.logger.info("[area] $x,$z: $stand")
        }
        plugin.logger.info("[area] done")
    }

    @Execute(name = "blocks")
    @Description("Debug: draws a box of the running match's arena layer by layer from the top (# solid, . open, ~ liquid), x across and z down")
    fun blocks(@Context sender: CommandSender, @Arg x1: Int, @Arg y1: Int, @Arg z1: Int, @Arg x2: Int, @Arg y2: Int, @Arg z2: Int) {
        if (!allowed(sender)) return
        val world = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }?.world
            ?: run { plugin.logger.info("[blocks] no match world"); return }
        val xs = minOf(x1, x2)..maxOf(x1, x2); val zs = minOf(z1, z2)..maxOf(z1, z2)
        if (xs.count() * zs.count() * (kotlin.math.abs(y2 - y1) + 1) > 60000) { plugin.logger.info("[blocks] too big a box"); return }
        for (y in maxOf(y1, y2) downTo minOf(y1, y2)) {
            plugin.logger.info("[blocks] y=$y x=${xs.first}..${xs.last}")
            for (z in zs) plugin.logger.info("[blocks] ${"%4d".format(z)} " + xs.joinToString("") { x ->
                val b = world.getBlockAt(x, y, z)
                if (b.isLiquid) "~" else if (b.collisionShape.boundingBoxes.isEmpty()) "." else "#" })
        }
        plugin.logger.info("[blocks] done")
    }

    @Execute(name = "vitals")
    @Description("Debug: sets every match bot's health and food, then logs health, food and saturation once a second for the given time")
    fun vitals(@Context sender: CommandSender, @Arg health: Double, @Arg food: Int, @Arg seconds: Int) {
        if (!allowed(sender)) return
        fun bots() = BotManager.onlineBots().filter { it.world.key.value().startsWith("ssmbworld") && it.gameMode == org.bukkit.GameMode.SURVIVAL }
        bots().forEach { it.health = health.coerceIn(1.0, it.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0); it.foodLevel = food.coerceIn(0, 20) }
        var left = seconds.coerceIn(1, 300)
        org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, { task: org.bukkit.scheduler.BukkitTask ->
            plugin.logger.info("[vitals] " + bots().joinToString("  ") { "${it.name} hp=${"%.2f".format(it.health)} food=${it.foodLevel} sat=${"%.1f".format(it.saturation)}" })
            if (--left <= 0) task.cancel()
        }, 0L, 20L)
    }

    @Execute(name = "hungerbar")
    @Description("Debug: every other living bot of every match is held at two hunger bars for the given time (the rest are kept fed); what a player's own game would be told the bar holds, and how much of their time on the move the hungry and the fed spent running, logged as [hunger]")
    fun hungerBar(@Context sender: CommandSender, @Arg seconds: Int) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames().filter { it.getState() == dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS }) {
            val where = game.mode?.label ?: "the normal game"
            val living = game.allPlayers().mapNotNull { it.player }.filter { it.gameMode == org.bukkit.GameMode.SURVIVAL && BotManager.isBot(it) }
            val hungry = living.filterIndexed { i, _ -> i % 2 == 0 }.map { it.uniqueId }.toSet()
            // Per group (hungry, fed): ticks on the move over ground, ticks of those spent running, blocks covered in them.
            val moving = intArrayOf(0, 0); val running = intArrayOf(0, 0); val covered = doubleArrayOf(0.0, 0.0)
            val last = HashMap<java.util.UUID, org.bukkit.Location>()
            var left = seconds.coerceIn(1, 120) * 20
            var said = false
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, { task: org.bukkit.scheduler.BukkitTask ->
                for (p in living) {
                    if (!p.isOnline || p.gameMode != org.bukkit.GameMode.SURVIVAL) { last.remove(p.uniqueId); continue }
                    val group = if (p.uniqueId in hungry) 0 else 1
                    if (group == 0) p.foodLevel = 4 else if (p.foodLevel < 14) p.foodLevel = 14
                    val here = p.location
                    val step = last.put(p.uniqueId, here)?.takeIf { it.world == here.world }?.let { kotlin.math.hypot(here.x - it.x, here.z - it.z) } ?: 0.0
                    @Suppress("DEPRECATION")
                    if (step > 0.05 && step < 1.0 && p.isOnGround) {
                        moving[group]++; covered[group] += step
                        if (p.isSprinting) running[group]++
                    }
                }
                if (!said) {
                    said = true
                    living.filter { it.uniqueId in hungry }.take(3).forEach { p ->
                        val kit = dev.betrix.superSmashMobsBrawl.services.KitService.getKitForPlayer(p)
                        val bar = kit?.getPassive("hunger") as? dev.betrix.superSmashMobsBrawl.passives.HungerPassive
                        plugin.logger.info("[hunger] $where, ${BotManager.displayNameOf(p)} (${kit?.id}) with ${p.foodLevel} points: a player's game would be told " +
                            "${bar?.shown(jumpInHand = false)} with the double jump spent and ${bar?.shown(jumpInHand = true)} with it in hand; may fly ${p.allowFlight}")
                    }
                }
                if (--left <= 0) {
                    task.cancel()
                    fun say(g: Int) = "${running[g]} of ${moving[g]} ticks on the move spent running, ${"%.3f".format(if (moving[g] > 0) covered[g] / moving[g] else 0.0)} blocks a tick"
                    plugin.logger.info("[hunger] $where, ${hungry.size} bots held at two bars: ${say(0)}; the ${living.size - hungry.size} kept fed: ${say(1)}")
                }
            }, 1L, 1L)
        }
    }

    @Execute(name = "ambush")
    @Description("Debug: one bot goes for an opponent that holds a spot and fights back from it, for the whole time; counts how often it dies there")
    fun ambush(
        @Context sender: CommandSender,
        @Arg map: String,
        @Arg kit: String,
        @Arg difficulty: String,
        @Arg x: Double,
        @Arg y: Double,
        @Arg z: Double,
        @Arg seconds: Int,
        @Arg hiderKit: String,
    ) {
        if (!allowed(sender)) return
        BotManager.debug = true
        sender.sendMessage(dev.betrix.superSmashMobsBrawl.bots.BotChaseTest.start(map, kit, BotDifficulty.parse(difficulty), 1, 1, seconds, 1,
            Triple(x, y, z), hiderKit, ambush = true))
    }

    @Execute(name = "navgen")
    @Description("Debug: works out the long jumps of maps ahead of time and saves them: maps (all, all@small, aviation,ruins@big ...) and kinds of jump (all, or standard,bouncy,wolf,goat,spider)")
    fun navGen(@Context sender: CommandSender, @Arg maps: String, @Arg jumps: String) {
        if (!allowed(sender)) return
        val answer = dev.betrix.superSmashMobsBrawl.bots.BotNavGen.start(maps.split(',').filter { it.isNotBlank() }, jumps.split(',').filter { it.isNotBlank() })
        plugin.logger.info("[navgen] $answer")
        sender.sendMessage(answer)
    }

    @Execute(name = "navkeys")
    @Description("Debug: the name each map's long jumps are filed under in each of its layouts, and the name they had before layouts were part of it")
    fun navKeys(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (map in dataService.getAllGameMaps().sortedBy { it.id })
            for (scale in dev.betrix.superSmashMobsBrawl.services.MapScale.entries) for (reverse in listOf(false, true))
                for (reflect in dev.betrix.superSmashMobsBrawl.services.ReflectMode.entries) {
                    val transform = dev.betrix.superSmashMobsBrawl.services.MapTransform(reverse, reflect, scale)
                    val def = if (transform.active) transform.definition(map) else map
                    // (As it was: the same without the layout.)
                    val shape = buildString {
                        append(def.voidLevel).append('|').append(def.worldBorderSize).append('|')
                        append(def.worldBorderCenterX).append('|').append(def.worldBorderCenterZ)
                        for (p in def.spawnPoints) append('|').append(p.x).append(',').append(p.y).append(',').append(p.z)
                    }
                    plugin.logger.info("[navkeys] ${map.id} ${transform.key.ifEmpty { "-" }} ${map.id}-${"%08x".format(shape.hashCode())} " +
                        dev.betrix.superSmashMobsBrawl.bots.ArenaJumps.keyOf(def))
                }
        plugin.logger.info("[navkeys] done")
    }

    @Execute(name = "mobs")
    @Description("Debug: the mobs standing in every match world right now, by kind and age in seconds (what a kit summoned and should have taken away again shows up here as an old one)")
    fun mobs(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        for (game in minigameService.activeMinigames()) {
            val world = game.worldManager.getWorld()?.world ?: continue
            val mobs = world.livingEntities.filter { it !is org.bukkit.entity.Player }
            plugin.logger.info("[mobs] ${game.worldManager.getWorld()?.data?.id}: " + if (mobs.isEmpty()) "none" else
                mobs.groupBy { it.type.name.lowercase() }.entries.joinToString(", ") { (kind, all) ->
                    "${all.size} $kind (oldest ${all.maxOf { it.ticksLived } / 20}s)" })
        }
    }

    @Execute(name = "lowblocks")
    @Description("Debug: what the running match's world has at and under its void level, inside the world border: blocks per height, and the lowest ones with their place and material")
    fun lowBlocks(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        val bot = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }
            ?: run { plugin.logger.info("[lowblocks] no match world"); return }
        val data = minigameService.getMinigameForPlayer(bot)?.worldManager?.getWorld()?.data
            ?: run { plugin.logger.info("[lowblocks] no match"); return }
        val world = bot.world
        val half = (data.worldBorderSize / 2).toInt()
        val cx = kotlin.math.floor(data.worldBorderCenterX).toInt()
        val cz = kotlin.math.floor(data.worldBorderCenterZ).toInt()
        val top = data.voidLevel.toInt() + 14
        val perHeight = java.util.TreeMap<Int, Int>()
        val lowest = ArrayList<Triple<Int, String, String>>()
        for (x in cx - half..cx + half) for (z in cz - half..cz + half) {
            if (!world.isChunkLoaded(x shr 4, z shr 4)) world.getChunkAt(x shr 4, z shr 4)
            for (y in world.minHeight..top) {
                val type = world.getBlockAt(x, y, z).type
                if (type.isAir) continue
                perHeight.merge(y, 1, Int::plus)
                if (y <= data.voidLevel.toInt() + 2) lowest += Triple(y, "$x $y $z", type.name.lowercase())
            }
        }
        plugin.logger.info("[lowblocks] ${data.id}: void at ${data.voidLevel}, border ${data.worldBorderSize} around $cx $cz, blocks up to y=$top by height: " +
            perHeight.entries.joinToString(" ") { "${it.key}:${it.value}" }.ifEmpty { "none" })
        plugin.logger.info("[lowblocks] at or under the void (+2): ${lowest.size}" + lowest.sortedBy { it.first }.take(30).joinToString("") { " | ${it.second} ${it.third}" })
    }

    @Execute(name = "edges")
    @Description("Debug: where the route planner says a kit can go from the block at x y z of the running match, long jumps apart")
    fun edges(@Context sender: CommandSender, @Arg x: Double, @Arg y: Double, @Arg z: Double, @Arg kit: String) {
        if (!allowed(sender)) return
        val bot = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }
            ?: run { plugin.logger.info("[edges] no match world"); return }
        val data = minigameService.getMinigameForPlayer(bot)?.worldManager?.getWorld()?.data
            ?: run { plugin.logger.info("[edges] no match"); return }
        val voidY = data.voidLevel.toInt()
        val nav = dev.betrix.superSmashMobsBrawl.bots.ArenaNav.of(bot.world, voidY, dev.betrix.superSmashMobsBrawl.bots.Mobility.of(kit, true))
        val node = nav.nearest(org.bukkit.Location(bot.world, x, y, z), 5.0)
            ?: run { plugin.logger.info("[edges] nowhere to stand at $x $y $z"); return }
        val jumps = dev.betrix.superSmashMobsBrawl.bots.ArenaJumps.of(bot.world, voidY, data, dev.betrix.superSmashMobsBrawl.bots.Mobility.of(kit, true))
        fun show(edges: List<dev.betrix.superSmashMobsBrawl.bots.RouteEdge>) = edges.joinToString(" ") {
            "${it.node.x},${"%.2f".format(it.node.y)},${it.node.z}${if (it.climb) "c" else if (it.jump) "j" else ""}(${"%.1f".format(it.cost)})" }
        plugin.logger.info("[edges] from ${node.x},${"%.2f".format(node.y)},${node.z} as $kit: " + show(nav.base(node)))
        val long = jumps.of(node) ?: jumps.now(node)
        plugin.logger.info("[edges] long jumps (${jumps.size} blocks known, ${jumps.jumps} jumps, complete=${jumps.complete}, waiting=${jumps.waiting}, misses=${jumps.misses}, from disk=${jumps.loaded}): " +
            show(long.filter { it.cost >= 0 }))
        plugin.logger.info("[edges] jumps of the rules struck out: " + show(long.filter { it.cost < 0 }))
    }

    @Execute(name = "jumptest")
    @Description("Debug: flies the jump from the block at x1 y1 z1 to the block at x2 y2 z2 of the running match in the head with a kit's air jump, and says how each try ended")
    fun jumpTest(@Context sender: CommandSender, @Arg x1: Double, @Arg y1: Double, @Arg z1: Double, @Arg x2: Double, @Arg y2: Double, @Arg z2: Double, @Arg kit: String) {
        if (!allowed(sender)) return
        val bot = BotManager.onlineBots().firstOrNull { it.world.key.value().startsWith("ssmbworld") }
            ?: run { plugin.logger.info("[jumptest] no match world"); return }
        val data = minigameService.getMinigameForPlayer(bot)?.worldManager?.getWorld()?.data
            ?: run { plugin.logger.info("[jumptest] no match"); return }
        val mobility = dev.betrix.superSmashMobsBrawl.bots.Mobility.of(kit, true)
        val launch = mobility.jumps.launch
        val terrain = dev.betrix.superSmashMobsBrawl.bots.ArenaTerrain(bot.world, data.voidLevel.toInt(), mobility, loadChunks = true)
        val a = terrain.surface(kotlin.math.floor(x1).toInt(), kotlin.math.floor(z1).toInt(), y1, 1.25, 3.0)
        val b = terrain.surface(kotlin.math.floor(x2).toInt(), kotlin.math.floor(z2).toInt(), y2, 1.25, 3.0)
        if (a == null || b == null) { plugin.logger.info("[jumptest] nowhere to stand at ${if (a == null) "the first" else "the second"} spot"); return }
        val sim = dev.betrix.superSmashMobsBrawl.bots.JumpSim
        val space = dev.betrix.superSmashMobsBrawl.bots.JumpSim.Space { x, y, z, foot -> terrain.clear(x, y, z, foot) }
        // (Worked out before the trace is on: building the table of how far the jump goes flies hundreds of jumps.)
        val reach = sim.reachOf(launch).at(b.y - a.y)
        sim.trace = { plugin.logger.info("[jumptest] $it") }
        try {
            val ok = sim.promised(space, launch, a.x + .5, a.y, a.z + .5, b.x + .5, b.y, b.z + .5)
            val across = kotlin.math.hypot((b.x - a.x).toDouble(), (b.z - a.z).toDouble())
            plugin.logger.info("[jumptest] ${a.x},${"%.2f".format(a.y)},${a.z} -> ${b.x},${"%.2f".format(b.y)},${b.z} as $kit (${mobility.jumps.id}): ${"%.2f".format(across)} across, " +
                "${"%.2f".format(b.y - a.y)} up, open-air reach at that height $reach, promised=$ok")
            // A kit that can charge its jump (the goat): the same with each amount charged.
            for ((charge, charged) in mobility.jumps.charged) {
                plugin.logger.info("[jumptest] with ${(charge * 100).toInt()}% charged:")
                val works = sim.promised(space, charged, a.x + .5, a.y, a.z + .5, b.x + .5, b.y, b.z + .5)
                plugin.logger.info("[jumptest] with ${(charge * 100).toInt()}% charged: promised=$works")
            }
        } finally { sim.trace = null }
    }

    @Execute(name = "flights")
    @Description("Debug: with bot debug logging on, logs every tick of an air jump next to the flight picked for it in the head")
    fun flights(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.debugFlights = !BotManager.debugFlights
        plugin.logger.info("[bots] logging air jumps tick by tick: ${if (BotManager.debugFlights) "on" else "off"}")
    }

    @Execute(name = "nolearn")
    @Description("Debug: toggles whether bots remember how they died (off = the way they played before they learned from it)")
    fun noLearn(@Context sender: CommandSender) {
        if (!allowed(sender)) return
        BotManager.noLearning = !BotManager.noLearning
        plugin.logger.info("[bots] learning from deaths: ${if (BotManager.noLearning) "off" else "on"}")
    }

    private fun startGame(
        sender: CommandSender,
        minigame: String,
        count: Int,
        difficulty: BotDifficulty?,
        map: String? = null,
    ) {
        if (!allowed(sender)) return
        val def = dataService.getMinigame(minigame)
        if (def == null) {
            sender.sendMessage("Unknown minigame '$minigame'. Options: ${dataService.getAllMinigames().joinToString { it.id }}")
            return
        }
        val bots = BotManager.startBotGame(def, count.coerceIn(1, 16), difficulty, map)
        sender.sendMessage("Queued ${bots.size} bots for ${def.id}: ${bots.joinToString { it.name }}")
    }
}
