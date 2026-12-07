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

    "Skywars and Survival Games are one life with a weaker double jump, a real hunger bar and gold tools; Domination is none of those" {
        OtherMode.SKYWARS.oneLife shouldBe true
        OtherMode.SURVIVAL_GAMES.oneLife shouldBe true
        OtherMode.DOMINATION.oneLife shouldBe false
        OtherMode.SKYWARS.jumpScale shouldBe OtherMode.WEAK_JUMP
        OtherMode.SURVIVAL_GAMES.jumpScale shouldBe OtherMode.WEAK_JUMP
        OtherMode.DOMINATION.jumpScale shouldBe 1.0
        OtherMode.SKYWARS.realHunger shouldBe true
        OtherMode.SURVIVAL_GAMES.realHunger shouldBe true
        OtherMode.DOMINATION.realHunger shouldBe false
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
        // The map modifiers of Choose Map are the normal game's: none of them comes along.
        dom.resolveTransform().active shouldBe false
        // The modes have their own, the four eyes of Other Gamemodes (the user, 2026-12-06: "now the map modifiers lets add them here").
        val eyes = OtherGamemodes.Choice(reverse = ReverseMode.ON, reflect = ReflectMode.RIGHT, scale = MapScale.SMALL)
        OtherGamemodes.setupFor(mine.copy(reverseMap = false), OtherMode.SKYWARS, null, modifiers = eyes).resolveTransform() shouldBe
            MapTransform(true, ReflectMode.RIGHT, MapScale.SMALL)
        OtherGamemodes.setupFor(mine, OtherMode.DOMINATION, null, modifiers = OtherGamemodes.Choice()).resolveTransform().active shouldBe false
        OtherGamemodes.setupFor(mine, OtherMode.DOMINATION, null, modifiers = OtherGamemodes.Choice(reverse = ReverseMode.RANDOM)).reverseMode shouldBe ReverseMode.RANDOM
        // A size a mode cannot be played at is not played: the map's own size instead.
        for (mode in OtherMode.entries) for (scale in MapScale.entries) {
            val played = OtherGamemodes.setupFor(mine, mode, null, modifiers = OtherGamemodes.Choice(scale = scale)).mapScale
            played shouldBe (if (OtherGamemodes.refused(mode, scale) == null) scale else MapScale.NORMAL)
            OtherGamemodes.refused(mode, MapScale.NORMAL) shouldBe null
        }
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
        // The four eyes are kept with it, each only while it is on.
        val eyes = OtherGamemodes.Choice(OtherMode.DOMINATION, reverse = ReverseMode.RANDOM, reflect = ReflectMode.LEFT, scale = MapScale.BIG)
        OtherGamemodes.store(eyes) shouldBe "dom,reverse=random,reflect=left,size=big"
        OtherGamemodes.restore(OtherGamemodes.store(eyes)) shouldBe eyes
        OtherGamemodes.store(OtherGamemodes.Choice(OtherMode.SURVIVAL_GAMES, scale = MapScale.SMALL)) shouldBe "sg,size=small"
        OtherGamemodes.restore("sw,reverse=on,size=huge,reflect=up") shouldBe OtherGamemodes.Choice(OtherMode.SKYWARS, reverse = ReverseMode.ON)
    }

    "the four eyes are the four slots right of the chest" {
        // (The user's picture of 2026-12-06: the bottom row is the redstone block, the emerald block, the chest and four empty slots.)
        listOf(OtherGamemodes.REVERSE_SLOT, OtherGamemodes.REFLECT_SLOT, OtherGamemodes.BIGGER_SLOT, OtherGamemodes.SMALLER_SLOT) shouldBe listOf(50, 51, 52, 53)
        OtherGamemodes.CHESTS_SLOT shouldBe 49
    }

    "a map of the other modes takes its beacons, chests and villagers with it under a map modifier" {
        val data = """
            mode: dom
            bounds: -83 45 -100 88 102 93
            border: -0.5 -0.5 139
            spawns: 67 63 64, 64 63 67, -67 63 -64, -67 63 -62
            kit spots: -58 63 -58, 58 63 58
            beacons: 0 59 0, -60 57 14, 60 57 -14
            chests: 2 52 -59, 3 52 -59, -5 53 -57
        """.trimIndent()
        val info = "name: Civilization\nmode: dom\nbeacon 0 59 0: Fountain\nbeacon -60 57 14: Observatory\nbeacon 60 57 -14: Shrine\n"
        val map = ModeMaps.parse("dom_civilization", data, info)!!
        fun at(list: List<dev.betrix.superSmashMobsBrawl.models.SpawnPoint>) = list.map { Triple(it.x, it.y, it.z) }
        // Reflect cuts through the middle of the beacon in the middle, not the middle of the border half a block off it.
        map.reflectX shouldBe 0.5
        map.mirrorLine shouldBe 0.5
        map.extent shouldBe listOf(-83, -100, 88, 93)

        // Reverse: the block at x is the block at -x-1, and a place to stand at x is at -x.
        val rev = MapTransform(reverse = true).definition(map)
        at(rev.beacons) shouldBe listOf(Triple(-1.0, 59.0, 0.0), Triple(59.0, 57.0, 14.0), Triple(-61.0, 57.0, -14.0))
        rev.beaconNames shouldBe listOf("Fountain", "Observatory", "Shrine")
        at(rev.chests) shouldBe listOf(Triple(-3.0, 52.0, -59.0), Triple(-4.0, 52.0, -59.0), Triple(4.0, 53.0, -57.0))
        at(rev.kitSpots) shouldBe listOf(Triple(57.5, 63.0, -57.5), Triple(-58.5, 63.0, 58.5))
        rev.worldBorderCenterX shouldBe 0.5
        rev.layout shouldBe "rev"

        // Reflect Left: the west half and its mirror image. The Fountain is on the line and is there
        // once; the Observatory is there twice and told apart by which side it is on; the Shrine is gone.
        val left = MapTransform(reflect = ReflectMode.LEFT).definition(map)
        at(left.beacons) shouldBe listOf(Triple(0.0, 59.0, 0.0), Triple(-60.0, 57.0, 14.0), Triple(60.0, 57.0, 14.0))
        left.beaconNames shouldBe listOf("Fountain", "West Observatory", "East Observatory")
        at(left.chests) shouldBe listOf(Triple(-5.0, 53.0, -57.0), Triple(5.0, 53.0, -57.0))
        left.spawnPoints.size shouldBe 4
        at(left.kitSpots) shouldBe listOf(Triple(-57.5, 63.0, -57.5), Triple(58.5, 63.0, -57.5))
        val right = MapTransform(reflect = ReflectMode.RIGHT).definition(map)
        right.beaconNames shouldBe listOf("Fountain", "East Shrine", "West Shrine")
        at(right.beacons) shouldBe listOf(Triple(0.0, 59.0, 0.0), Triple(60.0, 57.0, -14.0), Triple(-60.0, 57.0, -14.0))

        // Twice the size: a beacon and a chest are the lowest corner of the eight blocks each would be.
        val big = MapTransform(scale = MapScale.BIG).definition(map)
        at(big.beacons) shouldBe listOf(Triple(0.0, 118.0, 0.0), Triple(-120.0, 114.0, 28.0), Triple(120.0, 114.0, -28.0))
        at(big.chests) shouldBe listOf(Triple(4.0, 104.0, -118.0), Triple(6.0, 104.0, -118.0), Triple(-10.0, 106.0, -114.0))
        big.worldBorderSize shouldBe 278.0
        // Half the size: two chests side by side are one, and a platform is put back whole with its floor at the ground's new height.
        val small = MapTransform(scale = MapScale.SMALL).definition(map)
        at(small.chests) shouldBe listOf(Triple(1.0, 26.0, -30.0), Triple(-3.0, 26.0, -29.0))
        at(small.beacons) shouldBe listOf(Triple(0.0, 29.0, 0.0), Triple(-30.0, 28.0, 7.0), Triple(30.0, 28.0, -7.0))
        small.worldBorderSize shouldBe 69.5

        // What is made over is everything built, scenery outside the border too; an arena's is its border.
        MapTransform(reverse = true).range(map).toList() shouldBe listOf(-89, -100, 83, 94)
        MapTransform(reflect = ReflectMode.LEFT).range(map).toList() shouldBe listOf(-83, -100, 84, 94)
        MapTransform(scale = MapScale.BIG).range(map).toList() shouldBe listOf(-166, -200, 178, 188)
        MapTransform(reverse = true).range(map.copy(extent = emptyList(), worldBorderCenterX = 10.0, worldBorderSize = 40.0)).toList() shouldBe listOf(-30, -21, 10, 20)
    }

    "Skywars and Survival Games are mirrored across the middle of the ring everybody starts in" {
        // Tropia's ring is round block 0 and its border is fifty blocks east of that: one ring afterwards, not two.
        ModeMaps.reflectLine(OtherMode.SURVIVAL_GAMES, 50.5, emptyList(), listOf(-13.5, 14.5, 14.5, -13.5)) shouldBe 0.5
        ModeMaps.reflectLine(OtherMode.SKYWARS, -3.0, emptyList(), listOf(-56.5, 51.5, -34.5, 29.5)) shouldBe -2.5
        // A Domination map with no beacon near its middle: the middle of its border.
        ModeMaps.reflectLine(OtherMode.DOMINATION, 10.0, listOf(40.0, -30.0), emptyList()) shouldBe 10.0
        ModeMaps.reflectLine(OtherMode.DOMINATION, 67.5, listOf(96.0, 66.0, 35.0), emptyList()) shouldBe 66.5
        // The border afterwards is round the line, and as wide as twice the half that was kept.
        val map = ModeMaps.parse("sg_tropia", "mode: sg\nbounds: -363 0 -372 463 131 431\nborder: 50.5 30.0 827\nspawns: -14 53 -14, 14 53 14, 14 53 -14, -14 53 14", "mode: sg")!!
        map.reflectX shouldBe 0.5
        MapTransform(reflect = ReflectMode.LEFT).definition(map).let { it.worldBorderCenterX shouldBe 0.5; it.worldBorderSize shouldBe 827.0; it.spawnPoints.size shouldBe 4 }
        MapTransform(reflect = ReflectMode.RIGHT).definition(map).let { it.worldBorderCenterX shouldBe 0.5; it.worldBorderSize shouldBe 927.0 }
        MapTransform(reverse = true, reflect = ReflectMode.RIGHT).definition(map).worldBorderCenterX shouldBe -0.5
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
