package dev.betrix.superSmashMobsBrawl.passives

import dev.betrix.superSmashMobsBrawl.extensions.setVelocity
import gg.flyte.twilight.scheduler.repeatingTask
import kotlin.math.max
import kotlin.math.min
import org.bukkit.Sound
import org.bukkit.entity.Player

class FlapPassive(player: Player) : EnergyDoubleJumpPassive("flap", player) {

    override val power: Double
        get() = metadata.double("flapStrengthMultiplier") ?: 0.95

    override val height: Double
        get() = metadata.double("flapHeightMax") ?: 0.9

    private val verticalBoost: Double
        get() = metadata.double("flapVerticalBoost") ?: 0.15

    override val doubleJumpSound: Sound = Sound.ENTITY_BAT_TAKEOFF

    /**
     * What a flap takes off the bar: an eighth, so a full bar is eight flaps. That is so in every
     * mode. (From 2026-11-30 to 2026-12-06 a Chicken had two flaps in Skywars and Survival Games,
     * half the bar each; the user then: "the amount of flaps will go back to normal". Each flap is
     * weaker there instead, as everybody's air jump is: [modeJump].)
     */
    private val energyPerFlap: Float
        get() = (metadata.double("energyPerFlap") ?: 12.5).toFloat()

    private val minEnergyToFlap: Float
        get() = (metadata.double("minEnergyToFlap") ?: 12.5).toFloat()

    private val maxEnergy: Float
        get() = (metadata.double("maxEnergy") ?: 100.0).toFloat()

    /**
     * Ticks on the ground for an empty bar to fill. Twice as long in Skywars and Survival Games,
     * as every bar that fills by itself is there ([modeCharge]).
     */
    private val rechargeTicks: Float
        get() = ((metadata.double("rechargeSeconds") ?: 3.0) * 20 / modeCharge).toFloat().coerceAtLeast(1f)

    override fun setup() {
        super.setup()
        setupEnergyRegeneration()
    }

    private fun setupEnergyRegeneration() {
        runnables.add(
            repeatingTask(1) {
                if(minigameService.getMinigameForPlayer(player)?.getState()!=dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS)return@repeatingTask
                // Only regenerate energy when on the ground
                if (!groundCheck()) {
                    return@repeatingTask
                }

                regenerateEnergy()
            }
        )
    }

    private fun regenerateEnergy() {
        val next = min(1f, player.exp + 1f / rechargeTicks)
        // A real full bar affords all eight flaps; 0.9999 prevented the eighth.
        player.exp = if (next >= 1f - 0.00001f) 1f else next
    }

    /** A flap, if the game allows one this moment (for the test that reads the bar after each: `bots flaptest`). */
    fun flapNow(): Boolean { if (!canUseJump()) return false; jumpNow(); return true }

    /** Flaps a full bar pays for. Bots plan a flight by it, and wait on the ground for the bar before taking off. */
    fun capacity(): Int = ((maxEnergy + 0.0001f) / energyPerFlap).toInt()

    /** Flaps the bar still pays for. Bots count them before setting off up a tower. */
    fun flapsLeft(): Int =
        (if (dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:0") || dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:1")) 8
        else ((player.exp * maxEnergy + 0.0001f) / energyPerFlap).toInt()).coerceAtLeast(0)

    override fun canUseJump(): Boolean {
        val currentEnergy = player.exp * maxEnergy
        // (OP Mode: a flap takes nothing off the bar, so there is always another.)
        return endless || dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:0") || dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:1") || currentEnergy + 0.0001f >= minEnergyToFlap
    }

    override fun kitLaunch(direction: org.bukkit.util.Vector): org.bukkit.util.Vector =
        dev.betrix.superSmashMobsBrawl.extensions.launchVector(direction,
            power * (if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:1")) 1.5 else 1.0), true, power, verticalBoost, height)

    override fun activate() {
        player.setVelocity(
            player.location.direction,
            power * (if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:1")) 1.5 else 1.0),
            true,
            power,
            verticalBoost,
            height,
            true,
        )

        // (OP Mode: the bar is left as it is.)
        if (endless) return
        // Deduct energy (convert from percentage to actual value)
        val currentEnergyPercent = player.exp
        val energyPerFlapPercent = energyPerFlap / maxEnergy
        val newEnergyPercent = if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:0") || dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"chicken:1")) 1f else max(0f, currentEnergyPercent - energyPerFlapPercent)
        // Don't display an unusable fragment after the last affordable flap.
        player.exp = if (newEnergyPercent * maxEnergy + 0.0001f < minEnergyToFlap) 0f else newEnergyPercent
    }


    override fun playDoubleJumpSound() {
        val volume = (0.3 + player.exp).toFloat()
        val pitch = (Math.random() / 2 + 1).toFloat()
        player.world.playSound(player.location, doubleJumpSound, volume, pitch)
    }
}
