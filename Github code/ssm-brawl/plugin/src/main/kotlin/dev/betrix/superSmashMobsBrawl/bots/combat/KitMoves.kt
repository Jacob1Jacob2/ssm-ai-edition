package dev.betrix.superSmashMobsBrawl.bots.combat

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.cos
import kotlin.math.sin

/**
 * Abilities that carry, throw or swap the player who uses them, and what a bot has to know about
 * each to still be on the map afterwards. The kits are not touched: this is only how a bot presses
 * their buttons.
 *
 * Over 1,000 recorded matches (30,889 deaths) 716 bots died with nobody to blame. A kit lost a
 * life that way once in fifty to a hundred deaths, except four: Wither Skeleton (one in nine),
 * Cow, Magma Cube and Enderman (one in twenty to twenty-five). Each of the four has an ability
 * that takes its player further than a bot allowed for, and none of them was ever ended, aimed or
 * held back the way its player would:
 *  - a Guided Wither Skull's blast reaches its own player, and a bot ran toward the opponent it
 *    was guiding the skull at: a third of all the damage its skulls did was to itself, and 44 of
 *    its lives went off the map on its own blast;
 *  - a second press of Wither Image swaps places with the image wherever that is, in mid-air over
 *    the void included, and a bot pressed it whenever it was ready;
 *  - Milk Spiral carries a Cow 16 blocks and Flame Dash a Magma Cube 27 unless they are ended by
 *    pressing again, which a bot never did (it took them for 8 and 10);
 *  - Magma Blast throws its player back a block a tick, which in the air is ten blocks, not three;
 *  - Blink goes 16 blocks along the look whatever is there, and a bot looked at the opponent, so
 *    it came out as far past them as they were near.
 */
object SkullPlay {
    /** How far the blast reaches from where the skull goes off, along each axis (a box, not a ball). The one who sent it is hit like anybody. */
    const val BLAST = 6.0
    /** Half a body, and a step to spare. */
    const val MARGIN = 0.8
    /** Blocks a tick while it is guided, and once it is let go. */
    const val GUIDED = 0.45
    const val LOOSE = 1.6
    /** The kit lets no skull go in its first three ticks. */
    const val SHORTEST = 4
    /** While one is in the air, its player keeps this much outside what it would reach from where the opponent is. */
    const val KEEP = 0.5
    /** Blocks a tick somebody may come at it from the moment it leaves, whatever they are doing now: a run. */
    const val RUN = 0.28

    /**
     * How far from its player a skull meets somebody who is [distance] blocks off and coming
     * nearer by [closing] blocks a tick (or at a run, if that is more): it crawls while it is
     * guided, they keep coming, and it is let go from where it has got to.
     */
    fun meets(distance: Double, closing: Double): Double {
        val c = closing.coerceAtLeast(RUN)
        val hold = SHORTEST + 1
        val out = 1.0 + GUIDED * hold
        val then = distance - c * hold
        if (then <= out) return then.coerceAtLeast(0.0)
        return then - c * (then - out) / (LOOSE + c)
    }

    /**
     * Is somebody ([dx], [dy], [dz]) from the bot's feet, coming nearer by [closing] blocks a
     * tick, far enough off to send a skull at? Where it would meet them has to be outside its
     * blast. Not the same in every direction: the blast is a box, and reaches furthest toward its
     * corners (somebody seven and a half blocks off on the diagonal is still inside it).
     */
    fun clearToSend(dx: Double, dy: Double, dz: Double, closing: Double = 0.0): Boolean {
        val distance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        if (distance < 1e-6) return false
        val share = meets(distance, closing) / distance
        return !inBlast(dx * share, dy * share, dz * share, MARGIN + KEEP)
    }
    /** With a skull in the air: is the bot far enough from where the opponent is? */
    fun keepsClear(dx: Double, dy: Double, dz: Double) = !inBlast(dx, dy, dz, MARGIN + KEEP)
    /** Nobody else this near in its way either, nor anything of theirs: a skull goes off on the first body it meets. */
    const val CROWD = 8.0
    /** In its way: within this of the line it flies (a body is half a block wide, the skull nearly as much, and both are moving). */
    const val BESIDE = 2.0

