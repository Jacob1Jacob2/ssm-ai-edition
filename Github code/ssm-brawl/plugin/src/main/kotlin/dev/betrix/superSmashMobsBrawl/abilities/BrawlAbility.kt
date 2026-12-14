package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.SuperSmashMobsBrawl
import dev.betrix.superSmashMobsBrawl.extensions.event
import dev.betrix.superSmashMobsBrawl.extensions.getAs
import dev.betrix.superSmashMobsBrawl.extensions.isSword
import dev.betrix.superSmashMobsBrawl.interfaces.MetadataAccessor
import dev.betrix.superSmashMobsBrawl.models.brawlData.AbilityUsage
import dev.betrix.superSmashMobsBrawl.services.DataService
import dev.betrix.superSmashMobsBrawl.services.KitService
import dev.betrix.superSmashMobsBrawl.services.LangService
import dev.betrix.superSmashMobsBrawl.services.MinigameService
import gg.flyte.twilight.scheduler.repeatingTask
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.BlocksAttacks
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

abstract class BrawlAbility(val id: String, val player: Player) : Manageable(), KoinComponent {
    protected val plugin: SuperSmashMobsBrawl by inject()
    private val dataService: DataService by inject()
    protected val minigameService: MinigameService by inject()
    protected val kitService: KitService by inject()
    protected val lang: LangService by inject()

    protected val abilityData by lazy {
        dataService.getAbility(id)
            ?: throw RuntimeException("No ability found in DataService with id $id")
    }

    protected val minigameData
        get() = minigameService.getMinigameForPlayer(player)?.minigameDef

    protected val kitData
        get() = kitService.getKitForPlayer(player)?.let { dataService.getKit(it.id) }

    private val abilityKey = NamespacedKey(plugin, "abilityId")

    protected var lastUsed: Long = 0

    private var lastCheckForCanActivate = true
    val usesEnergy: Boolean get() = id in setOf("inferno", "blizzard", "bouncy_bacon", "baby_bacon_bomb", "phantom_flight", "vex_servant")
    var readyNoticeUntil: Long = 0
        private set

    protected lateinit var hotbarItemStack: ItemStack
        private set

    /** The kind of tool this ability is on ("SWORD", "AXE", "PICKAXE"), if it is the kit's own and on one of those. */
    val toolKind: String?
        get() = if (borrowed == null && ::hotbarItemStack.isInitialized) dev.betrix.superSmashMobsBrawl.minigames.LootRules.toolKind(hotbarItemStack.type.name) else null

    /**
     * The player switched Ability Art mid-match: the copy of the tool kept here changes as the one
     * in their inventory does ([dev.betrix.superSmashMobsBrawl.services.AbilityArt.redraw]), so
     * that [teardown] still finds the tool it handed out.
     */
    fun redrawTool() {
        if (::hotbarItemStack.isInitialized) dev.betrix.superSmashMobsBrawl.services.AbilityArt.dress(player, hotbarItemStack, id)
    }

    /**
     * The tool as Skywars and Survival Games have it, in gold, and the normal one: how it looks
     * without a Recharge Clock and with one. Null where the mode leaves tools as they are.
     */
    private var modeLooks: Pair<ItemStack, ItemStack>? = null

    /** Which of the two the tool is just now ("gold", "normal"), for a test to read; null where there is only the one. */
    fun modeLook(): String? = modeLooks?.let { if (::hotbarItemStack.isInitialized && hotbarItemStack.type == it.second.type &&
        hotbarItemStack.itemMeta?.customName() == it.second.itemMeta?.customName()) "normal" else "gold" }

