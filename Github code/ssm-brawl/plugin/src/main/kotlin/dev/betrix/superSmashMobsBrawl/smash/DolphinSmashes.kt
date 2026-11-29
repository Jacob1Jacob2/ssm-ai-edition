package dev.betrix.superSmashMobsBrawl.smash

import dev.betrix.superSmashMobsBrawl.abilities.CoralCrunchAbility
import dev.betrix.superSmashMobsBrawl.abilities.Flights
import dev.betrix.superSmashMobsBrawl.abilities.RipplingTsunamiAbility
import dev.betrix.superSmashMobsBrawl.abilities.SubmergeAbility
import dev.betrix.superSmashMobsBrawl.services.KitService
import org.bukkit.Color
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.entity.Display
import org.bukkit.entity.ItemDisplay
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What the Crashing Whirlpool does when, with nothing of the server in it. */
object WhirlpoolRules {
    /** Ticks the kelp flies at most, grows for, and the whirlpool then turns for before it throws everybody out. */
    const val FLIGHT = 20
    const val GROW = 20
    const val TURN = 80
    /** How far from its middle it reaches across the ground, and how far above and below. */
    const val RADIUS = 12.0
    const val DEPTH = 8.0
    /** What it takes off whoever is in it every half second, and what the throw at the end does. */
    const val GRIND = 1.0
    const val FLING = 8.0
    const val FLING_KNOCKBACK = 3.2

    /** Blocks a tick it draws somebody in by: harder the longer it has turned ([turned]: 0 at first, 1 at the end). */
    fun pull(turned: Double): Double = 0.25 + 0.2 * turned.coerceIn(0.0, 1.0)

    /** Is somebody [across] blocks from its middle over the ground, and [above] it (negative: below), in it? */
    fun holds(across: Double, above: Double): Boolean = across <= RADIUS && above >= -DEPTH && above <= DEPTH
}

/** The Dolphin's four Smash Crystals. The first three are its own abilities, upgraded; the red one is the whirlpool. */
class DolphinSmashes(private val session: SmashSession) {
    private val player get() = session.player
    private fun ability(id: String) = KitService.getKitForPlayer(player)?.getAbility(id)

    fun begin(power: SmashPower) {
        if (power.spec.tier == SmashTier.ULTRA) whirlpool(power)
    }

    fun click(power: SmashPower): Boolean = when (power.spec.tier) {
        SmashTier.LIGHT -> (ability("coral_crunch") as? CoralCrunchAbility)?.let { it.reef(1.2); true } == true
        SmashTier.REGULAR -> (ability("rippling_tsunami") as? RipplingTsunamiAbility)?.let { it.tidal(1.2); true } == true
        SmashTier.SUPER -> (ability("submerge") as? SubmergeAbility)?.breach() == true
        SmashTier.ULTRA -> false
    }

