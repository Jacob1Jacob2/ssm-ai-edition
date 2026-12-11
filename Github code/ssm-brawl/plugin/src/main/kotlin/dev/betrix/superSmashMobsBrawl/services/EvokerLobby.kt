package dev.betrix.superSmashMobsBrawl.services

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask
import java.util.function.Consumer

/**
 * The Evoker's place in the lobby (2026-12-11): the last of the purple kits, so on the podium after
 * the Dolphin's, along the north side. A one-time change to each lobby, like the Dolphin's before
 * it; done only where the Dolphin stands where it was put and the next podium is empty, and said in
 * the log otherwise. Whatever the builder does afterwards stays as they made it.
 */
object EvokerLobby {
    /** The podium after the Dolphin's, facing into the lobby as the north side does. */
    val PODIUM = PodiumShift.Spot(-11.5, -15.5, 0f)
    private val installed = NamespacedKey("ssm", "evoker_podium_v1")
    /** The Dolphin's own change, which this one follows. */
    private val dolphinMoved = NamespacedKey("ssm", "dolphin_podium_v2")
    /** The chunks the two podiums are in. */
    private val CHUNKS = listOf(-2 to -2, -2 to -1, -1 to -2, -1 to -1)
    private const val EVERY = 10L
    private const val TRIES = 60

    fun install(plugin: JavaPlugin, world: World) {
        val done = world.persistentDataContainer
        if (done.has(installed)) return
        CHUNKS.forEach { (x, z) -> world.addPluginChunkTicket(x, z, plugin) }
        var tries = 0
        Bukkit.getScheduler().runTaskTimer(plugin, Consumer<BukkitTask> { task ->
            tries++
            val outcome = runCatching { attempt(world) }.getOrElse { "failed: $it" }
            if (outcome == null && tries < TRIES) return@Consumer
            plugin.logger.info("[lobby] ${world.name}: " + (outcome ?: "the Dolphin's selector never turned up where it was put; the Evoker was not placed (use its egg in /chatgptbuild)"))
            task.cancel()
            CHUNKS.forEach { (x, z) -> world.removePluginChunkTicket(x, z, plugin) }
        }, EVERY, EVERY)
    }

    private fun kitOf(entity: Entity) = entity.persistentDataContainer.get(LobbyBuildService.KIT_KEY, PersistentDataType.STRING)

    /** What was done, or why nothing was. Null while what it needs has not loaded (or the Dolphin has not moved) yet. */
    private fun attempt(world: World): String? {
        val selectors = world.entities.filter { kitOf(it) != null }
        fun of(kit: String) = selectors.filter { kitOf(it) == kit }
        fun finished(said: String): String { world.persistentDataContainer.set(installed, PersistentDataType.BYTE, 1); return said }
        if (of("evoker").isNotEmpty()) return finished("there is an Evoker in it already; left as it is")
        if (!world.persistentDataContainer.has(dolphinMoved)) return null
        val dolphin = of("dolphin").singleOrNull()?.location ?: return null
        if (!PodiumShift.stands(dolphin.x, dolphin.z, PodiumShift.NEW_PODIUM))
            return finished("the Dolphin is not where it was put; the Evoker was not placed (use its egg in /chatgptbuild)")
        if (PodiumShift.blocks(PODIUM).any { (x, z) -> world.getBlockAt(x, PodiumShift.SLABS_Y, z).type != Material.STONE_BRICK_SLAB } ||
            selectors.any { PodiumShift.stands(it.location.x, it.location.z, PODIUM) })
            return finished("the podium after the Dolphin's is not an empty podium; the Evoker was not placed (use its egg in /chatgptbuild)")
        // The purple kits' wool, from under the Dolphin.
        val purple = PodiumShift.blocks(PodiumShift.NEW_PODIUM).first().let { (x, z) -> world.getBlockAt(x, PodiumShift.WOOL_Y, z).type }
            .takeIf { it.name.endsWith("_WOOL") && it != Material.BLACK_WOOL } ?: Material.MAGENTA_WOOL
        PodiumShift.blocks(PODIUM).forEach { (x, z) ->
            world.getBlockAt(x, PodiumShift.WOOL_Y, z).let { if (it.type.name.endsWith("_WOOL")) it.setType(purple, false) }
        }
        val evoker = LobbyBuildService.place("evoker", Location(world, PODIUM.x, PodiumShift.STANDS_AT + 0.5, PODIUM.z, PODIUM.yaw, 0f))
        world.save()
        LobbyEdits.mark()
        return finished("Evoker selector placed after the Dolphin at ${evoker.x}, ${evoker.y}, ${evoker.z}")
    }
}
