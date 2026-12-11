package dev.betrix.superSmashMobsBrawl.disguises

import dev.betrix.superSmashMobsBrawl.models.Hitbox
import me.libraryaddict.disguise.disguisetypes.DisguiseType
import me.libraryaddict.disguise.disguisetypes.MobDisguise
import me.libraryaddict.disguise.disguisetypes.watchers.IllagerWizardWatcher
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.entity.Spellcaster
import org.bukkit.inventory.ItemStack

class EvokerDisguise(player: Player) : BrawlDisguise(player) {
    override val disguise = MobDisguise(DisguiseType.EVOKER)
    override val hitbox = Hitbox(0.6, 1.95)

    /** The tick the arms come down again after a cast. */
    private var castUntil = 0

    /**
     * An Evoker shows what it holds while it casts: its player's tool would be in its hands. An
     * explicit empty stack is shown in place of each hand; its player's own view is untouched.
     */
    override fun dress() {
        disguise.watcher.itemInMainHand = ItemStack.empty()
        disguise.watcher.itemInOffHand = ItemStack.empty()
    }

    /** Arms up and the spell's colour about it for [ticks], as an Evoker casting [spell]. */
    fun cast(spell: Spellcaster.Spell, ticks: Int) {
        val watcher = disguise.watcher as? IllagerWizardWatcher ?: return
        val now = Bukkit.getCurrentTick()
        castUntil = now + ticks
        watcher.spell = spell
        runnables.add(gg.flyte.twilight.scheduler.delay(ticks.toLong()) {
            if (Bukkit.getCurrentTick() >= castUntil) watcher.spell = Spellcaster.Spell.NONE
        })
    }
}
