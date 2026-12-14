package dev.betrix.superSmashMobsBrawl.passives

import dev.betrix.superSmashMobsBrawl.extensions.isOnBlock
import dev.betrix.superSmashMobsBrawl.extensions.sendDebugMessage
import dev.betrix.superSmashMobsBrawl.extensions.setVelocity
import dev.betrix.superSmashMobsBrawl.utils.isOnGround
import gg.flyte.twilight.event.event
import gg.flyte.twilight.scheduler.repeatingTask
import org.bukkit.GameMode
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerToggleFlightEvent

open class DoubleJumpPassive(id: String = "double_jump", player: Player) :
    BrawlPassive(id, player) {

    protected open val power: Double get() = metadata.double("horizontalMultiplier") ?: 0.9
    protected open val height: Double get() = metadata.double("verticalBoost") ?: 0.9
    protected open val doubleJumpSound: Sound = Sound.ENTITY_BLAZE_SHOOT
    protected open val rechargeDelayMs: Long = 0L

    protected var lastJumpTimeMs: Long = 0L
    protected var canDoubleJump: Boolean = true

    /**
     * How much of its push an air jump has in this match: all of it, but in Skywars and Survival
     * Games, where every kit's is weaker ([dev.betrix.superSmashMobsBrawl.services.OtherMode.jumpScale]).
     * It is the mode's doing and the same for every kit: no kit's own numbers are changed.
     */
    protected val modeJump: Double get() = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.jumpScale(player, jumpMode)
    /** (Looked up once. The mode's alone until 2026-12-08: somebody carrying a Jump Charm has all of the push, so it is asked every jump.) */
    private val jumpMode by lazy { minigameService.getMinigameForPlayer(player)?.mode }

    /**
     * OP Mode (a player's own switch in /settings): the air jump is not spent by being made, so
     * there is another one after it, and another. Each is the kit's own jump, at the kit's own
     * strength and the mode's: nothing about a jump is changed but how many there are.
     */
    protected val endless: Boolean get() = dev.betrix.superSmashMobsBrawl.services.OpMode.on(player)

    /** Air jumps made with this kit, this life (for the test that counts them: `bots optest`). */
    var jumpsMade = 0
        private set

    /** The jump itself, as the kit has it and then as the mode has it. */
    protected fun jumpNow() {
        jumpsMade++
        activate()
        if (modeJump != 1.0) player.velocity = player.velocity.multiply(modeJump)
    }

    override fun setup() {
        player.allowFlight = true
        setupRechargeTask()
        setupFlightToggleListener()
        setupDeathListener()
        setupFallDamageListener()
        super.setup()
    }

    protected open fun setupRechargeTask() {
        runnables.add(
            repeatingTask(20) {
                if (!player.allowFlight && canDoubleJump && isOnGround(player)) {
                    player.allowFlight = true
                }
            }
        )

        runnables.add(
            repeatingTask(1) {
                // (With OP Mode the next jump is there in the air, a moment after the last: the
                // moment a Chicken's flaps have always had between them, which is known to work
                // with a real game's jump key.)
                if (System.currentTimeMillis() - lastJumpTimeMs < (if (endless) maxOf(rechargeDelayMs, ENDLESS_GAP_MS) else rechargeDelayMs)) {
                    return@repeatingTask
                }

                if ((groundCheck() || canDoubleJump) && (!canDoubleJump || !player.allowFlight)) {
                    canDoubleJump = true
                    player.allowFlight = true
                }
            }
        )
    }

    protected open fun setupFlightToggleListener() {
        listeners.add(
            event<PlayerToggleFlightEvent> ToggleFlightEvent@{
                if (
                    player != this@DoubleJumpPassive.player ||
                        player.gameMode == GameMode.CREATIVE ||
                        player.gameMode == GameMode.SPECTATOR
                ) {
                    return@ToggleFlightEvent
                }

                if ((kitService.getKitForPlayer(player)?.getAbility("phantom_flight") as?
                        dev.betrix.superSmashMobsBrawl.abilities.PhantomFlightAbility)?.flying == true) return@ToggleFlightEvent
                isCancelled = true

                if (!canDoubleJump || dev.betrix.superSmashMobsBrawl.items.ItemService.frozen(player)) {
                    player.sendDebugMessage("[DJ] You cannot double jump right now")
                    return@ToggleFlightEvent
                }

                player.sendDebugMessage("[DJ] Double jump activated")

                player.isFlying = false
                player.allowFlight = false
                player.fallDistance = 0f

                playDoubleJumpSound()
                jumpNow()

                if (!endless) canDoubleJump = false
                lastJumpTimeMs = System.currentTimeMillis()
            }
        )
    }

    protected open fun setupDeathListener() {
        listeners.add(
            event<PlayerDeathEvent> DeathEvent@{
                if (this@DoubleJumpPassive.player != player) {
                    return@DeathEvent
                }

                player.sendDebugMessage("[DJ] Resetting double jump status due to death")
                canDoubleJump = true
            }
        )
    }

    protected open fun setupFallDamageListener() {
        listeners.add(
            event<EntityDamageEvent> DamageEvent@{
                if (entity != this@DoubleJumpPassive.player) {
                    return@DamageEvent
                }

                if (cause == EntityDamageEvent.DamageCause.FALL) {
                    isCancelled = true
                    player.sendDebugMessage("[DJ] Fall damage cancelled")
                }
            }
        )
    }

    protected open fun activate() {
        player.setVelocity(player.location.direction, power, true, power, 0.0, height, true)
    }

    /**
     * The velocity this jump gives in the air when looking along [direction], in this match. Bots
     * aim theirs with this.
     */
    fun launchVelocity(direction: org.bukkit.util.Vector): org.bukkit.util.Vector = kitLaunch(direction).multiply(modeJump)

    /** The same as the kit has it, whatever the mode. Every kit's jump is different, and this must mirror [activate]. */
    protected open fun kitLaunch(direction: org.bukkit.util.Vector): org.bukkit.util.Vector =
        dev.betrix.superSmashMobsBrawl.extensions.launchVector(direction, power, true, power, 0.0, height)

    protected open fun groundCheck(): Boolean {
        return player.isOnBlock()
    }

    protected open fun canUseJump(): Boolean {
        return canDoubleJump
    }

    protected open fun playDoubleJumpSound() {
        player.world.playSound(player.location, doubleJumpSound, 1f, 1f)
    }

    fun rechargeNow() { canDoubleJump = true; lastJumpTimeMs = 0L; player.allowFlight = true }

    /** Debug: is an air jump there to be made this moment? (`bots optest`) */
    fun jumpReady(): Boolean = canDoubleJump && player.allowFlight

    companion object {
        /** OP Mode: how long after an air jump the next one is there, in milliseconds (a Chicken's flaps are as far apart). */
        const val ENDLESS_GAP_MS = 100L
    }

    override fun teardown() {
        super.teardown()
        if (player.gameMode != GameMode.SPECTATOR && player.gameMode != GameMode.CREATIVE) {
            player.isFlying = false
            player.allowFlight = false
        }
        canDoubleJump = false
    }
}
