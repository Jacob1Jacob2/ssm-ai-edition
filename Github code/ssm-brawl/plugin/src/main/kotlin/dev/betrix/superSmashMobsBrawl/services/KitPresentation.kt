package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.extensions.isSword
import dev.betrix.superSmashMobsBrawl.models.brawlData.AbilityUsage
import dev.betrix.superSmashMobsBrawl.models.brawlData.KitDef
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.BlocksAttacks
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Preview equipment shares combat item formatting, but never installs abilities or passives. */
object KitPresentation : KoinComponent {
    private val lang: LangService by inject()
    private val data: DataService by inject()
    private val plugin: JavaPlugin by inject()
    private val previewKey = NamespacedKey("ssm", "kit_preview")

    fun isPreview(item: ItemStack?) = item?.itemMeta?.persistentDataContainer
        ?.has(previewKey, PersistentDataType.BYTE) == true

    private fun mark(item: ItemStack) = item.apply {
        editMeta { it.persistentDataContainer.set(previewKey, PersistentDataType.BYTE, 1) }
    }

    fun abilityItem(kitId: String, id: String, preview: Boolean = false): ItemStack {
        val ability = requireNotNull(data.getAbility(id))
        return ItemStack.of(Material.matchMaterial(ability.hotbarItem) ?: Material.IRON_AXE).apply {
            editMeta { meta ->
                meta.isUnbreakable = true
                meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE)
                val usage = if (ability.usage == AbilityUsage.LEFT_CLICK) "Left-Click" else "Right-Click"
                meta.customName(Component.text(usage, NamedTextColor.YELLOW).decorate(TextDecoration.BOLD)
                    .append(Component.text(" - ", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                    .append(lang.t("abilities.$id.name").color(lang.kitColor(kitId)).decorate(TextDecoration.BOLD))
                    .decoration(TextDecoration.ITALIC, false))
                meta.lore(listOf(lang.t("messages.abilities.hotbarItemDescription") { "abilityId" to id }))
                if (!preview) meta.persistentDataContainer.set(NamespacedKey(plugin, "abilityId"), PersistentDataType.STRING, id)
                // (A tool in the lobby does nothing but say what it is: which, it remembers here. See [card].)
                else meta.persistentDataContainer.set(cardKey, PersistentDataType.STRING, "$kitId:$id")
            }
            if (preview) mark(this)
            else if (type.isSword) setData(DataComponentTypes.BLOCKS_ATTACKS, BlocksAttacks.blocksAttacks().build())
        }.let(dev.betrix.superSmashMobsBrawl.utils.AbilityTools::prepare)
    }

    /** On a tool carried about the lobby: "kit:ability". */
    val cardKey = NamespacedKey("ssm", "kit_preview_ability")
    private val cardAt = HashMap<java.util.UUID, Pair<String, Int>>()
    /** The note a card comes with: a note block's highest, F sharp (pitch 2). */
    private val CARD_SOUND = org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING
    const val CARD_PITCH = 2.0f
    const val CARD_VOLUME = 0.7f
    /** The abilities that run on the XP bar and have no cooldown to name (as BrawlAbility.usesEnergy has them). */
    private val onTheBar = setOf("inferno", "blizzard", "bouncy_bacon", "baby_bacon_bomb", "phantom_flight", "vex_servant")

    /**
     * A click with an ability's tool in the lobby says in chat what the ability does: between two
     * green bars, how it is used ("Hold Right-Click" for one that is held) and its name, what it
     * does in full (the "cards" of the language file), and its cooldown (the user's own, if
     * they have changed it in Change Kit Stats). Once a click: one click on a block reaches the
     * server more than once, and a held button is a click every few ticks.
     */
    fun card(player: Player, item: ItemStack?) {
        val which = item?.itemMeta?.persistentDataContainer?.get(cardKey, PersistentDataType.STRING) ?: return
        val now = org.bukkit.Bukkit.getCurrentTick()
        cardAt[player.uniqueId]?.let { (last, tick) -> if (last == which && now - tick < 12) return }
        cardAt[player.uniqueId] = which to now
        val lines = cardLines(player, which.substringBefore(':'), which.substringAfter(':'))
        lines.forEach(player::sendMessage)
        // The note that goes with it (the user, 2026-12-06: "its missing that high F# note noteblock
        // noise"): a note block's top note, the pling this plugin's menus and a recharged ability have.
        if (lines.isNotEmpty()) player.playSound(player.location, CARD_SOUND, CARD_VOLUME, CARD_PITCH)
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug) plugin.logger.info("[menu] ${player.name} clicked the lobby tool of $which: ${lines.size} lines of chat" +
            if (lines.isNotEmpty()) ", and the note block's pling at pitch $CARD_PITCH (F#), volume $CARD_VOLUME" else "")
    }