    /**
     * "Throw a kelp that grows into a huge whirlpool, pulling every enemy toward its center before
     * flinging them all outward."
     */
    private fun whirlpool(power: SmashPower) {
        val arena = session.arena
        val world = player.world
        val at = player.eyeLocation.clone()
        val velocity = at.direction.normalize().multiply(1.0)
        val kelp = world.spawn(at, ItemDisplay::class.java) {
            it.setItemStack(ItemStack.of(Material.KELP))
            it.isPersistent = false
            it.teleportDuration = 1; it.interpolationDuration = 1
            it.billboard = Display.Billboard.VERTICAL
            it.brightness = Display.Brightness(15, 15)
            it.transformation = Transformation(Vector3f(), Quaternionf(), Vector3f(1.2f), Quaternionf())
        }
        SmashVisuals.ids += kelp.uniqueId
        arena.track(kelp)
        world.playSound(at, Sound.ENTITY_DOLPHIN_ATTACK, 1.2f, .8f)
        val deep = Particle.DustOptions(Color.fromRGB(35, 110, 230), 1.8f)
        val foam = Particle.DustOptions(Color.fromRGB(215, 242, 255), 1.5f)
        arena.effect(object : SmashEffect {
            var age = 0
            /** The tick the kelp came to rest, once it has. */
            var planted = -1
            override fun step(): Boolean {
                // (Over with its player's life, and with the match: its last throw may be what ends that.)
                if (!session.alive || !kelp.isValid || arena.worldOrNull != world) return false
                age++
                if (planted < 0) {
                    // The throw: until it meets a block, or has flown its second.
                    val hit = world.rayTraceBlocks(at, velocity, velocity.length(), FluidCollisionMode.NEVER, true)
                    if (hit != null || age >= WhirlpoolRules.FLIGHT) {
                        if (hit != null) at.set(hit.hitPosition.x, hit.hitPosition.y, hit.hitPosition.z)
                        // Let go in the air, it comes down on whatever is under it (and stays where it is if nothing is).
                        world.rayTraceBlocks(at.clone().add(0.0, .3, 0.0), Vector(0, -1, 0), 24.0, FluidCollisionMode.NEVER, true)
                            ?.hitPosition?.let { at.y = it.y }
                        planted = age
                        world.playSound(at, Sound.BLOCK_WET_GRASS_PLACE, 1.5f, .6f)
                        world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, 2f, .7f)
                    } else {
                        at.add(velocity)
                        velocity.y -= .04
                        world.spawnParticle(Particle.DUST, at, 3, .1, .1, .1, 0.0, deep)
                    }
                    kelp.teleport(at.clone().add(0.0, .6, 0.0))
                    return true
                }
                val since = age - planted
                val left = WhirlpoolRules.GROW + WhirlpoolRules.TURN - since
                // (For bots to know it is there, as a player sees it growing: nothing here reads it back.)
                Flights.warn(player, "crashing_whirlpool", at, WhirlpoolRules.RADIUS, left.coerceAtLeast(0))
                if (since <= WhirlpoolRules.GROW) {
                    // The kelp grows, and the water comes up round it.
                    val grown = since.toDouble() / WhirlpoolRules.GROW
                    val size = (1.2 + 5.0 * grown).toFloat()
                    kelp.interpolationDelay = 0
                    kelp.transformation = Transformation(Vector3f(0f, size / 2 - .5f, 0f), Quaternionf(), Vector3f(size), Quaternionf())
                    draw(at, WhirlpoolRules.RADIUS * grown, since, deep, foam)
                    if (since % 5 == 0) world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 1.5f, (.6 + grown * .6).toFloat())
                    return true
                }
                val turning = since - WhirlpoolRules.GROW
                val caught = session.enemies().filter {
                    it.world == world && WhirlpoolRules.holds(hypot(it.x - at.x, it.z - at.z), it.y - at.y)
                }
                if (turning < WhirlpoolRules.TURN) {
                    val pull = WhirlpoolRules.pull(turning.toDouble() / WhirlpoolRules.TURN)
                    caught.forEach { enemy ->
                        val dx = at.x - enemy.x
                        val dz = at.z - enemy.z
                        val gap = hypot(dx, dz)
                        // Round the middle as well as into it; right at the middle only round.
                        val inward = if (gap > 1.2) pull else 0.0
                        val ux = if (gap > 1e-3) dx / gap else 0.0
                        val uz = if (gap > 1e-3) dz / gap else 0.0
                        enemy.velocity = Vector(ux * inward - uz * .22, enemy.velocity.y.coerceAtMost(.2), uz * inward + ux * .22)
                        enemy.fallDistance = 0f
                    }
                    if (turning % 10 == 0 && turning > 0) caught.forEach { session.hit(it, WhirlpoolRules.GRIND, 0.0, source = power.spec.name, origin = at) }
                    draw(at, WhirlpoolRules.RADIUS, since, deep, foam)
                    if (turning % 8 == 0) {
                        world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_INSIDE, 2.5f, .6f)
                        world.playSound(at, Sound.ENTITY_GENERIC_SWIM, 1.5f, .5f)
                    }
                    return true
                }
                // The crash: everybody in it is thrown out from the middle.
                caught.forEach { session.hit(it, WhirlpoolRules.FLING, WhirlpoolRules.FLING_KNOCKBACK, .9, power.spec.name, at, 0) }
                world.spawnParticle(Particle.EXPLOSION, at.clone().add(0.0, 1.0, 0.0), 6, 3.0, 1.0, 3.0, 0.0)
                world.spawnParticle(Particle.SPLASH, at.clone().add(0.0, 1.0, 0.0), 400, WhirlpoolRules.RADIUS * .4, 1.5, WhirlpoolRules.RADIUS * .4, .1)
                world.spawnParticle(Particle.DUST, at.clone().add(0.0, 1.5, 0.0), 120, WhirlpoolRules.RADIUS * .35, 2.0, WhirlpoolRules.RADIUS * .35, 0.0, foam)
                world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2.5f, .7f)
                world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 3f, .5f)
                world.playSound(at, Sound.ENTITY_DOLPHIN_SPLASH, 2f, .6f)
                return false
            }

            override fun close() {
                SmashVisuals.ids.remove(kelp.uniqueId)
                kelp.remove()
            }
        })
    }

    /** Three arms of water turning round the kelp, out to [radius], and a column of bubbles up the middle. */
    private fun draw(at: Location, radius: Double, age: Int, deep: Particle.DustOptions, foam: Particle.DustOptions) {
        val world = at.world
        for (arm in 0 until 3) {
            var r = 1.0
            while (r <= radius) {
                val angle = age * .22 + arm * 2 * PI / 3 - r * .32
                val point = at.clone().add(cos(angle) * r, .25 + .04 * r, sin(angle) * r)
                world.spawnParticle(Particle.DUST, point, 1, .1, .05, .1, 0.0, if ((r.toInt() + arm) % 3 == 0) foam else deep)
                if (r.toInt() % 2 == 0) world.spawnParticle(Particle.SPLASH, point, 1, .2, .05, .2, 0.0)
                r += .75
            }
        }
        // The rim, so that it is plain how far it reaches.
        for (i in 0 until 24) {
            val angle = i * PI / 12 + age * .08
            world.spawnParticle(Particle.DUST, at.clone().add(cos(angle) * radius, .3, sin(angle) * radius), 1, 0.0, 0.0, 0.0, 0.0, foam)
        }
        world.spawnParticle(Particle.BUBBLE_POP, at.clone().add(0.0, 1.5, 0.0), 8, .4, 1.5, .4, 0.0)
    }
}
