package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.extensions.disguise
import dev.betrix.superSmashMobsBrawl.minigames.MinigameState
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import dev.betrix.superSmashMobsBrawl.smash.SmashVisuals
import dev.betrix.superSmashMobsBrawl.utils.ClassicCombat
import gg.flyte.twilight.event.event
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.FluidCollisionMode
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Display
import org.bukkit.entity.EvokerFangs
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Spellcaster
import org.bukkit.entity.Vex
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.util.BoundingBox
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The Evoker's numbers, with nothing of the server in them: what the kit's card says ("direct hits
 * deal 7 damage", "a 3 block radius", "Teleport 11 blocks forward", "5 damage and 120% knockback",
 * "survived at 2 health with 4 absorption") and the figures the card leaves open. The bots that play
 * the kit go by the same numbers.
 */
object EvokerRules {
    // -- Cursed Tome
    /** Blocks a tick the book flies at (straight: a book of curses does not fall), and the ticks it flies before it is spent. */
    const val TOME_SPEED = 1.3
    const val TOME_LIFE = 36
    /** How near its line a body has to be to be hit. */
    const val TOME_RADIUS = 0.45
    /** "Direct hits deal 7 damage." */
    const val TOME_DAMAGE = 7.0
    /** Ticks after the throw in which a click on the axe is not yet a second click (a button held a moment too long clicks again). */
    const val TOME_QUIET = 5
    /** "Right-click again to pause it, then it bursts in a 3 block radius": ticks it hangs first, how far it reaches, what it does. */
    const val TOME_FUSE = 10
    const val TOME_BURST = 3.0
    const val TOME_BURST_DAMAGE = 5.0
    /** "...and slow them": Slowness II, two and a half seconds. */
    const val SLOW_TICKS = 50
    const val SLOW_LEVEL = 1

    // -- Fang Step
    /** "Teleport 11 blocks forward", gone in quarter blocks so that the body is never put inside a block. */
    const val STEP_DISTANCE = 11.0
    const val STEP_PIECE = 0.25
    /** Fangs a block and a quarter apart along the way, each a tick after the one before (as an Evoker's line of fangs is). */
    const val FANG_APART = 1.25
    const val FANG_DAMAGE = 5.0
    /** Ticks after a fang's warm-up that it bites: the jaws come up, and close seven ticks later, as the game's own do. */
    const val FANG_BITE = 7
    /** How far a fang reaches out to either side of where it stands. */
    const val FANG_HALF = 0.45
    /** The green Smash Crystal, Fang Rush: "teleport 20 blocks ... fangs that are larger and deal more damage". */
    const val RUSH_DISTANCE = 20.0
    const val RUSH_DAMAGE = 7.0
    const val RUSH_HALF = 0.9
    /** (Larger: a row of three fangs abreast, this far apart, where the plain step has one.) */
    const val RUSH_SIDE = 1.1

    /** How many fangs a step of [travelled] blocks leaves: one where it began, one every [FANG_APART] after. */
    fun fangCount(travelled: Double): Int = floor(travelled.coerceAtLeast(0.0) / FANG_APART + 1e-9).toInt() + 1
    /** How far along the way fang [index] stands, and the tick (of the step) at which it bites. */
    fun fangAt(index: Int): Double = index * FANG_APART
    fun biteAge(index: Int): Int = index + FANG_BITE

    /**
     * The places a body goes through on a step of [distance] blocks from [from] along [look], first
     * place and last included, a quarter block at a time. A piece that would put the body in a block
     * ([blocked]) is taken level instead (looking into the floor, it slides along the floor; up into
     * a ceiling, along the ceiling), or up one block if that is free (a step); failing all three, the
     * step ends there. So it never goes through a wall, and never ends inside one.
     */
    fun stepPath(from: Vector, look: Vector, distance: Double, blocked: (Vector) -> Boolean): List<Vector> {
        val way = look.clone().normalize()
        // (Level at full length: a step looked down at the floor goes its whole distance along it, not
        // the little of each piece that is forward. Looking straight down, there is no level way.)
        val level = Vector(way.x, 0.0, way.z).let { if (it.lengthSquared() > 1e-6) it.normalize() else it }
        val path = arrayListOf(from.clone())
        var at = from.clone()
        var gone = 0.0
        while (gone < distance - 1e-9) {
            val piece = min(STEP_PIECE, distance - gone)
            val straight = at.clone().add(way.clone().multiply(piece))
            val along = at.clone().add(level.clone().multiply(piece))
            val up = at.clone().add(Vector(0.0, 1.0, 0.0))
            val stepped = up.clone().add(level.clone().multiply(piece))
            val next = when {
                !blocked(straight) -> straight
                level.lengthSquared() > 1e-6 && !blocked(along) -> along
                level.lengthSquared() > 1e-6 && !blocked(up) && !blocked(stepped) -> stepped
                else -> null
            } ?: break
            at = next
            gone += piece
            path += at.clone()
        }
        return path
    }

