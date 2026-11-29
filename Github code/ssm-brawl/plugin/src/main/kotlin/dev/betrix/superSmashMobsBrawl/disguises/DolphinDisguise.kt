package dev.betrix.superSmashMobsBrawl.disguises

import dev.betrix.superSmashMobsBrawl.models.Hitbox
import me.libraryaddict.disguise.disguisetypes.DisguiseType
import me.libraryaddict.disguise.disguisetypes.MobDisguise
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class DolphinDisguise(player: Player) : BrawlDisguise(player) {
    override val disguise = MobDisguise(DisguiseType.DOLPHIN)
    override val hitbox = Hitbox(0.9, 0.6)

    /**
     * A dolphin carries whatever it is given in its mouth, so everybody could see which tool its
     * player had in hand (and, with the dolphin itself out of sight under a Submerge, a pickaxe
     * going along the ground by itself). An explicit empty stack is shown in place of the hand;
     * its player's own view of their hotbar is untouched.
     */
    override fun dress() {
        disguise.watcher.itemInMainHand = ItemStack.empty()
        disguise.watcher.itemInOffHand = ItemStack.empty()
    }
}
