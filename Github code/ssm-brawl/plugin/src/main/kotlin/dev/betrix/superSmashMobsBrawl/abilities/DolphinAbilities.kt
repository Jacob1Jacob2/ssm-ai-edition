package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.extensions.disguise
import dev.betrix.superSmashMobsBrawl.utils.ClassicCombat
import org.bukkit.*
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeModifier
import org.bukkit.entity.Cod
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Salmon
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.util.BoundingBox
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.UUID
import kotlin.math.*
import kotlin.random.Random

/**
 * The Dolphin's numbers, with nothing of the server in them: what its three abilities do, as the
 * kit's card says it ("2-6 damage, more the farther it flew", "3-7 damage"), and the figures the
 * card leaves open. The bots that play the kit go by the same numbers
 * ([dev.betrix.superSmashMobsBrawl.bots.combat.CoralPlay] and the two beside it).
 */
object DolphinRules {
    // -- Coral Crunch
    /**
     * Blocks a tick as it leaves the hand, and how it falls after: as a Creeper's Sulphur Bomb
     * does, which is the game's thrown potion (every tick 0.05 down, then all of its speed times
     * 0.99, then the move). It sank 0.015 a tick before, which was all but a straight line.
     */
    const val CORAL_SPEED = 1.15
    const val CORAL_GRAVITY = 0.05
    const val CORAL_DRAG = 0.99
    /** Ticks it stays in the air before it goes off by itself. */
    const val CORAL_LIFE = 50
    /** How far from where it goes off it pulls from, how long it pulls, and how far its pop then reaches. */
    const val CORAL_PULL = 5.0
    const val CORAL_FUSE = 8
    const val CORAL_POP = 3.5
    /** Blocks flown for all of its damage. */
    const val CORAL_FAR = 20.0

    /** "2-6 damage, more the farther it flew". */
    fun coralDamage(flown: Double, least: Double = 2.0, most: Double = 6.0): Double =
        least + (most - least) * (flown / CORAL_FAR).coerceIn(0.0, 1.0)

    /** What a tick of flying makes of its speed across, and of its speed up. */
    fun coralAcross(speed: Double): Double = speed * CORAL_DRAG
    fun coralUp(speed: Double): Double = (speed - CORAL_GRAVITY) * CORAL_DRAG

    /**
     * How high above where it left the hand a coral is once it has gone [across] blocks, thrown
     * [pitch] degrees above level at [speed]. Null if it does not get that far before it goes off.
     */
    fun coralHeightAt(across: Double, pitch: Double, speed: Double = CORAL_SPEED): Double? {
        val angle = Math.toRadians(pitch)
        var along = cos(angle) * speed
        var rising = sin(angle) * speed
        var gone = 0.0
        var high = 0.0
        repeat(CORAL_LIFE) {
            along = coralAcross(along)
            rising = coralUp(rising)
            if (gone + along >= across) return high + rising * (across - gone) / along
            gone += along
            high += rising
        }
        return null
    }

    /**
     * Degrees above level to throw it at something [across] blocks off and [up] blocks higher: the
     * flatter of the two ways there. Null if it is out of reach.
     */
    fun coralAim(across: Double, up: Double, speed: Double = CORAL_SPEED): Double? {
        if (across < 0.5) return if (up >= 0) 60.0 else -60.0
        // A straight line at it always falls short; every degree more lands higher, up to the
        // steepest throw worth making.
        val straight = Math.toDegrees(atan2(up, across))
        var under = straight
        var pitch = straight
        while (pitch <= 60.0) {
            val high = coralHeightAt(across, pitch, speed)
            if (high != null && high >= up) {
                var over = pitch
                repeat(8) {
                    val middle = (under + over) / 2
                    val there = coralHeightAt(across, middle, speed)
                    if (there != null && there >= up) over = middle else under = middle
                }
                return over
            }
            under = pitch
            pitch += 2.0
        }
        return null
    }

    // -- Rippling Tsunami
    /** Ticks of holding for a full wave, and how long one can be held before it goes by itself. */
    const val WAVE_FULL = 36
    const val WAVE_HELD_MOST = 80
    /**
     * Blocks a tick, and how high it stands. (It ran at 1.1 for 8 to 16 blocks, which was over in
     * well under a second: "it disappears way too quickly". At 0.8 for 16 to 28 it lasts one second
     * to one and three quarters, and its player rides it.)
     */
    const val WAVE_SPEED = 0.8
    const val WAVE_HEIGHT = 2.5
    /** How far ahead of whoever rides it the wave runs. */
    const val WAVE_LEAD = 1.3
    /** The fish a full wave carries (one let go at once), and how far apart they swim. */
    const val WAVE_FISH_MOST = 5
    const val FISH_APART = 0.7
    /** Aimed more than this far up (a quarter is fifteen degrees), it leaves the ground and goes the way it is aimed. */
    const val WAVE_CLIMBS = 0.26

    /** How much of a full wave [ticks] of holding has charged, 0 to 1. */
    fun waveCharge(ticks: Int): Double = (ticks.toDouble() / WAVE_FULL).coerceIn(0.0, 1.0)
    /** How many fish that is: one at first, another for every quarter charged, five when it is full. */
    fun waveFish(charge: Double): Int = 1 + floor(charge.coerceIn(0.0, 1.0) * (WAVE_FISH_MOST - 1) + 1e-9).toInt()
    /** "3-7 damage", by its size: three with one fish, one more for each fish after. */
    fun waveDamage(fish: Int, least: Double = 3.0, most: Double = 7.0): Double =
        least + (most - least) * (fish.coerceIn(1, WAVE_FISH_MOST) - 1) / (WAVE_FISH_MOST - 1)
    /** Half its width: wider with every fish, a little over a block with one and four blocks with five. */
    fun waveHalf(fish: Int): Double = 0.6 + FISH_APART / 2 * (fish.coerceAtLeast(1) - 1)
    /** How far it runs, and carries its player: sixteen blocks let go at once, twenty-eight fully charged. */
    fun waveReach(charge: Double): Double = 16.0 + 12.0 * charge.coerceIn(0.0, 1.0)

    // -- Submerge
    /** Ticks it can stay under (two and a half seconds), and how many pass before a second click counts. */
    const val UNDER_MOST = 50
    const val UNDER_QUIET = 6
    /** The dash it goes under with, for its first ticks, and the glide after: blocks a tick across the ground. */
    const val DASH_TICKS = 4
    const val DASH_SPEED = 0.9
    const val GLIDE_SPEED = 0.5
    /**
     * Coming up: how hard it is thrown up and on, how far round it throws others, and what that does
     * to them. (It is thrown all but straight up: thrown on at 0.4 a tick, the first bot to come up
     * under somebody near an edge went four blocks further and off the map.)
     */
    const val SURFACE_UP = 1.2
    const val SURFACE_ALONG = 0.15
    const val SURFACE_RADIUS = 3.0
    const val SURFACE_DAMAGE = 4.0
    /** "Waterlogged enemies take 50% more knockback", until they land or this many ticks have gone. */
    const val WATERLOGGED = 1.5
    const val WATERLOGGED_MOST = 100
    /** How small its player is while under, so that they see the ground from where a swimmer would. */
    const val SMALL = 0.25
    /** The Smash Crystal's swim, homing in on somebody: how far it can turn in a tick (radians), and what a tick of that costs in fuel. */
    const val HOME_TURN = 0.2
    const val HOME_FUEL = 2