    /** How long a path is, along it. */
    fun along(path: List<Vector>): Double = path.zipWithNext { a, b -> a.distance(b) }.sum()

    /** The place [distance] blocks along [path] (its end, past that). */
    fun pointAlong(path: List<Vector>, distance: Double): Vector {
        var left = distance
        for ((a, b) in path.zipWithNext()) {
            val piece = a.distance(b)
            if (left <= piece) return if (piece < 1e-9) a.clone() else a.clone().add(b.clone().subtract(a).multiply(left / piece))
            left -= piece
        }
        return path.last().clone()
    }

    // -- Vex Servant
    /** Blocks a tick it flies while guided, and how far ahead along its player's look it is guided to. */
    const val VEX_SPEED = 0.55
    const val VEX_REACH = 32.0
    /** "It deals 5 damage and 120% knockback on touch": once a second to the same body. */
    const val VEX_DAMAGE = 5.0
    const val VEX_KNOCKBACK = 1.2
    const val VEX_HIT_EVERY = 20
    /** How far round its own small body it touches. */
    const val VEX_TOUCH = 0.35
    /** The XP bar is its fuel: a full bar is five seconds of guiding, and it fills again in eight while it is not guided. */
    const val VEX_DRAIN = 0.01
    const val VEX_REFILL = 1.0 / 160
    /** Fuel it takes to set off (one that ran dry waits for a little). */
    const val VEX_START = 0.1
    /** Ticks without a press after which a button that arrives as repeated presses counts as let go (they come every four or five). */
    const val VEX_HELD_GAP = 6
    /**
     * Ticks it is not guided after which it is gone, to be sent out again (the user, 2026-12-11:
     * "when you dont use the control the vex for 3 seconds, it despawns and then you can summon it
     * again").
     */
    const val VEX_IDLE = 60
    /** The blue Smash Crystal, Swift Vex: "makes the vex travel faster and use less fuel". */
    const val SWIFT_SPEED = 1.5
    const val SWIFT_DRAIN = 0.5

    fun vexSpeed(swift: Boolean): Double = VEX_SPEED * if (swift) SWIFT_SPEED else 1.0
    fun vexDrain(swift: Boolean): Double = VEX_DRAIN * if (swift) SWIFT_DRAIN else 1.0

    /** Where something at [at] going for [to] at [speed] blocks a tick is a tick later: there, once it is that close. */
    fun vexStep(at: Vector, to: Vector, speed: Double): Vector {
        val way = to.clone().subtract(at)
        val gap = way.length()
        return if (gap <= speed || gap < 1e-9) to.clone() else at.clone().add(way.multiply(speed / gap))
    }

    // -- Totem of Undying
    /** "A lethal hit is survived at 2 health with 4 absorption." */
    const val TOTEM_HEALTH = 2.0
    const val TOTEM_ABSORPTION = 4.0
    /** The yellow Smash Crystal, Undying Charge: the XP bar fills in 45 seconds (the user's word, 2026-12-11; it was a minute), and a full bar is a totem. */
    const val TOTEM_CHARGE_TICKS = 900

    /** "Reach full health to ready a totem." */
    fun totemReadies(health: Double, max: Double): Boolean = health >= max - 1e-6
}

/** What the Evoker's abilities share: a hit that throws its victim up, a cast seen on the Evoker, and its colours. */
abstract class EvokerAbility(id: String, player: Player) : ClassicKitAbility(id, player) {
    /**
     * A hit that launches up: [damage] as any hit, then straight up, harder the more it hurt and the
     * more hurt and the lighter they are (as the Dolphin's hits that launch up are). With [slow], a
     * Slowness as well. Returns whether the hit landed.
     */
    protected fun launch(target: LivingEntity, damage: Double, origin: Location, source: String = displayName, ding: Boolean = true, slow: Boolean = false): Boolean {
        val health = target.health
        if (!hit(target, damage, 0.0, origin, hitSound = ding, sourceName = source)) return false
        if (!target.isValid || !targetable(target)) return true
        if (slow) target.addPotionEffect(PotionEffect(PotionEffectType.SLOWNESS, EvokerRules.SLOW_TICKS, EvokerRules.SLOW_LEVEL, false, true))
        // (A Skeletal Horse that is braced is moved by nothing.)
        if (target is Player && (kitService.getKitForPlayer(target)?.getAbility("bone_kick") as? BoneKickAbility)?.isBracing == true) return true
        val weight = if (target is Player) ClassicCombat.knockbackScale(kitService.getKitForPlayer(target)?.getKnockbackMultiplier() ?: 1.0,
            health, target.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0) else 1.0
        val up = DolphinRules.lift(damage, weight) * (kitService.getKitForPlayer(player)?.getOutgoingKnockbackMultiplier() ?: 1.0).coerceAtMost(1.6)
        target.velocity = Vector(target.velocity.x * 0.3, up, target.velocity.z * 0.3)
        target.fallDistance = 0f
        return true
    }

