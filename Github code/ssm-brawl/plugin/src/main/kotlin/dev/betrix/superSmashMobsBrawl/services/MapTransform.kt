package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.models.SpawnPoint
import dev.betrix.superSmashMobsBrawl.models.brawlData.GameMapDef
import kotlin.math.floor
import kotlin.random.Random

enum class ReverseMode(val label: String) {
    OFF("Off"), ON("On"), RANDOM("Random");
    fun resolve(random: Random = Random.Default) = this == ON || (this == RANDOM && random.nextBoolean())
}
enum class ReflectMode(val label: String) { OFF("Off"), LEFT("Left"), RIGHT("Right") }
enum class MapScale(val label: String, val factor: Double) { NORMAL("Normal", 1.0), BIG("2× Bigger", 2.0), SMALL("2× Smaller", 0.5) }

/** Resolve randomness once per match. Reflection uses the original map's bounding-box center.
 * Order: keep/reflect a half, reverse the result, then scale all three axes. */
data class MapTransform(val reverse: Boolean = false, val reflect: ReflectMode = ReflectMode.OFF, val scale: MapScale = MapScale.NORMAL) {
    val active get() = reverse || reflect != ReflectMode.OFF || scale != MapScale.NORMAL
    /**
     * A short name for this combination of modifiers, empty for none: "rev", "left", "rev+right+big".
     * Whatever is kept for each arena (the bots' long jumps, for one) is kept under it: two
     * layouts of one map can have the very same spawn points and border and still be different
     * arenas (reflecting a map whose spawns are symmetrical and whose terrain is not).
     */
    val key get() = listOfNotNull("rev".takeIf { reverse }, reflect.name.lowercase().takeIf { reflect != ReflectMode.OFF },
        scale.name.lowercase().takeIf { scale != MapScale.NORMAL }).joinToString("+")
    val description get() = listOfNotNull(if (reverse) "Reversed" else null,
        if (reflect != ReflectMode.OFF) "Reflect ${reflect.label}" else null,
        scale.label.takeIf { scale != MapScale.NORMAL }).joinToString(", ")

    fun keeps(x: Double, center: Double) = when (reflect) {
        ReflectMode.OFF -> true
        ReflectMode.LEFT -> x <= center
        ReflectMode.RIGHT -> x >= center
    }

    fun position(p: SpawnPoint): SpawnPoint {
        val x = if (reverse) -p.x else p.x
        fun scaled(v: Double) = if (scale == MapScale.SMALL) floor(v / 2) + 0.5 else v * scale.factor
        return p.copy(x = scaled(x), y = if (scale == MapScale.SMALL) kotlin.math.ceil(p.y / 2) else p.y * scale.factor,
            z = scaled(p.z), yaw = if (reverse) -p.yaw else p.yaw)
    }

    /** Source cells for one destination cell, before reverse/reflect. Small selects the
     * material and shape of each 2×2×2 cube, preserving empty octants. */
    fun unscaledCell(v: Int): Int = when (scale) {
        MapScale.BIG -> Math.floorDiv(v, 2)
        MapScale.SMALL -> v * 2
        MapScale.NORMAL -> v
    }

    /**
     * Where the block ([x], [z]) of the map as built is afterwards, before scaling: itself or
     * itself reversed, and with Reflect its mirror image as well ([mirrored]) across [line].
     * What MapResampler.column does, the other way round.
     */
    private fun column(x: Int, line: Double, mirrored: Boolean): Int {
        val kept = if (mirrored) Math.round(2 * line).toInt() - x - 1 else x
        return if (reverse) -kept - 1 else kept
    }

    /** The block (its lowest corner, when it is bigger than one) that a block of the map as built becomes. */
    fun block(p: SpawnPoint, line: Double, mirrored: Boolean = false): SpawnPoint {
        fun scaled(v: Int) = when (scale) { MapScale.BIG -> v * 2; MapScale.SMALL -> Math.floorDiv(v, 2); MapScale.NORMAL -> v }
        return p.copy(x = scaled(column(floor(p.x).toInt(), line, mirrored)).toDouble(), y = scaled(floor(p.y).toInt()).toDouble(), z = scaled(floor(p.z).toInt()).toDouble())
    }

    /**
     * Every block of [list] as it is afterwards: with Reflect those on the half that is kept, and
     * each of them again on the other side (one whose middle is on the line is there once).
     * The second of each pair says whether it is the mirror image.
     */
    fun blocks(list: List<SpawnPoint>, line: Double): List<Pair<SpawnPoint, Boolean>> = list.filter { keeps(floor(it.x) + .5, line) }.flatMap { p ->
        if (reflect == ReflectMode.OFF || floor(p.x) + .5 == line) listOf(block(p, line) to false)
        else listOf(block(p, line) to false, block(p, line, true) to true)
    }.distinctBy { Triple(it.first.x, it.first.y, it.first.z) }

