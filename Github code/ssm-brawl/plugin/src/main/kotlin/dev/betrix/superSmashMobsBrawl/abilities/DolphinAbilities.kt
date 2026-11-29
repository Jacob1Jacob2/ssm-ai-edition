package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.extensions.disguise
import dev.betrix.superSmashMobsBrawl.utils.ClassicCombat
import org.bukkit.*
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.util.BoundingBox
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.UUID
import kotlin.math.*

/**
 * The Dolphin's numbers, with nothing of the server in them: what its three abilities do, as the
 * kit's card says it ("2-6 damage, more the farther it flew", "3-7 damage"), and the few figures
 * the card leaves open. The bots that play the kit go by the same numbers ([dev.betrix.superSmashMobsBrawl.bots.combat.CoralPlay]).
 */
object DolphinRules {
    // -- Coral Crunch
    /** Blocks a tick as it leaves the hand, and how much it sinks every tick after. */
    const val CORAL_SPEED = 1.15
    const val CORAL_GRAVITY = 0.015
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

    // -- Rippling Tsunami
    /** Ticks of holding for a full wave, and how long one can be held before it goes by itself. */
    const val WAVE_FULL = 24
    const val WAVE_HELD_MOST = 60
    /** Blocks a tick, half its width, and how high it stands. */
    const val WAVE_SPEED = 0.9
    const val WAVE_HALF = 1.5
    const val WAVE_HEIGHT = 2.5

    /** How much of a full wave [ticks] of holding has charged, 0 to 1. */
    fun waveCharge(ticks: Int): Double = (ticks.toDouble() / WAVE_FULL).coerceIn(0.0, 1.0)
    /** "3-7 damage". */
    fun waveDamage(charge: Double, least: Double = 3.0, most: Double = 7.0): Double =
        least + (most - least) * charge.coerceIn(0.0, 1.0)
    /** How far it runs: eight blocks let go at once, sixteen fully charged. */
    fun waveReach(charge: Double): Double = 8.0 + 8.0 * charge.coerceIn(0.0, 1.0)

    // -- Submerge
    /** Ticks under, the speed it comes out at, how long the leap is watched, and what it does to whoever is in its way. */
    const val UNDER = 8
    const val LEAP = 1.55
    const val LEAP_TICKS = 16
    const val LEAP_DAMAGE = 4.0

    // -- "launching enemies up"
    /** How hard a hit of [damage] throws somebody straight up whose kit and health make them [weight] heavy (see [ClassicCombat.knockbackScale]). */
    fun lift(damage: Double, weight: Double): Double =
        (0.45 + 0.35 * log10(damage.coerceAtLeast(2.0)) * 1.5 * weight.coerceAtLeast(0.0)).coerceIn(0.45, 1.3)
}

/** What the Dolphin's abilities share: throwing whoever they hit straight up. */
abstract class DolphinAbility(id: String, player: Player) : ClassicKitAbility(id, player) {
    /**
     * A hit that launches up instead of away: [damage] as any hit, then straight up (with [push]
     * added across the ground), harder the more it hurt and the more hurt and the lighter they are,
     * as all knockback is. Returns whether the hit landed.
     */
    protected fun hitUp(target: LivingEntity, damage: Double, origin: Location, push: Vector? = null, source: String = displayName): Boolean {
        val health = target.health
        if (!hit(target, damage, 0.0, origin, sourceName = source)) return false
        if (!target.isValid || !targetable(target)) return true
        // (A Skeletal Horse that is braced is moved by nothing.)
        if (target is Player && (kitService.getKitForPlayer(target)?.getAbility("bone_kick") as? BoneKickAbility)?.isBracing == true) return true
        val weight = if (target is Player) ClassicCombat.knockbackScale(kitService.getKitForPlayer(target)?.getKnockbackMultiplier() ?: 1.0,
            health, target.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)?.value ?: 20.0) else 1.0
        val up = DolphinRules.lift(damage, weight) * (kitService.getKitForPlayer(player)?.getOutgoingKnockbackMultiplier() ?: 1.0).coerceAtMost(1.6)
        target.velocity = Vector(push?.x ?: 0.0, up, push?.z ?: 0.0)
        target.fallDistance = 0f
        return true
    }

    protected fun water(at: Location, count: Int, spread: Double) {
        at.world.spawnParticle(Particle.SPLASH, at, count, spread, spread, spread, 0.02)
        at.world.spawnParticle(Particle.BUBBLE_POP, at, count / 2 + 1, spread, spread, spread, 0.01)
    }

    protected companion object {
        val DEEP: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(40, 120, 235), 1.5f)
        val FOAM: Particle.DustOptions = Particle.DustOptions(Color.fromRGB(215, 242, 255), 1.3f)
    }
}