    /** The lines of that card (a test reads them). */
    fun cardLines(player: Player, kitId: String, id: String): List<Component> {
        val ability = data.getAbility(id) ?: return emptyList()
        val plainText = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
        val rule = Component.text("=".repeat(dev.betrix.superSmashMobsBrawl.utils.CardText.RULE_LENGTH), NamedTextColor.GREEN).decorate(TextDecoration.STRIKETHROUGH)
        val cardText = dev.betrix.superSmashMobsBrawl.utils.CardText
        val usage = cardText.use(ability.usage == AbilityUsage.LEFT_CLICK, (Material.matchMaterial(ability.hotbarItem) ?: Material.IRON_AXE).isSword)
        val seconds = KitStatsService.cooldown(player, kitId, id) ?: ability.cooldown.toDouble()
        // (The long form written for the card, with the ability's numbers; the short one on the tool where there is none.)
        val text = lang.raw("cards.$id.text") ?: plainText.serialize(lang.t("abilities.$id.description"))
        val last = lang.raw("cards.$id.cooldown") ?: cardText.cooldown(seconds, id in onTheBar)
        return listOf(rule,
            Component.text("Ability - ", NamedTextColor.GREEN)
                .append(Component.text(usage, NamedTextColor.YELLOW).decorate(TextDecoration.BOLD))
                .append(Component.text(" - ", NamedTextColor.WHITE))
                .append(Component.text(plainText.serialize(lang.t("abilities.$id.name")), NamedTextColor.GREEN).decorate(TextDecoration.BOLD))) +
            cardText.wrap(text).map { Component.text(it, NamedTextColor.WHITE) } +
            listOf(Component.empty(), Component.text(last, NamedTextColor.WHITE), rule)
    }

    fun equipPreview(player: Player, kit: KitDef) {
        kit.abilities.forEach { entry ->
            data.getAbility(entry.id)?.let { player.inventory.setItem(it.itemSlot, AbilityArt.dress(player, KitStatsService.dress(player, kit.id, it.id, abilityItem(kit.id, it.id, true)), it.id)) }
        }
        KitStatsService.showArmor(player, kit.id)
        kit.passives.firstOrNull { it.id == "arrow_recharge" }?.let { entry ->
            val defaults = data.getPassive(entry.id)?.metadata
            val slot = entry.overrides?.metadata?.get("arrowHotbarSlot")?.content?.toIntOrNull()
                ?: defaults?.get("arrowHotbarSlot")?.content?.toIntOrNull() ?: 3
            val count = entry.overrides?.metadata?.get("maximumArrowCount")?.content?.toIntOrNull()
                ?: defaults?.get("maximumArrowCount")?.content?.toIntOrNull() ?: 3
            player.inventory.setItem(slot, mark(ItemStack.of(Material.ARROW, count)))
        }
        fun armor(material: String?) = material?.let(Material::matchMaterial)?.let { mark(ItemStack.of(it)) }
        player.inventory.setItem(org.bukkit.inventory.EquipmentSlot.HEAD, armor(kit.armorItems?.helmet) ?: ItemStack.empty())
        player.inventory.setItem(org.bukkit.inventory.EquipmentSlot.CHEST, armor(kit.armorItems?.chestplate) ?: ItemStack.empty())
        player.inventory.setItem(org.bukkit.inventory.EquipmentSlot.LEGS, armor(kit.armorItems?.leggings) ?: ItemStack.empty())
        player.inventory.setItem(org.bukkit.inventory.EquipmentSlot.FEET, armor(kit.armorItems?.boots) ?: ItemStack.empty())
    }

    fun clearPreview(player: Player) {
        KitStatsService.showArmor(player, null)
        for (slot in 0 until player.inventory.size) if (isPreview(player.inventory.getItem(slot))) player.inventory.setItem(slot, null)
        if (isPreview(player.itemOnCursor)) player.setItemOnCursor(null)
    }
}