    /** The Evoker raises its arms for [ticks], as it does casting [spell]. */
    protected fun cast(spell: Spellcaster.Spell, ticks: Int = 12) {
        (player.disguise as? dev.betrix.superSmashMobsBrawl.disguises.EvokerDisguise)?.cast(spell, ticks)
    }

    /** The way [who] is facing across the ground. */
    protected fun facing(who: Player = player): Vector {
        val yaw = Math.toRadians(who.location.yaw.toDouble())
        return Vector(-sin(yaw), 0.0, cos(yaw))
    }

    protected companion object {
        val PURPLE: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(125, 45, 180), 1.4f)
        val PALE: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(205, 170, 240), 1.1f)
    }
}

/**
 * Cursed Tome: "Shoot a book; direct hits deal 7 damage, launch enemies up and slow them.
 * Right-click again to pause it, then it bursts in a 3 block radius."
 *
 * An enchanted book, turning as it flies, straight on until it meets somebody or a block or has
 * flown its distance. Paused, it hangs where it is for half a second in a ring of runes that shows
 * how far it reaches, and then bursts (5 damage: the card gives no number for the burst).
 */
class CursedTomeAbility(player: Player) : EvokerAbility("cursed_tome", player) {
    private class Tome(val display: ItemDisplay, val position: Location, val velocity: Vector) {
        val thrown = Bukkit.getCurrentTick()
        var paused = false
    }

    /** The one a second press pauses. */
    private var flying: Tome? = null

    /** Where this player's book is and how it is moving, while it is in flight and not yet paused. Only read (by bots, to know when to pause it). */
    fun tomeOut(): Location? = flying?.takeIf { !it.paused }?.position?.clone()
    fun tomeStep(): Vector? = flying?.takeIf { !it.paused }?.velocity?.clone()
    /** Whether a second press would pause it now. */
    val pausable: Boolean get() = flying?.let { !it.paused && Bukkit.getCurrentTick() - it.thrown >= EvokerRules.TOME_QUIET } == true
    /** Blocks a tick it leaves this player's hand at. Only read (by bots). */
    val throwSpeed: Double get() = EvokerRules.TOME_SPEED * itemBoost

    /** "Right-click again to pause it": what a second press does (a bot's too). False if there was nothing to pause. */
    fun pause(): Boolean {
        val tome = flying ?: return false
        if (!pausable) return false
        tome.paused = true
        return true
    }

    override fun onPlayerInteract(event: PlayerInteractEvent) {
        if (flying != null && (event.hand == null || event.hand == EquipmentSlot.HAND) && isCorrectActionForUsage(event.action) &&
            isCorrectItemForAbility(event.item ?: player.inventory.itemInMainHand)) {
            consumeClick(event)
            pause()
            return
        }
        super.onPlayerInteract(event)
    }

    override fun activate() {
        super.activate()
        flying = throwTome()
    }

