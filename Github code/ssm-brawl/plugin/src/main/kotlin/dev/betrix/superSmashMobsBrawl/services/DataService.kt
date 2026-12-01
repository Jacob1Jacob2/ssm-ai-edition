package dev.betrix.superSmashMobsBrawl.services

import com.charleskorn.kaml.PolymorphismStyle
import com.charleskorn.kaml.Yaml
import com.github.shynixn.mccoroutine.bukkit.launch
import dev.betrix.superSmashMobsBrawl.SuperSmashMobsBrawl
import dev.betrix.superSmashMobsBrawl.models.brawlData.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import okio.buffer
import okio.source
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class DataService : KoinComponent {
    private val plugin: SuperSmashMobsBrawl by inject()

    private val yaml =
        Yaml(
            serializersModule =
                SerializersModule {
                    polymorphic(MinigameDef::class) {
                        subclass(FfaMinigameDef::class)
                        subclass(TeamBasedStocksMinigameDef::class)
                    }
                },
            configuration =
                Yaml.default.configuration.copy(
                    polymorphismPropertyName = "type",
                    polymorphismStyle = PolymorphismStyle.Property,
                    strictMode = false,
                    decodeEnumCaseInsensitive = true,
                ),
        )

    private lateinit var kitDefs: Map<String, KitDef>
    // Mutable: MapScanService adds the scanned maps from ./worlds at runtime.
    private val gameMapDefs = java.util.concurrent.ConcurrentHashMap<String, GameMapDef>()
    private lateinit var hubMapDefs: Map<String, HubMapDef>
    private lateinit var passiveDefs: Map<String, PassiveDef>
    private lateinit var abilityDefs: Map<String, AbilityDef>
    private lateinit var minigameDefs: Map<String, MinigameDef>
    private lateinit var disguiseDefs: Map<String, DisguiseDef>

    private val ready = CompletableDeferred<Unit>()

    init {
        plugin.launch {
            withContext(Dispatchers.IO) {
                kitDefs = readFile<KitDefFile>("kits").kits.associateBy { it.id }
                passiveDefs = readFile<PassiveFileDef>("passives").passives.associateBy { it.id }
                abilityDefs = readFile<AbilityDefFile>("abilities").abilities.associateBy { it.id }
                minigameDefs =
                    readFile<MinigameDefFile>("minigames").minigames.associateBy { it.id }
                disguiseDefs =
                    readFile<DisguiseDefFile>("disguises").disguises.associateBy { it.id }
                val mapDefs = readFile<MapDefFile>("maps")
                mapDefs.gameMaps.forEach { gameMapDefs[it.id] = it }
                hubMapDefs = mapDefs.hubMaps.associateBy { it.id }

                ready.complete(Unit)
            }
        }
    }

    suspend fun awaitReady() = ready.await()

    fun getKit(id: String): KitDef? = if (::kitDefs.isInitialized) kitDefs[when (id) { "mushroom_cow" -> "mooshroom"; "skeletal_horse", "skeleton_horse" -> "horse"; else -> id }] else null

    fun getGameMap(id: String): GameMapDef? = gameMapDefs[id]

    fun getAllGameMaps(): List<GameMapDef> = gameMapDefs.values.toList()

    fun putGameMap(def: GameMapDef) {
        gameMapDefs[def.id] = def
    }

    fun removeGameMap(id: String) {
        gameMapDefs.remove(id)
    }

    // The maps of the other modes (Domination, Skywars, Survival Games) are kept apart: they are
    // never voted for, rolled as a random arena or shown in Choose Map.
    private val modeMapDefs = java.util.concurrent.ConcurrentHashMap<String, GameMapDef>()

    fun putModeMap(def: GameMapDef) { modeMapDefs[def.id] = def }

    fun getModeMap(id: String): GameMapDef? = modeMapDefs[id]

    /** The maps of one of the other modes ("dom", "sw", "sg"), A to Z. */
    fun getModeMaps(mode: String): List<GameMapDef> = modeMapDefs.values.filter { it.mode == mode }.sortedBy { it.id }

    fun getAllModeMaps(): List<GameMapDef> = modeMapDefs.values.sortedBy { it.id }

    fun clearModeMaps() = modeMapDefs.clear()

    fun getHubMapIds(): Set<String> =
        if (::hubMapDefs.isInitialized) hubMapDefs.keys else emptySet()

    fun getHubMap(id: String): HubMapDef? = if (::hubMapDefs.isInitialized) hubMapDefs[id] else null

    fun getPassive(id: String): PassiveDef? =
        if (::passiveDefs.isInitialized) passiveDefs[id] else null

    fun getAbility(id: String): AbilityDef? =
        if (::abilityDefs.isInitialized) abilityDefs[id] else null

    fun getMinigame(id: String): MinigameDef? =
        if (::minigameDefs.isInitialized) minigameDefs[id] else null

    fun getAllMinigames(): List<MinigameDef> =
        if (::minigameDefs.isInitialized) minigameDefs.values.toList() else emptyList()

    fun getAllKits(): List<KitDef> =
        if (::kitDefs.isInitialized) kitDefs.values.toList() else emptyList()

    private suspend inline fun <reified T> readFile(path: String): T =
        withContext(Dispatchers.IO) {
            val resourcePath = "data/$path.yml"
            plugin.logger.info("Reading bundled data resource: $resourcePath")

            val inputStream =
                plugin.getResource(resourcePath)
                    ?: throw IllegalStateException("Bundled resource not found: $resourcePath")

            try {
                inputStream.source().buffer().use { source ->
                    val text = source.readUtf8()
                    yaml.decodeFromString<T>(text)
                }
            } catch (e: Exception) {
                plugin.logger.severe("Failed to read/parse $resourcePath: ${e.message}")
                throw e
            }
        }
}
