package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.projectiles.BrawlProjectile
import dev.betrix.superSmashMobsBrawl.services.DataService
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.Player
import org.bukkit.util.BoundingBox
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The rules of what a Dolphin's Rippling Tsunami does with what other players have in the air
 * ("It sweeps up enemy projectiles and adds half their damage"), with nothing of the server in
 * them.
 */
object SweepRules {
    /** Half of what a swept projectile would have done is added to the wave. */
    const val SHARE = 0.5
    /**
     * All of them together add no more than this: as much again as a full wave does. (An Ink
     * Machine Gun is three hundred shots; a wave that ate them would be worth a hundred points.)
     */
    const val MOST = 7.0
    /** An arrow that flies under no ability's name (a bow shot, a Barrage). */
    const val ARROW = 6.0
    /** Anything else whose ability does not say what a hit of it does. */
    const val UNKNOWN = 3.0

    /** What the wave has gained once something worth [damage] has gone into it on top of [soFar]. */
    fun bonus(soFar: Double, damage: Double): Double = (soFar + damage.coerceAtLeast(0.0) * SHARE).coerceIn(0.0, MOST)

    /** Things that fly under a name of their own: a Sheep's thrown wool is its Wool Mine. */
    val ALIASES = mapOf("wool_projectile" to "wool_mine")

    /**
     * The ability something in flight belongs to, from the name it flies under: an ability's own
     * id ("whirlpool_axe"), the place its name is kept ("abilities.egg_blaster.name"), or the name
     * itself ("Bone Rush"). Null for a name that is none of those (a path to some other text).
     * Whether there is such an ability is for whoever asks to find out.
     */
    fun abilityOf(name: String): String? {
        val inner = Regex("^abilities\\.([a-z0-9_]+)\\.name$").matchEntire(name)?.groupValues?.get(1)
        val id = inner ?: name.trim().lowercase().replace(' ', '_').replace("'", "").takeIf { Regex("^[a-z0-9_]+$").matches(it) }
        return id?.let { ALIASES[it] ?: it }
    }

    /** Where an ability's numbers say what one hit of it does: the first of these that is there. */
    val DAMAGE_KEYS = listOf("projectileDamage", "damage", "eggDamage", "pelletDamage", "arrowDamage", "webDamage",
        "baseDamage", "damagePerPellet", "damagePerBone", "explosionDamage")

    /**
     * The same for the abilities whose numbers are written in their code and not in their data: a
     * Blizzard's snowball, a Bouncy Bacon, a fish of a Fish Flurry, a Ravenous Membrane, a Phantom's
     * bomb. A Slime Rocket does more the longer it was charged; it is counted as a middling one.
     * (Read off the abilities as they are: if one of them changes, this goes with it.)
     */
    val IN_CODE = mapOf("blizzard" to 1.0, "bouncy_bacon" to 4.0, "fish_flurry" to 2.0, "ravenous_membrane" to 4.0,
        "phantom_flight" to 5.0, "slime_rocket" to 6.0)

    fun worth(numbers: Map<String, Double>): Double? = DAMAGE_KEYS.firstNotNullOfOrNull { numbers[it] }

    /** What one hit of [abilityId] does: by its data ([numbers]) if that says, else by its code. Null if neither does. */
    fun worth(abilityId: String, numbers: Map<String, Double>?): Double? = numbers?.let { worth(it) } ?: IN_CODE[abilityId]
}

/**
 * What is in the air that a wave can sweep up, and the waves that are out.
 *
 * Two kinds of thing fly (see [Flights], which lists the same two for the bots). A
 * [BrawlProjectile] is a real entity: it is listed here from launch to teardown, and a wave that
 * reaches it ends it. What the restored classic abilities fly is moved a step at a time by its own
 * ability, which asks [ClassicKitAbility.collision] about every step; that asks [taken] here, and a
 * step that begins inside somebody else's wave ends there, doing nothing. Smash Crystal shots ask
 * the same question for themselves.
 *
 * This is the one thing the Dolphin changes about any other kit: what they throw can be swept up.
 * Nothing else of theirs reads it.
 */
