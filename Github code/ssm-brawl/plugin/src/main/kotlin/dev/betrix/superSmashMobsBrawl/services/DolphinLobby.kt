package dev.betrix.superSmashMobsBrawl.services

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.LivingEntity
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask
import java.util.function.Consumer
import kotlin.math.abs

/**
 * Where the Dolphin goes in the lobby, and who moves along for it, with nothing of the server in it.
 *
 * The lobby is a ring of podiums four blocks apart, each three slabs square over wool in its kit's
 * colour (yellow, lime, magenta; black under a podium nobody stands on yet). The kits stand round
 * it in the order of the kit menu, so the Dolphin, the last of the green kits, belongs on the podium
 * next to the Mooshroom: the Sheep's. The four pink kits each move one podium along, which takes the
 * Polar Bear round the corner onto the first empty podium of the north side.
 */
object PodiumShift {
    /** Where a selector stands: the middle of its podium, and the way it faces (its yaw). */
    data class Spot(val x: Double, val z: Double, val yaw: Float)
    /** One selector's move: which kit, from where, to where. */
    data class Move(val kit: String, val from: Spot, val to: Spot)

    /** The height selectors stand at (the top of a slab at y=61), the slabs' layer and the wool's. */
    const val STANDS_AT = 61.5
    const val SLABS_Y = 61
    const val WOOL_Y = 60
    /** How far apart two podiums in a row are. */
    const val APART = 4.0

    /** The west side faces east into the lobby, the north side faces south. */
    private const val WEST_SIDE = 270f
    private const val NORTH_SIDE = 0f

    val MOOSHROOM = Spot(-19.5, 4.5, WEST_SIDE)
    /** The Sheep's podium until now, and the Dolphin's from now on. */
    val DOLPHIN = Spot(-19.5, 0.5, WEST_SIDE)
    /** The first podium of the north side: empty until now. */
    val NEW_PODIUM = Spot(-15.5, -15.5, NORTH_SIDE)

    /** The pink kits, each onto the podium of the one after it. The furthest goes first, so that no two ever share a podium. */
    val MOVES = listOf(
        Move("polar_bear", Spot(-19.5, -11.5, WEST_SIDE), NEW_PODIUM),
        Move("phantom", Spot(-19.5, -7.5, WEST_SIDE), Spot(-19.5, -11.5, WEST_SIDE)),
        Move("villager", Spot(-19.5, -3.5, WEST_SIDE), Spot(-19.5, -7.5, WEST_SIDE)),
        Move("sheep", DOLPHIN, Spot(-19.5, -3.5, WEST_SIDE)),
    )

    /**
     * A day later the Dolphin became a purple kit, the last of them: it goes after the Polar Bear,
     * which is the podium round the corner, and the four that moved along for it go back to the
     * podiums they were built on.
     */
    val BACK = MOVES.map { Move(it.kit, it.to, it.from) } + Move("dolphin", DOLPHIN, NEW_PODIUM)

    /** The nine blocks of a podium, by the block coordinates of its middle. */
    fun blocks(spot: Spot): List<Pair<Int, Int>> {
        val cx = kotlin.math.floor(spot.x).toInt()
        val cz = kotlin.math.floor(spot.z).toInt()
        return (-1..1).flatMap { dx -> (-1..1).map { dz -> (cx + dx) to (cz + dz) } }
    }

    fun stands(x: Double, z: Double, spot: Spot) = abs(x - spot.x) < 0.3 && abs(z - spot.z) < 0.3
}

/**
 * The Dolphin's place in the lobby: a one-time change to each lobby as it was built, like the
 * Polar Bear's before it. Whatever the builder does afterwards stays as they made it.
 *
 * It is done only to a lobby that is still as it was: the Mooshroom and the four pink kits on the
 * podiums they were put on, and the podium round the corner empty. A lobby that has been rearranged
 * by hand is left alone, and says so in the log.
 */
object DolphinLobby {
    private val installed = NamespacedKey("ssm", "dolphin_podium_v1")
    /** The second change: the Dolphin to the end of the purple kits ([PodiumShift.BACK]). */
    private val moved = NamespacedKey("ssm", "dolphin_podium_v2")
    /** The chunks the podiums are in. A lobby nobody is standing in has none of them loaded. */
    private val CHUNKS = listOf(-2 to 0, -2 to -1, -1 to -1)
    /** How often it looks whether the selectors have arrived, and how many times before it gives up (ticks, tries). */
    private const val EVERY = 10L
    private const val TRIES = 60

