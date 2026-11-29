package dev.betrix.superSmashMobsBrawl.smash

import dev.betrix.superSmashMobsBrawl.abilities.CoralCrunchAbility
import dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
import dev.betrix.superSmashMobsBrawl.abilities.Flights
import dev.betrix.superSmashMobsBrawl.abilities.RipplingTsunamiAbility
import dev.betrix.superSmashMobsBrawl.abilities.SubmergeAbility
import dev.betrix.superSmashMobsBrawl.services.KitService
import dev.betrix.superSmashMobsBrawl.services.ScaledMapDetails
import dev.betrix.superSmashMobsBrawl.services.ScaledMapPlants
import dev.betrix.superSmashMobsBrawl.utils.TerrainDebris
import org.bukkit.Color
import org.bukkit.FluidCollisionMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.block.Block
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.entity.ItemDisplay
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** What the Crashing Whirlpool does when, with nothing of the server in it. */
object WhirlpoolRules {
    /** Ticks the kelp flies at most, grows for, and the whirlpool then turns for before it throws everybody out. */
    const val FLIGHT = 20
    const val GROW = 20
    const val TURN = 80
    /**
     * How far from its middle it reaches across the ground, how high it stands, and how far below
     * its foot it still holds. (It was a flat swirl twelve blocks across; it is a waterspout now,
     * eighteen across and sixteen high.)
     */
    const val RADIUS = 18.0
    const val HEIGHT = 16.0
    const val DEPTH = 8.0
    /** What it takes off whoever is in it every half second, and what the throw at the end does (1 and 8 at first: thirty percent more now). */
    const val GRIND = 1.3
    const val FLING = 10.4
    const val FLING_KNOCKBACK = 3.2
    /** How high it carries whoever it has: they go round it up there until it throws them out. */
    const val CARRY = 9.0
    /**
     * The ground it tears up: every so many ticks, so many blocks round a spot somewhere in its
     * reach. And how many of the blocks it has torn up it shows going round it at once.
     */
    const val TEAR_EVERY = 3
    const val TEAR_BLOCKS = 14
    const val TEAR_REACH = 2.6
    const val CARRIED_MOST = 90
    /** Breach, the yellow crystal: ticks without a press after which a button that comes as repeated presses counts as let go (they come every four or five). */
    const val HELD_GAP = 6

    /** Blocks a tick it draws somebody in by: harder the longer it has turned ([turned]: 0 at first, 1 at the end). */
    fun pull(turned: Double): Double = 0.25 + 0.2 * turned.coerceIn(0.0, 1.0)

    /** How wide the spout is [up] blocks above its foot: narrow at the ground, wide at the top. */
    fun funnel(up: Double): Double = 1.5 + 0.6 * up.coerceIn(0.0, HEIGHT)

    /** Is somebody [across] blocks from its middle over the ground, and [above] its foot (negative: below), in it? */
    fun holds(across: Double, above: Double): Boolean = across <= RADIUS && above >= -DEPTH && above <= HEIGHT
}

/**
 * The Dolphin's four Smash Crystals. The first three are its own abilities, upgraded; the red one
 * is the whirlpool.
 *
 * The yellow one, Breach, is fuel and not uses: its tool is held down, like the Blaze's Super
 * Firefly, and for as long as it is held its player swims under the ground on the fuel the XP bar
 * shows. Sneaking while it is held turns the swim at the nearest enemy, for twice the fuel.
 */
class DolphinSmashes(private val session: SmashSession) {
    private val player get() = session.player
    private fun ability(id: String) = KitService.getKitForPlayer(player)?.getAbility(id)
    private fun swim() = ability("submerge") as? SubmergeAbility

    fun begin(power: SmashPower) {
        if (power.spec.tier == SmashTier.ULTRA) whirlpool(power)
    }

    fun click(power: SmashPower): Boolean = when (power.spec.tier) {
        SmashTier.LIGHT -> (ability("coral_crunch") as? CoralCrunchAbility)?.let { it.reef(1.2); true } == true
        SmashTier.REGULAR -> (ability("rippling_tsunami") as? RipplingTsunamiAbility)?.let { it.tidal(1.2); true } == true
        SmashTier.SUPER -> { breach(power); false }
        SmashTier.ULTRA -> false
    }

    /**
     * The last tick the tool was pressed, and whether its player has leapt out since they last
     * stood on the ground.
     *
     * A held button does not reach the server the same way from every client: from some it is a
     * raised hand for as long as it is held, from others the same press again every four or five
     * ticks. The first player to hold this tool had the second kind, and every repeat was taken for
     * a second press: up in a leap, the next repeat under again in mid-air (which stops the fall),
     * up in another leap. Four seconds of that climbed some forty blocks, and the game threw them
     * out for flying. So a press from a real player while it is under is the button still held,
     * and nobody goes under a second time before they have landed from the leap of the first.
     */
    private var pressed = -100L
    private var leapt = false
    private val bot get() = dev.betrix.superSmashMobsBrawl.bots.BotManager.isBot(player)