/**
 * Coral Crunch: "Launch coral that explodes on blocks, or right-click again to detonate early. It
 * pulls enemies in, then launches them up for 2-6 damage, more the farther it flew."
 */
class CoralCrunchAbility(player: Player) : DolphinAbility("coral_crunch", player) {
    private class Coral(val display: ItemDisplay, val position: Location, val velocity: Vector) {
        val thrown = Bukkit.getCurrentTick()
        var flown = 0.0
        var setOff = false
    }

    private companion object {
        /** Ticks after the throw in which a click on the axe is not yet a second click. */
        const val QUIET_TICKS = 5
    }

    /** The one a second press sets off. */
    private var flying: Coral? = null

    /** Where this player's coral is and how it is moving, while it is in the air. Only read (by bots, to know when to set it off). */
    fun coralOut(): Location? = flying?.position?.clone()
    fun coralStep(): Vector? = flying?.velocity?.clone()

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
        val display = item(from, Material.TUBE_CORAL_BLOCK).apply {
            itemDisplayTransform = ItemDisplay.ItemDisplayTransform.FIXED
            brightness = org.bukkit.entity.Display.Brightness(15, 15)
        }
        val coral = Coral(display, from.clone(), direction.clone().normalize().multiply(DolphinRules.CORAL_SPEED * boost))
        from.world.playSound(from, Sound.ENTITY_DOLPHIN_ATTACK, 1f, 1.3f)
        from.world.playSound(from, Sound.ENTITY_FISHING_BOBBER_THROW, .8f, .7f)
        loop(finish = { remove(display); if (flying === coral) flying = null }) { age ->
            if (!display.isValid) return@loop false
            if (coral.setOff || age >= DolphinRules.CORAL_LIFE) { burst(coral.position.clone(), coral.flown / boost, multiplier); return@loop false }
            val impact = collision(coral.position, coral.velocity, 0.4)
            if (impact != null) {
                // (Swept up by another Dolphin's wave, it is simply gone.)
                if (!swept) burst(impact.first, (coral.flown + impact.first.distance(coral.position)) / boost, multiplier)
                return@loop false
            }
            coral.position.add(coral.velocity)
            coral.flown += coral.velocity.length()
            coral.velocity.y -= DolphinRules.CORAL_GRAVITY
            display.teleport(coral.position)
            display.interpolationDelay = 0
            display.transformation = Transformation(Vector3f(), Quaternionf().rotateXYZ(age * .45f, age * .6f, 0f),
                Vector3f((1.3 * boost).toFloat()), Quaternionf())
            coral.position.world.spawnParticle(Particle.DUST, coral.position, 3, .12, .12, .12, 0.0, DEEP)
            coral.position.world.spawnParticle(Particle.BUBBLE_POP, coral.position, 2, .1, .1, .1, 0.0)
            true
        }
        return coral
    }

    /** Where it goes off: everybody near is drawn to the middle of it, and then thrown up. */
    private fun burst(at: Location, flown: Double, multiplier: Double) {
        val boost = itemBoost
        val damage = DolphinRules.coralDamage(flown, metadata.double("minDamage") ?: 2.0, metadata.double("maxDamage") ?: 6.0) * multiplier
        val pull = DolphinRules.CORAL_PULL * boost
        val pop = DolphinRules.CORAL_POP * boost
        at.world.playSound(at, Sound.BLOCK_CORAL_BLOCK_BREAK, 1.6f, .7f)
        at.world.playSound(at, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_INSIDE, 1.2f, 1.4f)
        at.world.spawnParticle(Particle.BLOCK, at, 30, .5, .5, .5, .1, Material.TUBE_CORAL_BLOCK.createBlockData())
        loop { age ->
            if (age < DolphinRules.CORAL_FUSE) {
                targets(at, pull).forEach { target ->
                    val to = at.toVector().subtract(target.location.toVector().add(Vector(0.0, target.height / 2, 0.0)))
                    val gap = to.length()
                    if (gap > 0.7) target.velocity = to.multiply(min(0.6, gap * 0.3) / gap).also { it.y = it.y.coerceAtLeast(0.05) }
                    target.fallDistance = 0f
                }
                // A ring of water closing on the middle.
                val ring = pull * (1.0 - age.toDouble() / DolphinRules.CORAL_FUSE)
                for (i in 0 until 16) {
                    val angle = i * PI / 8 + age * .5
                    val point = at.clone().add(cos(angle) * ring, .2, sin(angle) * ring)
                    at.world.spawnParticle(Particle.DUST, point, 1, 0.0, 0.0, 0.0, 0.0, if (i % 2 == 0) DEEP else FOAM)
                    at.world.spawnParticle(Particle.SPLASH, point, 1, .1, .1, .1, 0.0)
                }
                true
            } else {
                targets(at, pop + 1.0).filter { it.location.add(0.0, it.height / 2, 0.0).distance(at) <= pop + 0.5 }.forEach { target ->
                    val away = target.location.toVector().subtract(at.toVector()).setY(0.0)
                    hitUp(target, damage, at, if (away.lengthSquared() > 1e-4) away.normalize().multiply(0.15) else null)
                }
                water(at, 60, pop * .35)
                at.world.spawnParticle(Particle.EXPLOSION, at, 1)
                at.world.spawnParticle(Particle.BLOCK, at, 40, pop * .3, .6, pop * .3, .15, Material.TUBE_CORAL_BLOCK.createBlockData())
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
 */
class RipplingTsunamiAbility(player: Player) : DolphinAbility("rippling_tsunami", player) {
    private var charging = false
    /** The waves of this player's that are out (taken back if the kit goes while one is still running). */
    private val out = ArrayList<Sweeps.Wave>()

    /** Whether a wave is being charged at this moment. Only read. */
    val chargingNow get() = charging

    override fun teardown() {
        super.teardown()
        out.forEach(Sweeps::close)
        out.clear()
        charging = false
    }

    // (The cooldown starts with the charge; the clicks a held button goes on sending are not answered with "you cannot use".)
    override fun canActivate(sendMessage: Boolean) = !charging && super.canActivate(sendMessage)

    override fun activate() {
        super.activate()
        charging = true
        var held = 0
        loop(finish = { charging = false; bar = 0f }) { age ->
            // (The first ticks belong to the click that began it: its use of the item may not have landed yet.)
            val holding = player.isHandRaised && isCorrectItemForAbility(player.inventory.itemInMainHand)
            if (age < 3 || (holding && age < DolphinRules.WAVE_HELD_MOST)) {
                held = age
                val charge = DolphinRules.waveCharge(age + 1)
                bar = charge.toFloat().coerceAtMost(.999f)
                val feet = player.location
                feet.world.spawnParticle(Particle.SPLASH, feet.clone().add(0.0, .2, 0.0), 6, .5 + charge, .1, .5 + charge, 0.0)
                feet.world.spawnParticle(Particle.DUST, feet.clone().add(0.0, .3 + charge, 0.0), 4, .5, .3 + charge * .5, .5, 0.0, DEEP)
                if (age % 4 == 0) feet.world.playSound(feet, Sound.ENTITY_GENERIC_SWIM, .5f, (.7 + charge * .9).toFloat())
                true
            } else {
                wave(DolphinRules.waveCharge(held + 1))
                false
            }
        }
    }

    /** The Smash Crystal's wave: a full one, wider and further, with nothing to charge. */
    fun tidal(multiplier: Double) = wave(1.0, multiplier, 2.0, 1.5, "Tidal Wave")

    /**
     * Sends the wave: a wall of water three blocks wide that runs along the ground the way its
     * player is facing, over a step up and down a drop, until it has gone its distance or meets a wall.
     */
    fun wave(charge: Double, multiplier: Double = 1.0, wide: Double = 1.0, far: Double = 1.0, source: String = displayName) {
        val boost = itemBoost
        val from = player.location
        val dir = from.direction.setY(0.0).let { if (it.lengthSquared() < 1e-4) Vector(0.0, 0.0, 1.0) else it.normalize() }
        val side = Vector(-dir.z, 0.0, dir.x)
        val half = DolphinRules.WAVE_HALF * wide * boost
        val height = DolphinRules.WAVE_HEIGHT * boost
        val reach = DolphinRules.waveReach(charge) * far * boost
        val damage = DolphinRules.waveDamage(charge, metadata.double("minDamage") ?: 3.0, metadata.double("maxDamage") ?: 7.0) * multiplier
        val step = dir.clone().multiply(DolphinRules.WAVE_SPEED)
        val front = Location(from.world, from.x, settle(from) ?: from.y, from.z)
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
        val struck = HashSet<UUID>()
        var gone = 0.0
        from.world.playSound(from, Sound.ITEM_BUCKET_EMPTY, 1.4f, .7f)
        from.world.playSound(from, Sound.ENTITY_DOLPHIN_SPLASH, 1.2f, .8f)
        loop(finish = { Sweeps.close(sweep); out -= sweep }) { age ->
            if (gone >= reach) return@loop false
            // A wall in its way at head height breaks it; anything lower it runs up and over.
            val chest = front.clone().add(0.0, 1.4, 0.0)
            if (front.world.rayTraceBlocks(chest, dir, DolphinRules.WAVE_SPEED + .3, FluidCollisionMode.NEVER, true) != null) {
                water(chest, 50, half * .6)
                front.world.playSound(front, Sound.ENTITY_GENERIC_SPLASH, 1.2f, .6f)
                return@loop false
            }
            front.add(step)
            gone += DolphinRules.WAVE_SPEED
            settle(front)?.let { front.y = it }
            // (For bots to see it coming by, as a player does: nothing here reads it back.)
            Flights.note(player, id, front, step, half)
            val middle = front.clone().add(0.0, height / 2, 0.0)
            val box = BoundingBox.of(middle.toVector(), abs(side.x) * half + abs(dir.x) * .9 + .3, height / 2 + .4, abs(side.z) * half + abs(dir.z) * .9 + .3)
            for (taken in Sweeps.sweep(sweep, front.world, box)) {
                water(taken, 14, .25)
                taken.world.playSound(taken, Sound.ENTITY_GENERIC_SPLASH, .7f, 1.7f)
            }
            targets(middle, half + height + 2.0).forEach { target ->
                if (target.uniqueId in struck) return@forEach
                val body = ((target as? Player)?.disguise?.boundingBox ?: target.boundingBox)
                val rel = body.center.subtract(front.toVector())
                val reachAcross = half + body.widthX / 2
                if (abs(rel.dot(dir)) > .9 + body.widthX / 2 || abs(rel.dot(side)) > reachAcross) return@forEach
                if (body.maxY < front.y - .5 || body.minY > front.y + height) return@forEach
                struck += target.uniqueId
                hitUp(target, damage + sweep.bonus, front.clone().subtract(dir), dir.clone().multiply(.3), source)
            }
            draw(front, side, half, height, age)
            if (age % 3 == 0) front.world.playSound(front, Sound.ENTITY_PLAYER_SWIM, 1f, (.7 + .05 * (age % 6)).toFloat())
            true
        }
    }

    /** The top of the ground under [at], if there is any within a step up or a short drop of it. */
    private fun settle(at: Location): Double? =
        at.world.rayTraceBlocks(at.clone().add(0.0, 1.2, 0.0), Vector(0, -1, 0), 4.2, FluidCollisionMode.NEVER, true)?.hitPosition?.y

    private fun draw(front: Location, side: Vector, half: Double, height: Double, age: Int) {
        val world = front.world
        var across = -half
        while (across <= half + 1e-6) {
            val foot = front.clone().add(side.x * across, 0.0, side.z * across)
            // Higher in the middle than at its ends, with a crest of foam that rocks as it goes.
            val top = height * (0.65 + 0.35 * cos(across / half * PI / 2)) + 0.15 * sin(age * .9 + across * 2)
            var y = .15
            while (y < top) {
                world.spawnParticle(Particle.DUST, foot.clone().add(0.0, y, 0.0), 1, .08, .08, .08, 0.0, DEEP)
                y += .5
            }
            world.spawnParticle(Particle.DUST, foot.clone().add(0.0, top, 0.0), 2, .12, .06, .12, 0.0, FOAM)
            world.spawnParticle(Particle.SPLASH, foot.clone().add(0.0, .1, 0.0), 2, .15, .05, .15, 0.0)
            across += .5
        }
        world.spawnParticle(Particle.BUBBLE_POP, front.clone().add(0.0, height * .5, 0.0), 6, half * .6, height * .3, half * .6, 0.0)
    }
}

/**
 * Submerge, the Dolphin's way back to the map: it sinks out of sight where it is, in mid-air too,
 * and comes out again the way it is looking. Nothing hurts it while it is under.
 */
class SubmergeAbility(player: Player) : DolphinAbility("submerge", player) {
    private var under = false
    private var leaping = false

    /** Whether its player is under at this moment, and not yet out. Only read (by bots, which aim the leap while they are). */
    val submergedNow get() = under

    override fun canActivate(sendMessage: Boolean) = !under && !leaping && super.canActivate(sendMessage)

    override fun activate() { super.activate(); dive(1.0, metadata.double("damage") ?: DolphinRules.LEAP_DAMAGE, false) }

    /** The Smash Crystal's dive: out faster and harder, and whoever is in the way goes up. False while one is under way. */
    fun breach(): Boolean {
        if (under || leaping) return false
        dive(1.5, 8.0, true, "Breach")
        return true
    }

    private fun dive(speed: Double, damage: Double, up: Boolean, source: String = displayName) {
        val boost = itemBoost
        val life = ownerKit
        under = true
        life?.setInvincible(true)
        player.disguise?.setInvisible(true)
        player.setGravity(false)
        player.velocity = Vector()
        player.fallDistance = 0f
        val sunk = player.location
        sunk.world.playSound(sunk, Sound.ENTITY_DOLPHIN_SPLASH, 1.2f, 1f)
        sunk.world.playSound(sunk, Sound.AMBIENT_UNDERWATER_ENTER, 1f, 1.2f)
        water(sunk.clone().add(0.0, .6, 0.0), 40, .5)
        val struck = HashSet<UUID>()
        loop(finish = { surface(life); leaping = false }) { age ->
            player.fallDistance = 0f
            if (age < DolphinRules.UNDER) {
                // Held where it went under: this is what stops a fall.
                player.velocity = Vector()
                val at = player.location.add(0.0, .6, 0.0)
                for (i in 0 until 10) {
                    val angle = i * PI / 5 + age * .7
                    at.world.spawnParticle(Particle.DUST, at.clone().add(cos(angle) * .9, sin(age * .8 + i) * .5, sin(angle) * .9), 1, 0.0, 0.0, 0.0, 0.0, if (i % 2 == 0) DEEP else FOAM)
                }
                at.world.spawnParticle(Particle.BUBBLE_POP, at, 5, .5, .5, .5, 0.0)
                return@loop true
            }
            if (under) {
                // Out, the way it is looking at this moment.
                surface(life)
                leaping = true
                player.velocity = player.eyeLocation.direction.normalize().multiply(DolphinRules.LEAP * speed * boost)
                val at = player.location
                at.world.playSound(at, Sound.ENTITY_DOLPHIN_JUMP, 1.4f, 1f)
                at.world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1.2f, 1.3f)
                water(at.clone().add(0.0, .6, 0.0), 70, .6)
            }
            val at = player.location
            targets(at, 1.7 * boost).forEach { target ->
                if (!struck.add(target.uniqueId)) return@forEach
                if (up) hitUp(target, damage, at, source = source) else hit(target, damage, 1.4, at, sourceName = source)
            }
            at.world.spawnParticle(Particle.SPLASH, at.clone().add(0.0, .5, 0.0), 8, .3, .3, .3, 0.0)
            at.world.spawnParticle(Particle.DUST, at.clone().add(0.0, .5, 0.0), 3, .25, .25, .25, 0.0, DEEP)
            val out = age - DolphinRules.UNDER
            out < DolphinRules.LEAP_TICKS && !(out > 4 && player.isOnGround)
        }
    }

    /** Back in sight, and back to being hit and to falling. (Safe to do twice.) */
    private fun surface(life: dev.betrix.superSmashMobsBrawl.kits.BrawlKit?) {
        if (!under) return
        under = false
        life?.setInvincible(false)
        player.disguise?.setInvisible(false)
        player.setGravity(true)
    }

    override fun teardown() {
        surface(ownerKit)
        // (Whatever became of the kit, nobody is left floating.)
        player.setGravity(true)
        leaping = false
        super.teardown()
    }
}