    /** Blocks a tick across the ground, [age] ticks after going under. */
    fun glideSpeed(age: Int): Double = if (age < DASH_TICKS) DASH_SPEED else GLIDE_SPEED
    /** What a tick of falling makes of a speed up or down, as the game does it. */
    fun fall(speed: Double): Double = (speed - 0.08) * 0.98
    /** How high a throw straight up at [speed] carries. */
    fun rise(speed: Double = SURFACE_UP): Double {
        var up = 0.0
        var going = speed
        while (going > 0.0) { up += going; going = fall(going) }
        return up
    }

    // -- "launching enemies up"
    /** How hard a hit of [damage] throws somebody straight up whose kit and health make them [weight] heavy (see [ClassicCombat.knockbackScale]). */
    fun lift(damage: Double, weight: Double): Double =
        (0.45 + 0.35 * log10(damage.coerceAtLeast(2.0)) * 1.5 * weight.coerceAtLeast(0.0)).coerceIn(0.45, 1.3)
}

/**
 * Who is under (a Submerge) and who is waterlogged, for the few places outside the kit that have
 * to know: nobody under can be hit or can hit with a fist, and whoever is waterlogged is knocked
 * half again as far. Every entry has the tick it is good until, so that one nobody took back (a
 * kit torn down in the middle of it) still ends.
 */
object DolphinStates {
    private val under = HashMap<UUID, Int>()
    private val soaked = HashMap<UUID, Int>()

    fun dive(id: UUID, until: Int) { under[id] = until }
    fun surface(id: UUID) { under.remove(id) }
    fun isUnder(id: UUID, now: Int): Boolean {
        val until = under[id] ?: return false
        if (until >= now) return true
        under.remove(id)
        return false
    }

    fun soak(id: UUID, until: Int) { soaked[id] = until }
    /** Dry again, unless they were soaked anew since ([until] is the tick the soaking in question was good to). */
    fun dry(id: UUID, until: Int) { if (soaked[id] == until) soaked.remove(id) }
    fun isSoaked(id: UUID, now: Int): Boolean {
        val until = soaked[id] ?: return false
        if (until >= now) return true
        soaked.remove(id)
        return false
    }
    /** What their knockback taken is multiplied by at this moment. */
    fun knockbackTaken(id: UUID, now: Int): Double = if (isSoaked(id, now)) DolphinRules.WATERLOGGED else 1.0
}

/** What the Dolphin's abilities share: throwing whoever they hit straight up. */
abstract class DolphinAbility(id: String, player: Player) : ClassicKitAbility(id, player) {
    /**
     * A hit that launches up instead of away: [damage] as any hit, then straight up (with [push]
     * added across the ground), harder the more it hurt and the more hurt and the lighter they are,
     * as all knockback is. Returns whether the hit landed.
     */
    protected fun hitUp(target: LivingEntity, damage: Double, origin: Location, push: Vector? = null, source: String = displayName, ding: Boolean = false): Boolean {
        val health = target.health
        // ([ding]: the note a projectile's hit is heard by, for whoever threw it.)
        if (!hit(target, damage, 0.0, origin, hitSound = ding, sourceName = source)) return false
        if (!target.isValid || !targetable(target)) return true
        // (A Skeletal Horse that is braced is moved by nothing.)
        if (target is Player && (kitService.getKitForPlayer(target)?.getAbility("bone_kick") as? BoneKickAbility)?.isBracing == true) return true
        val weight = if (target is Player) ClassicCombat.knockbackScale(kitService.getKitForPlayer(target)?.getKnockbackMultiplier() ?: 1.0,
            health, target.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0) else 1.0
        val up = DolphinRules.lift(damage, weight) * (kitService.getKitForPlayer(player)?.getOutgoingKnockbackMultiplier() ?: 1.0).coerceAtMost(1.6)
        target.velocity = Vector(push?.x ?: 0.0, up, push?.z ?: 0.0)
        target.fallDistance = 0f
        return true
    }

    protected fun water(at: Location, count: Int, spread: Double) {
        at.world.spawnParticle(Particle.SPLASH, at, count, spread, spread, spread, 0.02)
        at.world.spawnParticle(Particle.BUBBLE_POP, at, count / 2 + 1, spread, spread, spread, 0.01)
    }

    /** Lets its player go up a whole block without jumping while something carries them along the ground ([key]: whose doing it is). */
    protected fun steps(key: NamespacedKey, on: Boolean) {
        val step = player.getAttribute(Attribute.STEP_HEIGHT) ?: return
        step.removeModifier(key)
        if (on) step.addTransientModifier(AttributeModifier(key, 0.65, AttributeModifier.Operation.ADD_NUMBER))
    }

    /** The way [who] is facing across the ground (whatever they are looking up or down at). */
    protected fun facing(who: Player = player): Vector {
        val yaw = Math.toRadians(who.location.yaw.toDouble())
        return Vector(-sin(yaw), 0.0, cos(yaw))
    }

    protected companion object {
        val DEEP: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(40, 120, 235), 1.5f)
        val FOAM: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(215, 242, 255), 1.3f)
        val SEA: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(110, 225, 240), 1.1f)
    }
}

/**
 * Coral Crunch: "Launch coral that explodes on blocks, or right-click again to detonate early. It
 * pulls enemies in, then launches them up for 2-6 damage, more the farther it flew."
 *
 * What is thrown is a clump of all five corals (blue tube, pink brain, purple bubble, red fire,
 * yellow horn), turning as it flies, and everything it does where it goes off is in those five
 * colours too.
 */
class CoralCrunchAbility(player: Player) : DolphinAbility("coral_crunch", player) {
    private class Coral(val pieces: List<ItemDisplay>, val position: Location, val velocity: Vector) {
        val thrown = Bukkit.getCurrentTick()
        var flown = 0.0
        var setOff = false
    }

    private companion object {
        /** Ticks after the throw in which a click on the axe is not yet a second click. */
        const val QUIET_TICKS = 5
        /** The five corals: as blocks (the clump that is thrown), as the bits that fly off it, and as colours. */
        val BLOCKS = listOf(Material.TUBE_CORAL_BLOCK, Material.BRAIN_CORAL_BLOCK, Material.BUBBLE_CORAL_BLOCK,
            Material.FIRE_CORAL_BLOCK, Material.HORN_CORAL_BLOCK)
        val BITS = listOf(Material.TUBE_CORAL, Material.BRAIN_CORAL, Material.BUBBLE_CORAL, Material.FIRE_CORAL, Material.HORN_CORAL,
            Material.TUBE_CORAL_FAN, Material.BRAIN_CORAL_FAN, Material.BUBBLE_CORAL_FAN, Material.FIRE_CORAL_FAN, Material.HORN_CORAL_FAN)
        val COLOURS = listOf(Color.fromRGB(50, 90, 215), Color.fromRGB(215, 100, 165), Color.fromRGB(165, 30, 165),
            Color.fromRGB(200, 45, 55), Color.fromRGB(225, 205, 70)).map { Particle.DustOptions(it, 1.4f) }
        /** Where each block of the clump sits round its middle, and how big it is. */
        val CLUMP = listOf(Vector3f(0f, 0f, 0f), Vector3f(.34f, .12f, .1f), Vector3f(-.32f, -.08f, .2f),
            Vector3f(.04f, .32f, -.26f), Vector3f(-.06f, -.3f, -.28f))
        val SIZES = floatArrayOf(1.0f, .8f, .85f, .75f, .8f)
    }

    /** The one a second press sets off. */
    private var flying: Coral? = null