    /** Pressed: under it goes. Pressed while it is under by a bot, which has no button to let go of: up it comes. */
    private fun breach(power: SmashPower) {
        val dive = swim() ?: return
        pressed = session.arena.tick
        if (power.active) { if (bot) comeUp(power, dive) }
        else if (!leapt && power.fuel > 0 && dive.breachStart()) power.active = true
    }

    private fun comeUp(power: SmashPower, dive: SubmergeAbility?) {
        dive?.breachEnd()
        power.active = false
        leapt = true
    }

    /** Every tick the tool is held: a tick of fuel, two if it is homing in on somebody. Let go, or out of fuel: up. */
    fun tick(power: SmashPower) {
        if (power.spec.tier != SmashTier.SUPER) return
        if (!power.active) {
            // (Dropped by changing tool, it comes up by itself a moment later: that is a leap as well.)
            if (swim()?.submergedNow == true) leapt = true
            else if (leapt && player.isOnGround) leapt = false
            return
        }
        val dive = swim()
        if (dive == null || !dive.submergedNow) { power.active = false; leapt = true; return }
        val held = session.holding(power) || (!bot && session.arena.tick - pressed <= WhirlpoolRules.HELD_GAP)
        if (!held || !session.consumeFuel(power)) { comeUp(power, dive); return }
        val homing = player.isSneaking
        if (homing) repeat(DolphinRules.HOME_FUEL - 1) { session.consumeFuel(power) }
        dive.breachHold(if (homing) session.enemies() else emptyList())
    }

    fun end(power: SmashPower) {
        if (power.spec.tier == SmashTier.SUPER && power.active) comeUp(power, swim())
    }

    /** A block the whirlpool tore up, going round it: where it is (round the middle, out from it, up from its foot) and how high it is going. */
    private class Carried(val display: BlockDisplay, var angle: Double, var out: Double, var up: Double, val top: Double, val spin: Float)