object Sweeps : KoinComponent {
    private val data: DataService by inject()

    /**
     * A wave that is out: whose it is, whose things it takes ([takes]: an opponent of its owner in
     * the same match), where it is this tick, and what it has swept up so far.
     */
    class Wave(val owner: Player, val takes: (Player) -> Boolean) {
        var world: World? = null
            internal set
        var box: BoundingBox? = null
            internal set
        internal var tick = -1
        /** What the swept things have added to its damage, and how many of them there were. */
        var bonus = 0.0
            internal set
        var swept = 0
            internal set
        /** Told of everything it sweeps up: what it was (an ability's id, or a name), whose, and what a hit of it does. */
        var onTake: ((what: String, whose: Player, damage: Double) -> Unit)? = null
        internal fun take(what: String, whose: Player, damage: Double) {
            bonus = SweepRules.bonus(bonus, damage); swept++
            onTake?.invoke(what, whose, damage)
        }
    }

    private val waves = ArrayList<Wave>()
    private val shots = HashSet<BrawlProjectile>()

    fun launched(projectile: BrawlProjectile) { shots.add(projectile) }
    fun ended(projectile: BrawlProjectile) { shots.remove(projectile) }

    fun open(wave: Wave) { waves.add(wave) }
    fun close(wave: Wave) { waves.remove(wave) }

    /** What one hit of [abilityId] does, by its own numbers. */
    fun worthOf(abilityId: String?): Double? {
        abilityId ?: return null
        val numbers = runCatching { data.getAbility(abilityId) }.getOrNull()?.metadata
            ?.mapNotNull { (key, value) -> value.content.toDoubleOrNull()?.let { key to it } }?.toMap()
        return SweepRules.worth(abilityId, numbers)
    }

    /**
     * A tick of [wave], now filling [box]: every projectile of an opponent that is inside it is
     * ended, and counted. Returns where each one was, for the splash.
     */
    fun sweep(wave: Wave, world: World, box: BoundingBox): List<Location> {
        wave.world = world; wave.box = box; wave.tick = Bukkit.getCurrentTick()
        if (shots.isEmpty()) return emptyList()
        val gone = ArrayList<Location>()
        for (shot in shots.toList()) {
            val entity = shot.projectileEntity ?: continue
            // (One that ended without saying so is not kept for ever.)
            if (!entity.isValid) { shots.remove(shot); continue }
            if (entity.world != world || shot.owner == wave.owner || !wave.takes(shot.owner)) continue
            val at = entity.location
            if (!box.contains(at.x, at.y, at.z)) continue
            // (An arrow stuck in the ground is nothing to sweep up.)
            if (entity is AbstractArrow && entity.isInBlock) continue
            val ability = SweepRules.abilityOf(shot.name)
            wave.take(ability ?: shot.name, shot.owner, worthOf(ability) ?: if (entity is AbstractArrow) SweepRules.ARROW else SweepRules.UNKNOWN)
            gone.add(at)
            shot.teardown()
        }
        return gone
    }

    /**
     * Is something of [owner]'s, flown by [abilityId] (or, for a Smash Crystal's shot, worth
     * [damage]), at [at] inside a wave that takes it? If so the wave has it, and whoever was flying
     * it ends it there.
     */
    fun taken(owner: Player, abilityId: String?, at: Location, damage: Double? = null): Boolean {
        if (waves.isEmpty()) return false
        val now = Bukkit.getCurrentTick()
        for (wave in waves) {
            // (This tick's place, or the last one's: the wave may run before or after what it meets.)
            if (now - wave.tick > 1 || wave.world != at.world || wave.owner == owner) continue
            if (wave.box?.contains(at.x, at.y, at.z) != true || !wave.takes(owner)) continue
            wave.take(abilityId ?: "a Smash Crystal's shot", owner, damage ?: worthOf(abilityId) ?: SweepRules.UNKNOWN)
            return true
        }
        return false
    }
}
