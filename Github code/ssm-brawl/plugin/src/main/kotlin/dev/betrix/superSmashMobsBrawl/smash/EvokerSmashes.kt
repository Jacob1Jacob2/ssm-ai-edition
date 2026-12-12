package dev.betrix.superSmashMobsBrawl.smash

import dev.betrix.superSmashMobsBrawl.abilities.FangStepAbility
import dev.betrix.superSmashMobsBrawl.abilities.Flights
import dev.betrix.superSmashMobsBrawl.services.KitService
import org.bukkit.Color
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Display
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.entity.Vex
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.atan2
import kotlin.math.hypot

/** What the Totem of Dying does when, with nothing of the server in it. */
object TotemOfDyingRules {
    /** Ticks the totem flies at most, and how near the enemy it is going for it stops to hover. */
    const val FLIGHT = 25
    const val SPEED = 1.0
    const val STOPS = 6.0
    /** How far it can turn toward that enemy in a tick (of a block a tick), and how high it hovers over the ground under it. */
    const val TURN = 0.25
    const val HOVER = 3.0
    /** Ticks it fires vexes for, and every how many ticks one leaves it; how many can be out at once. */
    const val FIRING = 120
    const val EVERY = 3
    const val MOST = 20
    /** A vex: blocks a tick, how sharply it turns, ticks it lasts, how near counts as touching. */
    const val VEX_SPEED = 0.8
    const val VEX_TURN = 0.3
    const val VEX_LIFE = 50
    const val VEX_TOUCH = 0.4
    const val DAMAGE = 2.0
    /** How big it is. */
    const val SIZE = 3.5f

    /** "They knock back harder the lower your target's health": from 0.6 at full health to 3.0 at none. */
    fun knockback(health: Double, max: Double): Double = 0.6 + 2.4 * (1.0 - (health / max.coerceAtLeast(1.0)).coerceIn(0.0, 1.0))

    /** The way something going along [velocity] goes after turning toward [toward] by [turn], at [speed]. */
    fun steer(velocity: Vector, toward: Vector, speed: Double, turn: Double): Vector {
        val wish = toward.clone().let { if (it.lengthSquared() < 1e-9) velocity.clone() else it.normalize() }
        val now = velocity.clone().let { if (it.lengthSquared() < 1e-9) wish.clone() else it.normalize() }
        val turned = now.multiply(1.0 - turn).add(wish.multiply(turn))
        return if (turned.lengthSquared() < 1e-9) wish.multiply(speed) else turned.normalize().multiply(speed)
    }
}

/**
 * The Evoker's four Smash Crystals (the user, 2026-12-11):
 * - blue, Swift Vex: "Turns the XP bar blue and makes the vex travel faster and use less fuel until
 *   you die" (the Vex Servant reads it: 50% faster, half the fuel);
 * - green, Fang Rush: "Turns the fang step into teleport 20 blocks further leaving fangs that are
 *   larger and deal more damage with no cooldown lasts 12 times";
 * - yellow, Undying Charge: the XP bar yellow, a totem fills the whole health bar, and the bar
 *   readies the next one in 45 seconds (a minute at first; the Totem of Undying passive reads it);
 * - red, Totem of Dying: "Throw a giant totem that fires a stream of vexes at the nearest enemy.
 *   They knock back harder the lower your target's health." (thrown homing, by the user's word).
 */
class EvokerSmashes(private val session: SmashSession) {
    private val player get() = session.player
    private fun ability(id: String) = KitService.getKitForPlayer(player)?.getAbility(id)

    fun begin(power: SmashPower) {
        if (power.spec.tier == SmashTier.ULTRA) totem(power)
    }

    fun click(power: SmashPower): Boolean = when (power.spec.tier) {
        SmashTier.REGULAR -> (ability("fang_step") as? FangStepAbility)?.let { it.rush(); true } == true
        else -> false
    }

    fun tick(power: SmashPower) {}

    fun end(power: SmashPower) {}

    private class Servant(val vex: Vex, val at: Location, var velocity: Vector, var target: Player?, var age: Int = 0)