    /** Where this player's coral is and how it is moving, while it is in the air. Only read (by bots, to know when to set it off). */
    fun coralOut(): Location? = flying?.position?.clone()
    fun coralStep(): Vector? = flying?.velocity?.clone()
    /** Blocks a tick it leaves this player's hand at. Only read (by bots, to know how high to throw it). */
    val throwSpeed: Double get() = DolphinRules.CORAL_SPEED * itemBoost

    /**
     * "Right-click again to detonate early": a click on the axe while the coral is in the air sets
     * it off, whatever the recharge says. (Not in its first ticks: a mouse button held a moment too
     * long sends its click again four ticks later, and that is still the click that threw it.)
     */
    override fun onPlayerInteract(event: PlayerInteractEvent) {
        val coral = flying
        if (coral != null && (event.hand == null || event.hand == EquipmentSlot.HAND) && isCorrectActionForUsage(event.action) &&
            isCorrectItemForAbility(event.item ?: player.inventory.itemInMainHand)) {
            consumeClick(event)
            if (Bukkit.getCurrentTick() - coral.thrown >= QUIET_TICKS) coral.setOff = true
            return
        }
        super.onPlayerInteract(event)
    }

    override fun activate() {
        super.activate()
        flying = launch(player.eyeLocation.direction, 1.0)
    }

    /** Three at once in a spread, for the Smash Crystal: each goes off on what it meets. */
    fun reef(multiplier: Double) {
        val look = player.eyeLocation.direction
        for (turn in doubleArrayOf(0.0, -0.22, 0.22)) launch(look.clone().rotateAroundY(turn), multiplier)
    }

    private fun launch(direction: Vector, multiplier: Double): Coral {
        val boost = itemBoost
        val from = player.eyeLocation
        val pieces = BLOCKS.map { block ->
            item(from, block).apply {
                itemDisplayTransform = ItemDisplay.ItemDisplayTransform.FIXED
                brightness = org.bukkit.entity.Display.Brightness(15, 15)
            }
        }
        val coral = Coral(pieces, from.clone(), direction.clone().normalize().multiply(DolphinRules.CORAL_SPEED * boost))
        from.world.playSound(from, Sound.ENTITY_DOLPHIN_ATTACK, 1f, 1.3f)
        from.world.playSound(from, Sound.ENTITY_FISHING_BOBBER_THROW, .8f, .7f)
        loop(finish = { pieces.forEach(::remove); if (flying === coral) flying = null }) { age ->
            if (pieces.any { !it.isValid }) return@loop false
            if (coral.setOff || age >= DolphinRules.CORAL_LIFE) { burst(coral.position.clone(), coral.flown / boost, multiplier); return@loop false }
            // It falls as a Sulphur Bomb does: down, slowed, and then the move.
            coral.velocity.setX(DolphinRules.coralAcross(coral.velocity.x)).setY(DolphinRules.coralUp(coral.velocity.y))
                .setZ(DolphinRules.coralAcross(coral.velocity.z))
            val impact = collision(coral.position, coral.velocity, 0.4)
            if (impact != null) {
                // (Swept up by another Dolphin's wave, it is simply gone.)
                if (!swept) burst(impact.first, (coral.flown + impact.first.distance(coral.position)) / boost, multiplier)
                return@loop false
            }
            coral.position.add(coral.velocity)
            coral.flown += coral.velocity.length()
            // The clump turns as one thing: every block of it is carried round the middle.
            val turn = Quaternionf().rotateXYZ(age * .45f, age * .6f, 0f)
            pieces.forEachIndexed { i, piece ->
                piece.teleport(coral.position)
                piece.interpolationDelay = 0
                piece.transformation = Transformation(turn.transform(Vector3f(CLUMP[i]).mul(boost.toFloat())), Quaternionf(turn),
                    Vector3f((SIZES[i] * boost).toFloat()), Quaternionf())
            }
            val world = coral.position.world
            for (i in 0 until 3) world.spawnParticle(Particle.DUST, coral.position, 1, .14, .14, .14, 0.0, COLOURS[(age + i * 2) % COLOURS.size])
            world.spawnParticle(Particle.BUBBLE_POP, coral.position, 2, .1, .1, .1, 0.0)
            true
        }
        return coral
    }

    /** Broken coral of every colour, [each] bits of each, thrown about [at]. */
    private fun crumbs(at: Location, each: Int, spread: Double, speed: Double) {
        BLOCKS.forEach { at.world.spawnParticle(Particle.BLOCK, at, each, spread, spread, spread, speed, it.createBlockData()) }
    }

    /** Pieces of coral thrown out from where it went off, to fall and be gone in under a second. */
    private fun shards(at: Location, count: Int, reach: Double) {
        class Shard(val display: ItemDisplay, val at: Location, val velocity: Vector, val spin: Float)
        val thrown = (0 until count).map { i ->
            val angle = Random.nextDouble(0.0, 2 * PI)
            val out = Random.nextDouble(.16, .4) * reach / DolphinRules.CORAL_POP
            val display = item(at, BITS[(i + Random.nextInt(2) * 5) % BITS.size]).apply {
                itemDisplayTransform = ItemDisplay.ItemDisplayTransform.FIXED
                brightness = org.bukkit.entity.Display.Brightness(15, 15)
            }
            Shard(display, at.clone(), Vector(cos(angle) * out, Random.nextDouble(.3, .65), sin(angle) * out), Random.nextDouble(.3, .7).toFloat())
        }
        loop(finish = { thrown.forEach { remove(it.display) } }) { age ->
            if (age >= 16) return@loop false
            thrown.forEach { shard ->
                if (!shard.display.isValid) return@forEach
                shard.at.add(shard.velocity)
                shard.velocity.y -= .07
                shard.display.teleport(shard.at)
                shard.display.interpolationDelay = 0
                shard.display.transformation = Transformation(Vector3f(), Quaternionf().rotateXYZ(age * shard.spin, age * .5f, age * shard.spin * .6f),
                    Vector3f(.75f * (1f - age / 22f)), Quaternionf())
            }
            true
        }
    }

    /** Where it goes off: everybody near is drawn to the middle of it, and then thrown up. */
    private fun burst(at: Location, flown: Double, multiplier: Double) {
        val boost = itemBoost
        val damage = DolphinRules.coralDamage(flown, metadata.double("minDamage") ?: 2.0, metadata.double("maxDamage") ?: 6.0) * multiplier
        val pull = DolphinRules.CORAL_PULL * boost
        val pop = DolphinRules.CORAL_POP * boost
        at.world.playSound(at, Sound.BLOCK_CORAL_BLOCK_BREAK, 1.6f, .7f)
        at.world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_INSIDE, 1.2f, 1.4f)
        crumbs(at, 7, .5, .1)
        loop { age ->
            if (age < DolphinRules.CORAL_FUSE) {
                targets(at, pull).forEach { target ->
                    val to = at.toVector().subtract(target.location.toVector().add(Vector(0.0, target.height / 2, 0.0)))
                    val gap = to.length()
                    if (gap > 0.7) target.velocity = to.multiply(min(0.6, gap * 0.3) / gap).also { it.y = it.y.coerceAtLeast(0.05) }
                    target.fallDistance = 0f
                }
                // A ring of coral colours closing on the middle.
                val ring = pull * (1.0 - age.toDouble() / DolphinRules.CORAL_FUSE)
                for (i in 0 until 20) {
                    val angle = i * PI / 10 + age * .5
                    val point = at.clone().add(cos(angle) * ring, .2, sin(angle) * ring)
                    at.world.spawnParticle(Particle.DUST, point, 1, 0.0, 0.0, 0.0, 0.0, COLOURS[i % COLOURS.size])
                    if (i % 2 == 0) at.world.spawnParticle(Particle.SPLASH, point, 1, .1, .1, .1, 0.0)
                }
                true
            } else {
                targets(at, pop + 1.0).filter { it.location.add(0.0, it.height / 2, 0.0).distance(at) <= pop + 0.5 }.forEach { target ->
                    val away = target.location.toVector().subtract(at.toVector()).setY(0.0)
                    val body = target.location.add(0.0, target.height / 2, 0.0)
                    if (hitUp(target, damage, at, if (away.lengthSquared() > 1e-4) away.normalize().multiply(0.15) else null, ding = true))
                        crumbs(body, 5, .3, .08)
                }
                water(at, 40, pop * .35)
                at.world.spawnParticle(Particle.EXPLOSION, at, 1)
                crumbs(at, 12, pop * .3, .15)
                shards(at, 14, pop)
                at.world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.5f)
                at.world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1.4f, .8f)
                false
            }
        }
    }

    override fun teardown() { super.teardown(); flying = null }
}