    private fun throwTome(): Tome {
        val boost = itemBoost
        val from = player.eyeLocation
        val display = item(from, Material.ENCHANTED_BOOK).apply {
            itemDisplayTransform = ItemDisplay.ItemDisplayTransform.FIXED
            brightness = Display.Brightness(15, 15)
        }
        val tome = Tome(display, from.clone(), from.direction.normalize().multiply(EvokerRules.TOME_SPEED * boost))
        val damage = metadata.double("damage") ?: EvokerRules.TOME_DAMAGE
        cast(Spellcaster.Spell.BLINDNESS)
        from.world.playSound(from, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 1.3f)
        from.world.playSound(from, Sound.ITEM_BOOK_PAGE_TURN, 1.2f, .8f)
        var pausedAt = -1
        loop(finish = { remove(display); if (flying === tome) flying = null }) { age ->
            if (!display.isValid) return@loop false
            val world = tome.position.world
            if (tome.paused) {
                if (pausedAt < 0) {
                    pausedAt = age
                    world.playSound(tome.position, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1.2f, 1.2f)
                    world.playSound(tome.position, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.2f, .7f)
                }
                val since = age - pausedAt
                val left = EvokerRules.TOME_FUSE - since
                val reach = (metadata.double("burstRadius") ?: EvokerRules.TOME_BURST) * boost
                // (For bots to see it coming, as a player sees the ring: nothing here reads it back.)
                Flights.warn(player, id, tome.position, reach, left.coerceAtLeast(0))
                if (left <= 0) {
                    burst(tome.position.clone(), reach)
                    return@loop false
                }
                // It hangs, spinning faster, in a ring of runes as wide as the burst, the runes drawn in to it.
                spin(display, age, .5f + since * .12f, boost * (1.0 + since * .04))
                for (i in 0 until 16) {
                    val angle = i * PI / 8 + age * .2
                    world.spawnParticle(Particle.DUST, tome.position.clone().add(cos(angle) * reach, -.4, sin(angle) * reach), 1, 0.0, 0.0, 0.0, 0.0,
                        if (i % 2 == 0) PURPLE else PALE)
                }
                world.spawnParticle(Particle.ENCHANT, tome.position, 12, reach * .6, .6, reach * .6, .9)
                world.spawnParticle(Particle.WITCH, tome.position, 3, .2, .2, .2, 0.0)
                return@loop true
            }
            if (age >= EvokerRules.TOME_LIFE) {
                fizzle(tome.position)
                return@loop false
            }
            val impact = collision(tome.position, tome.velocity, EvokerRules.TOME_RADIUS)
            if (impact != null) {
                // (Swept up by a Dolphin's wave, it is simply gone.)
                if (!swept) {
                    val victim = impact.second
                    if (victim != null) strike(victim, impact.first, damage) else fizzle(impact.first)
                }
                return@loop false
            }
            tome.position.add(tome.velocity)
            display.teleport(tome.position)
            spin(display, age, .5f, boost)
            world.spawnParticle(Particle.WITCH, tome.position, 2, .08, .08, .08, 0.0)
            world.spawnParticle(Particle.ENCHANT, tome.position, 4, .15, .15, .15, .4)
            true
        }
        return tome
    }

    private fun spin(display: ItemDisplay, age: Int, speed: Float, size: Double) {
        display.interpolationDelay = 0
        display.transformation = Transformation(Vector3f(), Quaternionf().rotateY(age * speed).rotateX(.35f), Vector3f((.85 * size).toFloat()), Quaternionf())
    }

    /** A direct hit: the curse goes into them. */
    private fun strike(victim: LivingEntity, at: Location, damage: Double) {
        if (launch(victim, damage, at, slow = true)) {
            at.world.spawnParticle(Particle.WITCH, victim.location.add(0.0, victim.height / 2, 0.0), 30, .35, .5, .35, .05)
            at.world.spawnParticle(Particle.ENCHANT, at, 30, .4, .4, .4, 1.2)
        }
        at.world.playSound(at, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1.2f, 1.3f)
        at.world.playSound(at, Sound.ITEM_BOOK_PUT, 1.2f, .7f)
    }

    /** Spent on a block or at the end of its flight: it falls apart, harming nobody. */
    private fun fizzle(at: Location) {
        at.world.spawnParticle(Particle.ENCHANT, at, 25, .3, .3, .3, .8)
        at.world.spawnParticle(Particle.WITCH, at, 8, .2, .2, .2, 0.0)
        at.world.playSound(at, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.4f)
    }

    /** The burst: everybody within [reach] of the middle is thrown up and slowed. */
    private fun burst(at: Location, reach: Double) {
        val damage = metadata.double("burstDamage") ?: EvokerRules.TOME_BURST_DAMAGE
        targets(at, reach + 1.0).filter { it.location.add(0.0, it.height / 2, 0.0).distance(at) <= reach + 0.5 }.forEach { target ->
            if (launch(target, damage, at, slow = true))
                at.world.spawnParticle(Particle.WITCH, target.location.add(0.0, target.height / 2, 0.0), 20, .3, .4, .3, .05)
        }
        for (ring in 1..3) for (i in 0 until 24) {
            val angle = i * PI / 12
            val r = reach * ring / 3
            at.world.spawnParticle(Particle.DUST, at.clone().add(cos(angle) * r, 0.0, sin(angle) * r), 1, .05, .3, .05, 0.0, if (ring == 3) PURPLE else PALE)
        }
        at.world.spawnParticle(Particle.WITCH, at, 70, reach * .4, reach * .3, reach * .4, .1)
        at.world.spawnParticle(Particle.ENCHANT, at, 90, reach * .4, reach * .4, reach * .4, 1.5)
        at.world.spawnParticle(Particle.EXPLOSION, at, 1)
        at.world.playSound(at, Sound.ENTITY_EVOKER_CAST_SPELL, 1.6f, .7f)
        at.world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, .7f, 1.6f)
    }

    override fun teardown() { super.teardown(); flying = null }
}