    /** Would a skull going off ([dx], [dy], [dz]) from a player's feet hit that player? */
    fun inBlast(dx: Double, dy: Double, dz: Double, margin: Double = MARGIN) =
        abs(dx) <= BLAST + margin && abs(dz) <= BLAST + margin && dy <= BLAST + 1.8 + margin && dy >= -(BLAST + margin)

    /**
     * How long to guide it before letting it go. Guided it crawls; let go it is three and a half
     * times as fast and flies straight. Guiding is for steering round a corner, which a bot with
     * the opponent in plain sight has no need of.
     */
    fun holdTicks(roll: Int) = SHORTEST + roll.coerceIn(0, 2)

    /**
     * Whether to point a skull at the floor under an opponent [distance] blocks off, from an eye
     * [height] blocks above that floor, with a hand that is unsteady by [spread] degrees up and
     * down. Pointed at the floor it goes off where they were even if they step aside; but a hand
     * that dips sends it into the floor short of them, and from near enough that is inside its own
     * blast. So only from where a dip of twice the spread still lands it clear.
     */
    fun aimsAtFloor(distance: Double, height: Double, spread: Double): Boolean {
        if (height < 0.8 || distance < 1.0) return false
        val down = Math.toDegrees(kotlin.math.atan2(height, distance)) + 2 * spread
        if (down >= 89.0) return false
        return height / kotlin.math.tan(Math.toRadians(down)) >= BLAST + MARGIN + 1.0
    }

    /** The speed to lead a moving opponent by: the distance over the whole time, the crawl included. */
    fun speed(distance: Double, hold: Int): Double {
        val guided = 1.0 + GUIDED * hold
        val ticks = hold + ((distance - guided).coerceAtLeast(0.0)) / LOOSE
        return if (ticks <= 0) LOOSE else (distance / ticks).coerceIn(GUIDED, LOOSE)
    }
}

/** Wither Skeleton: the image, and the second press that swaps places with it. */
object ImagePlay {
    /** The image is swapped with only while it stands on something, or is this close to landing on it. */
    const val FLOOR = 2
    /** ... and is not on its way down fast (thrown off a ledge, it is past the edge before it is past the floor). */
    const val FALLING = -0.5
    /** To get at an opponent: worth it when the image is on them and its player is nowhere near. */
    const val ON_THEM = 4.0
    const val FAR = 8.0

    fun swapsToFight(mine: Double, images: Double) = mine >= FAR && images <= ON_THEM
    fun stands(onGround: Boolean, floorNear: Boolean, fallSpeed: Double) = (onGround || floorNear) && fallSpeed > FALLING
}

/**
 * Milk Spiral and Flame Dash: rides that go on until the ride is over or the button is pressed
 * again. A player gets off where they meant to be.
 */
object RidePlay {
    /** Milk Spiral: blocks a tick, for 36 ticks; pressed again its rider stops dead. */
    const val SPIRAL_SPEED = 0.45
    const val SPIRAL_REACH = 16.0
    /** Flame Dash: blocks a tick, for 25 ticks, level; ended, its rider keeps the speed (a slide of a block and a half on the ground, ten blocks in the air). */
    const val DASH_SPEED = 1.1
    const val DASH_REACH = 27.5
    /**
     * How far ahead the floor has to last for a rider to stay on. A Milk Spiral's stops where it
     * gets off. A Flame Dash's is looked at once a tick (1.1 blocks), goes on for the tick it is
     * ended in and then slides: three and a half blocks in all, and three more in the air.
     */
    const val SPIRAL_STOP = 1.0
    const val DASH_STOP = 3.6
    const val DASH_AIR = 3.0
    /** A Flame Dash goes off where it ends and reaches four blocks: it is ended on them, not past them. */
    const val DASH_ON_THEM = 2.2
    /** A Milk Spiral is ridden up to an opponent, to hit them when it gets there. */
    const val SPIRAL_ON_THEM = 2.0

