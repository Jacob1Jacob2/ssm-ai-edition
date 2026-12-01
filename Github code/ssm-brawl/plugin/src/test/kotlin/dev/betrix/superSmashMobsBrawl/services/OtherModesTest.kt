package dev.betrix.superSmashMobsBrawl.services

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class OtherModesTest : StringSpec({
    "the players picked in Game Settings are a share of the mode's own size: 16 all of it, 8 three quarters, 4 half, 2 a quarter" {
        OtherMode.SURVIVAL_GAMES.let { listOf(16, 8, 4, 2).map(it::playersFor) shouldBe listOf(24, 18, 12, 6) }
        OtherMode.SKYWARS.let { listOf(16, 8, 4, 2).map(it::playersFor) shouldBe listOf(12, 9, 6, 3) }
        // Domination is two teams of the same size: fifteen is sixteen, five is six.
        OtherMode.DOMINATION.let { listOf(16, 8, 4, 2).map(it::playersFor) shouldBe listOf(20, 16, 10, 6) }
        // "Just You" is the smallest match there is, and nothing is ever more than the mode holds.
        for (mode in OtherMode.entries) {
            mode.playersFor(1) shouldBe mode.playersFor(2)
            mode.playersFor(100) shouldBe mode.players
            (1..16).map(mode::playersFor).let { it shouldBe it.sorted() }
        }
    }

    "each mode has its own number of players when it is full" {
        OtherMode.DOMINATION.players shouldBe 20
        OtherMode.SKYWARS.players shouldBe 12
        OtherMode.SURVIVAL_GAMES.players shouldBe 24
        OtherMode.of("dom") shouldBe OtherMode.DOMINATION
        OtherMode.of("SG") shouldBe OtherMode.SURVIVAL_GAMES
        OtherMode.of("smash") shouldBe null
        OtherMode.of(null) shouldBe null
    }

    "Skywars and Survival Games are one life with no double jump and gold tools; Domination is none of those" {
        OtherMode.SKYWARS.oneLife shouldBe true
        OtherMode.SURVIVAL_GAMES.oneLife shouldBe true
        OtherMode.DOMINATION.oneLife shouldBe false
        OtherMode.SKYWARS.grounded shouldBe true
        OtherMode.DOMINATION.grounded shouldBe false
        // (Named as the modes are: the user, 2026-12-01, "it should be named SSM Skywars instead of just skywars and SSM Survival games".)
        OtherMode.SKYWARS.label shouldBe "SSM Skywars"
        OtherMode.SURVIVAL_GAMES.label shouldBe "SSM Survival Games"
        OtherMode.SKYWARS.toolTag shouldBe "[SSM Skywars]"
        OtherMode.SURVIVAL_GAMES.toolTag shouldBe "[SSM Survival Games]"
        OtherMode.DOMINATION.toolTag shouldBe null
    }

    "a button's description is one or two short lines" {
        for (mode in OtherMode.entries) {
            (mode.about.size in 1..2) shouldBe true
            mode.about.all { it.length <= 35 } shouldBe true
        }
    }

    "a match of another mode keeps the Game Settings but has the mode's share of players, its map, and what the mode fixes" {
        val mine = GameSetupService.Setup(players = 16, items = true, itemIntervalSeconds = 30, lives = 6, reverseMap = true,
            mapScale = MapScale.BIG, reflectMode = ReflectMode.LEFT)
        val dom = OtherGamemodes.setupFor(mine, OtherMode.DOMINATION, "dom_civilization")
        dom.mode shouldBe OtherMode.DOMINATION
        dom.modeMap shouldBe "dom_civilization"
        dom.players shouldBe 20
        dom.playersRandom shouldBe false
        dom.matchMode shouldBe MatchMode.TEAMS
        dom.teamGame shouldBe true
        dom.teammateSlots shouldBe 9
        // Fewer picked, fewer in it; a random number is one of the four sizes.
        OtherGamemodes.setupFor(mine.copy(players = 4), OtherMode.DOMINATION, null).let { it.players shouldBe 10; it.teammateSlots shouldBe 4 }
        OtherGamemodes.setupFor(mine.copy(players = 8), OtherMode.SURVIVAL_GAMES, null).players shouldBe 18
        repeat(20) { seed ->
            val rolled = OtherGamemodes.setupFor(mine.copy(playersRandom = true), OtherMode.SKYWARS, null, kotlin.random.Random(seed))
            (rolled.players in listOf(3, 6, 9, 12)) shouldBe true
            rolled.playersRandom shouldBe false
        }
        dom.items shouldBe true
        dom.itemIntervalSeconds shouldBe 30
        dom.lives shouldBe 6
        // These maps are played as built: no modifier comes along.
        dom.resolveTransform().active shouldBe false
        // And the player's own setup is as it was.
        mine.mode shouldBe null
        mine.players shouldBe 16
        mine.reverseMap shouldBe true

        val sg = OtherGamemodes.setupFor(mine, OtherMode.SURVIVAL_GAMES, null)
        sg.players shouldBe 24
        sg.lives shouldBe 1
        sg.modeMap shouldBe null
        sg.matchMode shouldBe MatchMode.FFA
        OtherGamemodes.setupFor(mine, OtherMode.SKYWARS, null).let { it.players shouldBe 12; it.lives shouldBe 1 }
    }

    "what was picked in the menu is kept as one line and read back" {
        val choice = OtherGamemodes.Choice(OtherMode.SKYWARS, mutableMapOf(OtherMode.DOMINATION to "dom_oldvillage", OtherMode.SURVIVAL_GAMES to "sg_tropia"))
        val saved = OtherGamemodes.store(choice)
        saved shouldBe "sw,dom=dom_oldvillage,sg=sg_tropia"
        OtherGamemodes.restore(saved) shouldBe choice
        // Nothing saved, or something that is no mode: Domination, any map.
        OtherGamemodes.restore("") shouldBe OtherGamemodes.Choice()
        OtherGamemodes.restore("nonsense,xx=1") shouldBe OtherGamemodes.Choice()
    }

    "Chest Items is the two chest modes' own: kept with what was picked, and what fills the chests whatever Items says" {
        val rules = dev.betrix.superSmashMobsBrawl.minigames.LootRules
        // It starts as the game's own default for items, and a line saved before there was such a thing reads as that.
        OtherGamemodes.Choice().chests shouldBe 12
        OtherGamemodes.restore("sw,sg=sg_tropia").chests shouldBe 12
        OtherGamemodes.store(OtherGamemodes.Choice(OtherMode.SKYWARS)) shouldBe "sw"
        val full = OtherGamemodes.Choice(OtherMode.SURVIVAL_GAMES, mutableMapOf(OtherMode.SURVIVAL_GAMES to "sg_tropia"), chests = 3)
        OtherGamemodes.store(full) shouldBe "sg,sg=sg_tropia,chests=3"
        OtherGamemodes.restore(OtherGamemodes.store(full)) shouldBe full
        OtherGamemodes.restore("sg,chests=0").chests shouldBe 0
        OtherGamemodes.restore("sg,chests=77").chests shouldBe 12
        // Off, and the four amounts of the user's own table; a click goes round them.
        rules.CHEST_LEVELS.map(rules::chestLabel) shouldBe listOf("Off", "1 to 2 a chest", "3 to 4 a chest", "5 to 8 a chest", "9 to 12 a chest")
        generateSequence(12) { rules.chestNext(it) }.take(6).toList() shouldBe listOf(12, 3, 0, 120, 30, 12)
        rules.chestNext(12, back = true) shouldBe 30
        // A match started from the menu has it, with Items off as the user plays; Domination has no chests; a test's match goes by Items.
        val mine = GameSetupService.Setup(items = false)
        OtherGamemodes.setupFor(mine, OtherMode.SKYWARS, null, chests = 12).let { it.chestSeconds shouldBe 12; it.items shouldBe false }
        OtherGamemodes.setupFor(mine, OtherMode.SURVIVAL_GAMES, null, chests = 0).chestSeconds shouldBe 0
        OtherGamemodes.setupFor(mine, OtherMode.DOMINATION, null, chests = 12).chestSeconds shouldBe null
        OtherGamemodes.setupFor(mine, OtherMode.SKYWARS, null).chestSeconds shouldBe null
        OtherGamemodes.CHESTS_SLOT shouldBe 49
    }

    "Skywars bots see to their own islands for the first half minute" {
        val rules = dev.betrix.superSmashMobsBrawl.minigames.ChestRules
        repeat(200) { (rules.truce() in rules.TRUCE_FROM..rules.TRUCE_TO) shouldBe true }
        (rules.TRUCE_FROM >= 20 && rules.TRUCE_TO <= 45) shouldBe true
    }

    "the three rows of the menu are the first, third and fifth" {
        OtherGamemodes.rowOf(OtherMode.DOMINATION) shouldBe 0
        OtherGamemodes.rowOf(OtherMode.SKYWARS) shouldBe 18
        OtherGamemodes.rowOf(OtherMode.SURVIVAL_GAMES) shouldBe 36
        // Mode in the second slot, the eye in the fourth, five maps after it; back and play as the user drew them.
        OtherGamemodes.MODE_COLUMN shouldBe 1
        OtherGamemodes.RANDOM_COLUMN shouldBe 3
        OtherGamemodes.FIRST_MAP_COLUMN + OtherGamemodes.MAPS_A_ROW shouldBe 9
        OtherGamemodes.BACK_SLOT shouldBe 45
        OtherGamemodes.PLAY_SLOT shouldBe 47
    }

    "a mode map is read from its two text files" {
        val data = """
            # a note
            mode: dom
            bounds: -83 45 -100 88 102 93
            border: -0.5 -0.5 139
            spawns: 67 63 64, 64 63 67, -67 63 -64, -67 63 -62
            kit spots: -58 63 -58, 58 63 58
            beacons: 0 59 0, -60 57 14
            chests:
            marker blocks: 67 64 64, 67 63 64
        """.trimIndent()
        val info = "name: Civilization\nsize: large\nnew map: yes\nicon: terracotta\nmode: dom\n"
        val map = ModeMaps.parse("dom_civilization", data, info)!!
        map.mode shouldBe "dom"
        map.displayName shouldBe "Civilization"
        map.icon shouldBe "terracotta"
        map.spawnPoints.size shouldBe 4
        // A fighter stands in the middle of the block the marker was on, where its redstone block was.
        map.spawnPoints[0].x shouldBe 67.5
        map.spawnPoints[0].y shouldBe 63.0
        map.spawnPoints[0].z shouldBe 64.5
        map.beacons.map { Triple(it.x, it.y, it.z) } shouldBe listOf(Triple(0.0, 59.0, 0.0), Triple(-60.0, 57.0, 14.0))
        map.kitSpots.size shouldBe 2
        map.chests shouldBe emptyList()
        map.markerBlocks shouldBe listOf("67 64 64", "67 63 64")
        map.worldBorderSize shouldBe 139.0
        map.worldBorderCenterX shouldBe -0.5
        // Under the lowest block of the map.
        map.voidLevel shouldBe 35.0
        // Items lie at the bases; a Smash Crystal comes down on the beacon in the middle.
        map.itemSpawnPoints shouldBe map.spawnPoints
        map.crystalSpawnPoints.single().let { Triple(it.x, it.y, it.z) } shouldBe Triple(0.5, 61.0, 0.5)
    }

    "a folder that is no mode map, or has nowhere to start, gives nothing" {
        ModeMaps.parse("desert", "spawns: 1 2 3", "size: small\nnew map: no\nicon: sand block") shouldBe null
        ModeMaps.parse("dom_empty", "mode: dom\nspawns:", "mode: dom") shouldBe null
        ModeMaps.parse("sw_aztec", "mode: sw\nspawns: 1 39 -61, 31 39 -53\nchests: -1 39 -63", "mode: sw") shouldNotBe null
    }

    "a map without a name of its own is named after its picture, or its folder" {
        ModeMaps.nameFor("dom_oldvillage", "old village.png") shouldBe "Old Village"
        ModeMaps.nameFor("sg_aztecislands", "aztec islands.png") shouldBe "Aztec Islands"
        ModeMaps.nameFor("sw_spire", null) shouldBe "Spire"
        ModeMaps.nameFor("dom_twin_peaks", "something else.png") shouldBe "Twin Peaks"
    }

    "Skywars and Survival Games keep their items in chests: nothing lies on the ground there" {
        val map = ModeMaps.parse("sw_aztec", "mode: sw\nspawns: 1 39 -61, 31 39 -53\nchests: -1 39 -63, 3 40 14", "mode: sw")!!
        map.itemSpawnPoints shouldBe emptyList()
        map.chests.size shouldBe 2
    }
})