    /** The Totem of Dying: thrown, it homes in on the nearest enemy, hovers, and lets out a stream of vexes at them. */
    private fun totem(power: SmashPower) {
        val arena = session.arena
        val world = player.world
        val at = player.eyeLocation.clone()
        var velocity = at.direction.normalize().multiply(TotemOfDyingRules.SPEED)
        val totem = world.spawn(at, ItemDisplay::class.java) {
            it.setItemStack(ItemStack.of(Material.TOTEM_OF_UNDYING))
            it.isPersistent = false
            it.teleportDuration = 1; it.interpolationDuration = 2
            it.billboard = Display.Billboard.VERTICAL
            it.brightness = Display.Brightness(15, 15)
            it.transformation = Transformation(Vector3f(), Quaternionf(), Vector3f(TotemOfDyingRules.SIZE), Quaternionf())
        }
        SmashVisuals.ids += totem.uniqueId
        arena.track(totem)
        world.playSound(at, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 2f, .7f)
        world.playSound(at, Sound.ITEM_TOTEM_USE, .8f, .6f)
        val gold = Particle.DustOptions(Color.fromRGB(235, 200, 60), 1.6f)
        val green = Particle.DustOptions(Color.fromRGB(80, 200, 90), 1.4f)
        val servants = ArrayList<Servant>()
        fun nearest(from: Location): Player? = session.enemies().filter { it.world == world }.minByOrNull { it.location.distanceSquared(from) }
        arena.effect(object : SmashEffect {
            var age = 0
            /** The tick it stopped flying, once it has. */
            var hovering = -1

            override fun step(): Boolean {
                // (Over with its player's life, and with the match: one of its hits may be what ends that.)
                if (!session.alive || !totem.isValid || arena.worldOrNull != world) return false
                age++
                if (hovering < 0) {
                    val target = nearest(at)
                    if (target != null) velocity = TotemOfDyingRules.steer(velocity,
                        target.location.add(0.0, TotemOfDyingRules.HOVER, 0.0).toVector().subtract(at.toVector()), TotemOfDyingRules.SPEED, TotemOfDyingRules.TURN)
                    val wall = world.rayTraceBlocks(at, velocity, velocity.length(), FluidCollisionMode.NEVER, true)
                    val near = target != null && target.location.distance(at) <= TotemOfDyingRules.STOPS
                    if (wall != null || near || age >= TotemOfDyingRules.FLIGHT) {
                        if (wall != null) at.set(wall.hitPosition.x, wall.hitPosition.y, wall.hitPosition.z).subtract(velocity.clone().normalize().multiply(0.8))
                        // It settles a little over whatever is under it (and stays where it is over nothing).
                        world.rayTraceBlocks(at, Vector(0, -1, 0), 8.0, FluidCollisionMode.NEVER, true)?.hitPosition?.let { at.y = maxOf(at.y, it.y + TotemOfDyingRules.HOVER) }
                        hovering = age
                        world.playSound(at, Sound.ENTITY_EVOKER_CAST_SPELL, 2f, .6f)
                        world.playSound(at, Sound.BLOCK_BEACON_ACTIVATE, 1.2f, .7f)
                    } else at.add(velocity)
                    totem.teleport(at)
                    world.spawnParticle(Particle.DUST, at, 4, .4, .6, .4, 0.0, gold)
                    world.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 3, .3, .5, .3, .1)
                    return true
                }
                val since = age - hovering
                // (For bots to see where it is, as a player sees it: nothing here reads it back.)
                Flights.warn(player, "totem_of_dying", at, 8.0, (TotemOfDyingRules.FIRING - since).coerceAtLeast(0))
                totem.interpolationDelay = 0
                totem.transformation = Transformation(Vector3f(), Quaternionf().rotateY(since * .12f),
                    Vector3f(TotemOfDyingRules.SIZE + .15f * kotlin.math.sin(since * .3).toFloat()), Quaternionf())
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 4, .6, 1.0, .6, .15)
                world.spawnParticle(Particle.DUST, at.clone().add(0.0, -1.2, 0.0), 3, .6, .2, .6, 0.0, green)
                if (since < TotemOfDyingRules.FIRING && since % TotemOfDyingRules.EVERY == 0 && servants.size < TotemOfDyingRules.MOST) {
                    val target = nearest(at)
                    if (target != null) {
                        val from = at.clone().add(0.0, .5, 0.0)
                        val out = target.location.add(0.0, 1.0, 0.0).toVector().subtract(from.toVector())
                        val vex = world.spawn(from, Vex::class.java) {
                            it.setAI(false); it.setGravity(false); it.isInvulnerable = true; it.isSilent = true
                            it.isPersistent = false; it.isCollidable = false; it.setLimitedLifetime(false); it.isCharging = true
                        }
                        SmashVisuals.ids += vex.uniqueId
                        arena.track(vex)
                        servants += Servant(vex, from, TotemOfDyingRules.steer(Vector(0.0, .4, 0.0), out, TotemOfDyingRules.VEX_SPEED, .5), target)
                        if (since % (TotemOfDyingRules.EVERY * 3) == 0) world.playSound(from, Sound.ENTITY_VEX_CHARGE, 1.2f, 1.1f)
                    }
                }
                fly(servants, world, power)
                // (Done firing, it lasts until the last vex it let out is spent.)
                return since < TotemOfDyingRules.FIRING || (servants.isNotEmpty() && since < TotemOfDyingRules.FIRING + TotemOfDyingRules.VEX_LIFE)
            }

            override fun close() {
                // It shatters, and whatever it let out goes with it.
                if (totem.isValid) {
                    world.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 80, 1.0, 1.5, 1.0, .4)
                    world.spawnParticle(Particle.ITEM, at, 30, .5, .8, .5, .15, ItemStack.of(Material.TOTEM_OF_UNDYING))
                    world.playSound(at, Sound.ITEM_TOTEM_USE, 1.5f, .8f)
                }
                SmashVisuals.ids.remove(totem.uniqueId)
                totem.remove()
                servants.forEach { poof(it) }
                servants.clear()
            }
        })
    }

    private fun poof(servant: Servant) {
        SmashVisuals.ids.remove(servant.vex.uniqueId)
        if (servant.vex.isValid) servant.vex.world.spawnParticle(Particle.POOF, servant.at, 4, .15, .15, .15, .02)
        servant.vex.remove()
    }

    /** Every vex out goes a tick further at its enemy, and is spent on touching them or at the end of its life. */
    private fun fly(servants: MutableList<Servant>, world: org.bukkit.World, power: SmashPower) {
        val enemies = session.enemies().filter { it.world == world }
        servants.toList().forEach { servant ->
            servant.age++
            val target = servant.target?.takeIf { it in enemies } ?: enemies.minByOrNull { it.location.distanceSquared(servant.at) }
            servant.target = target
            if (!servant.vex.isValid || servant.age > TotemOfDyingRules.VEX_LIFE || target == null) { poof(servant); servants.remove(servant); return@forEach }
            val body = target.location.add(0.0, target.height / 2, 0.0)
            servant.velocity = TotemOfDyingRules.steer(servant.velocity, body.toVector().subtract(servant.at.toVector()), TotemOfDyingRules.VEX_SPEED, TotemOfDyingRules.VEX_TURN)
            val from = servant.at.toVector()
            servant.at.add(servant.velocity)
            val box = target.boundingBox.clone().expand(TotemOfDyingRules.VEX_TOUCH)
            val way = servant.velocity.clone()
            // (One that touches them too soon after the last, as the session counts hits, goes round and comes again.)
            if (box.contains(servant.at.toVector()) || box.rayTrace(from, way.clone().normalize(), way.length()) != null) {
                val max = target.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
                if (session.hit(target, TotemOfDyingRules.DAMAGE, TotemOfDyingRules.knockback(target.health, max), source = power.spec.name,
                        origin = from.toLocation(world).subtract(way.clone().normalize()))) {
                    world.spawnParticle(Particle.CRIT, body, 8, .3, .3, .3, .2)
                    world.playSound(body, Sound.ENTITY_VEX_HURT, 1f, 1f)
                    if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug)
                        org.bukkit.Bukkit.getLogger().info("[totemofdying] ${player.name}'s vex hit ${target.name} at %.1f health, knockback %.2f".format(target.health, TotemOfDyingRules.knockback(target.health, max)))
                    poof(servant); servants.remove(servant)
                    return@forEach
                }
            }
            val yaw = Math.toDegrees(atan2(-way.x, way.z)).toFloat()
            val pitch = Math.toDegrees(-atan2(way.y, hypot(way.x, way.z))).toFloat()
            servant.vex.teleport(Location(world, servant.at.x, servant.at.y, servant.at.z, yaw, pitch))
        }
    }
}