    /**
     * Whether to get off a ride taken at an opponent. [gap] is how far they are now (flat),
     * [onThem] the distance that counts as there, [ahead] whether they are still in front of the
     * rider (a ride goes straight: once it is level with them it can only carry its rider away),
     * and [floorAhead] whether there is still floor under where the rider would stop.
     */
    fun getsOff(gap: Double, ahead: Boolean, onThem: Double, floorAhead: Boolean): Boolean =
        !floorAhead || gap <= onThem || !ahead

    /** A Flame Dash cannot climb, and sags two blocks over its length: it is no way back to ground that is not below its rider. */
    fun dashReaches(above: Double, flat: Double) = flat <= DASH_REACH && above >= 2.0 * flat / DASH_REACH + 0.5

    /** How far up to look when riding a Milk Spiral home: at a point over the ground, since the spiral goes where its rider looked. */
    const val SPIRAL_OVER = 2.5
}

/** Magma Blast throws its player back along their look at a block a tick: it is fired only with floor to be thrown back onto. */
object RecoilPlay {
    const val THROW = 1.0

    /**
     * How far back the throw carries: [down] is how far below level the player is looking
     * (degrees; looking down, the throw is up and back, and in the air nothing slows it but the
     * air), [height] how far their feet are off the floor when it goes off.
     */
    fun carried(down: Double, height: Double): Double {
        val rad = Math.toRadians(down.coerceIn(-90.0, 90.0))
        var vx = cos(rad) * THROW
        var vy = sin(rad) * THROW
        // On the floor and thrown along it (or into it): a slide, which the floor stops quickly.
        if (height <= 0.05 && vy <= 0.0) return vx / (1 - GROUND)
        var x = 0.0
        var y = height.coerceAtLeast(0.0)
        for (tick in 1..80) {
            x += vx
            y += vy
            vy = (vy - 0.08) * 0.98
            vx *= AIR
            if (y <= 0.0) break
        }
        return x + vx * GROUND / (1 - GROUND)
    }

    /** What a tick of air, and of floor, leaves of a player's speed across the ground. */
    private const val AIR = 0.91
    private const val GROUND = 0.546

    /** A step to spare beyond where the throw ends. */
    const val SPARE = 1.0
    /** How far behind a bot looks for floor: further than any throw goes. */
    const val LOOK_BACK = 13
}

/**
 * Dolphin: a Coral Crunch flies until it meets a block or a body, or until its button is pressed a
 * second time. Where it goes off it draws in everybody within five blocks and then throws up
 * whoever is within three and a half of its middle, so it has no need to hit: it is set off as it
 * passes whoever it was thrown at, which is what the second press is for.
 */
object CoralPlay {
    /** Set off this near them, they are drawn in and thrown. */
    const val NEAR = 4.0
    /** This near it is as good as on them. */
    const val ON_THEM = 1.6
    /** Ticks between two presses: the kit takes no second press in the first five ticks of a throw. */
    const val PRESS_EVERY = 3

    /**
     * Whether to press again now. [gap] is how far the coral is from them at this moment, [next]
     * how far it will be a tick from now: on them, at once; near them, as soon as it has stopped
     * getting nearer.
     */
    fun setsOff(gap: Double, next: Double): Boolean = gap <= ON_THEM || (gap <= NEAR && next >= gap)

    /**
     * How to hold its head for the throw, in degrees as the game counts them (up is negative), at
     * somebody [across] blocks off and [up] blocks above the eye. A coral falls as a Sulphur Bomb
     * does, two blocks and more in its first ten, so it is thrown over them: the flatter of the two
     * throws that come down there. Null if it would not get that far.
     */
    fun pitch(across: Double, up: Double, speed: Double = dev.betrix.superSmashMobsBrawl.abilities.DolphinRules.CORAL_SPEED): Float? =
        dev.betrix.superSmashMobsBrawl.abilities.DolphinRules.coralAim(across, up, speed)?.let { (-it).toFloat() }
}

