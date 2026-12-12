package dev.betrix.superSmashMobsBrawl.passives

import dev.betrix.superSmashMobsBrawl.abilities.EvokerRules
import dev.betrix.superSmashMobsBrawl.minigames.MinigameState
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import gg.flyte.twilight.scheduler.repeatingTask
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.EntityEffect
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.UUID

/**
 * The Evoker's Totem of Undying: "Reach full health to ready a totem. A lethal hit is survived at 2
 * health with 4 absorption."
 *
 * A ready totem is held in the off hand, where its player sees it (in the normal game: in Skywars
 * and Survival Games the off hand is the player's own, for a shield). A hit that would kill them
 * is taken by [saves], which [dev.betrix.superSmashMobsBrawl.minigames.managers.CombatManager] asks
 * first; falling out of the map is not a hit, and no totem helps there.
 *
 * With the yellow Smash Crystal (Undying Charge) a totem fills the whole health bar instead, and
 * since that would ready the next at once, full health no longer readies one: the XP bar does,
 * filling in 45 seconds (first "it takes a minute to get another totem"; made 45 seconds by the
 * user's word, 2026-12-11).
 */
class TotemOfUndyingPassive(player: Player) : BrawlPassive("totem_of_undying", player) {
    companion object {
        private val held = HashMap<UUID, TotemOfUndyingPassive>()
        /** Marks the totem in the off hand as this passive's (and not one of the game's). */
        val KEY = NamespacedKey("ssm", "kit_totem")

        /** A hit is about to kill [player]: true if their totem takes it, and they live on. */
        fun saves(player: Player): Boolean = held[player.uniqueId]?.save() == true

        /** The totem of [player]'s, if their kit has one. Only read (by tests and bots). */
        fun of(player: Player): TotemOfUndyingPassive? = held[player.uniqueId]

        fun isKitTotem(item: ItemStack?): Boolean = item?.itemMeta?.persistentDataContainer?.has(KEY, PersistentDataType.BYTE) == true
    }

    /** Whether a totem is ready. */
    var ready = false
        private set
    /** The yellow crystal's bar, 0 to 1. */
    var charge = 0.0
        private set
    /** How many times it has saved its player this life. Only read. */
    var used = 0
        private set
    private var previousCap: Double? = null

    private val maxHealth get() = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
    private val charged get() = SmashService.has(player, "evoker:2")
    /** In the normal game only: elsewhere the off hand is the player's (see the class). */
    private val showsInHand get() = minigameService.getMinigameForPlayer(player)?.mode == null

    override fun setup() {
        super.setup()
        held[player.uniqueId] = this
        runnables.add(repeatingTask(1) { tick() })
    }

    private fun tick() {
        if (!player.isOnline) return
        if (charged) {
            // The bar is the totem's: full while one is ready, filling toward the next otherwise.
            if (ready) charge = 1.0
            else {
                charge = (charge + modeCharge / EvokerRules.TOTEM_CHARGE_TICKS).coerceAtMost(1.0)
                if (charge >= 1.0) readyUp(true)
            }
            player.exp = charge.toFloat().coerceIn(0f, 1f)
        } else if (!ready && EvokerRules.totemReadies(player.health, maxHealth)) readyUp(used > 0)
        show()
    }

    private fun readyUp(say: Boolean) {
        ready = true
        if (say) {
            player.playSound(player.location, Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 1.2f)
            player.sendMessage(Component.text("Totem> ", NamedTextColor.BLUE).append(Component.text("Your Totem of Undying is ready.", NamedTextColor.GRAY)))
        }
    }

    /** The totem in the off hand while it is ready (only where the off hand is empty or holds it already). */
    private fun show() {
        val inventory = player.inventory
        val there = inventory.itemInOffHand
        val ours = isKitTotem(there)
        if (ready && showsInHand) { if (!ours && there.type.isAir) inventory.setItemInOffHand(totem()) }
        else if (ours) inventory.setItemInOffHand(ItemStack.empty())
    }

    private fun totem(): ItemStack = ItemStack.of(Material.TOTEM_OF_UNDYING).apply {
        // (The game's own would work as one by itself: this one only shows that the kit's is ready.)
        unsetData(DataComponentTypes.DEATH_PROTECTION)
        editMeta {
            it.customName(Component.text("Totem of Undying", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false))
            it.persistentDataContainer.set(KEY, PersistentDataType.BYTE, 1)
        }
    }

    private fun save(): Boolean {
        if (!ready) return false
        if (minigameService.getMinigameForPlayer(player)?.getState() != MinigameState.IN_PROGRESS) return false
        ready = false
        charge = 0.0
        used++
        player.health = if (charged) maxHealth else EvokerRules.TOTEM_HEALTH.coerceAtMost(maxHealth)
        val cap = player.getAttribute(Attribute.MAX_ABSORPTION)
        if (previousCap == null) previousCap = cap?.baseValue ?: 0.0
        cap?.baseValue = maxOf(cap?.baseValue ?: 0.0, player.absorptionAmount + EvokerRules.TOTEM_ABSORPTION)
        player.absorptionAmount += EvokerRules.TOTEM_ABSORPTION
        player.fireTicks = 0
        // The game's own totem: its animation on their screen, its particles and sound for everybody.
        player.playEffect(EntityEffect.TOTEM_RESURRECT)
        if (isKitTotem(player.inventory.itemInOffHand)) player.inventory.setItemInOffHand(ItemStack.empty())
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug)
            plugin.logger.info("[totem] ${player.name} survived a lethal hit at ${"%.1f".format(player.health)} health with ${"%.1f".format(player.absorptionAmount)} absorption" +
                if (charged) " (Undying Charge)" else "")
        return true
    }

    override fun teardown() {
        held.remove(player.uniqueId, this)
        if (isKitTotem(player.inventory.itemInOffHand)) player.inventory.setItemInOffHand(ItemStack.empty())
        previousCap?.let { cap ->
            player.absorptionAmount = 0.0
            player.getAttribute(Attribute.MAX_ABSORPTION)?.baseValue = cap
        }
        super.teardown()
    }
}