/**
 * Rippling Tsunami: "Hold block to charge a wave, release to send it forward for 3-7 damage,
 * launching enemies up. It sweeps up enemy projectiles and adds half their damage."
 *
 * The wave is a school of fish on a ripple of sea-green light: one fish let go at once, another
 * for every quarter it is charged, five when it is full. Each fish makes it wider and adds one
 * damage. It takes a second and four fifths to charge all the way.
 *
 * Whoever sends it rides it: they are carried along just behind it for as long as it runs, the way
 * it was sent, which is up as well if it was aimed up. That makes it a way back to the map. Sneaking
 * lets it go on without them (and sneaking as it leaves sends it off alone).
 */
class RipplingTsunamiAbility(player: Player) : DolphinAbility("rippling_tsunami", player) {
    private var charging = false
    /** The waves of this player's that are out (taken back if the kit goes while one is still running). */
    private val out = ArrayList<Sweeps.Wave>()

    /** The fish of this player's waves that are out at this moment. */
    private val swimming = HashSet<UUID>()

    private companion object {
        val STEP_KEY = NamespacedKey("ssm", "wave_step")
    }

    /** The latest wave sent (only that one carries its player), whether it is carrying them now, and which way. */
    private var rideToken = 0
    private var riding = false
    private var rideWay: Vector? = null

    /** Whether its player is being carried by a wave at this moment, and which way. Only read (by bots). */
    val ridingNow get() = riding
    fun rideHeading(): Vector? = rideWay?.clone()
    /**
     * For the next wave only: it leaves without its player, as it does for one who is sneaking as it
     * leaves. (What a bot does in place of the sneak key.)
     */
    var aloneNext = false

    /** Lets the wave go on without its player: what sneaking does. */
    fun hopOff() { if (riding) dismount(true) }

    /**
     * No longer carried. With [brake], most of the speed the wave gave is dropped too: getting off
     * is to be where one got off, not to go on at the wave's speed over whatever comes next.
     */
    private fun dismount(brake: Boolean = false) {
        val way = rideWay
        if (brake && riding && way != null) {
            player.velocity = Vector(way.x * .2, if (player.isOnGround) -0.08 else -0.15, way.z * .2)
            player.fallDistance = 0f
        }
        riding = false
        rideWay = null
        steps(STEP_KEY, false)
    }

    /** Whether a wave is being charged at this moment. Only read. */
    val chargingNow get() = charging

    override fun teardown() {
        super.teardown()
        out.forEach(Sweeps::close)
        out.clear()
        // (The fish themselves went with everything else this ability owns.)
        dev.betrix.superSmashMobsBrawl.smash.SmashVisuals.ids.removeAll(swimming)
        swimming.clear()
        dismount()
        charging = false
    }

    // (The clicks a held button goes on sending are not answered with "you cannot use".)
    override fun canActivate(sendMessage: Boolean) = !charging && super.canActivate(sendMessage)

    // The recharge runs from the moment the wave is let go, and shows as full while it is being charged.
    override fun rechargeProgress(): Double = if (charging) 0.0 else super.rechargeProgress()
    override fun rechargeSecondsLeft(): Double = if (charging) effectiveCooldown else super.rechargeSecondsLeft()

    override fun activate() {
        super.activate()
        charging = true
        var held = 0
        var fish = 0
        loop(finish = { charging = false; bar = 0f }) { age ->
            // (The first ticks belong to the click that began it: its use of the item may not have landed yet.)
            val holding = player.isHandRaised && isCorrectItemForAbility(player.inventory.itemInMainHand)
            if (age < 3 || (holding && age < DolphinRules.WAVE_HELD_MOST)) {
                held = age
                val charge = DolphinRules.waveCharge(age + 1)
                bar = charge.toFloat().coerceAtMost(.999f)
                val feet = player.location
                val gathered = DolphinRules.waveFish(charge)
                if (gathered > fish) {
                    // Another fish has joined: heard, and seen as a ring of light at the feet.
                    fish = gathered
                    feet.world.playSound(feet, Sound.ENTITY_COD_FLOP, 1f, (.7 + .22 * fish).toFloat())
                    feet.world.playSound(feet, Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 1f, (.8 + .2 * fish).toFloat())
                    for (i in 0 until 12) {
                        val angle = i * PI / 6
                        feet.world.spawnParticle(Particle.GLOW, feet.clone().add(cos(angle) * (.5 + .2 * fish), .3, sin(angle) * (.5 + .2 * fish)), 1, 0.0, 0.0, 0.0, 0.0)
                    }
                }
                feet.world.spawnParticle(Particle.SPLASH, feet.clone().add(0.0, .2, 0.0), 6, .5 + charge, .1, .5 + charge, 0.0)
                feet.world.spawnParticle(Particle.GLOW, feet.clone().add(0.0, .4 + charge * .5, 0.0), 2, .5, .3 + charge * .4, .5, 0.0)
                if (age % 4 == 0) feet.world.playSound(feet, Sound.ENTITY_GENERIC_SWIM, .5f, (.7 + charge * .9).toFloat())
                true
            } else {
                setCooldown()
                wave(DolphinRules.waveCharge(held + 1))
                false
            }
        }
    }

    /** The Smash Crystal's wave: a full one, twice as wide, with nothing to charge. */
    fun tidal(multiplier: Double) = wave(1.0, multiplier, 2.0, 1.0, "Tidal Wave")