    /**
     * "Throw a kelp that grows into a huge whirlpool, pulling every enemy toward its center before
     * flinging them all outward."
     *
     * The kelp grows into the middle of a waterspout. It draws everybody in across the ground,
     * lifts whoever reaches it and carries them round, tears up the ground in its reach and carries
     * that round too, and then throws all of it out.
     */
    private fun whirlpool(power: SmashPower) {
        val arena = session.arena
        val world = player.world
        val at = player.eyeLocation.clone()
        val velocity = at.direction.normalize().multiply(1.0)
        val kelp = world.spawn(at, ItemDisplay::class.java) {
            it.setItemStack(ItemStack.of(Material.KELP))
            it.isPersistent = false
            it.teleportDuration = 1; it.interpolationDuration = 2
            it.billboard = Display.Billboard.VERTICAL
            it.brightness = Display.Brightness(15, 15)
            it.transformation = Transformation(Vector3f(), Quaternionf(), Vector3f(1.2f), Quaternionf())
        }
        SmashVisuals.ids += kelp.uniqueId
        arena.track(kelp)
        world.playSound(at, Sound.ENTITY_DOLPHIN_ATTACK, 1.2f, .8f)
        val deep = Particle.DustOptions(Color.fromRGB(35, 110, 230), 2.2f)
        val foam = Particle.DustOptions(Color.fromRGB(215, 242, 255), 1.9f)
        val carried = ArrayList<Carried>()
        arena.effect(object : SmashEffect {
            var age = 0
            /** The tick the kelp came to rest, once it has. */
            var planted = -1

            /** Tears up the ground round a spot somewhere within [reach] of the middle, and takes some of it along. */
            fun tear(reach: Double) {
                val angle = Random.nextDouble(0.0, 2 * PI)
                val out = reach * sqrt(Random.nextDouble())
                val spot = at.clone().add(cos(angle) * out, Random.nextDouble(-1.5, 1.5), sin(angle) * out)
                val r = ceil(WhirlpoolRules.TEAR_REACH).toInt()
                val found = ArrayList<Block>()
                for (x in -r..r) for (y in -r..r) for (z in -r..r) {
                    if (x * x + y * y + z * z > WhirlpoolRules.TEAR_REACH * WhirlpoolRules.TEAR_REACH) continue
                    val block = spot.clone().add(x.toDouble(), y.toDouble(), z.toDouble()).block
                    if (block.isEmpty || block.type in setOf(Material.BEDROCK, Material.BARRIER, Material.COMMAND_BLOCK) || arena.protectsCrystal(block)) continue
                    found += block
                }
                if (found.isEmpty()) return
                ScaledMapPlants.destroy(spot, WhirlpoolRules.TEAR_REACH)
                ScaledMapDetails.destroy(spot, WhirlpoolRules.TEAR_REACH, false)
                found.sortedBy { it.location.add(.5, .5, .5).distanceSquared(spot) }.take(WhirlpoolRules.TEAR_BLOCKS).forEach { block ->
                    val data = block.blockData
                    val from = block.location
                    // (No debris of the arena's own: what is torn up goes round the spout instead.)
                    arena.changeBlock(block, Material.AIR, false)
                    if (carried.size >= WhirlpoolRules.CARRIED_MOST || arena.entities.count { it is BlockDisplay } >= 220) return@forEach
                    val display = world.spawn(from, BlockDisplay::class.java) {
                        it.block = data
                        it.isPersistent = false
                        it.teleportDuration = 2; it.interpolationDuration = 2
                        it.transformation = Transformation(Vector3f(-.35f), Quaternionf(), Vector3f(.7f), Quaternionf())
                    }
                    arena.track(display)
                    carried += Carried(display, atan2(from.z + .5 - at.z, from.x + .5 - at.x), hypot(from.x + .5 - at.x, from.z + .5 - at.z),
                        from.y - at.y, Random.nextDouble(3.0, WhirlpoolRules.HEIGHT - 1.0), Random.nextDouble(.15, .4).toFloat())
                }
                world.playSound(spot, Sound.BLOCK_STONE_BREAK, 1.6f, .6f)
                world.playSound(spot, Sound.ENTITY_GENERIC_SPLASH, .8f, .7f)
            }

            /** What it has torn up goes up and round it: out to the wall of the spout, faster the nearer the middle. */
            fun carry(since: Int) {
                carried.removeIf { !it.display.isValid }
                carried.forEach { block ->
                    block.up = min(block.up + .14, block.top)
                    val wall = WhirlpoolRules.funnel(block.up.coerceAtLeast(0.0)) + .6
                    block.out += (wall - block.out) * .12
                    block.angle += .3 * (4.0 / (block.out + 2.0)).coerceIn(.35, 1.2)
                    block.display.teleport(Location(world, at.x + cos(block.angle) * block.out, at.y + block.up, at.z + sin(block.angle) * block.out))
                    block.display.interpolationDelay = 0
                    block.display.transformation = Transformation(Vector3f(-.35f), Quaternionf().rotateXYZ(since * block.spin, since * .21f, 0f),
                        Vector3f(.7f), Quaternionf())
                }
            }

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
                val grown = (since.toDouble() / WhirlpoolRules.GROW).coerceAtMost(1.0)
                // (For bots to know it is there, as a player sees it growing: nothing here reads it back.)
                Flights.warn(player, "crashing_whirlpool", at, WhirlpoolRules.RADIUS, left.coerceAtLeast(0))
                if (since <= WhirlpoolRules.GROW) {
                    // The kelp grows up the middle, and the water comes up round it.
                    val tall = (1.2 + (WhirlpoolRules.HEIGHT - 1.2) * grown).toFloat()
                    val wide = (1.2 + 4.5 * grown).toFloat()
                    kelp.interpolationDelay = 0
                    kelp.transformation = Transformation(Vector3f(0f, tall / 2 - .5f, 0f), Quaternionf(), Vector3f(wide, tall, wide), Quaternionf())
                }
                if (left > 0 && since % WhirlpoolRules.TEAR_EVERY == 0) tear(WhirlpoolRules.RADIUS * (.35 + .65 * grown))
                carry(since)
                draw(at, grown, since, deep, foam)
                if (since % 8 == 0) {
                    world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_INSIDE, 3f, .6f)
                    world.playSound(at, Sound.ENTITY_GENERIC_SWIM, 1.8f, .5f)
                    world.playSound(at, Sound.ENTITY_BREEZE_WHIRL, 2.5f, (.5 + .3 * grown).toFloat())
                }
                if (since <= WhirlpoolRules.GROW) return true
                val turning = since - WhirlpoolRules.GROW
                val caught = session.enemies().filter {
                    it.world == world && WhirlpoolRules.holds(hypot(it.x - at.x, it.z - at.z), it.y - at.y)
                }
                if (turning < WhirlpoolRules.TURN) {
                    val turned = turning.toDouble() / WhirlpoolRules.TURN
                    val pull = WhirlpoolRules.pull(turned)
                    caught.forEach { enemy ->
                        val dx = at.x - enemy.x
                        val dz = at.z - enemy.z
                        val gap = hypot(dx, dz)
                        val above = enemy.y - at.y
                        // In to the wall of the spout (and out to it, from inside), round it, and up it.
                        val wall = WhirlpoolRules.funnel(above.coerceAtLeast(0.0))
                        val inward = if (gap > wall + .5) pull else if (gap < wall - .5) -.12 else 0.0
                        val round = .22 + .25 * turned
                        val ux = if (gap > 1e-3) dx / gap else 0.0
                        val uz = if (gap > 1e-3) dz / gap else 0.0
                        val lift = if (gap <= wall + 2.5) (if (above < WhirlpoolRules.CARRY) .3 else .04) else enemy.velocity.y.coerceAtMost(.2)
                        enemy.velocity = Vector(ux * inward - uz * round, lift, uz * inward + ux * round)
                        enemy.fallDistance = 0f
                    }
                    if (turning % 10 == 0 && turning > 0) caught.forEach { session.hit(it, WhirlpoolRules.GRIND, 0.0, source = power.spec.name, origin = at) }
                    return true
                }
                // The crash: everybody in it is thrown out from the middle, and so is everything it was carrying.
                caught.forEach { session.hit(it, WhirlpoolRules.FLING, WhirlpoolRules.FLING_KNOCKBACK, .9, power.spec.name, at, 0) }
                carried.forEach { block ->
                    if (!block.display.isValid) return@forEach
                    val from = block.display.location
                    val data = block.display.block
                    block.display.remove()
                    TerrainDebris.toss(arena, from, data, Vector(cos(block.angle) * Random.nextDouble(.45, .9), Random.nextDouble(.25, .6), sin(block.angle) * Random.nextDouble(.45, .9)))
                }
                carried.clear()
                val middle = at.clone().add(0.0, WhirlpoolRules.HEIGHT / 3, 0.0)
                world.spawnParticle(Particle.EXPLOSION, middle, 10, 3.5, 3.0, 3.5, 0.0)
                world.spawnParticle(Particle.SPLASH, middle, 600, WhirlpoolRules.RADIUS * .4, 3.0, WhirlpoolRules.RADIUS * .4, .1)
                world.spawnParticle(Particle.DUST, middle, 160, WhirlpoolRules.RADIUS * .35, 3.5, WhirlpoolRules.RADIUS * .35, 0.0, foam)
                world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 3f, .7f)
                world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 3f, .5f)
                world.playSound(at, Sound.ENTITY_DOLPHIN_SPLASH, 2.5f, .6f)
                return false
            }

            override fun close() {
                SmashVisuals.ids.remove(kelp.uniqueId)
                kelp.remove()
                carried.forEach { it.display.remove() }
                carried.clear()
            }
        })
    }

    /**
     * The spout: rings of water turning up its height, narrow at the foot and wide at the top; the
     * three arms of water it draws in across the ground; and a rim, so that it is plain how far it reaches.
     */
    private fun draw(at: Location, grown: Double, age: Int, deep: Particle.DustOptions, foam: Particle.DustOptions) {
        val world = at.world
        val tall = WhirlpoolRules.HEIGHT * grown
        var up = 0.0
        while (up <= tall) {
            val wall = WhirlpoolRules.funnel(up) * (.4 + .6 * grown)
            for (k in 0 until 5) {
                val angle = age * .32 + up * .45 + k * 2 * PI / 5
                val point = at.clone().add(cos(angle) * wall, up + .3, sin(angle) * wall)
                world.spawnParticle(Particle.DUST, point, 1, .15, .15, .15, 0.0, if ((k + up.toInt()) % 3 == 0) foam else deep)
                if (k % 2 == 0) world.spawnParticle(Particle.SPLASH, point, 1, .25, .25, .25, 0.0)
            }
            up += 1.0
        }
        val reach = WhirlpoolRules.RADIUS * grown
        for (arm in 0 until 3) {
            var r = 2.0
            while (r <= reach) {
                val angle = age * .22 + arm * 2 * PI / 3 - r * .32
                val point = at.clone().add(cos(angle) * r, .25 + .03 * r, sin(angle) * r)
                world.spawnParticle(Particle.DUST, point, 1, .1, .05, .1, 0.0, if ((r.toInt() + arm) % 3 == 0) foam else deep)
                if (r.toInt() % 2 == 0) world.spawnParticle(Particle.SPLASH, point, 1, .2, .05, .2, 0.0)
                r += .9
            }
        }
        for (i in 0 until 32) {
            val angle = i * PI / 16 + age * .08
            world.spawnParticle(Particle.DUST, at.clone().add(cos(angle) * reach, .3, sin(angle) * reach), 1, 0.0, 0.0, 0.0, 0.0, foam)
        }
        // Spray off the top of it, and bubbles up the middle.
        val top = WhirlpoolRules.funnel(tall) * (.4 + .6 * grown)
        world.spawnParticle(Particle.FALLING_WATER, at.clone().add(0.0, tall, 0.0), 10, top * .7, .4, top * .7, 0.0)
        world.spawnParticle(Particle.BUBBLE_POP, at.clone().add(0.0, tall * .5, 0.0), 10, .6, tall * .3, .6, 0.0)
    }
}
