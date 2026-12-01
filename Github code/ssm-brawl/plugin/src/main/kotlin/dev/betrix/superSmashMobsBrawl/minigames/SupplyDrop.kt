package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.bots.ArenaChanges
import dev.betrix.superSmashMobsBrawl.extensions.isBrawlInventory
import dev.betrix.superSmashMobsBrawl.smash.SmashItems
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import dev.betrix.superSmashMobsBrawl.smash.SmashTier
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockState
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * The supply drop of Skywars and Survival Games: what the Smash Crystal is there (the user,
 * 2026-12-01: "the supply drop is coming which will replace the smash crystal so instead of a
 * crystal falling from a sky its an ender chest which is the supply drop that contains more rare
 * items or well in this case the smash crystal").
 *
 * An ender chest comes down from the sky onto [block] over [FALL_TICKS], a beam marking where.
 * Once it has landed it is opened like any chest: the crystal is in it (a click takes it, as
 * walking into a landed crystal does in the normal game), and with items on a couple of rare
 * things beside it. With the crystal taken and nobody looking in, it is gone again.
 */
class SupplyDrop(private val world: World, private val block: Block, val tier: SmashTier, extras: List<ItemStack>) {
    val inventory: org.bukkit.inventory.Inventory = Bukkit.createInventory(null, 27, Component.text("Supply Drop")).also { it.isBrawlInventory = true }
    /** Where the chest stands: the middle of the bottom of its block. */
    val at: Location = Location(world, block.x + .5, block.y.toDouble(), block.z + .5)
    private var before: BlockState? = null
    private var age = 0
    var landed = false; private set
    var done = false; private set
    val ticksToLand: Int get() = (FALL_TICKS - age).coerceAtLeast(0)

    private val falling: BlockDisplay = world.spawn(at.clone().add(-.5, HEIGHT, -.5), BlockDisplay::class.java) {
        it.block = Material.ENDER_CHEST.createBlockData()
        it.brightness = Display.Brightness(15, 15)
        it.teleportDuration = 2
        it.isPersistent = false
        it.viewRange = 4f
    }
    private val beam: BlockDisplay = world.spawn(at.clone().add(-BEAM / 2.0, 1.0, -BEAM / 2.0), BlockDisplay::class.java) {
        it.block = Material.PURPLE_STAINED_GLASS.createBlockData()
        it.brightness = Display.Brightness(15, 15)
        it.transformation = Transformation(Vector3f(), Quaternionf(), Vector3f(BEAM, 140f, BEAM), Quaternionf())
        it.isPersistent = false
        it.viewRange = 6f
    }

    init {
        inventory.setItem(13, SmashItems.star(tier, null))
        extras.take(2).forEachIndexed { i, item -> inventory.setItem(if (i == 0) 11 else 15, item) }
    }

    fun owns(b: Block): Boolean = !done && b == block
    private fun star(item: ItemStack?) = item?.itemMeta?.persistentDataContainer?.has(SmashItems.STAR, PersistentDataType.INTEGER) == true
    private val hasCrystal: Boolean get() = inventory.contents.any(::star)

    /** Once a tick. False when it is over and gone. */
    fun step(): Boolean {
        if (done) return false
        age++
        if (!landed) {
            val up = HEIGHT * (1.0 - age.toDouble() / FALL_TICKS).coerceAtLeast(0.0)
            val chest = at.clone().add(0.0, up, 0.0)
            falling.teleport(chest.clone().add(-.5, 0.0, -.5))
            world.spawnParticle(Particle.FIREWORK, chest.clone().add(0.0, 0.5, 0.0), 3, 0.25, 0.25, 0.25, 0.02)
            if (age % 20 == 0) world.playSound(chest, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.5f, 0.8f)
            if (age >= FALL_TICKS) land()
        } else {
            if (age % 10 == 0) world.spawnParticle(Particle.PORTAL, at.clone().add(0.0, 1.0, 0.0), 6, 0.3, 0.3, 0.3, 0.3)
            // The crystal is what it came for: with that gone and nobody looking in, so is the chest.
            if (!hasCrystal && inventory.viewers.isEmpty()) close()
        }
        return !done
    }

    private fun land() {
        landed = true
        falling.remove()
        before = block.state
        block.setType(Material.ENDER_CHEST, false)
        ArenaChanges.changed(block)
        world.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 2f, 0.7f)
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.6f)
        world.spawnParticle(Particle.FIREWORK, at.clone().add(0.0, 0.6, 0.0), 40, 0.3, 0.3, 0.3, 0.12)
    }

    /** [player] right-clicked [b]. True when that was this chest (whatever came of it). */
    fun clicked(player: Player, b: Block): Boolean {
        if (!owns(b)) return false
        if (landed && player.gameMode == GameMode.SURVIVAL) {
            world.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 0.8f, 1f)
            player.openInventory(inventory)
        }
        return true
    }

    /** A click in the open chest. True when it was on the crystal, which is taken by being clicked and not by being carried off. */
    fun clickedInside(player: Player, slot: Int, item: ItemStack?): Boolean {
        if (!star(item)) return false
        if (SmashService.giveStar(player, tier)) inventory.setItem(slot, null)
        else player.sendMessage(Component.text("Smash> ", NamedTextColor.BLUE).append(Component.text("You already have a Smash Crystal.", NamedTextColor.GRAY)))
        return true
    }

    /** A bot beside the landed chest takes the crystal if it can have one. True when it did. */
    fun botTake(bot: Player): Boolean {
        if (!landed || done) return false
        val slot = (0 until inventory.size).firstOrNull { star(inventory.getItem(it)) } ?: return false
        if (!SmashService.giveStar(bot, tier)) return false
        inventory.setItem(slot, null)
        world.playSound(at, Sound.BLOCK_ENDER_CHEST_OPEN, 0.8f, 1f)
        return true
    }

    fun close() {
        if (done) return
        done = true
        falling.remove(); beam.remove()
        inventory.viewers.toList().forEach { it.closeInventory() }
        // What was left in it lies where it stood.
        if (landed) inventory.contents.filterNotNull().filter { !it.type.isAir && !star(it) }.forEach { world.dropItemNaturally(at.clone().add(0.0, 0.5, 0.0), it) }
        inventory.clear()
        before?.let { it.update(true, false); ArenaChanges.changed(block) }
        if (landed) world.playSound(at, Sound.BLOCK_ENDER_CHEST_CLOSE, 1f, 0.8f)
    }

    companion object {
        /** How long it is in the air, and how high it starts. */
        const val FALL_TICKS = 200
        const val HEIGHT = 60.0
        const val BEAM = 0.18f
    }
}