    /**
     * Sends the wave the way its player is facing. Aimed level or down it runs along the ground,
     * over a step up and down a drop (and through the air where there is no ground under it);
     * aimed up, it leaves the ground and goes where it is aimed. It ends when it has gone its
     * distance or meets a wall.
     */
    fun wave(charge: Double, multiplier: Double = 1.0, wide: Double = 1.0, far: Double = 1.0, source: String = displayName) {
        val boost = itemBoost
        val from = player.location
        val world = from.world
        val look = player.eyeLocation.direction.normalize()
        val flat = facing()
        val climbing = look.y > DolphinRules.WAVE_CLIMBS
        val heading = if (climbing) look else flat
        val side = Vector(-flat.z, 0.0, flat.x)
        // (Straight up from the wave's foot, for one that runs level; leaning back with it, for one that climbs.)
        val over = side.clone().crossProduct(heading).normalize()
        val fish = DolphinRules.waveFish(charge)
        val half = DolphinRules.waveHalf(fish) * wide * boost
        val height = DolphinRules.WAVE_HEIGHT * boost
        val reach = DolphinRules.waveReach(charge) * far * boost
        val damage = DolphinRules.waveDamage(fish, metadata.double("minDamage") ?: 3.0, metadata.double("maxDamage") ?: 7.0) * multiplier
        val step = heading.clone().multiply(DolphinRules.WAVE_SPEED)
        val lead = heading.clone().multiply(DolphinRules.WAVE_LEAD)
        // It starts just ahead of whoever sent it, and they go with it: unless they are sneaking as it leaves.
        val front = Location(world, from.x, (if (climbing) null else settle(from)) ?: from.y, from.z).add(lead)
        val token = ++rideToken
        val alone = player.isSneaking || aloneNext
        aloneNext = false
        if (!alone) {
            riding = true
            rideWay = heading.clone()
            steps(STEP_KEY, true)
        } else dismount()
        fun carried() = riding && rideToken == token
        val school = school(front, heading, (fish * wide).roundToInt())
        val match = game
        val sweep = Sweeps.Wave(player) { other -> other != player && match != null &&
            minigameService.getMinigameForPlayer(other) === match && !match.arePlayersOnSameTeam(player, other) }
        // Every one swept up is heard by whoever sent the wave (and, with the bots' debug on, written down).
        sweep.onTake = { what, whose, worth ->
            player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, .6f, 1.7f)
            if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug) plugin.logger.info(
                "[sweep] ${player.name}'s wave swept up ${whose.name}'s $what (a hit of it does %.1f): %.1f now added to its %.1f".format(worth, sweep.bonus, damage))
        }
        Sweeps.open(sweep)
        out += sweep
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug) plugin.logger.info(
            "[wave] ${player.name}'s $source: $fish fish (${school.size} shown), %.1f wide, %.1f damage, runs %.1f blocks%s".format(
                half * 2, damage, reach, if (climbing) ", aimed up" else ""))
        val struck = HashSet<UUID>()
        var gone = 0.0
        // (For a wave that is carrying its player: where they were a tick ago, and for how many ticks they have not moved.)
        var last: Location? = null
        var stuck = 0
        world.playSound(from, Sound.ITEM_BUCKET_EMPTY_FISH, 1.4f, .8f)
        world.playSound(from, Sound.ENTITY_DOLPHIN_SPLASH, 1.2f, .8f)
        loop(finish = {
            Sweeps.close(sweep); out -= sweep
            // The fish are left where the wave ended, in a last splash.
            school.forEach { one ->
                if (one.isValid) water(one.location.add(0.0, .2, 0.0), 10, .25)
                release(one)
            }
            if (rideToken == token) dismount()
        }) { age ->
            if (gone >= reach) return@loop false
            // (Not in its first ticks: a tap of the sneak key as it leaves is not yet a wish to get off.)
            if (carried() && age >= 3 && player.isSneaking) dismount(true)
            // A wall in its way at head height breaks it; anything lower it runs up and over. One that
            // is carrying its player ends when they can go no further instead: it is wherever they
            // are, and sent up a cliff face it broke on the cliff before it had lifted them at all.
            val chest = front.clone().add(over.clone().multiply(1.4))
            val blocked = if (carried()) {
                val feet = player.location
                val was = last
                stuck = if (age >= 2 && was != null && was.world == feet.world && was.distanceSquared(feet) < 0.01) stuck + 1 else 0
                last = feet
                stuck >= 4
            } else world.rayTraceBlocks(chest, heading, DolphinRules.WAVE_SPEED + .3, FluidCollisionMode.NEVER, true) != null
            if (blocked) {
                water(chest, 50, half * .6)
                world.playSound(front, Sound.ENTITY_GENERIC_SPLASH, 1.2f, .6f)
                return@loop false
            }
            gone += DolphinRules.WAVE_SPEED
            if (carried()) {
                // Its player is pushed along at its speed, and the wave is wherever that has got them to,
                // its lead ahead. Along the ground they stay on it; in the air they go the way it was
                // sent (level, or down if it was aimed down), and settle onto ground that comes up under them.
                val feet = player.location
                val grounded = player.isOnGround
                val under = if (climbing || grounded) null else settle(feet)
                val vy = if (climbing) step.y else if (grounded) -0.08 else if (under != null) -0.3 else min(look.y, 0.0) * DolphinRules.WAVE_SPEED
                player.velocity = Vector(step.x, vy, step.z)
                player.fallDistance = 0f
                front.x = feet.x + lead.x
                front.z = feet.z + lead.z
                front.y = if (climbing) feet.y + lead.y else settle(Location(world, front.x, feet.y, front.z)) ?: feet.y
            } else {
                front.add(step)
                if (!climbing) {
                    val ground = settle(front)
                    // On the ground it stays on it; with none under it, it goes on through the air (down, if it was aimed down).
                    if (ground != null) front.y = ground else front.y += min(look.y, 0.0) * DolphinRules.WAVE_SPEED
                }
            }
            // (For bots to see it coming by, as a player does: nothing here reads it back.)
            Flights.note(player, id, front, step, half)
            val middle = front.clone().add(over.clone().multiply(height / 2))
            fun extent(axis: (Vector) -> Double) = abs(axis(side)) * half + abs(axis(heading)) * .9 + abs(axis(over)) * (height / 2 + .4) + .3
            val box = BoundingBox.of(middle.toVector(), extent { it.x }, extent { it.y }, extent { it.z })
            for (taken in Sweeps.sweep(sweep, world, box)) {
                water(taken, 14, .25)
                world.spawnParticle(Particle.GLOW, taken, 6, .2, .2, .2, 0.0)
                world.playSound(taken, Sound.ENTITY_GENERIC_SPLASH, .7f, 1.7f)
            }
            targets(middle, half + height + 2.0).forEach { target ->
                if (target.uniqueId in struck) return@forEach
                val body = ((target as? Player)?.disguise?.boundingBox ?: target.boundingBox)
                val rel = body.center.subtract(front.toVector())
                if (abs(rel.dot(heading)) > .9 + body.widthX / 2 || abs(rel.dot(side)) > half + body.widthX / 2) return@forEach
                val up = rel.dot(over)
                if (up + body.height / 2 < -.5 || up - body.height / 2 > height) return@forEach
                struck += target.uniqueId
                hitUp(target, damage + sweep.bonus, front.clone().subtract(heading), flat.clone().multiply(.3), source, ding = true)
            }
            swim(school, front, heading, side, over, half, age)
            draw(front, heading, side, over, half, age, !climbing)
            if (age % 3 == 0) world.playSound(front, Sound.ENTITY_FISH_SWIM, 1.2f, (.8 + .05 * (age % 6)).toFloat())
            true
        }
    }

    /** The top of the ground under [at], if there is any within a step up or a short drop of it. */
    private fun settle(at: Location): Double? =
        at.world.rayTraceBlocks(at.clone().add(0.0, 1.2, 0.0), Vector(0, -1, 0), 4.2, FluidCollisionMode.NEVER, true)?.hitPosition?.y

    /**
     * The fish the wave carries, cod and salmon by turns. They are only to be looked at: they do
     * not move by themselves, cannot be hurt, make no sound, and go when the wave does.
     */
    private fun school(at: Location, heading: Vector, count: Int): List<LivingEntity> {
        val start = at.clone().add(0.0, .6, 0.0).setDirection(heading)
        val first = Random.nextInt(2)
        fun still(one: LivingEntity) {
            one.setAI(false)
            one.setGravity(false)
            one.isInvulnerable = true
            one.isSilent = true
            one.isPersistent = false
            one.isCollidable = false
            one.removeWhenFarAway = true
        }
        return (0 until count.coerceAtLeast(1)).map { i ->
            val one: LivingEntity = if ((i + first) % 2 == 0) at.world.spawn(start, Cod::class.java) { still(it) }
                else at.world.spawn(start, Salmon::class.java) { still(it) }
            ownedEntities.add(one)
            // (Not something a swing of a fist finds: see the melee sweep in CombatManager.)
            dev.betrix.superSmashMobsBrawl.smash.SmashVisuals.ids += one.uniqueId
            swimming += one.uniqueId
            one
        }
    }

    /** Sends a fish of the wave's away. */
    private fun release(one: LivingEntity) {
        dev.betrix.superSmashMobsBrawl.smash.SmashVisuals.ids.remove(one.uniqueId)
        swimming -= one.uniqueId
        remove(one)
    }

    /** How far to the side of the wave's middle fish number [i] of [count] swims. */
    private fun across(i: Int, count: Int, half: Double): Double =
        if (count <= 1) 0.0 else (half - .3).coerceAtLeast(.2) * (2.0 * i / (count - 1) - 1.0)

    /** Carries the fish along with the front: abreast, the outer ones a little behind, each bobbing in its own time. */
    private fun swim(school: List<LivingEntity>, front: Location, heading: Vector, side: Vector, over: Vector, half: Double, age: Int) {
        school.forEachIndexed { i, one ->
            if (!one.isValid) return@forEachIndexed
            val across = across(i, school.size, half)
            val back = .6 * (across / half.coerceAtLeast(.1)).pow(2)
            val high = .7 + .3 * sin(age * .9 + i * 1.9)
            val to = front.clone().add(side.clone().multiply(across)).add(over.clone().multiply(high)).subtract(heading.clone().multiply(back))
            one.teleport(to.setDirection(heading))
        }
    }

    /** The ripple the fish ride: an arc of sea-green light across the wave's width, with spray where it touches the ground. */
    private fun draw(front: Location, heading: Vector, side: Vector, over: Vector, half: Double, age: Int, onGround: Boolean) {
        val world = front.world
        var across = -half
        while (across <= half + 1e-6) {
            val back = .6 * (across / half.coerceAtLeast(.1)).pow(2)
            val foot = front.clone().add(side.clone().multiply(across)).subtract(heading.clone().multiply(back))
            val crest = .9 + .25 * sin(age * .9 + across * 2)
            world.spawnParticle(Particle.GLOW, foot.clone().add(over.clone().multiply(.25)), 1, .1, .1, .1, 0.0)
            world.spawnParticle(Particle.GLOW, foot.clone().add(over.clone().multiply(crest)), 1, .12, .2, .12, 0.0)
            world.spawnParticle(Particle.DUST, foot.clone().add(over.clone().multiply(crest * .6)), 1, .1, .2, .1, 0.0, SEA)
            if (onGround) world.spawnParticle(Particle.SPLASH, foot.clone().add(0.0, .1, 0.0), 2, .15, .05, .15, 0.0)
            across += .35
        }
        world.spawnParticle(Particle.BUBBLE_POP, front.clone().add(over.clone().multiply(.8)), 4, half * .6, .4, half * .6, 0.0)
    }

}