    /**
     * A Domination beacon afterwards. Bigger, it is the lowest corner of the two-by-two-by-two it
     * becomes, and its platform is twice the size with it. Smaller, the platform is put back at
     * its own size where the middle of it comes to (MapResampler stamps it; nobody can stand on a
     * platform of two blocks and a half), with its floor about where the ground round it now is.
     */
    fun beacon(p: SpawnPoint, line: Double, mirrored: Boolean = false): SpawnPoint {
        if (scale != MapScale.SMALL) return block(p, line, mirrored)
        return p.copy(x = Math.floorDiv(column(floor(p.x).toInt(), line, mirrored), 2).toDouble(),
            y = (Math.floorDiv(floor(p.y).toInt() + 1, 2) - 1).toDouble(), z = Math.floorDiv(floor(p.z).toInt(), 2).toDouble())
    }

    fun definition(map: GameMapDef): GameMapDef {
        val center = map.mirrorLine
        fun points(list: List<SpawnPoint>) = list.filter { keeps(it.x, center) }.flatMap { p ->
            if (reflect == ReflectMode.OFF || p.x == center) listOf(p)
            else listOf(p, p.copy(x = 2 * center - p.x, yaw = -p.yaw))
        }.map(::position).distinctBy { Triple(it.x, it.y, it.z) }
        // The other modes' own things. A beacon has a name, and with Reflect two can have the same
        // one: they are told apart as the west one and the east one (x goes up to the east).
        val beacons = map.beacons.withIndex().filter { keeps(floor(it.value.x) + .5, center) }.flatMap { (i, p) ->
            val name = map.beaconNames.getOrNull(i) ?: ""
            if (reflect == ReflectMode.OFF || floor(p.x) + .5 == center) listOf(beacon(p, center) to name)
            else listOf(beacon(p, center) to name, beacon(p, center, true) to name)
        }.distinctBy { Triple(it.first.x, it.first.y, it.first.z) }
        val twice = beacons.groupBy { it.second }.filter { it.key.isNotBlank() && it.value.size > 1 }
        val names = beacons.map { (p, name) -> twice[name]?.let { same -> (if (p.x == same.minOf { it.first.x }) "West " else "East ") + name } ?: name }
        // The world border. A map of the other modes is not always mirrored across the middle of
        // its border (GameMapDef.reflectX): what is left is as wide as twice the half that was kept.
        var borderX = map.worldBorderCenterX
        var borderSize = map.worldBorderSize
        if (reflect != ReflectMode.OFF && map.reflectX != null) {
            val half = if (reflect == ReflectMode.LEFT) center - (borderX - borderSize / 2) else (borderX + borderSize / 2) - center
            borderX = center
            borderSize = kotlin.math.max(borderSize, 2 * half)
        }
        return map.copy(spawnPoints = points(map.spawnPoints), itemSpawnPoints = points(map.itemSpawnPoints),
            crystalSpawnPoints = points(map.crystalSpawnPoints), spectatorSpawnPoint = position(map.spectatorSpawnPoint),
            worldBorderCenterX = (if (reverse) -borderX else borderX) * scale.factor,
            worldBorderCenterZ = map.worldBorderCenterZ * scale.factor,
            worldBorderSize = borderSize * scale.factor,
            voidLevel = map.voidLevel * scale.factor - if (scale == MapScale.SMALL) 8 else 0,
            // Markers are removed BEFORE resampling, so they cannot erase real terrain when shrinking.
            markerBlocks = emptyList(), layout = key,
            beacons = beacons.map { it.first }, beaconNames = names,
            kitSpots = points(map.kitSpots), chests = blocks(map.chests, center).map { it.first },
            // (Where everything built on it now is: Skywars takes all of it at the end, scenery included.)
            reflectX = null, extent = if (map.extent.size == 4) range(map).toList() else emptyList())
    }

    /**
     * Everything built on [map] that is to be made over, as blocks of the map afterwards: min x,
     * min z, max x, max z. An arena's is what is inside its world border. A map of the other modes
     * has scenery outside it that is seen from inside ([GameMapDef.extent]), so all of that.
     */
    fun range(map: GameMapDef): IntArray {
        val half = map.worldBorderSize / 2
        var a = map.worldBorderCenterX - half; var b = map.worldBorderCenterX + half
        var c = map.worldBorderCenterZ - half; var d = map.worldBorderCenterZ + half
        if (map.extent.size == 4) {
            a = kotlin.math.min(a, map.extent[0].toDouble()); c = kotlin.math.min(c, map.extent[1].toDouble())
            b = kotlin.math.max(b, map.extent[2] + 1.0); d = kotlin.math.max(d, map.extent[3] + 1.0)
            // (The half that is kept, and as much again on the other side of the line.)
            val line = map.mirrorLine
            if (reflect == ReflectMode.LEFT) b = 2 * line - a else if (reflect == ReflectMode.RIGHT) a = 2 * line - b
        }
        if (reverse) a = -b.also { b = -a }
        return intArrayOf(floor(a * scale.factor).toInt(), floor(c * scale.factor).toInt(), kotlin.math.ceil(b * scale.factor).toInt(), kotlin.math.ceil(d * scale.factor).toInt())
    }
}