/**
 * Dolphin: a Rippling Tsunami is charged by holding, for up to thirty-six ticks, and whoever
 * charges it stands there with a sword up. Fully charged it runs sixteen blocks with five fish;
 * let go at once, eight with one. So it is held for as long as it takes to reach whoever it is for
 * and no longer: at somebody three blocks off that is a tap (in the first recorded matches a
 * Dolphin bot charged every wave for a second or so whatever the distance, and was hit all the
 * while: 99 of its 175 deaths were to plain melee). With room, it is held a little longer than the
 * distance asks: every quarter of a charge is another fish, which is a wider wave and one more
 * damage (the first match with fish in it, fifteen of twenty-three waves went out with one).
 *
 * Whoever sends a wave rides it, sixteen blocks at the least, the way they were facing as it left
 * (up as well, if that was more than fifteen degrees up). So it is sent at somebody only with
 * floor ahead, a bot gets off it (sneaks) before it is carried over an edge, and it is a way back
 * to the map: [ride] is where to look for that.
 */
object WavePlay {
    /** How far past them the wave should still be running when it gets to where they are. */
    const val SPARE = 3.0
    /** The shortest hold there is: the click itself, and the moment the kit gives it. */
    const val LEAST = 4
    /** Nearer than this they are on top of whoever charges: a tap. From [ROOM] on there is time for a third fish. */
    const val CLOSE = 4.0
    const val ROOM = 6.5
    /** Floor it wants ahead of it to go with a wave it sends at somebody; with less, the wave goes alone. */
    const val FLOOR = 4.0
    /**
     * Riding one back to the map: how far short of all its run it is counted on for, and how far
     * over the edge and in from it the wave is aimed. (Aimed at the edge itself from right under
     * it, the first one went sixteen blocks straight up the cliff and came down beside it.)
     */
    const val SHORT = 2.0
    const val OVER = 1.0
    const val INSIDE = 1.0
    /** Falling faster than this, a Submerge comes first: it stops the fall, and a wave takes a moment to charge. */
    const val FAST = 0.6

    /** Where to look as the wave leaves, in degrees above level, and whether it gets there. */
    class Aim(val pitch: Double, val reaches: Boolean)

    /**
     * Riding a wave back to ground whose edge is [across] blocks off and [up] blocks higher
     * (negative: lower). Ground no higher than a step is ridden at level: the wave goes level
     * through the air and settles on ground that comes up under it. Higher ground is aimed at a
     * block over its edge, and at no less than the fifteen degrees and a bit the wave needs to
     * leave the level at all.
     */
    fun ride(across: Double, up: Double): Aim {
        val rules = dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
        val run = rules.waveReach(0.0) - SHORT
        if (up <= 1.0) return Aim(0.0, across <= run)
        val steep = Math.toDegrees(kotlin.math.atan2(up + OVER, across + INSIDE))
        val least = Math.toDegrees(kotlin.math.asin(rules.WAVE_CLIMBS)) + 1.0
        // Aimed where it has to go, it gets there if that is no further than it runs; aimed higher
        // than that (to climb at all), if it runs far enough across.
        return if (steep >= least) Aim(steep, kotlin.math.hypot(across + INSIDE, up + OVER) <= run)
            else Aim(least, run * cos(Math.toRadians(least)) >= across + 0.5)
    }