/**
 * Submerge, the Dolphin's way about the map and back to it: it dives into the ground and swims
 * along it, the way its player is looking, for up to two and a half seconds. All that anybody sees
 * of it is the water it throws up. Nothing hurts it while it is under, and it can still hit with
 * a fist; its pickaxe shines for as long as it lasts. A second click (or the drop key) brings it up
 * early. Coming up it leaps high, and whoever is near is thrown up too and left waterlogged, which
 * is half again the knockback, until they land.
 *
 * Used in the air it is the same thing with no ground to swim on: it goes on forward, falling, and
 * the leap it comes up with is what gets its player back to the map.
 */
class SubmergeAbility(player: Player) : DolphinAbility("submerge", player) {
    private class Surfacing(val damage: Double, val radius: Double, val source: String, val recharge: Boolean)

    private companion object {
        val SMALL_KEY = NamespacedKey("ssm", "submerge_small")
        val STEP_KEY = NamespacedKey("ssm", "submerge_step")
    }

    private var under = false
    private var askedUp = false
    private var wentUnder = 0
    /** How far its player rose or fell in the last tick (a client moves itself: the server has to watch to know). */
    private var lastY = 0.0
    private var fell = 0.0
    /** What the glint on each tool in the hotbar was before this ability turned it on. */
    private val shine = HashMap<Int, Boolean?>()
    /**
     * The Smash Crystal's swim: under for as long as it is fed (a tick of fuel at a time), with no
     * limit of its own. [fedTick] is the last tick it was fed in, [prey] who it is to turn towards
     * (nobody: it goes where its player looks), [heading] the way it is going.
     */
    private var sustained = false
    private var fedTick = 0
    private var prey: List<Player> = emptyList()
    private var heading: Vector? = null
    /**
     * Its player as they were before going under (a real player is a quarter of the size while
     * under): how wide and tall, the last place that size had room, and for how many ticks now it
     * has had none. Under, they go nowhere they could not have walked. Small as they are, a gap one
     * block high would let them in (under a tree whose leaves hang a block off the ground, as the
     * first player to try the crystal found), where nobody can follow and where they would come
     * up inside the blocks.
     */
    private var wide = 0.6
    private var tall = 1.8
    private var shrunk = false
    private var roomAt: Location? = null
    private var cramped = 0

    /** Whether its player is under at this moment. Only read (by bots, which steer and come up while they are). */
    val submergedNow get() = under
    /** Ticks it has been under. */
    val underFor get() = if (under) Bukkit.getCurrentTick() - wentUnder else 0

    override fun setup() {
        super.setup()
        lastY = player.location.y
        runnables.add(repeatingTask(1) {
            val y = player.location.y
            fell = y - lastY
            lastY = y
        })
        // "Right click or drop while submerged to surface early."
        listeners.add(gg.flyte.twilight.event.event<PlayerDropItemEvent> {
            if (this.player != this@SubmergeAbility.player || !under) return@event
            isCancelled = true
            askUp()
        })
    }

    override fun canActivate(sendMessage: Boolean) = !under && super.canActivate(sendMessage)

    // The recharge runs from the moment it comes up, and shows as full while it is under.
    override fun rechargeProgress(): Double = if (under) 0.0 else super.rechargeProgress()
    override fun rechargeSecondsLeft(): Double = if (under) effectiveCooldown else super.rechargeSecondsLeft()

    /** A click on the pickaxe while under brings it up (not in the first ticks: see Coral Crunch's second click). */
    override fun onPlayerInteract(event: PlayerInteractEvent) {
        if (under && (event.hand == null || event.hand == EquipmentSlot.HAND) && isCorrectActionForUsage(event.action) &&
            holdsAbility(event.item ?: player.inventory.itemInMainHand)) {
            consumeClick(event)
            askUp()
            return
        }
        super.onPlayerInteract(event)
    }

    private fun askUp() {
        if (under && Bukkit.getCurrentTick() - wentUnder >= DolphinRules.UNDER_QUIET) askedUp = true
    }

    override fun activate() {
        super.activate()
        dive(1.0, metadata.double("damage") ?: DolphinRules.SURFACE_DAMAGE, DolphinRules.SURFACE_RADIUS, displayName, true)
    }