    fun install(plugin: JavaPlugin, world: World) {
        val done = world.persistentDataContainer
        if (done.has(installed) && done.has(moved)) return
        CHUNKS.forEach { (x, z) -> world.addPluginChunkTicket(x, z, plugin) }
        var tries = 0
        // A chunk's mobs arrive a moment after the chunk does: it waits for them.
        Bukkit.getScheduler().runTaskTimer(plugin, Consumer<BukkitTask> { task ->
            tries++
            // First the Dolphin's podium, in a lobby that never had it; then its move to the end of the purple kits.
            val first = !done.has(installed)
            val outcome = runCatching { if (first) attempt(world) else relocate(world) }.getOrElse { "failed: $it" }
            if (outcome == null && tries < TRIES) return@Consumer
            plugin.logger.info("[lobby] ${world.name}: " + (outcome ?: "its kit selectors never turned up; the Dolphin was not ${if (first) "placed" else "moved"}"))
            if (first && done.has(installed) && !done.has(moved)) { tries = 0; return@Consumer }
            task.cancel()
            CHUNKS.forEach { (x, z) -> world.removePluginChunkTicket(x, z, plugin) }
        }, EVERY, EVERY)
    }

    private fun kitOf(entity: Entity) = entity.persistentDataContainer.get(LobbyBuildService.KIT_KEY, PersistentDataType.STRING)

    /** What was done, or why nothing was. Null while the selectors it needs have not all loaded yet. */
    private fun attempt(world: World): String? {
        val selectors = world.entities.filter { kitOf(it) != null }
        fun of(kit: String) = selectors.filter { kitOf(it) == kit }
        if (of("dolphin").isNotEmpty()) {
            world.persistentDataContainer.set(installed, PersistentDataType.BYTE, 1)
            return "there is a Dolphin in it already; left as it is"
        }
        val needed = listOf("mooshroom") + PodiumShift.MOVES.map { it.kit }
        if (needed.any { of(it).isEmpty() }) return null
        // Still as it was built?
        val mooshroom = of("mooshroom").single().location
        if (!PodiumShift.stands(mooshroom.x, mooshroom.z, PodiumShift.MOOSHROOM)) return "the Mooshroom is not where it was put; the Dolphin was not placed (use its egg in /chatgptbuild)"
        for (move in PodiumShift.MOVES) {
            val at = of(move.kit).singleOrNull()?.location ?: return "there is more than one ${move.kit} selector; the Dolphin was not placed (use its egg in /chatgptbuild)"
            if (!PodiumShift.stands(at.x, at.z, move.from)) return "the ${move.kit} selector is not where it was put; the Dolphin was not placed (use its egg in /chatgptbuild)"
        }
        val corner = PodiumShift.NEW_PODIUM
        if (PodiumShift.blocks(corner).any { (x, z) -> world.getBlockAt(x, PodiumShift.SLABS_Y, z).type != Material.STONE_BRICK_SLAB } ||
            selectors.any { PodiumShift.stands(it.location.x, it.location.z, corner) })
            return "the podium round the corner from the Polar Bear is not empty; the Dolphin was not placed (use its egg in /chatgptbuild)"

        // The wool under a podium is its kit's colour: the green kits' from under the Mooshroom, the pink kits' from under the Phantom.
        fun wool(spot: PodiumShift.Spot, fallback: Material): Material =
            PodiumShift.blocks(spot).first().let { (x, z) -> world.getBlockAt(x, PodiumShift.WOOL_Y, z).type }.takeIf { it.name.endsWith("_WOOL") } ?: fallback
        val green = wool(PodiumShift.MOOSHROOM, Material.LIME_WOOL)
        val pink = wool(PodiumShift.MOVES.first { it.kit == "phantom" }.from, Material.MAGENTA_WOOL)
        fun recolour(spot: PodiumShift.Spot, to: Material) = PodiumShift.blocks(spot).forEach { (x, z) ->
            world.getBlockAt(x, PodiumShift.WOOL_Y, z).let { if (it.type.name.endsWith("_WOOL")) it.setType(to, false) }
        }
        recolour(corner, pink)
        recolour(PodiumShift.DOLPHIN, green)

        for (move in PodiumShift.MOVES) {
            val mob = of(move.kit).single()
            val to = Location(world, move.to.x, PodiumShift.STANDS_AT, move.to.z, move.to.yaw, 0f)
            mob.teleport(to)
            if (mob is LivingEntity) { LobbyNpcPresentation.face(mob, move.to.yaw); LobbyNpcPresentation.configure(mob) }
            else mob.setRotation(move.to.yaw, 0f)
        }
        val dolphin = LobbyBuildService.place("dolphin", Location(world, PodiumShift.DOLPHIN.x, PodiumShift.STANDS_AT + 0.5, PodiumShift.DOLPHIN.z, PodiumShift.DOLPHIN.yaw, 0f))
        world.persistentDataContainer.set(installed, PersistentDataType.BYTE, 1)
        world.save()
        // (The lobby is no longer what the backup has: see LobbyEdits.)
        LobbyEdits.mark()
        return "Dolphin selector placed next to the Mooshroom at ${dolphin.x}, ${dolphin.y}, ${dolphin.z}; Sheep, Villager and Phantom each moved one podium along and the Polar Bear round the corner to ${corner.x}, ${corner.z}"
    }

