package dev.betrix.superSmashMobsBrawl.passives

import gg.flyte.twilight.event.event
import gg.flyte.twilight.scheduler.repeatingTask
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.inventory.ItemStack

class ArrowRechargePassive(player: Player) : BrawlPassive("arrow_recharge", player) {

    private val arrowHotbarSlot = metadata.int("arrowHotbarSlot") ?: 3
    private val maximumArrowCount = metadata.int("maximumArrowCount") ?: 3
    private val arrowIntervalTicks = metadata.long("arrowIntervalTicks") ?: 40L

    override fun setup() {
        val inv = player.inventory

        val initialArrows = ItemStack.of(Material.ARROW).apply { amount = maximumArrowCount }

        inv.setItem(arrowHotbarSlot, initialArrows)

        listeners.add(
            event<EntityShootBowEvent> {
                if (dev.betrix.superSmashMobsBrawl.items.ItemService.kind(bow) != null) return@event
                if (entity != player) {
                    return@event
                }

                synchronized(runnables) {
                    runnables.forEach { it.cancel() }
                    runnables.clear()

                    runnables.add(
                        repeatingTask(arrowIntervalTicks, arrowIntervalTicks) {
                            if(dev.betrix.superSmashMobsBrawl.smash.SmashService.session(player)?.form()!=null)return@repeatingTask
                            if (loose) { recharge(); return@repeatingTask }
                            val arrowItemStack = inv.getItem(arrowHotbarSlot)

                            if (arrowItemStack == null) {
                                val arrows = ItemStack.of(Material.ARROW).apply { amount = 1 }
                                inv.setItem(arrowHotbarSlot, arrows)
                                playPickupSound()
                                return@repeatingTask
                            }

                            if (arrowItemStack.type != Material.ARROW) {
                                return@repeatingTask
                            }

                            val newAmount =
                                (arrowItemStack.amount + 1).coerceAtMost(maximumArrowCount)

                            if (newAmount == arrowItemStack.amount) {
                                return@repeatingTask
                            }

                            arrowItemStack.amount = newAmount
                            inv.setItem(arrowHotbarSlot, arrowItemStack)
                            playPickupSound()
                        }
                    )
                }
            }
        )

        super.setup()
    }

    /** Skywars and Survival Games, where the inventory is the player's own to arrange. */
    private val loose: Boolean get() = minigameService.getMinigameForPlayer(player)?.mode?.weakened == true

    /** The kit's own arrows: arrows that did not come out of a chest. */
    private fun own(item: ItemStack?) = item != null && item.type == Material.ARROW && dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.of(item) == null

    /**
     * One arrow back, in Skywars and Survival Games. The kit's arrows are the fourth thing in the
     * hotbar in the normal game, and an arrow that came back was written into that slot: there,
     * with the arrows moved somewhere else, that made a second pile of them in the old slot, and a
     * pile of arrows found in a chest lying in it was taken for the kit's own and never topped up.
     * Here an arrow goes onto the kit's own pile wherever the player keeps it; with none left, into
     * the fourth slot if that is free, or else the first slot that is. (A test calls it too.)
     */
    fun recharge() {
        val inv = player.inventory
        val at = (0 until inv.size).firstOrNull { own(inv.getItem(it)) }
        if (at != null) {
            val pile = inv.getItem(at) ?: return
            if (pile.amount >= maximumArrowCount) return
            pile.amount += 1
            inv.setItem(at, pile)
        } else {
            val free = arrowHotbarSlot.takeIf { inv.getItem(it).let { i -> i == null || i.type.isAir } } ?: inv.firstEmpty().takeIf { it >= 0 } ?: return
            inv.setItem(free, ItemStack.of(Material.ARROW))
        }
        playPickupSound()
    }

    override fun teardown() {
        if (loose) { val inv = player.inventory; for (slot in 0 until inv.size) if (own(inv.getItem(slot))) inv.setItem(slot, null) }
        else player.inventory.clear(arrowHotbarSlot)
        super.teardown()
    }

    private fun playPickupSound() {
        player.playSound(player.eyeLocation, Sound.ENTITY_ITEM_PICKUP, 1f, 1f)
    }
}