    /**
     * Falling, with a wave and a Submerge both to hand: the wave first? [falling] is how fast it
     * is going down (blocks a tick), [reaches] whether a ride gets there ([ride]). The Submerge
     * first if its leap gets there by itself, or if it is falling fast; the wave first if the ride
     * gets there, or the ground is no higher than it is (a level ride loses no height, and the
     * Submerge is still to come).
     */
    fun first(across: Double, up: Double, falling: Double, reaches: Boolean): Boolean =
        falling < FAST && !SubmergePlay.leapReaches(across, up) && (reaches || up <= 1.0)

    /** Ticks to hold for somebody [dist] blocks off across the ground. */
    fun hold(dist: Double): Int {
        val rules = dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
        val least = rules.waveReach(0.0)
        val charge = ((dist + SPARE - least) / (rules.waveReach(1.0) - least)).coerceIn(0.0, 1.0)
        val reach = kotlin.math.ceil(charge * rules.WAVE_FULL).toInt()
        val fish = if (dist < CLOSE) 1 else if (dist < ROOM) 2 else 3
        val school = kotlin.math.ceil((fish - 1.0) / (rules.WAVE_FISH_MOST - 1) * rules.WAVE_FULL).toInt()
        return maxOf(reach, school).coerceIn(LEAST, rules.WAVE_FULL)
    }
}

/**
 * Dolphin: Submerge takes its player into the ground and along it the way they are looking, half a
 * block a tick, for up to two and a half seconds. A second press (or the time running out) brings
 * them up in a leap some eight blocks high, and whoever is within three blocks of where they come
 * up is thrown up with them. So a bot steers while it is under, and chooses the moment to come up:
 *  - at somebody ([surfacesAt]): under them, or as near them as it is going to get;
 *  - back to the map ([surfacesHome]): in the air it goes on forward while it falls, and it comes
 *    up as soon as the leap from where it is carries it over the edge it is making for. If it is
 *    already so far below that edge that the leap would barely top it, it comes up at once:
 *    waiting can only make that worse.
 */
object SubmergePlay {
    private val rules = dev.betrix.superSmashMobsBrawl.abilities.DolphinRules
    /** Ticks under before a second press counts (the kit's own figure). */
    const val QUIET = 6
    /** This near whoever it dived at, across the ground, it comes up: well inside the three blocks it throws from. */
    const val UNDER_THEM = 1.6
    /** Within this of them, and no longer getting nearer, it comes up too. */
    const val NEAR_THEM = 2.5
    /** How far over the edge it wants to be as the leap carries it across, and how near a wall under that edge it can get first. */
    const val CLEAR = 0.4
    const val WALL = 0.3
    /** What a bot adds to its speed across, every tick of the leap, by pushing for the ground it is making for. */
    const val AIR = 0.02
    /** How far short of the top of its leap an edge may be and still be worth swimming on for. */
    const val SLACK = 1.0
    /** Floor it wants beyond whoever it swims at. */
    const val BEYOND = 2.0

    /**
     * Whether the leap it comes up with, from where it is, gets it onto ground whose edge is
     * [across] blocks off and [up] blocks higher (negative: lower). The leap is flown as the game
     * flies one. Below the edge it can go no further across than the wall under it; once it is
     * above, it has to get [CLEAR] past the edge before it has fallen below it again.
     */
    fun leapReaches(across: Double, up: Double): Boolean {
        var vx = rules.SURFACE_ALONG
        var vy = rules.SURFACE_UP
        var x = 0.0
        var y = 0.0
        for (tick in 1..80) {
            x += vx
            y += vy
            if (y < up) {
                if (vy < 0.0) return false
                x = kotlin.math.min(x, across - WALL)
            } else if (x >= across + CLEAR) return true
            vy = rules.fall(vy)
            vx = vx * 0.91 + AIR
        }
        return false
    }

    /** Falling, [under] ticks into a Submerge, with the edge it is making for [across] blocks off and [up] blocks higher: come up now? */
    fun surfacesHome(across: Double, up: Double, under: Int): Boolean {
        if (under < QUIET) return false
        if (leapReaches(across, up)) return true
        return up > rules.rise() - SLACK
    }