    /**
     * The second change, to a lobby that had the first: the Dolphin onto the podium after the Polar
     * Bear's, and the four pink kits back onto the podiums they were built on. Only if every one of
     * the five is where the first change left it. Null while they have not all loaded yet.
     */
    private fun relocate(world: World): String? {
        val selectors = world.entities.filter { kitOf(it) != null }
        fun of(kit: String) = selectors.filter { kitOf(it) == kit }
        if (PodiumShift.BACK.any { of(it.kit).isEmpty() }) return null
        fun finished(said: String): String { world.persistentDataContainer.set(moved, PersistentDataType.BYTE, 1); return said }
        val dolphin = of("dolphin").singleOrNull()?.location ?: return "there is more than one Dolphin selector; nothing was moved"
        if (PodiumShift.stands(dolphin.x, dolphin.z, PodiumShift.NEW_PODIUM)) return finished("the Dolphin is after the Polar Bear already; left as it is")
        for (move in PodiumShift.BACK) {
            val at = of(move.kit).singleOrNull()?.location ?: return "there is more than one ${move.kit} selector; nothing was moved"
            if (!PodiumShift.stands(at.x, at.z, move.from)) return "the ${move.kit} selector is not where it was put; the Dolphin was not moved (move it by hand in /chatgptbuild)"
        }
        // The podium the Dolphin leaves is the Sheep's again: the pink kits' wool, as under the corner podium it goes to.
        val pink = PodiumShift.blocks(PodiumShift.NEW_PODIUM).first().let { (x, z) -> world.getBlockAt(x, PodiumShift.WOOL_Y, z).type }
            .takeIf { it.name.endsWith("_WOOL") && it != Material.BLACK_WOOL } ?: Material.MAGENTA_WOOL
        PodiumShift.blocks(PodiumShift.DOLPHIN).forEach { (x, z) ->
            world.getBlockAt(x, PodiumShift.WOOL_Y, z).let { if (it.type.name.endsWith("_WOOL")) it.setType(pink, false) }
        }
        // (All five in the one tick: each goes onto a podium another of them is leaving.)
        val going = PodiumShift.BACK.map { it to of(it.kit).single() }
        for ((move, mob) in going) {
            mob.teleport(Location(world, move.to.x, mob.location.y, move.to.z, move.to.yaw, 0f))
            if (mob is LivingEntity) { LobbyNpcPresentation.face(mob, move.to.yaw); LobbyNpcPresentation.configure(mob) }
            else mob.setRotation(move.to.yaw, 0f)
        }
        world.save()
        LobbyEdits.mark()
        return finished("Dolphin moved to the podium after the Polar Bear at ${PodiumShift.NEW_PODIUM.x}, ${PodiumShift.NEW_PODIUM.z}; Sheep, Villager, Phantom and Polar Bear back on the podiums they were built on")
    }
}
