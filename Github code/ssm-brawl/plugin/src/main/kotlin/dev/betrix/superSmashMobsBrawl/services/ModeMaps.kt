package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.models.SpawnPoint
import dev.betrix.superSmashMobsBrawl.models.brawlData.GameMapDef
import java.io.File
import kotlin.math.atan2

/**
 * The maps of the other modes (Domination, Skywars, Survival Games).
 *
 * They live under worlds/ like the arenas, but are marked differently (a gold plate on a redstone
 * block is a place to start, an iron plate on an emerald block a kit villager, the beacons and the
 * chests are the map's own) and are far too big to look through block by block at every start. So
 * each comes with a "mode data.txt" that lists its markers, written when the map was made ready
 * (bot-testing\new-mode-maps\tools\MapPrep.java, outside the plugin), and a "map info.txt" with a
 * `mode:` line, which is what tells [MapScanService] to leave the folder to this.
 */
object ModeMaps {
    const val DATA_FILE = "mode data.txt"
    const val INFO_FILE = "map info.txt"

    /** The `key: value` lines of one of a map's text files; a `#` line is a note. */
    fun lines(text: String): Map<String, String> = text.lineSequence()
        .filter { !it.trimStart().startsWith("#") }
        .mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim() } }
        .toMap()

    /** Which mode a map folder is for, by its "map info.txt"; null for an arena of the normal game. */
    fun modeOf(folder: File): OtherMode? {
        val info = File(folder, INFO_FILE).takeIf { it.isFile } ?: return null
        return OtherMode.of(lines(info.readText())["mode"])
    }

    private fun blocks(text: String?): List<Triple<Int, Int, Int>> = (text ?: "").split(',').mapNotNull { spot ->
        spot.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { Triple(it[0], it[1], it[2]) }
    }

    /**
     * A mode map from its two text files, or null when they do not make one (no mode, no places
     * to start). [picture] is the name of the map's picture file, for a name with its spaces in it.
     */
    fun parse(id: String, data: String, info: String, picture: String? = null): GameMapDef? {
        val d = lines(data)
        val i = lines(info)
        val mode = OtherMode.of(i["mode"] ?: d["mode"]) ?: return null
        val starts = blocks(d["spawns"])
        if (starts.isEmpty()) return null
        val bounds = d["bounds"]?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 6 }
        val border = d["border"]?.split(Regex("\\s+"))?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 3 }
        val centreX = border?.get(0) ?: starts.map { it.first + .5 }.average()
        val centreZ = border?.get(1) ?: starts.map { it.third + .5 }.average()
        // A fighter starts where the marker's redstone block was (it is taken out with its plate), looking at the middle.
        fun stand(b: Triple<Int, Int, Int>): SpawnPoint {
            val x = b.first + .5
            val z = b.third + .5
            return SpawnPoint(x, b.second.toDouble(), z, pitch = 0f, yaw = Math.toDegrees(atan2(-(centreX - x), centreZ - z)).toFloat())
        }
        fun block(b: Triple<Int, Int, Int>) = SpawnPoint(b.first.toDouble(), b.second.toDouble(), b.third.toDouble())
        val spawns = starts.map(::stand)
        val beacons = blocks(d["beacons"]).map(::block)
        val top = spawns.maxOf { it.y }
        // Items lie at the places to start (Domination: each team's base). Skywars and Survival Games keep theirs in chests.
        val itemSpots = if (mode == OtherMode.DOMINATION) spawns else emptyList()
        // A Smash Crystal comes down in the middle: on the beacon nearest it, or on the middle itself.
        val middle = beacons.minByOrNull { (it.x - centreX) * (it.x - centreX) + (it.z - centreZ) * (it.z - centreZ) }
            ?.let { SpawnPoint(it.x + .5, it.y + 2.0, it.z + .5) }
        return GameMapDef(
            id = id,
            worldBorderSize = border?.get(2) ?: 200.0,
            worldBorderCenterX = centreX,
            worldBorderCenterZ = centreZ,
            voidLevel = (bounds?.get(1) ?: (spawns.minOf { it.y }.toInt() - 40)) - 10.0,
            maxPlayers = spawns.size,
            spawnPoints = spawns,
            spectatorSpawnPoint = SpawnPoint(centreX, top + 20.0, centreZ, pitch = 60f, yaw = 0f),
            itemSpawnPoints = itemSpots,
            crystalSpawnPoints = listOfNotNull(middle),
            markerBlocks = blocks(d["marker blocks"]).map { "${it.first} ${it.second} ${it.third}" },
            displayName = i["name"] ?: nameFor(id, picture),
            icon = i["icon"],
            size = i["size"],
            isNew = true,
            creators = (i["creators"] ?: i["creator"])?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
            mode = mode.id,
            beacons = beacons,
            // A capture point has a name (the user, 2026-12-01: "each beacon is supposed to have a name
            // not just A B C D"): a line "beacon x y z: Name" of the map's info, by the beacon's own block.
            beaconNames = blocks(d["beacons"]).map { b -> i["beacon ${b.first} ${b.second} ${b.third}"] ?: "" },
            kitSpots = blocks(d["kit spots"]).map(::stand),
            chests = blocks(d["chests"]).map(::block),
            reflectX = reflectLine(mode, centreX, beacons.map { it.x }, spawns.map { it.x }),
            extent = bounds?.let { listOf(it[0], it[2], it[3], it[5]) } ?: emptyList(),
        )
    }

    /**
     * Where Reflect cuts a map of [mode] in two. Domination: through the middle of the beacon
     * nearest the map's middle, if one stands there (all five maps have one within a block and a
     * half), so its platform is whole afterwards and not one half of it twice. Skywars and
     * Survival Games: through the middle of the ring everybody starts in, which is not always the
     * middle of the map (Tropia's is fifty blocks west of it), so there is one ring afterwards.
     * Always the middle or the edge of a block: mirrored blocks then land on blocks.
     */
    fun reflectLine(mode: OtherMode, centreX: Double, beaconX: List<Double>, spawnX: List<Double>): Double {
        if (mode == OtherMode.DOMINATION)
            return beaconX.map { it + .5 }.minByOrNull { kotlin.math.abs(it - centreX) }?.takeIf { kotlin.math.abs(it - centreX) <= 3.5 } ?: centreX
        return if (spawnX.isEmpty()) centreX else Math.round(spawnX.average() * 2) / 2.0
    }

    /** "dom_oldvillage" with a picture called "old village.png" is "Old Village". */
    fun nameFor(id: String, picture: String?): String {
        val bare = id.substringAfter('_')
        val words = picture?.substringBeforeLast('.')?.takeIf { it.replace(" ", "").equals(bare, ignoreCase = true) } ?: bare.replace('_', ' ')
        return words.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    /** Reads every mode map under [worlds]. What each folder gave, or why it gave nothing, goes to [notify]. */
    fun load(worlds: File, notify: (String) -> Unit): List<GameMapDef> {
        val found = ArrayList<GameMapDef>()
        for (folder in worlds.listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()) {
            val mode = modeOf(folder) ?: continue
            val data = File(folder, DATA_FILE)
            if (!data.isFile) { notify("Map '${folder.name}' is for ${mode.label} but has no $DATA_FILE; it will not be used."); continue }
            val picture = folder.listFiles { f -> f.isFile && f.name.endsWith(".png", true) && !f.name.equals("icon.png", true) }?.firstOrNull()?.name
            val def = runCatching { parse(folder.name, data.readText(), File(folder, INFO_FILE).readText(), picture) }
                .onFailure { notify("Map '${folder.name}' could not be read: ${it.message}") }.getOrNull()
            if (def == null) { notify("Map '${folder.name}' has no places to start; it will not be used."); continue }
            if (def.spawnPoints.size < mode.players) notify("Map '${folder.name}' has ${def.spawnPoints.size} places to start for the ${mode.players} of ${mode.label}.")
            found += def
        }
        return found
    }
}