    /**
     * Swimming at somebody, [under] ticks in: come up now? [gap] is how far they are across the
     * ground at this moment, [next] how far they will be a tick from now.
     */
    fun surfacesAt(gap: Double, next: Double, under: Int): Boolean =
        under >= QUIET && (gap <= UNDER_THEM || (gap <= NEAR_THEM && next >= gap))
}
/**
 * Evoker (the user's own kit, 2026-12-11).
 *
 * A Fang Step goes eleven blocks along the look and stops at a wall; the fangs come up along the way
 * it went, each a tick after the one before from seven ticks on. So it is taken through somebody:
 * looked at their feet it comes out past them, with fangs under them. It is worth pressing only where
 * the way goes by them and comes out over floor.
 *
 * A Cursed Tome flies straight and hits the first body it meets; pressed again it stops and bursts
 * half a second later on everybody within three blocks. So with one in the air the bot presses again
 * as it passes somebody it is not going to hit.
 *
 * A Vex is sent at somebody for as long as the button is held, on the fuel the XP bar shows; let go
 * it stays where it is. It is not sent on a tank too low to get anywhere, and one left far from the
 * fight is called back (with the drop key).
 */
object EvokerPlay {
    /** The way of a Fang Step must pass this near their feet for the fangs to come up under them. */
    const val PASSES = 1.3
    /** Coming out of a Fang Step, floor this close underneath is somewhere to stand. */
    const val DROP = 4
    /** Stopped this near them, the burst (three blocks) still has them when it goes off half a second later. */
    const val PAUSE_NEAR = 2.2
    /** Fuel under which a Vex is not sent: it would stop a few blocks out. */
    const val SEND_FUEL = 0.4
    /** A Vex left further than this from its bot, with nobody near it, is called back. */
    const val CALL_BACK = 18.0
    /** Somebody this near a Vex that is waiting is reason enough to leave it there. */
    const val GUARDS = 4.0

    /** The nearest the straight way across the ground from ([fromX], [fromZ]) to ([toX], [toZ]) comes to ([x], [z]). */
    fun passes(fromX: Double, fromZ: Double, toX: Double, toZ: Double, x: Double, z: Double): Double {
        val wx = toX - fromX
        val wz = toZ - fromZ
        val length = wx * wx + wz * wz
        val along = if (length < 1e-9) 0.0 else (((x - fromX) * wx + (z - fromZ) * wz) / length).coerceIn(0.0, 1.0)
        return hypot(fromX + wx * along - x, fromZ + wz * along - z)
    }

    /** Stop the book now? [gap] is how far it is from them, [next] how far it will be a tick from now: near them, once it has stopped getting nearer. */
    fun pausesAt(gap: Double, next: Double): Boolean = gap <= PAUSE_NEAR && next >= gap
}

/** Enderman: Blink goes 16 blocks along the look, or to just short of the first block in the way. */
object BlinkPlay {
    const val REACH = 16.0
    /** Coming out of a Blink, floor this close underneath is somewhere to stand. */
    const val DROP = 4
    /** Blinked at an opponent, it should come out within this of them, or it was not worth pressing. */
    const val NEAR = 5.0
    /** Falling, floor this far under where a Blink comes out is still a landing. */
    const val FALL = 14
    /** Where a falling Enderman looks for a way back: to either side of where it is heading, and up and down. */
    val YAWS = doubleArrayOf(0.0, -20.0, 20.0, -40.0, 40.0)
    val PITCHES = doubleArrayOf(-70.0, -55.0, -40.0, -25.0, -10.0, 5.0, 20.0, 35.0, 50.0)

    /**
     * How good a place to come out of a Blink is, falling: [drop] blocks of air under it (null:
     * nothing under it at all), [toGoal] blocks from where the bot was heading. Lower is better;
     * null is no good.
     */
    fun landing(drop: Int?, toGoal: Double): Double? = if (drop == null || drop > FALL) null else drop * 1.5 + toGoal
}
