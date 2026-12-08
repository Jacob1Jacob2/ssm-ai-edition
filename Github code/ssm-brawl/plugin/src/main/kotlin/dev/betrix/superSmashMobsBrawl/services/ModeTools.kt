package dev.betrix.superSmashMobsBrawl.services

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.inventory.ItemStack

/**
 * How a kit's ability tools look in Skywars and Survival Games: gold, with the mode's name in
 * square brackets at the end of their own (the user, 2026-11-30: "your ability tools will appear
 * gold that says [Skywars] or [Survival games] at the end"). It is a look and a name: the ability
 * on the tool is the same one, found by what is written into the item and not by what it is made of.
 */
object ModeTools {
    /** The gold tool an iron one becomes; anything that is not an iron tool (a bow, a feather) is itself. */
    fun gold(material: Material): Material =
        if (material.name.startsWith("IRON_")) Material.matchMaterial("GOLDEN_" + material.name.removePrefix("IRON_")) ?: material else material

    /** [name] with the mode's tag after it, in gold. */
    fun tagged(name: Component, tag: String): Component =
        name.append(Component.text(" $tag", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, false).decoration(TextDecoration.ITALIC, false))

    /**
     * An ability tool as [mode] has it: untouched in the normal game and in Domination.
     *
     * [normal] is the tool of somebody carrying a Recharge Clock, whose abilities recharge as fast
     * as in the normal game (the user, 2026-12-08: "make sure it isnt the gold tool anymore and
     * instead the normal one"): made of what it was made of, under its own name, and of the mode's
     * lines only the ones that are still so ([OtherMode.clockNotes]).
     */
    fun dress(mode: OtherMode?, item: ItemStack, normal: Boolean = false): ItemStack {
        val tag = mode?.toolTag ?: return item
        val golden = if (normal) item.type else gold(item.type)
        val dressed = if (golden == item.type) item else item.withType(golden)
        val notes = if (normal) mode.clockNotes else mode.toolNotes
        dressed.editMeta { meta ->
            if (!normal) meta.customName()?.let { meta.customName(tagged(it, tag)) }
            // What the mode does to the kit, under the ability's own line (the user, 2026-12-01: "it should say this in the tooltip").
            if (notes.isNotEmpty()) meta.lore((meta.lore() ?: emptyList()) +
                notes.map { Component.text(it, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false) })
        }
        return dressed
    }
}