/**
 * Fang Step: "Teleport 11 blocks forward, leaving fangs that deal 5 damage and launch enemies up."
 * (The card goes on "A hit grants one extra use": left out on the user's word, "way too op".)
 *
 * It goes the way its player is looking, a quarter block at a time, and ends early at a wall (it
 * slides along a floor or ceiling it is looked into, and goes up a step of a block). The fangs are
 * the game's own Evoker fangs, one every block and a quarter of the way, each a tick after the one
 * before, so that they snap shut behind their player in a line; the damage is this ability's, not
 * the game's.
 */
class FangStepAbility(player: Player) : EvokerAbility("fang_step", player) {
    private val distance get() = upgradedValue("distance", EvokerRules.STEP_DISTANCE)

    /** Would a body of its player's size standing at [feet] be in a block? */
    private fun blocked(world: World, feet: Vector): Boolean {
        val half = player.width / 2 - 0.01
        return world.hasCollisionsIn(BoundingBox(feet.x - half, feet.y + 0.01, feet.z - half, feet.x + half, feet.y + player.height - 0.01, feet.z + half))
    }

    private fun path(look: Vector, far: Double): List<Vector> =
        EvokerRules.stepPath(player.location.toVector(), look, far) { blocked(player.world, it) }

    /** Where a Fang Step along [look] would bring its player out (their feet). Only read (by bots, before they press). */
    fun comesOut(look: Vector, far: Double = distance): Location = path(look, far).last().toLocation(player.world)

    /** How far the green crystal's step goes. */
    val rushDistance: Double get() = EvokerRules.RUSH_DISTANCE * itemBoost

    override fun activate() {
        super.activate()
        step(distance, metadata.double("damage") ?: EvokerRules.FANG_DAMAGE, false, displayName)
    }

    /** The green Smash Crystal's step: twenty blocks, three fangs abreast, harder. */
    fun rush(multiplier: Double = 1.0) = step(rushDistance, EvokerRules.RUSH_DAMAGE * multiplier, true, "Fang Rush")

    private fun step(far: Double, damage: Double, wide: Boolean, source: String) {
        val world = player.world
        val from = player.location
        val path = path(player.eyeLocation.direction, far)
        val end = path.last()
        cast(Spellcaster.Spell.FANGS)
        world.spawnParticle(Particle.WITCH, from.clone().add(0.0, 1.0, 0.0), 30, .3, .6, .3, .05)
        world.playSound(from, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1f, 1.1f)
        player.teleport(Location(world, end.x, end.y, end.z, from.yaw, from.pitch))
        // (A step is not a throw: whatever fall it was taken in ends with it.)
        player.velocity = Vector(0.0, 0.1, 0.0)
        player.fallDistance = 0f
        var gone = 0.0
        val travelled = EvokerRules.along(path)
        while (gone <= travelled) {
            world.spawnParticle(Particle.DUST, EvokerRules.pointAlong(path, gone).toLocation(world).add(0.0, 1.0, 0.0), 1, .1, .3, .1, 0.0, PURPLE)
            gone += 0.5
        }
        world.playSound(player.location, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 1.2f)
        fangs(path, travelled, damage, wide, source)
    }

    private class Fang(val at: Location, val bite: Int, val entity: EvokerFangs)

