package dev.betrix.superSmashMobsBrawl.passives

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.SuperSmashMobsBrawl
import dev.betrix.superSmashMobsBrawl.extensions.getAs
import dev.betrix.superSmashMobsBrawl.extensions.sendDebugMessage
import dev.betrix.superSmashMobsBrawl.interfaces.MetadataAccessor
import dev.betrix.superSmashMobsBrawl.services.DataService
import dev.betrix.superSmashMobsBrawl.services.KitService
import dev.betrix.superSmashMobsBrawl.services.MinigameService
import org.bukkit.entity.Player
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

abstract class BrawlPassive(val id: String, val player: Player) : Manageable(), KoinComponent {
    protected val dataService: DataService by inject()
    protected val minigameService: MinigameService by inject()
    protected val kitService: KitService by inject()
    protected val plugin: SuperSmashMobsBrawl by inject()

    protected val passiveData by lazy {
        dataService.getPassive(id)
            ?: throw RuntimeException("No passive found in DataService with id $id")
    }

    protected val minigameData by lazy {
        val minigame = minigameService.getMinigameForPlayer(player) ?: return@lazy null
        return@lazy minigame.minigameDef
    }

    /**
     * How fast an XP bar that fills by itself, or by holding something, fills in this match: half
     * as fast in Skywars and Survival Games (the user, 2026-12-01: "XP bars take 2x longer to
     * charge up execpt for ones that represent something like magma cube kills"), as it always
     * was anywhere else. A bar that counts something (kills, stacks, shield) is not touched.
     */
    protected val modeCharge: Double get() = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.chargeScale(player, matchMode)
    /** (Looked up once. The mode's alone until 2026-12-08: somebody carrying a Recharge Clock has the kit's own speed, so it is asked every time.) */
    private val matchMode by lazy { minigameService.getMinigameForPlayer(player)?.mode }

    protected val kitData by lazy {
        val kitId = kitService.getKitForPlayer(player)?.id ?: return@lazy null

        return@lazy dataService.getKit(kitId)
    }

    protected val metadata: MetadataAccessor =
        object : MetadataAccessor {
            override fun string(key: String): String? = getValue<String>(key)

            override fun double(key: String): Double? = getValue<Double>(key)

            override fun int(key: String): Int? = getValue<Int>(key)

            override fun float(key: String): Float? = getValue<Float>(key)

            override fun long(key: String): Long? = getValue<Long>(key)

            override fun boolean(key: String): Boolean? = getValue<Boolean>(key)

            inline fun <reified T> getValue(name: String): T? {
                try {
                    if (kitData != null) {
                        minigameData?.overrides?.kits?.get(kitData?.id)?.passives?.get(id)?.let {
                            it.metadata?.getAs<T>(name)?.let { value ->
                                return value
                            }
                        }

                        kitData
                            ?.passives
                            ?.find { it.id == id }
                            ?.overrides
                            ?.metadata
                            ?.getAs<T>(name)
                            ?.let { value ->
                                return value
                            }
                    }

                    return passiveData.metadata.getAs<T>(name)
                } catch (e: Exception) {
                    e.printStackTrace()
                    return null
                }
            }
        }

    override fun setup() {
        super.setup()
        if (passiveData.userFacing) {
            player.sendDebugMessage("You have been given the $id passive")
        }
    }

    override fun teardown() {
        super.teardown()
        if (passiveData.userFacing) {
            player.sendDebugMessage("The $id passive has been removed")
        }
    }
}