    /**
     * Its player has found a Recharge Clock ([normal]) or no longer carries one: the tool is the
     * normal one, or the mode's gold one again (the user, 2026-12-08: "when the abilities normal
     * speed upgrade happens make sure it isnt the gold tool anymore and instead the normal one").
     * It is changed where it lies, wherever that is: what it is made of, its name and its tooltip
     * (the line about cooldowns goes, the one about damage and knockback stays: that is still so),
     * and nothing else about it. The copy kept here changes with it, so that [teardown] still
     * finds the tool it handed out, and so does one a Smash Crystal has put away.
     */
    fun modeTool(normal: Boolean) {
        val looks = modeLooks ?: return
        if (borrowed != null || !::hotbarItemStack.isInitialized) return
        val look = if (normal) looks.second else looks.first
        val name = look.itemMeta?.customName()
        val lore = look.itemMeta?.lore()
        // (Only the tool as one of its two looks: not while an Ability Upgrade has it in diamond, which puts back what it took.)
        fun relook(item: ItemStack?): Boolean {
            if (item == null || item.type.isAir || (item.type != looks.first.type && item.type != looks.second.type)) return false
            val meta = item.itemMeta ?: return false
            val data = meta.persistentDataContainer
            if (data.get(abilityKey, PersistentDataType.STRING) != id || MysteryAbility.isBorrowed(item) ||
                data.has(dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.KEY, PersistentDataType.STRING) ||
                data.has(dev.betrix.superSmashMobsBrawl.smash.SmashItems.POWER, PersistentDataType.STRING)) return false
            if (item.type == look.type && meta.customName() == name && meta.lore() == lore) return false
            @Suppress("DEPRECATION")
            if (item.type != look.type) item.type = look.type
            item.editMeta { it.customName(name); it.lore(lore) }
            dev.betrix.superSmashMobsBrawl.services.AbilityArt.dress(player, item, id)
            return true
        }
        relook(hotbarItemStack)
        dev.betrix.superSmashMobsBrawl.smash.SmashService.session(player)?.redress { relook(it) }
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            val item = inventory.getItem(slot) ?: continue
            if (relook(item)) inventory.setItem(slot, item)
        }
        val held = player.itemOnCursor
        if (relook(held)) player.setItemOnCursor(held)
    }

    /** Debug: is the tool, exactly as this ability remembers it, somewhere in the inventory (what [teardown] takes out)? */
    fun toolKnown(): Boolean = ::hotbarItemStack.isInitialized && player.inventory.contains(hotbarItemStack)

    /** Set before [setup] when this ability came out of a Mystery Ability instead of the player's kit. */
    var borrowed: Borrowed? = null

    private var ownBar = 0f
    /**
     * The XP bar, for abilities that show a charge on it. A borrowed ability keeps the number to
     * itself, so the bar of the kit the player is really playing is left alone.
     */
    protected var bar: Float
        get() = if (borrowed != null) ownBar else player.exp
        set(value) { if (borrowed != null) ownBar = value else player.exp = value }

    /** True for abilities that fire many times per click and count each shot themselves ([spendUse]). */
    protected open val countsOwnUses: Boolean get() = false

    /**
     * Takes one use off a borrowed tool. False when it had none left. The tool leaves the hotbar
     * with its last use; what it already launched plays out, and the ability is taken off the kit
     * a little later.
     */
    protected fun spendUse(): Boolean {
        val lent = borrowed ?: return true
        if (lent.uses <= 0) return false
        // (OP Mode: a Mystery Ability's tool is used, and not used up.)
        if (dev.betrix.superSmashMobsBrawl.services.OpMode.on(player)) return true
        lent.uses--
        for (slot in 0..8) {
            val item = player.inventory.getItem(slot) ?: continue
            if (!MysteryAbility.isBorrowed(item) || getAbilityId(item) != id) continue
            if (lent.uses == 0) player.inventory.setItem(slot, null)
            else { MysteryAbility.showUses(item, lent); player.inventory.setItem(slot, item) }
        }
        if (lent.uses == 0) {
            player.playSound(player.location, org.bukkit.Sound.ENTITY_ITEM_BREAK, .8f, 1f)
            val kit = kitService.getKitForPlayer(player)
            gg.flyte.twilight.scheduler.delay(200) { kit?.release(this@BrawlAbility) }
        }
        return true
    }

    // A scheduler/projectile callback keeps its original cast even after the tool expires.
    private var callbackBoost: Double? = null
    protected val itemBoost: Double get() = callbackBoost ?: dev.betrix.superSmashMobsBrawl.items.ItemService.castScale(player, id)
    protected fun upgradedValue(key: String, fallback: Double) = (metadata.double(key) ?: fallback) * itemBoost
    protected fun upgradedCount(base: Int) = kotlin.math.round(base * itemBoost).toInt().coerceAtLeast(base)
    protected fun <T> withItemBoost(scale: Double, action: () -> T): T {
        val previous = callbackBoost
        callbackBoost = scale
        try { return action() } finally { callbackBoost = previous }
    }
    protected fun <T : dev.betrix.superSmashMobsBrawl.projectiles.BrawlProjectile> T.upgraded(): T {
        val scale = itemBoost
        abilityUpgrade(scale) { action -> withItemBoost(scale, action) }
        return this
    }
    protected fun repeatingTask(period: Long, action: org.bukkit.scheduler.BukkitRunnable.() -> Unit) = repeatingTask(0, period, action)
    protected fun repeatingTask(delay: Long, period: Long, action: org.bukkit.scheduler.BukkitRunnable.() -> Unit): gg.flyte.twilight.scheduler.TwilightRunnable {
        // Setup-time maintenance jobs intentionally read the current cast (e.g. flight).
        val scale = if (lastUsed == 0L) null else itemBoost
        return gg.flyte.twilight.scheduler.repeatingTask(delay, period, false) {
            if (scale == null) action() else withItemBoost(scale) { action() }
        }
    }
    protected fun delay(ticks: Long, action: org.bukkit.scheduler.BukkitRunnable.() -> Unit): gg.flyte.twilight.scheduler.TwilightRunnable {
        val scale = itemBoost
        return gg.flyte.twilight.scheduler.delay(ticks) { withItemBoost(scale) { action() } }
    }

    protected val elapsedSinceLastActivation: Long
        get() = System.currentTimeMillis() - lastUsed

    protected val metadata: MetadataAccessor =
        object : MetadataAccessor {
            override fun string(key: String): String? = getValue<String>(key)

            override fun double(key: String): Double? = getValue<Double>(key)

            override fun int(key: String): Int? = getValue<Int>(key)

            override fun float(key: String): Float? = getValue<Float>(key)

            override fun long(key: String): Long? = getValue<Long>(key)

            override fun boolean(key: String): Boolean? = getValue<Boolean>(key)

            inline fun <reified T> getValue(name: String): T? {
                try {
                    if (kitData != null) {
                        minigameData?.overrides?.kits?.get(kitData?.id)?.abilities?.get(id)?.let {
                            it.metadata?.getAs<T>(name)?.let { value ->
                                return value
                            }
                        }

                        kitData
                            ?.abilities
                            ?.find { it.id == id }
                            ?.overrides
                            ?.metadata
                            ?.getAs<T>(name)
                            ?.let { value ->
                                return value
                            }
                    }

                    return abilityData.metadata.getAs<T>(name)
                } catch (e: Exception) {
                    e.printStackTrace()
                    return null
                }
            }
        }

    protected open fun breakNearbyTerrain(at: org.bukkit.Location) {
        minigameService.getMinigameForPlayer(player)?.takeIf {
            it.getState()==dev.betrix.superSmashMobsBrawl.minigames.MinigameState.IN_PROGRESS
        }?.let { dev.betrix.superSmashMobsBrawl.smash.SmashService.arena(it).destroy(at,1.65,7) }
    }

    override fun setup() {
        val lent = borrowed
        val made = if (lent != null) MysteryAbility.tool(lent, id) else (kitData?.id ?: "hub").let { kit -> dev.betrix.superSmashMobsBrawl.services.KitStatsService.dress(player, kit, id,
            dev.betrix.superSmashMobsBrawl.services.KitPresentation.abilityItem(kit, id)) }
            // (Skywars and Survival Games: the tool in gold, with the mode's name at the end of its own.
            // The normal tool is made beside it, for when its player finds a Recharge Clock: modeTool.)
            .let { plain ->
                val mode = minigameService.getMinigameForPlayer(player)?.mode
                val clock = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.has(player, dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot.RECHARGE_CLOCK)
                if (mode?.toolTag == null) plain else {
                    val normal = dev.betrix.superSmashMobsBrawl.services.ModeTools.dress(mode, plain.clone(), normal = true)
                    val golden = dev.betrix.superSmashMobsBrawl.services.ModeTools.dress(mode, plain)
                    modeLooks = golden.clone() to normal.clone()
                    if (clock) normal else golden
                }
            }
        // (Last, once it is made of what it will be made of: drawn as its ability, if its player has that switched on.)
        hotbarItemStack = dev.betrix.superSmashMobsBrawl.services.AbilityArt.dress(player, made, id)

        val hotBarItemSlot =
            if (lent != null) lent.slot else when (player.inventory.getItem(abilityData.itemSlot)) {
                null -> abilityData.itemSlot
                else -> {
                    plugin.logger.warning(
                        "Item slot ${abilityData.itemSlot} was already taken, using first empty slot instead"
                    )
                    player.inventory.firstEmpty()
                }
            }

        player.inventory.setItem(hotBarItemSlot, hotbarItemStack)

        runnables.add(
            repeatingTask(5) {
                if (!usesEnergy && !lastCheckForCanActivate && canActivate(false)) {
                    readyNoticeUntil = System.currentTimeMillis() + 2000
                    lastCheckForCanActivate = true

                    player.sendMessage(
                        lang.t("messages.abilities.readyToActivate") {
                            "abilityId" to abilityData.id
                        }
                    )
                    // Classic recharge "ding": note block pling at its highest note (F#).
                    player.playSound(player.location, org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, 0.3f, 2.0f)
                }
            }
        )

        listeners.add(event<PlayerInteractEvent>(player) { if (!bagClick(this)) onPlayerInteract(this) })
    }

    /**
     * True for a click on this borrowed tool that is still the click that took it out of the bag
     * (see [MysteryRules.stillBagClick]). Such a click does nothing at all: it does not cast, and
     * it does not start the tool blocking or drawing either, which a hold-to-use ability would
     * take for its button being held.
     */
    private fun bagClick(event: PlayerInteractEvent): Boolean {
        val lent = borrowed ?: return false
        if (event.hand != null && event.hand != EquipmentSlot.HAND) return false
        if (getAbilityId(event.item ?: player.inventory.itemInMainHand) != id) return false
        if (!MysteryRules.stillBagClick(lent, org.bukkit.Bukkit.getCurrentTick())) return false
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY)
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY)
        return true
    }

    override fun teardown() {
        if (::hotbarItemStack.isInitialized) {
            player.inventory.remove(hotbarItemStack)
        }
        // A borrowed tool has changed since it was handed out (its uses), so find it by its mark.
        if (borrowed != null) for (slot in 0..8) {
            val item = player.inventory.getItem(slot) ?: continue
            if (MysteryAbility.isBorrowed(item) && getAbilityId(item) == id) player.inventory.setItem(slot, null)
        }

        listeners.forEach { it.unregister() }
        runnables.forEach { it.cancel() }
        jobs.forEach { it.cancel() }
    }

    protected open fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.hand != null && event.hand != EquipmentSlot.HAND) return

        if (!isCorrectActionForUsage(event.action)) {
            return
        }

        val item =
            event.item
                ?: player.inventory.itemInMainHand.takeIf { it.type != Material.AIR }
                ?: return

        if (!isCorrectItemForAbility(item)) {
            return
        }

        consumeClick(event)

        val ok = canActivate()
        // SSM AI Edition: temporary playtest diagnostics for real players (bots are skipped).
        if (!dev.betrix.superSmashMobsBrawl.bots.BotManager.isBot(player)) {
            plugin.logger.info(
                "[ability] ${player.name} ${event.action} with ${item.type} -> $id " +
                    if (ok) "ACTIVATED" else "on cooldown"
            )
        }
        if (ok) {
            activate()
        }
    }

    /**
     * SSM AI Edition: swallow the click (no block interaction), but let a sword start "blocking".
     * Upstream cancelled the whole event, which also stopped the item being used, so hold-to-use
     * abilities (Egg Blaster, Slime Rocket, Block Toss, Static Laser...) never saw the player
     * blocking and fired nothing for real players.
     */
    protected fun consumeClick(event: PlayerInteractEvent) {
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY)
        val canBlock = event.item?.hasData(DataComponentTypes.BLOCKS_ATTACKS) == true
        event.setUseItemInHand(
            if (canBlock && event.action.isRightClick) org.bukkit.event.Event.Result.ALLOW
            else org.bukkit.event.Event.Result.DENY
        )
    }

    protected fun isCorrectItemForAbility(item: ItemStack): Boolean {
        if (dev.betrix.superSmashMobsBrawl.smash.SmashService.session(player)?.form()!=null ||
            item.itemMeta?.persistentDataContainer?.has(dev.betrix.superSmashMobsBrawl.smash.SmashItems.POWER)==true) return false
        val abilityId = getAbilityId(item) ?: return false

        return abilityId == id
    }

    /** Whether [item] is this ability's tool, whatever else is going on (a Smash form, a crystal's own tools). */
    protected fun holdsAbility(item: ItemStack?): Boolean = getAbilityId(item) == id

    protected fun isCorrectActionForUsage(eventAction: Action): Boolean {
        when (abilityData.usage) {
            AbilityUsage.LEFT_CLICK -> {
                if (
                    eventAction == Action.LEFT_CLICK_AIR || eventAction == Action.LEFT_CLICK_BLOCK
                ) {
                    return true
                }
            }

            AbilityUsage.RIGHT_CLICK -> {
                if (
                    eventAction == Action.RIGHT_CLICK_AIR || eventAction == Action.RIGHT_CLICK_BLOCK
                ) {
                    return true
                }
            }
        }

        return false
    }

    protected open fun activate() {
        if (!countsOwnUses) spendUse()
        dev.betrix.superSmashMobsBrawl.items.ItemService.beginCast(player, id)
        setCooldown()
        // Avoid client-side item cooldown visuals affecting combat rhythm; we keep only our timers
        try {
            player.setCooldown(hotbarItemStack, 0)
        } catch (_: Throwable) {}
        player.sendMessage(lang.t("messages.abilities.use.success") { "abilityId" to id })
        // Remember it so kills can be credited "with <ability>" in death messages.
        dev.betrix.superSmashMobsBrawl.services.CombatLogService.abilityUsed(player, displayName)
    }

    /** The ability's name as plain text ("Chicken Missile"). */
    val displayName: String
        get() =
            net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(lang.t("abilities.$id.name"))

    /** 0.0 = just used, 1.0 = ready (for the recharge bar). */
    open fun rechargeProgress(): Double {
        val cooldownMs = effectiveCooldown * 1000.0
        if (cooldownMs <= 0) return 1.0
        return (elapsedSinceLastActivation / cooldownMs).coerceIn(0.0, 1.0)
    }

    /** Seconds until ready (for the recharge bar). */
    open fun rechargeSecondsLeft(): Double =
        ((effectiveCooldown * 1000.0 - elapsedSinceLastActivation) / 1000.0).coerceAtLeast(0.0)

    /**
     * The other mode this match is, if it is one. Skywars and Survival Games play every kit weaker
     * ([dev.betrix.superSmashMobsBrawl.services.OtherMode.weakened]): cooldowns twice as long, and
     * an XP bar that fills by itself fills half as fast. Looked up once, when it is first asked for.
     */
    protected val matchMode: dev.betrix.superSmashMobsBrawl.services.OtherMode? by lazy { minigameService.getMinigameForPlayer(player)?.mode }
    // (Not the mode's alone since 2026-12-08: somebody carrying a Recharge Clock has the kit's own. Asked every time, since a Clock comes and goes.)
    protected val modeCooldown: Double get() = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.cooldownScale(player, matchMode)
    protected val modeCharge: Double get() = dev.betrix.superSmashMobsBrawl.minigames.LootUpgrades.chargeScale(player, matchMode)

    protected open val effectiveCooldown: Double
        get() {
            // A borrowed ability has its own cooldown, whatever the player did to their kit.
            borrowed?.let { return abilityData.cooldown.toDouble() * it.cooldownScale * modeCooldown }
            // A player may have changed this cooldown on their own copy of the kit (Change Kit Stats).
            val seconds = (dev.betrix.superSmashMobsBrawl.services.KitStatsService.cooldown(player, kitData?.id, id) ?: abilityData.cooldown.toDouble()) * modeCooldown
            return dev.betrix.superSmashMobsBrawl.smash.SmashService.session(player)?.cooldown(seconds) ?: seconds
        }

    /** Debug: the cooldown in seconds as it is just now (the mode's, a Recharge Clock's, a crystal's). */
    fun cooldownNow(): Double = effectiveCooldown

    fun activateFromSmash() { if(canActivate()) activate() }
    fun readyForBot(): Boolean = canActivate(false)

    protected open fun canActivate(sendMessage: Boolean = true): Boolean {
        if(minigameService.getMinigameForPlayer(player)?.getState()==dev.betrix.superSmashMobsBrawl.minigames.MinigameState.STARTING)return false
        if (borrowed?.let { it.uses <= 0 } == true) return false
        if (isOnCooldown()) {
            if (sendMessage) {
                val component =
                    lang.t("messages.abilities.use.cooldown") {
                        "abilityId" to id
                        "seconds" to "%.1f".format(rechargeSecondsLeft())
                    }
                player.sendMessage(component)
            }
            return false
        }

        return true
    }

    protected fun isOnCooldown(): Boolean {
        val cooldownMs = effectiveCooldown * 1000L
        return elapsedSinceLastActivation < cooldownMs
    }

    protected fun getRemainingCooldown(): Int {
        val cooldownMs = (effectiveCooldown * 1000).toLong()
        return ((cooldownMs - elapsedSinceLastActivation) / 1000).coerceAtLeast(0).toInt()
    }

    private fun getRemainingCooldownTicks(): Int {
        val cooldownMs = (effectiveCooldown * 1000).toLong()
        val remainingMs = (cooldownMs - elapsedSinceLastActivation).coerceAtLeast(0)
        return (remainingMs / 50).toInt() // 1 tick = 50 ms
    }

    protected fun setCooldown(time: Long = System.currentTimeMillis()) {
        lastCheckForCanActivate = usesEnergy
        readyNoticeUntil = 0
        lastUsed = time
    }

    private fun getAbilityId(item: ItemStack?): String? {
        if (item == null || !item.hasItemMeta()) return null

        val meta = item.itemMeta ?: return null
        return meta.persistentDataContainer.get(abilityKey, PersistentDataType.STRING)
    }
}