    private fun fangs(path: List<Vector>, travelled: Double, damage: Double, wide: Boolean, source: String) {
        val world = player.world
        val heading = path.last().clone().subtract(path.first()).setY(0.0).let { if (it.lengthSquared() < 1e-4) facing() else it.normalize() }
        val side = Vector(-heading.z, 0.0, heading.x)
        val yaw = Math.toDegrees(atan2(-heading.x, heading.z)).toFloat()
        val placed = ArrayList<Fang>()
        for (i in 0 until EvokerRules.fangCount(travelled)) {
            val middle = EvokerRules.pointAlong(path, EvokerRules.fangAt(i))
            for (offset in if (wide) doubleArrayOf(0.0, -EvokerRules.RUSH_SIDE, EvokerRules.RUSH_SIDE) else doubleArrayOf(0.0)) {
                val spot = middle.clone().add(side.clone().multiply(offset))
                // On the floor under the way it went, if there is one near; where it went, over nothing.
                val floor = world.rayTraceBlocks(Location(world, spot.x, spot.y + 0.5, spot.z), Vector(0, -1, 0), 3.5, FluidCollisionMode.NEVER, true)
                val at = Location(world, spot.x, floor?.hitPosition?.y ?: spot.y, spot.z, yaw, 0f)
                // (Not one in a wall: a side fang of the crystal's row beside one.)
                if (world.hasCollisionsIn(BoundingBox(at.x - .2, at.y + .05, at.z - .2, at.x + .2, at.y + .6, at.z + .2))) continue
                val fang = world.spawn(at, EvokerFangs::class.java) {
                    it.owner = player
                    it.attackDelay = i
                    it.isPersistent = false
                }
                // (The game's own bite is not this ability's: whatever it would do is cancelled, see SmashService.)
                SmashVisuals.ids += fang.uniqueId
                ownedEntities.add(fang)
                placed += Fang(at, EvokerRules.biteAge(i), fang)
            }
        }
        val bitten = HashSet<UUID>()
        val half = if (wide) EvokerRules.RUSH_HALF else EvokerRules.FANG_HALF
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug)
            plugin.logger.info("[fangs] ${player.name} $source: %.1f blocks, ${placed.size} fangs".format(travelled))
        val last = placed.maxOfOrNull { it.bite } ?: 0
        loop(finish = { placed.forEach { SmashVisuals.ids.remove(it.entity.uniqueId); remove(it.entity) } }) { age ->
            placed.forEach { fang ->
                val left = fang.bite - age
                // (For bots to step out of the way of, as a player sees the jaws come up.)
                if (left > 0) Flights.warn(player, id, fang.at, half + 0.5, left)
                if (left != 0) return@forEach
                val jaws = BoundingBox(fang.at.x - half, fang.at.y - 0.4, fang.at.z - half, fang.at.x + half, fang.at.y + 1.3, fang.at.z + half)
                targets(fang.at, 3.5).forEach { target ->
                    if (target.uniqueId in bitten) return@forEach
                    val body = (target as? Player)?.disguise?.boundingBox ?: target.boundingBox
                    if (!body.overlaps(jaws)) return@forEach
                    if (launch(target, damage, fang.at, source)) {
                        bitten += target.uniqueId
                        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug) plugin.logger.info("[fangs] ${player.name}'s $source bit ${target.name}")
                        world.spawnParticle(Particle.CRIT, target.location.add(0.0, .5, 0.0), 12, .3, .3, .3, .2)
                    }
                }
            }
            age < last + 16
        }
    }
}

/**
 * Vex Servant: "Hold block to guide a Vex, release to park it. It deals 5 damage and 120% knockback
 * on touch. Drop to call it back." And, by the user's word: "uses the XP bar as fuel whenever you
 * move it".
 *
 * Held block summons it over its player's shoulder and sends it the way they look (at whatever their
 * crosshair is on, through walls as a vex goes), on the fuel the XP bar shows; let go, or out of
 * fuel, it stays where it is. It touches whoever it passes through or who comes to it, there or on
 * its way; not while it is over its player's shoulder. The drop key brings it back there. Nothing
 * can hurt it. And by the user's word (2026-12-11): three seconds without being guided, wherever it
 * is, it is gone ([EvokerRules.VEX_IDLE]), and held block summons it again. So there is none out at
 * the start of a life.
 */
class VexServantAbility(player: Player) : EvokerAbility("vex_servant", player) {
    enum class Mode { GONE, BESIDE, GUIDED, PARKED, CALLED }

    private var vex: Vex? = null
    /** Where the Vex is (it is moved there every tick). */
    private var at: Vector? = null
    var mode = Mode.GONE
        private set
    /** Its fuel, 0 to 1: what the XP bar shows. */
    var fuel = 1.0
        private set
    private var pressedAt = -100
    private var clock = 0
    private var dryAt = -100
    /** The last tick it was guided (or summoned): three seconds after, it is gone. */
    private var guidedAt = -1000
    private val struck = HashMap<UUID, Int>()

    /** Where the Vex is, and whether it is being guided. Only read (by bots, and the tests). */
    fun vexAt(): Location? = vex?.takeIf { it.isValid }?.location
    val guidingNow: Boolean get() = mode == Mode.GUIDED

    private val swift get() = SmashService.has(player, "evoker:0")

    override fun setup() {
        super.setup()
        listeners.add(event<PlayerDropItemEvent> {
            if (this.player != this@VexServantAbility.player || !isCorrectItemForAbility(itemDrop.itemStack)) return@event
            isCancelled = true
            callBack()
        })
        runnables.add(repeatingTask(1) { tick() })
    }

    /** "Drop to call it back." */
    fun callBack() {
        val v = vex ?: return
        if (mode != Mode.GUIDED && mode != Mode.PARKED) return
        mode = Mode.CALLED
        v.isCharging = false
        v.world.playSound(v.location, Sound.ENTITY_VEX_AMBIENT, 1f, 1.4f)
    }