    /**
     * The Smash Crystal's swim begins: half again as fast, and coming up it hits harder and further
     * round. It lasts for as long as [breachHold] is called every tick. False if it is under already.
     */
    fun breachStart(): Boolean {
        if (under) return false
        sustained = true
        fedTick = Bukkit.getCurrentTick()
        dive(1.5, 8.0, DolphinRules.SURFACE_RADIUS * 1.5, "Breach", false)
        return true
    }

    /** Another tick of it. With [homeOn], it turns for the nearest of them instead of going where its player looks. */
    fun breachHold(homeOn: List<Player>) {
        fedTick = Bukkit.getCurrentTick()
        prey = homeOn
    }

    /** Let go: it comes up, at once. */
    fun breachEnd() { if (under && sustained) askedUp = true }

    /**
     * The way it goes this tick: where its player is facing, or, homing, as far towards the nearest
     * of its prey as it can turn in a tick.
     */
    private fun steer(): Vector {
        val look = facing()
        val here = player.location
        val nearest = if (!sustained) null else prey.filter { it.isValid && it.world == here.world }
            .minByOrNull { it.location.distanceSquared(here) }
        if (nearest == null) { heading = look; return look }
        val was = heading ?: look
        val to = nearest.location.toVector().subtract(here.toVector()).setY(0.0)
        if (to.lengthSquared() < 0.25) return was
        val want = to.normalize()
        val now = if (was.angle(want) <= DolphinRules.HOME_TURN) want else
            listOf(was.clone().rotateAroundY(DolphinRules.HOME_TURN), was.clone().rotateAroundY(-DolphinRules.HOME_TURN)).maxByOrNull { it.dot(want) }!!
        heading = now
        return now
    }

    /** Whether there is room at [at] for its player at the size they are when not under. */
    private fun room(at: Location): Boolean {
        val half = wide / 2 - 0.01
        return !at.world.hasCollisionsIn(BoundingBox(at.x - half, at.y + 0.01, at.z - half, at.x + half, at.y + tall - 0.01, at.z + half))
    }

    /** Room there, or up to a block higher: it goes up a step as it glides (a carpet, a slab, a whole block). */
    private fun roomOn(at: Location): Boolean = (0..8).any { room(at.clone().add(0.0, it * 0.125, 0.0)) }

    /** The most of [step] that leaves room, this tick and the next: all, half, a quarter or a tenth of it. Null: none. */
    private fun farthest(at: Location, step: Vector): Vector? {
        if (step.lengthSquared() < 1e-6) return null
        for (part in doubleArrayOf(1.0, 0.5, 0.25, 0.1)) {
            val some = step.clone().multiply(part)
            if (roomOn(at.clone().add(some)) && roomOn(at.clone().add(some.clone().multiply(2.0)))) return some
        }
        return null
    }

    /**
     * As much of [wish] (what it would move across the ground this tick) as keeps its player where
     * there is room for them at their own size: all of it, less of it (coming up to what is in the
     * way), one axis of it (sliding along that), or none. A client moves itself and can be a tick
     * ahead of what is known here, so the next two ticks of it are looked at; and from somewhere
     * with no room it is the way back to the last place that had some.
     */
    private fun allowed(at: Location, wish: Vector): Vector {
        if (!shrunk) return wish
        if (!room(at)) {
            if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug && Bukkit.getCurrentTick() - heldSaid >= 5) {
                heldSaid = Bukkit.getCurrentTick()
                plugin.logger.info("[dive] ${player.name} has no room at %.2f %.2f %.2f (in %s, under %s)".format(
                    at.x, at.y, at.z, at.block.type, at.clone().add(0.0, 1.0, 0.0).block.type))
            }
            val back = roomAt?.takeIf { it.world == at.world } ?: return wish
            // (A client that does not take the push is put back there.)
            if (++cramped > 10) { cramped = 0; player.teleport(back.clone().apply { yaw = at.yaw; pitch = at.pitch }); return Vector() }
            val to = back.toVector().subtract(at.toVector()).setY(0.0)
            val gap = to.length()
            return if (gap < 0.05) Vector() else to.multiply(min(gap, max(wish.length(), 0.3)) / gap)
        }
        cramped = 0
        roomAt = at.clone()
        val go = listOfNotNull(farthest(at, wish), farthest(at, Vector(wish.x, 0.0, 0.0)), farthest(at, Vector(0.0, 0.0, wish.z)))
            .maxByOrNull { it.lengthSquared() } ?: Vector()
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug && go.lengthSquared() < wish.lengthSquared() - 1e-6 &&
            Bukkit.getCurrentTick() - heldSaid >= 5) {
            heldSaid = Bukkit.getCurrentTick()
            val ahead = at.clone().add(wish.clone().normalize())
            plugin.logger.info("[dive] ${player.name} held back at %.1f %.1f %.1f: wanted %.2f, goes %.2f (ahead %s, over it %s, over that %s)".format(
                at.x, at.y, at.z, wish.length(), go.length(), ahead.block.type, ahead.clone().add(0.0, 1.0, 0.0).block.type,
                ahead.clone().add(0.0, 2.0, 0.0).block.type))
        }
        return go
    }
    private var heldSaid = 0

    private fun dive(speed: Double, damage: Double, radius: Double, source: String, recharge: Boolean) {
        val boost = itemBoost
        val life = ownerKit
        val coming = Surfacing(damage, radius * boost, source, recharge)
        under = true
        askedUp = false
        wentUnder = Bukkit.getCurrentTick()
        DolphinStates.dive(player.uniqueId, wentUnder + DolphinRules.UNDER_MOST + 5)
        life?.setInvincible(true)
        player.disguise?.setInvisible(true)
        // (Their size as they go under: sneaking counts, anything lower than that does not.)
        wide = player.width
        tall = max(player.height, 1.5)
        roomAt = null
        cramped = 0
        small(true)
        glint(true)
        player.fallDistance = 0f
        // Its own count of how fast it is falling. Going under stops whatever fall it was in (the
        // dash is level, in the air too); after the dash it is a tick of gravity for every tick off
        // the ground. That is what makes it a way back to the map: pressed six blocks under a ledge
        // and falling fast, a bot that kept its speed was fourteen under it when it could come up.
        var falling = 0.0
        val sunk = player.location
        sunk.world.playSound(sunk, Sound.ENTITY_DOLPHIN_SPLASH, 1.2f, 1f)
        sunk.world.playSound(sunk, Sound.AMBIENT_UNDERWATER_ENTER, 1f, 1.2f)
        water(sunk.clone().add(0.0, .4, 0.0), 50, .5)
        loop(finish = { surface(life, null) }) { age ->
            player.fallDistance = 0f
            // (The crystal's swim ends when it is no longer fed; the kit's own, when its time is up.)
            val starved = sustained && Bukkit.getCurrentTick() - fedTick > 2
            if (askedUp || starved || (!sustained && age >= DolphinRules.UNDER_MOST)) {
                surface(life, coming)
                return@loop false
            }
            // Along the ground the way it is looking: this is what steers it.
            val way = steer()
            val pace = DolphinRules.glideSpeed(age) * speed * boost
            val grounded = player.isOnGround
            falling = if (grounded || age < DolphinRules.DASH_TICKS) 0.0 else DolphinRules.fall(falling)
            val at = player.location
            // (Nowhere its player could not go at their own size: see [allowed].)
            val go = allowed(at, Vector(way.x * pace, 0.0, way.z * pace))
            player.velocity = Vector(go.x, if (grounded) -0.08 else falling, go.z)
            player.fallDistance = 0f
            // (For bots to see where it is going, as a player sees the water: nothing here reads it back.)
            Flights.note(player, id, at.clone().add(0.0, .5, 0.0), way.clone().multiply(pace), coming.radius * .6)
            trail(at, age)
            true
        }
    }

    /** All that is seen of it while it is under: the water a dolphin throws up as it swims. */
    private fun trail(at: Location, age: Int) {
        val world = at.world
        world.spawnParticle(Particle.DOLPHIN, at.clone().add(0.0, .2, 0.0), 12, .35, .1, .35, 0.0)
        world.spawnParticle(Particle.BUBBLE_POP, at.clone().add(0.0, .25, 0.0), 4, .3, .12, .3, 0.0)
        world.spawnParticle(Particle.SPLASH, at.clone().add(0.0, .1, 0.0), 6, .3, .05, .3, 0.0)
        if (age % 2 == 0) world.spawnParticle(Particle.DUST, at.clone().add(0.0, .3, 0.0), 2, .3, .1, .3, 0.0, DEEP)
        if (age % 5 == 0) world.playSound(at, Sound.ENTITY_DOLPHIN_SWIM, .9f, 1.2f)
    }

    /**
     * Back in sight, and back to being hit. With [coming] it is a real coming up: the leap, the
     * recharge, and everybody near thrown up and soaked. Without, it is only put right again (its
     * life or its match ended while it was under). Safe to do twice.
     */
    private fun surface(life: dev.betrix.superSmashMobsBrawl.kits.BrawlKit?, coming: Surfacing?) {
        if (!under) return
        under = false
        askedUp = false
        val going = heading
        sustained = false
        prey = emptyList()
        heading = null
        DolphinStates.surface(player.uniqueId)
        life?.setInvincible(false)
        player.disguise?.setInvisible(false)
        // Coming up where there is no room for them at their own size, they are put back where there was.
        if (coming != null && shrunk) {
            val here = player.location
            val back = roomAt
            if (back != null && back.world == here.world && back.distanceSquared(here) < 36.0 && !room(here))
                player.teleport(back.clone().apply { yaw = here.yaw; pitch = here.pitch })
        }
        small(false)
        glint(false)
        coming ?: return
        if (coming.recharge) setCooldown()
        val at = player.location
        val way = going ?: facing()
        player.velocity = Vector(way.x * DolphinRules.SURFACE_ALONG, DolphinRules.SURFACE_UP, way.z * DolphinRules.SURFACE_ALONG)
        player.fallDistance = 0f
        val world = at.world
        world.playSound(at, Sound.ENTITY_DOLPHIN_JUMP, 1.4f, 1f)
        world.playSound(at, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1.2f, 1.1f)
        world.playSound(at, Sound.AMBIENT_UNDERWATER_EXIT, 1f, 1.2f)
        water(at.clone().add(0.0, .6, 0.0), 90, .7)
        for (i in 0 until 24) {
            val angle = i * PI / 12
            val rim = at.clone().add(cos(angle) * coming.radius, .2, sin(angle) * coming.radius)
            world.spawnParticle(Particle.DUST, rim, 1, 0.0, 0.0, 0.0, 0.0, if (i % 2 == 0) DEEP else FOAM)
            world.spawnParticle(Particle.SPLASH, rim, 2, .1, .1, .1, 0.0)
        }
        world.spawnParticle(Particle.DOLPHIN, at.clone().add(0.0, 1.0, 0.0), 40, .4, 1.0, .4, 0.0)
        targets(at, coming.radius + 2.0).forEach { target ->
            val away = target.location.toVector().subtract(at.toVector())
            if (hypot(away.x, away.z) > coming.radius + target.width / 2 || abs(away.y) > coming.radius) return@forEach
            val flatAway = away.setY(0.0)
            if (hitUp(target, coming.damage, at, if (flatAway.lengthSquared() > 1e-4) flatAway.normalize().multiply(0.2) else null, coming.source))
                soak(target)
        }
    }

    /** "Leaving them waterlogged until they land. Waterlogged enemies take 50% more knockback." */
    private fun soak(target: LivingEntity) {
        if (target !is Player || !target.isValid) return
        val until = Bukkit.getCurrentTick() + DolphinRules.WATERLOGGED_MOST
        DolphinStates.soak(target.uniqueId, until)
        loop(finish = { DolphinStates.dry(target.uniqueId, until) }) { age ->
            if (!target.isOnline || !targetable(target) || age >= DolphinRules.WATERLOGGED_MOST) return@loop false
            // (Not in its first ticks: it has only just been thrown, and may not have left the ground yet.)
            if (age >= 6 && target.isOnGround) return@loop false
            val body = target.location.add(0.0, target.height * .6, 0.0)
            body.world.spawnParticle(Particle.FALLING_WATER, body, 3, .3, .4, .3, 0.0)
            if (age % 2 == 0) body.world.spawnParticle(Particle.DUST, body, 1, .3, .4, .3, 0.0, SEA)
            true
        }
    }

    /**
     * Small while it is under, so that its player sees the ground from where a swimmer would, and
     * able to go up a whole block as it glides (a real player only: a bot has no screen, and plans
     * its way as the size it is). Taken back the same way it was put on.
     */
    private fun small(on: Boolean) {
        val scale = player.getAttribute(Attribute.SCALE)
        val step = player.getAttribute(Attribute.STEP_HEIGHT)
        scale?.removeModifier(SMALL_KEY)
        step?.removeModifier(STEP_KEY)
        shrunk = false
        if (!on) return
        val bot = dev.betrix.superSmashMobsBrawl.bots.BotManager.isBot(player)
        if (!bot && scale != null) {
            scale.addTransientModifier(AttributeModifier(SMALL_KEY, DolphinRules.SMALL - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1))
            shrunk = true
        }
        // (A bot is held to where it fits only to try that out: see BotManager.diveCheck.)
        if (bot && dev.betrix.superSmashMobsBrawl.bots.BotManager.diveCheck) shrunk = true
        step?.addTransientModifier(AttributeModifier(STEP_KEY, 0.65, AttributeModifier.Operation.ADD_NUMBER))
    }

    /** The pickaxe shines while it is under, "to know it is active", and is put back exactly as it was after. */
    private fun glint(on: Boolean) {
        // (Wherever the tool is: in Skywars and Survival Games it may be in the backpack, and may be moved while this lasts.)
        if (on) {
            for (slot in 0..35) {
                val item = player.inventory.getItem(slot) ?: continue
                if (!holdsAbility(item)) continue
                val meta = item.itemMeta ?: continue
                shine[slot] = if (meta.hasEnchantmentGlintOverride()) meta.enchantmentGlintOverride else null
                meta.setEnchantmentGlintOverride(true)
                item.itemMeta = meta
                player.inventory.setItem(slot, item)
            }
            return
        }
        if (shine.isEmpty()) return
        val was = shine.values.first()
        for (slot in 0..35) {
            val item: ItemStack = player.inventory.getItem(slot) ?: continue
            if (!holdsAbility(item)) continue
            val meta = item.itemMeta ?: continue
            meta.setEnchantmentGlintOverride(was)
            item.itemMeta = meta
            player.inventory.setItem(slot, item)
        }
        shine.clear()
    }

    override fun teardown() {
        // (Whatever became of the kit, nobody is left small, unseen or unhittable, and the pickaxe is as it was handed out.)
        surface(ownerKit, null)
        small(false)
        glint(false)
        DolphinStates.surface(player.uniqueId)
        super.teardown()
    }
}