    // (Pressed: the hold is seen by the tick; a press is what a held button sends from some clients.)
    override fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.hand != null && event.hand != EquipmentSlot.HAND) return
        if (!isCorrectActionForUsage(event.action)) return
        if (!isCorrectItemForAbility(event.item ?: player.inventory.itemInMainHand)) return
        consumeClick(event)
        pressedAt = Bukkit.getCurrentTick()
    }

    override fun canActivate(sendMessage: Boolean): Boolean = mode == Mode.GUIDED || fuel >= EvokerRules.VEX_START

    override fun activate() {
        super.activate()
        if (vex?.isValid != true) spawnVex()
        mode = Mode.GUIDED
        guidedAt = Bukkit.getCurrentTick()
        vex?.isCharging = true
        cast(Spellcaster.Spell.SUMMON_VEX, 8)
        vex?.let { it.world.playSound(it.location, Sound.ENTITY_VEX_CHARGE, 1f, 1f) }
    }

    /** Over its player's right shoulder, a little behind. */
    private fun shoulder(): Vector {
        val f = facing()
        val right = Vector(-f.z, 0.0, f.x)
        return player.location.toVector().add(right.multiply(0.8)).subtract(f.multiply(0.4)).add(Vector(0.0, 2.0, 0.0))
    }

    private fun spawnVex(): Vex {
        val spot = shoulder()
        val world = player.world
        val v = world.spawn(spot.toLocation(world, player.location.yaw, 0f), Vex::class.java) {
            it.setAI(false)
            it.setGravity(false)
            it.isInvulnerable = true
            it.isSilent = true
            it.isPersistent = false
            it.isCollidable = false
            it.removeWhenFarAway = false
            it.setLimitedLifetime(false)
            it.isCharging = false
        }
        // (Not something a swing finds, nor anything that hurts by the game's own doing.)
        SmashVisuals.ids += v.uniqueId
        ownedEntities.add(v)
        vex = v
        at = spot
        mode = Mode.BESIDE
        world.spawnParticle(Particle.WITCH, spot.toLocation(world), 20, .3, .3, .3, .05)
        world.playSound(spot.toLocation(world), Sound.ENTITY_EVOKER_PREPARE_SUMMON, .8f, 1.3f)
        return v
    }

    private fun dismiss() {
        vex?.let { SmashVisuals.ids.remove(it.uniqueId); remove(it) }
        vex = null
        at = null
        mode = Mode.GONE
    }

    /** Three seconds unguided: it goes, in a puff, where it is. */
    private fun vanish(v: Vex) {
        val spot = v.location.add(0.0, .4, 0.0)
        v.world.spawnParticle(Particle.WITCH, spot, 16, .25, .25, .25, .05)
        v.world.spawnParticle(Particle.POOF, spot, 6, .15, .15, .15, .02)
        v.world.playSound(spot, Sound.ENTITY_VEX_DEATH, .7f, 1.2f)
        if (dev.betrix.superSmashMobsBrawl.bots.BotManager.debug) plugin.logger.info("[vex] ${player.name}'s Vex went after ${EvokerRules.VEX_IDLE} ticks unguided")
        dismiss()
    }

    private fun tick() {
        val match = game
        if (match == null || match.getState() != MinigameState.IN_PROGRESS || !player.isOnline || player.gameMode != GameMode.SURVIVAL ||
            match.respawnManager.isRespawning(player)) { dismiss(); return }
        clock++
        val now = Bukkit.getCurrentTick()
        vex?.let { if (!it.isValid || it.world != player.world) dismiss() }
        val holding = isCorrectItemForAbility(player.inventory.itemInMainHand) &&
            (player.isHandRaised || now - pressedAt <= EvokerRules.VEX_HELD_GAP)
        if (holding && mode != Mode.GUIDED) {
            if (fuel >= EvokerRules.VEX_START) activate()
            else if (now - dryAt > 20) { dryAt = now; player.playSound(player.eyeLocation, Sound.ENTITY_VEX_HURT, .4f, 1.6f) }
        } else if (!holding && mode == Mode.GUIDED) vex?.let { park(it) }
        if (mode == Mode.GUIDED) {
            guidedAt = now
            fuel = (fuel - EvokerRules.vexDrain(swift)).coerceAtLeast(0.0)
            if (fuel <= 0.0) vex?.let { park(it) }
        } else fuel = (fuel + EvokerRules.VEX_REFILL * modeCharge).coerceAtMost(1.0)
        showFuel()
        // None out: nothing to move until held block summons it.
        val v = vex ?: return
        if (mode != Mode.GUIDED && now - guidedAt >= EvokerRules.VEX_IDLE) { vanish(v); return }
        val here = at ?: v.location.toVector()
        val world = player.world
        val next = when (mode) {
            Mode.GUIDED -> {
                val eye = player.eyeLocation
                val look = eye.direction.normalize()
                val reach = EvokerRules.VEX_REACH * itemBoost
                val wall = world.rayTraceBlocks(eye, look, reach, FluidCollisionMode.NEVER, true)
                val aim = wall?.hitPosition?.subtract(look.clone().multiply(0.4)) ?: eye.toVector().add(look.clone().multiply(reach))
                EvokerRules.vexStep(here, aim, EvokerRules.vexSpeed(swift) * itemBoost)
            }
            Mode.CALLED -> {
                val home = shoulder()
                val step = EvokerRules.vexStep(here, home, maxOf(0.8, EvokerRules.vexSpeed(swift)))
                if (step.distance(home) < 0.2) mode = Mode.BESIDE
                step
            }
            Mode.BESIDE -> {
                val home = shoulder()
                EvokerRules.vexStep(here, home, maxOf(0.3, here.distance(home) * 0.35))
            }
            Mode.PARKED, Mode.GONE -> here
        }
        at = next
        // A small bob, so that it looks alive where it waits.
        val bob = if (mode == Mode.PARKED || mode == Mode.BESIDE) sin(clock * .15) * .12 else 0.0
        val moving = next.clone().subtract(here)
        val faces = if (moving.lengthSquared() > 1e-4) moving else player.eyeLocation.direction
        val yaw = Math.toDegrees(atan2(-faces.x, faces.z)).toFloat()
        val pitch = Math.toDegrees(-atan2(faces.y, hypot(faces.x, faces.z))).toFloat()
        v.teleport(Location(world, next.x, next.y + bob, next.z, yaw, pitch))
        if (mode != Mode.BESIDE) {
            if (moving.lengthSquared() > 1e-4) Flights.note(player, id, here.toLocation(world), moving, EvokerRules.VEX_TOUCH)
            touch(here, next)
            if (clock % 2 == 0) world.spawnParticle(Particle.DUST, next.toLocation(world).add(0.0, .4, 0.0), 1, .1, .1, .1, 0.0, PALE)
        }
    }

    private fun park(v: Vex) {
        mode = Mode.PARKED
        v.isCharging = false
    }

    /** Whoever the Vex went through on its way from [from] to [to], or who stands in it. */
    private fun touch(from: Vector, to: Vector) {
        val world = player.world
        val way = to.clone().subtract(from)
        val length = way.length()
        val now = Bukkit.getCurrentTick()
        val damage = metadata.double("damage") ?: EvokerRules.VEX_DAMAGE
        val knockback = metadata.double("knockback") ?: EvokerRules.VEX_KNOCKBACK
        targets(from.clone().add(way.clone().multiply(0.5)).toLocation(world), length / 2 + 3.0).forEach { target ->
            if (now - (struck[target.uniqueId] ?: -1000) < EvokerRules.VEX_HIT_EVERY) return@forEach
            val box = ((target as? Player)?.disguise?.boundingBox ?: target.boundingBox).clone().expand(EvokerRules.VEX_TOUCH * itemBoost)
            val touched = box.contains(to) || (length > 1e-4 && box.rayTrace(from, way.clone().normalize(), length) != null)
            if (!touched) return@forEach
            // (Pushed the way it was going; one waiting in the air pushes away from itself.)
            val origin = if (length > 1e-4) from.clone().subtract(way.clone().normalize()).toLocation(world) else to.toLocation(world)
            if (hit(target, damage, knockback, origin, hitSound = true)) {
                struck[target.uniqueId] = now
                world.spawnParticle(Particle.CRIT, target.location.add(0.0, target.height / 2, 0.0), 10, .3, .3, .3, .2)
                world.playSound(to.toLocation(world), Sound.ENTITY_VEX_HURT, 1f, .8f)
            }
        }
    }

    /** The fuel on the XP bar; where a Smash Crystal has the bar for something else, on the action bar while it is guided. */
    private fun showFuel() {
        if (!SmashService.ownsXp(player)) { bar = fuel.toFloat(); return }
        if (mode != Mode.GUIDED || clock % 10 != 0) return
        val filled = (fuel * 24).toInt().coerceIn(0, 24)
        dev.betrix.superSmashMobsBrawl.services.EnergyHud.message(player,
            net.kyori.adventure.text.Component.text("Vex ", net.kyori.adventure.text.format.NamedTextColor.WHITE)
                .append(net.kyori.adventure.text.Component.text("▌".repeat(filled), net.kyori.adventure.text.format.NamedTextColor.LIGHT_PURPLE))
                .append(net.kyori.adventure.text.Component.text("▌".repeat(24 - filled), net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY)))
    }

    override fun teardown() {
        vex?.let { SmashVisuals.ids.remove(it.uniqueId) }
        super.teardown()
        vex = null
        at = null
    }
}
