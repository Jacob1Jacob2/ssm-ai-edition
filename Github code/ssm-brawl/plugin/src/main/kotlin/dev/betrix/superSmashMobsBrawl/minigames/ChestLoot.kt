package dev.betrix.superSmashMobsBrawl.minigames

import dev.betrix.superSmashMobsBrawl.Manageable
import dev.betrix.superSmashMobsBrawl.bots.BotManager
import dev.betrix.superSmashMobsBrawl.events.BrawlDamageEvent
import dev.betrix.superSmashMobsBrawl.events.BrawlDamageType
import dev.betrix.superSmashMobsBrawl.events.BrawlDeathEvent
import dev.betrix.superSmashMobsBrawl.events.Damager
import dev.betrix.superSmashMobsBrawl.extensions.disguise
import dev.betrix.superSmashMobsBrawl.extensions.doKnockback
import dev.betrix.superSmashMobsBrawl.minigames.LootRules.Loot
import dev.betrix.superSmashMobsBrawl.services.CombatLogService
import dev.betrix.superSmashMobsBrawl.services.KitService
import dev.betrix.superSmashMobsBrawl.services.MinigameService
import dev.betrix.superSmashMobsBrawl.smash.SmashService
import gg.flyte.twilight.event.event
import gg.flyte.twilight.scheduler.repeatingTask
import java.util.UUID
import kotlin.math.floor
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.FluidCollisionMode
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.Display
import org.bukkit.entity.Entity
import org.bukkit.entity.FishHook
import org.bukkit.entity.Item
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.ThrowableProjectile
import org.bukkit.entity.Trident
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockIgniteEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerEggThrowEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.util.Vector
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The things found in the chests of Skywars and Survival Games as items in the hand: what each
 * looks like, which it is, and the few questions the rest of the game asks about them (may this
 * be moved about the inventory, how hard does this sword hit, is a shield up). What they do when
 * used is [LootPlay], one for each match; the numbers are [LootRules].
 */
object ChestLoot : KoinComponent {
    private val minigames: MinigameService by inject()

    val KEY = NamespacedKey("ssm", "loot")

    fun color(rarity: LootRules.Rarity): NamedTextColor = when (rarity) {
        LootRules.Rarity.COMMON -> NamedTextColor.WHITE
        LootRules.Rarity.UNCOMMON -> NamedTextColor.GREEN
        LootRules.Rarity.RARE -> NamedTextColor.AQUA
    }

    private fun plain(text: String, color: NamedTextColor) = Component.text(text, color).decoration(TextDecoration.ITALIC, false)

    /** A line of a tooltip, broken where it would be wider than a tooltip should be. */
    fun wrap(text: String, width: Int = 34): List<String> {
        val lines = ArrayList<String>()
        var line = StringBuilder()
        for (word in text.split(' ')) {
            if (line.isNotEmpty() && line.length + 1 + word.length > width) { lines += line.toString(); line = StringBuilder() }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) lines += line.toString()
        return lines
    }

    /** What the tooltip says under the rarity. (The user's "Click to ..." is the right mouse button, as on every ability tool.) */
    fun about(loot: Loot): List<String> = when {
        loot.text != null -> wrap(loot.text.replaceFirst("Click ", "Right-click "))
        loot == Loot.BOW -> listOf("Up to ${LootRules.arrowDamage(1.0).toInt()} damage an arrow")
        loot == Loot.CROSSBOW -> listOf("${LootRules.BOLT_DAMAGE.toInt()} damage an arrow")
        loot == Loot.TRIDENT -> listOf("${LootRules.weaponDamage(loot.material).toInt()} damage, thrown or in the hand")
        LootRules.weaponDamage(loot.material) > 0 -> listOf("${LootRules.weaponDamage(loot.material).toInt()} damage a hit")
        loot == Loot.SHIELD -> listOf("Hold right-click: half the damage", "of hits from in front")
        loot == Loot.GOLDEN_APPLE -> listOf("+${LootRules.food(loot.material) / 2} hunger, ${(LootRules.APPLE_SHIELD / 2).toInt()} extra hearts,", "heals for ${LootRules.APPLE_HEAL_SECONDS} seconds")
        loot == Loot.ENCHANTED_GOLDEN_APPLE -> listOf("+${LootRules.food(loot.material) / 2} hunger, ${(LootRules.ENCHANTED_SHIELD / 2).toInt()} extra hearts,", "heals for ${LootRules.ENCHANTED_HEAL_SECONDS} seconds")
        LootRules.food(loot.material) > 0 -> listOf("+${LootRules.food(loot.material) / 2.0} hunger bars".replace(".0 ", " "))
        loot == Loot.EGGS || loot == Loot.SNOWBALLS -> listOf("Throw it: a shove and a scratch")
        loot == Loot.FISHING_ROD -> listOf("Hook somebody and reel them in")
        loot == Loot.FLINT_AND_STEEL -> listOf("Lights a fire that burns for a while")
        loot.kind == LootRules.Kind.BLOCK -> listOf("To build with")
        loot.kind == LootRules.Kind.TOOL -> listOf("Digs fast, ${LootRules.weaponDamage(loot.material).toInt()} damage a hit")
        else -> emptyList()
    }

    /** [amount] of [loot] as it lies in a chest and in a hand. */
    fun stack(loot: Loot, amount: Int = 1): ItemStack {
        val material = Material.matchMaterial(loot.material) ?: Material.PAPER
        return ItemStack.of(material, amount.coerceIn(1, material.maxStackSize)).apply {
            editMeta { meta ->
                meta.persistentDataContainer.set(KEY, PersistentDataType.STRING, loot.id)
                // (A bot counts what it can bridge with by this mark: see ChestGame.)
                if (loot.kind == LootRules.Kind.BLOCK) meta.persistentDataContainer.set(ChestGame.BUILDING, PersistentDataType.BYTE, 1)
                loot.title?.let { meta.customName(plain(it, color(loot.rarity)).decoration(TextDecoration.BOLD, true)) }
                meta.lore(lore(loot))
                // A sword's own tooltip gives the newer game's numbers, which are not the ones played with here.
                if (LootRules.weaponDamage(loot.material) > 0 || loot.kind == LootRules.Kind.TOOL) meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
                if (loot != Loot.FLINT_AND_STEEL && material.maxDurability > 0) { meta.isUnbreakable = true; meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE) }
                if (loot == Loot.ICE_BRIDGE) meta.setEnchantmentGlintOverride(true)
            }
            // What is held and used up a use at a time: one to a slot, its uses shown as a tool's wear is, and raised while the button is down.
            val uses = LootRules.uses(loot)
            if (uses > 0) {
                setData(io.papermc.paper.datacomponent.DataComponentTypes.MAX_STACK_SIZE, 1)
                setData(io.papermc.paper.datacomponent.DataComponentTypes.MAX_DAMAGE, uses)
                setData(io.papermc.paper.datacomponent.DataComponentTypes.DAMAGE, 0)
                setData(io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS, io.papermc.paper.datacomponent.item.BlocksAttacks.blocksAttacks().build())
            }
        }
    }

    /** How many uses a held thing has left (0 for what is not one). */
    fun usesLeft(item: ItemStack?): Int {
        val all = of(item)?.let(LootRules::uses) ?: return 0
        return if (all <= 0) 0 else (all - (item?.getData(io.papermc.paper.datacomponent.DataComponentTypes.DAMAGE) ?: 0)).coerceAtLeast(0)
    }

    /** One use of the thing in [slot] is spent: one of a held thing's uses (gone with its last), or one off a stack. Returns what is left of it. */
    fun spend(player: Player, slot: Int): Int {
        val inventory = player.inventory
        val item = inventory.getItem(slot) ?: return 0
        val uses = of(item)?.let(LootRules::uses) ?: 0
        if (uses > 0) {
            val left = usesLeft(item) - 1
            if (left <= 0) { inventory.setItem(slot, null); player.world.playSound(player.location, Sound.ENTITY_ITEM_BREAK, 0.8f, 1f); return 0 }
            item.setData(io.papermc.paper.datacomponent.DataComponentTypes.DAMAGE, uses - left)
            inventory.setItem(slot, item)
            return left
        }
        if (item.amount <= 1) { inventory.setItem(slot, null); return 0 }
        item.amount -= 1; inventory.setItem(slot, item)
        return item.amount
    }

    private val abilityKey by lazy { NamespacedKey(Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")!!, "abilityId") }

    /**
     * A sword, an axe or a pickaxe out of a chest does what the kit's own tool of that kind does,
     * as well as hitting harder: right-click it and the ability is used, with the ability's own
     * numbers (the user, 2026-12-01: "when you get an iron sword or diamond you should still be
     * able to use the abilities you have execpt youll do more than the standard gold sword damage
     * ... it doesnt effect the effectivness of the ability just the sword damage"). In the game
     * these kits come from an ability belonged to any sword or any axe; here it belongs to the one
     * tool it is written into, so the found one has the same written into it for as long as it is
     * in the inventory of somebody whose kit has such a tool. Looked at twice a second: it changes
     * hands, by a chest or off the ground, and the next owner's kit is another. A bot's are left
     * plain: it uses its kit's own tools.
     */
    fun stampTools(player: Player) {
        val kit = KitService.getKitForPlayer(player)
        val bot = BotManager.isBot(player) && player.uniqueId !in BotManager.standIns
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            val item = inventory.getItem(slot) ?: continue
            val kind = LootRules.toolKind(item.type.name) ?: continue
            val loot = of(item) ?: continue
            // (Not while a Smash Crystal's tool stands in for the kit's own: the found one is not a second, plain one beside it.)
            val ability = if (bot) null else kit?.abilityOn(kind)?.takeIf { SmashService.session(player)?.replaces(it.id) != true }
            val had = item.itemMeta?.persistentDataContainer?.get(abilityKey, PersistentDataType.STRING)
            if (had == ability?.id) continue
            item.editMeta { meta ->
                if (ability == null) meta.persistentDataContainer.remove(abilityKey)
                else meta.persistentDataContainer.set(abilityKey, PersistentDataType.STRING, ability.id)
                meta.lore(lore(loot) + if (ability == null) emptyList() else listOf(plain("Right-click: ${ability.displayName}", NamedTextColor.YELLOW)))
            }
            // (A sword's ability may be one that is held: that is the sword being raised, which a plain sword does not do.)
            if (ability != null && kind == "SWORD") item.setData(io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS,
                io.papermc.paper.datacomponent.item.BlocksAttacks.blocksAttacks().build())
            else item.unsetData(io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS)
            inventory.setItem(slot, item)
        }
    }

    private fun lore(loot: Loot): List<Component> = listOf(plain(loot.rarity.label, color(loot.rarity))) + about(loot).map { plain(it, NamedTextColor.GRAY) } +
        (LootRules.uses(loot).takeIf { it > 0 }?.let { listOf(plain("$it uses", NamedTextColor.YELLOW)) } ?: emptyList())

    /** Which chest item this is, if it is one. */
    fun of(item: ItemStack?): Loot? {
        if (item == null || item.type.isAir || !item.hasItemMeta()) return null
        return item.itemMeta?.persistentDataContainer?.get(KEY, PersistentDataType.STRING)?.let(Loot::of)
    }

    private fun building(item: ItemStack) = item.itemMeta?.persistentDataContainer?.has(ChestGame.BUILDING, PersistentDataType.BYTE) == true

    /**
     * May this be taken off, put in a chest, dropped? Whatever came out of a chest, and armor (a
     * kit's own included: the user, 2026-12-01, "same with armor and you should be able to take it
     * off"). Not an ability's tool, the compass, a Smash Crystal: those are the fighter's for the
     * match. They can be moved about the fighter's own inventory all the same ([LootPlay]; the
     * user, later that day: "I change my mind about not being able to move the tools and compass").
     */
    fun free(item: ItemStack?): Boolean {
        if (item == null || item.type.isAir) return true
        if (!item.hasItemMeta()) return LootRules.armorSlot(item.type.name) >= 0
        return of(item) != null || building(item) || (LootRules.armorSlot(item.type.name) >= 0 && item.itemMeta.persistentDataContainer.isEmpty)
    }

    /** Is [player] in a match where the inventory is their own to arrange (Skywars and Survival Games, once the match is on)? */
    fun freeInventory(player: Player): Boolean {
        val game = minigames.getMinigameForPlayer(player) ?: return false
        return game.mode?.weakened == true && game.getState() == MinigameState.IN_PROGRESS && player.gameMode == GameMode.SURVIVAL
    }

    /**
     * What a hit by [player] does if they are holding a weapon out of a chest (0 if not). A bot
     * does not change what is in its hand to hit somebody: it is taken to have its best one out.
     */
    fun weaponDamage(player: Player): Double {
        if (BotManager.isBot(player)) return player.inventory.contents.maxOfOrNull { of(it)?.let { loot -> LootRules.weaponDamage(loot.material) } ?: 0.0 } ?: 0.0
        return of(player.inventory.itemInMainHand)?.let { LootRules.weaponDamage(it.material) } ?: 0.0
    }

    private fun holdsShield(player: Player) = of(player.inventory.itemInMainHand) == Loot.SHIELD || of(player.inventory.itemInOffHand) == Loot.SHIELD

    /** [dealt] as it reaches [victim] past a shield out of a chest, if one is up and the hit comes from in front. */
    fun shielded(game: BrawlMinigame, victim: Player, event: BrawlDamageEvent, dealt: Double): Double {
        if (game.mode?.weakened != true || !victim.isBlocking || !holdsShield(victim)) return dealt
        val from = (event.damager as? Damager.DamagerLivingEntity)?.livingEntity?.takeIf { it != victim } ?: return dealt
        val to = from.location.toVector().subtract(victim.location.toVector()).setY(0)
        val look = victim.location.direction.setY(0)
        if (to.lengthSquared() < 1e-6 || look.lengthSquared() < 1e-6) return dealt
        val angle = Math.toDegrees(look.angle(to).toDouble())
        val after = LootRules.shielded(dealt, true, angle)
        if (after < dealt) victim.world.playSound(victim.location, Sound.ITEM_SHIELD_BLOCK, 0.9f, 1f)
        return after
    }
}

/**
 * What the chest items of one match of Skywars or Survival Games do: the inventory that is a
 * player's own to arrange, things dropped and picked up again, bows and what is thrown, food, the
 * special items, fire. [protects] says which blocks nothing here may take (a chest, the supply drop).
 */
class LootPlay(private val game: BrawlMinigame, private val skywars: Boolean, private val protects: (Block) -> Boolean) : Manageable() {
    private val plugin get() = Bukkit.getPluginManager().getPlugin("super-smash-mobs-brawl")!!
    private val world: World? get() = game.worldManager.getWorld()?.world
    private val shot = NamespacedKey("ssm", "loot_shot")

    /** Where each fighter last stood on ground that will still be there: what a Safe Teleport goes back to. */
    private val lastGround = HashMap<UUID, Location>()
    private val lastUse = HashMap<UUID, Int>()
    private class Burn(val by: UUID?, var until: Int)
    private val burning = HashMap<UUID, Burn>()
    private class Fire(val by: UUID, val until: Int)
    private val fires = HashMap<Block, Fire>()
    /** Something in the air that is moved by this class and not by the game: a thrown TNT, a fireball. */
    private class Thrown(val by: Player, var at: Location, val speed: Vector, val gravity: Double, val display: Entity, val land: (Location) -> Unit) { var age = 0 }
    private val thrown = ArrayList<Thrown>()
    /** A thrown TNT: a real one, lit, flying by the game's own rules. [last] is where it was a tick ago (one that has stopped has met something). */
    private class Tnt(val by: Player, val entity: org.bukkit.entity.TNTPrimed, var last: Location) { var age = 0 }
    private val tnts = ArrayList<Tnt>()
    /** An Ice Bridge being laid: its blocks from the near end, and how many go down a tick. */
    private class Laying(val blocks: ArrayDeque<Block>, val aTick: Int)
    private val laying = ArrayList<Laying>()
    /** The blocks that are an Ice Bridge just now, and the tick each is water under the bridge again. */
    private val iced = HashMap<Block, Int>()
    /** A bot holding a held thing on somebody, until a tick. */
    private class Hold(val loot: Loot, val target: Player, val until: Int)
    private val holds = HashMap<UUID, Hold>()
    private val told = HashMap<UUID, Int>()
    private var ticks = 0

    private fun mine(p: Player) = game.allPlayers().any { it.uniqueId == p.uniqueId } && !game.connectionManager.isDisconnected(p)
    private fun playing(p: Player) = mine(p) && game.getState() == MinigameState.IN_PROGRESS && p.gameMode == GameMode.SURVIVAL &&
        !game.respawnManager.isRespawning(p) && p.world == world
    fun enemies(of: Player): List<Player> = game.allPlayers().mapNotNull { it.player }.filter { it != of && playing(it) && !game.arePlayersOnSameTeam(of, it) }
    private fun tell(player: Player, text: String) {
        if (!BotManager.isBot(player)) player.sendMessage(Component.text("Item> ", NamedTextColor.BLUE).append(Component.text(text, NamedTextColor.GRAY)))
    }
    private fun log(text: String) { if (BotManager.debug) plugin.logger.info("[loot] $text") }
    private fun locked(item: ItemStack?) = !ChestLoot.free(item)

    override fun setup() {
        // The inventory is the player's own here (the user, 2026-12-01: "You cant move any items in
        // your inventory you should be able to"). What the kit gave, an ability's tool or the
        // compass, goes wherever in it the player likes and nowhere else: not into a chest, not onto
        // the ground, not on the head or into the other hand.
        listeners.add(event<InventoryClickEvent> {
            val player = whoClicked as? Player ?: return@event
            if (!mine(player) || !ChestLoot.freeInventory(player)) return@event
            // (Nothing is crafted: the planks are for building.)
            if (slotType == InventoryType.SlotType.CRAFTING || slotType == InventoryType.SlotType.RESULT) { isCancelled = true; return@event }
            // One of the thirty-six slots of the player's own: the only place a kit's thing may be put.
            val own = clickedInventory == player.inventory && slot in 0..35
            val swapped = when (click) {
                ClickType.NUMBER_KEY -> player.inventory.getItem(hotbarButton)
                ClickType.SWAP_OFFHAND -> player.inventory.itemInOffHand
                else -> null
            }
            // (Armor the kit put on and marked as its own, a Villager's art: it comes off and goes back on like any armor, and goes nowhere else.)
            fun keptArmor(item: ItemStack?) = item != null && locked(item) && LootRules.armorSlot(item.type.name) >= 0
            val onBody = clickedInventory == player.inventory && slot in 36..39
            val stays = when {
                locked(swapped) -> own
                locked(cursor) -> own || (onBody && keptArmor(cursor))
                !locked(currentItem) -> true
                onBody && keptArmor(currentItem) -> click != ClickType.DROP && click != ClickType.CONTROL_DROP && click != ClickType.SWAP_OFFHAND
                !own -> false
                click == ClickType.DROP || click == ClickType.CONTROL_DROP || click == ClickType.SWAP_OFFHAND -> false
                // A shift-click sends a thing to the other half of the inventory, unless there is a chest open (then into that) or it is worn (then onto the body).
                click.isShiftClick -> view.topInventory.type == InventoryType.CRAFTING && (currentItem?.type?.equipmentSlot == EquipmentSlot.HAND || keptArmor(currentItem))
                else -> true
            }
            if (!stays) isCancelled = true
        })
        listeners.add(event<org.bukkit.event.inventory.InventoryDragEvent> {
            val player = whoClicked as? Player ?: return@event
            if (!mine(player) || !ChestLoot.freeInventory(player) || !locked(oldCursor)) return@event
            if (rawSlots.any { raw -> view.getInventory(raw) != player.inventory || view.convertSlot(raw) !in 0..35 }) isCancelled = true
        })
        // Shut with a kit's thing still on the cursor: the game would put it back, or drop it with the
        // inventory full, and a tool is not dropped. It goes back in, and a found thing makes room if one must.
        listeners.add(event<org.bukkit.event.inventory.InventoryCloseEvent> {
            val player = player as? Player ?: return@event
            val held = view.cursor
            if (!mine(player) || held.type.isAir || !locked(held)) return@event
            view.setCursor(null)
            if (player.inventory.firstEmpty() < 0) (0..35).firstOrNull { !locked(player.inventory.getItem(it)) }?.let { slot ->
                player.inventory.getItem(slot)?.let { player.world.dropItemNaturally(player.location.add(0.0, 0.5, 0.0), it) }
                player.inventory.setItem(slot, null)
            }
            player.inventory.addItem(held)
        })
        listeners.add(event<PlayerSwapHandItemsEvent> {
            if (mine(player) && (locked(mainHandItem) || locked(offHandItem))) isCancelled = true
        })
        // Thrown away, and picked up again by whoever comes by. (Everywhere else in this game nothing is ever dropped or picked up.)
        listeners.add(event<PlayerDropItemEvent>(priority = EventPriority.HIGHEST) {
            if (playing(player) && !locked(itemDrop.itemStack)) isCancelled = false
        })
        listeners.add(event<EntityPickupItemEvent>(priority = EventPriority.HIGHEST) {
            val player = entity as? Player ?: return@event
            // (Not a bot: walking over a thing would put it in its inventory whether it had any use for
            // it or not, and one ended a match carrying two tridents and somebody else's leggings. A
            // bot picks up what it wants, as it takes what it wants out of a chest: ChestGame.lootNear.)
            if (BotManager.isBot(player) && player.uniqueId !in BotManager.standIns) return@event
            if (playing(player) && !locked(item.itemStack)) isCancelled = false
        })
        // What somebody had on them lies where they fell, as in any Skywars or Survival Games.
        listeners.add(event<BrawlDeathEvent>(priority = EventPriority.LOWEST) {
            if (!mine(player) || player.world != world) return@event
            // (What a Smash Crystal had put away for them, the hotbar under a form, is theirs to drop too.)
            SmashService.session(player)?.settle()
            val voidLevel = game.worldManager.getWorld()?.data?.voidLevel ?: -64.0
            val inventory = player.inventory
            for (slot in 0 until inventory.size) {
                val item = inventory.getItem(slot) ?: continue
                if (ChestLoot.of(item) == null && item.itemMeta?.persistentDataContainer?.has(ChestGame.BUILDING, PersistentDataType.BYTE) != true) continue
                inventory.setItem(slot, null)
                if (player.location.y > voidLevel + 2) player.world.dropItemNaturally(player.location.add(0.0, 0.5, 0.0), item)
            }
            lastGround.remove(player.uniqueId); burning.remove(player.uniqueId)
        })

        // A special item is used with the right mouse button, and is never put down as the block it looks like.
        listeners.add(event<PlayerInteractEvent>(priority = EventPriority.LOW) {
            if (hand != EquipmentSlot.HAND || !mine(player)) return@event
            val held = item ?: return@event
            val loot = ChestLoot.of(held) ?: return@event
            if (loot.kind != LootRules.Kind.SPECIAL && loot != Loot.FIRE_CHARGE) return@event
            // (A click on a chest opens the chest, whatever is in the hand: it is not a use of the thing as well.)
            if (action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK && clickedBlock?.type in setOf(Material.CHEST, Material.TRAPPED_CHEST, Material.ENDER_CHEST)) return@event
            setUseInteractedBlock(org.bukkit.event.Event.Result.DENY)
            // (What is held is raised, as a kit's sword is for an ability that is held: that is how the game knows the button is still down.)
            val keeps = loot in LootRules.HELD && action.isRightClick && playing(player)
            setUseItemInHand(if (keeps) org.bukkit.event.Event.Result.ALLOW else org.bukkit.event.Event.Result.DENY)
            if (!action.isRightClick || !playing(player)) return@event
            if (keeps) pulse(player, player.inventory.heldItemSlot)
            else if (use(player, loot)) spend(player, held)
        })
        // An Ice Bridge is ice, which melts in the light by itself: not while it is a bridge.
        listeners.add(event<org.bukkit.event.block.BlockFadeEvent> { if (block in iced) isCancelled = true })
        // A thrown TNT goes off when this says so, and as this says: never by its own fuse.
        listeners.add(event<org.bukkit.event.entity.ExplosionPrimeEvent> { if (tnts.any { it.entity == entity }) isCancelled = true })

        // Bows and what is thrown: the arrow, ball or trident is the game's own; what it does to whoever it hits is this game's.
        listeners.add(event<EntityShootBowEvent> {
            val player = entity as? Player ?: return@event
            val loot = ChestLoot.of(bow) ?: return@event
            if (!playing(player)) { isCancelled = true; return@event }
            val damage = if (loot == Loot.CROSSBOW) LootRules.BOLT_DAMAGE else LootRules.arrowDamage(force.toDouble())
            projectile.persistentDataContainer.set(shot, PersistentDataType.DOUBLE, damage)
            (projectile as? AbstractArrow)?.pickupStatus = AbstractArrow.PickupStatus.DISALLOWED
        })
        listeners.add(event<ProjectileLaunchEvent> {
            val player = entity.shooter as? Player ?: return@event
            if (!mine(player)) return@event
            val item = when (val e = entity) {
                is Trident -> e.itemStack
                is ThrowableProjectile -> e.item
                is FishHook -> player.inventory.itemInMainHand.takeIf { ChestLoot.of(it) == Loot.FISHING_ROD } ?: player.inventory.itemInOffHand
                else -> return@event
            }
            val loot = ChestLoot.of(item) ?: return@event
            if (!playing(player)) { isCancelled = true; return@event }
            val damage = when (loot) {
                Loot.TRIDENT -> LootRules.TRIDENT_THROWN
                Loot.EGGS, Loot.SNOWBALLS -> LootRules.PELLET_DAMAGE
                else -> 0.0
            }
            entity.persistentDataContainer.set(shot, PersistentDataType.DOUBLE, damage)
        })
        listeners.add(event<PlayerEggThrowEvent> { if (mine(player)) isHatching = false })
        listeners.add(event<ProjectileHitEvent> {
            val damage = entity.persistentDataContainer.get(shot, PersistentDataType.DOUBLE) ?: return@event
            val shooter = entity.shooter as? Player
            val victim = hitEntity as? Player
            if (entity is Trident) {
                // A thrown trident is on the ground where it came down, for whoever gets to it first.
                val trident = entity as Trident
                trident.world.dropItem(trident.location, trident.itemStack)
                trident.remove()
            }
            if (victim == null) {
                // (An arrow in a wall is gone in a moment: nobody picks arrows up here.)
                if (entity is AbstractArrow && entity !is Trident) Bukkit.getScheduler().runTaskLater(plugin, Runnable { entity.remove() }, 60L)
                return@event
            }
            if (shooter == null || !playing(shooter) || victim !in enemies(shooter)) { if (entity !is FishHook) isCancelled = true; return@event }
            val health = victim.health
            when (entity) {
                is FishHook -> {
                    // The hook itself is a shove, as it was in the game these kits come from; reeling in is the game's own pull.
                    CombatLogService.recordKnockback(victim, shooter, "Fishing Rod")
                    victim.doKnockback(0.9, 2.0, health, shooter.location.toVector(), null)
                    return@event
                }
                is AbstractArrow -> {
                    isCancelled = true
                    hit(victim, shooter, damage, if (entity is Trident) "Trident" else "Bow", 1.0, shooter.location)
                    if (entity !is Trident) entity.remove()
                }
                else -> if (damage > 0) hit(victim, shooter, damage, if (entity.type.name == "EGG") "Egg" else "Snowball", LootRules.PELLET_KNOCKBACK, shooter.location)
            }
        })

        // Food is eaten as food is: the hunger bar is the game's own. A golden apple's extra hearts and healing are set here.
        listeners.add(event<PlayerItemConsumeEvent>(priority = EventPriority.HIGH) {
            val loot = ChestLoot.of(item) ?: return@event
            if (!playing(player)) { isCancelled = true; return@event }
            val eater = player
            if (loot == Loot.GOLDEN_APPLE || loot == Loot.ENCHANTED_GOLDEN_APPLE)
                Bukkit.getScheduler().runTask(plugin, Runnable { if (eater.isOnline && playing(eater)) apple(eater, loot == Loot.ENCHANTED_GOLDEN_APPLE) })
        })

        // A fire lit with flint and steel burns for a few seconds, and whoever stands in it burns with it.
        listeners.add(event<BlockIgniteEvent> {
            val lighter = player ?: return@event
            if (cause != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL || !mine(lighter)) return@event
            if (!playing(lighter) || block.world != world) { isCancelled = true; return@event }
            fires[block] = Fire(lighter.uniqueId, ticks + FIRE_TICKS)
        })

        runnables.add(repeatingTask(1) { tick() })
    }

    private fun spend(player: Player, held: ItemStack) {
        val hand = player.inventory.itemInMainHand
        if (ChestLoot.of(hand) != ChestLoot.of(held)) return
        if (hand.amount <= 1) player.inventory.setItemInMainHand(ItemStack.empty()) else { hand.amount -= 1; player.inventory.setItemInMainHand(hand) }
    }

    /** [by] hurts [victim] with something out of a chest. */
    private fun hit(victim: Player, by: Player, damage: Double, source: String, knockback: Double, from: Location, type: BrawlDamageType = BrawlDamageType.Projectile, ignoreArmor: Boolean = false) {
        val health = victim.health
        val event = BrawlDamageEvent(victim, Damager.DamagerLivingEntity(by), damage, damageType = type, sourceName = source, ignoreArmor = ignoreArmor, hitSound = true)
        event.callEvent()
        if (event.appliedDamage > 0 && knockback > 0 && victim.isValid && playing(victim)) victim.doKnockback(knockback, damage, health, from.toVector(), null)
    }

    // ------------------------------------------------------------------ every tick

    private fun tick() {
        val here = world ?: return
        if (game.getState() != MinigameState.IN_PROGRESS) return
        ticks++
        // What is in the air.
        // (Over a copy of each list, here and below: what a thing does when it lands or goes off can
        // end the match, and the end of the match empties these lists. Going through the lists
        // themselves, the tick after such a hit failed with the list changed under it, 2026-12-01.)
        for (t in thrown.toList()) {
            t.age++
            val step = t.speed.clone()
            val length = step.length()
            val direction = step.clone().normalize()
            var end: Location? = null
            here.rayTraceBlocks(t.at, direction, length, FluidCollisionMode.NEVER, true)?.hitPosition?.let { end = it.toLocation(here) }
            val reach = end?.distance(t.at) ?: length
            for (enemy in enemies(t.by)) {
                val box = (enemy.disguise?.boundingBox ?: enemy.boundingBox).clone().expand(0.35)
                val where = if (box.contains(t.at.toVector())) t.at.toVector() else box.rayTrace(t.at.toVector(), direction, reach)?.hitPosition ?: continue
                if (end == null || where.distance(t.at.toVector()) <= reach) end = where.toLocation(here)
            }
            val voidLevel = game.worldManager.getWorld()?.data?.voidLevel ?: -64.0
            if (end != null || t.age > 100 || t.at.y < voidLevel - 4) {
                thrown.remove(t); t.display.remove()
                (end ?: t.at.takeIf { t.age > 100 })?.let(t.land)
                continue
            }
            t.at.add(step)
            t.speed.setY(t.speed.y - t.gravity)
            t.display.teleport(t.at)
            if (t.gravity == 0.0) {
                here.spawnParticle(Particle.FLAME, t.at, 6, 0.25, 0.25, 0.25, 0.01)
                here.spawnParticle(Particle.SMOKE, t.at, 2, 0.2, 0.2, 0.2, 0.0)
            }
        }
        // A thrown TNT goes off on what it meets: the ground, a wall, somebody of the other side.
        for (t in tnts.toList()) {
            t.age++
            if (!t.entity.isValid) { tnts.remove(t); continue }
            val at = t.entity.location
            val voidLevel = game.worldManager.getWorld()?.data?.voidLevel ?: -64.0
            if (at.y < voidLevel - 4) { t.entity.remove(); tnts.remove(t); continue }
            val middle = at.toVector().add(Vector(0.0, 0.5, 0.0))
            val stopped = t.age > 2 && at.distanceSquared(t.last) < 0.0025
            @Suppress("DEPRECATION")
            // (Water and lava are met too: one that came down in a lake floated there until its time was up.)
            val met = t.entity.isOnGround || stopped || t.age > 120 || t.entity.isInWater || at.block.isLiquid ||
                enemies(t.by).any { (it.disguise?.boundingBox ?: it.boundingBox).clone().expand(0.5).contains(middle) }
            if (met) {
                tnts.remove(t); t.entity.remove()
                log("${BotManager.displayNameOf(t.by)}'s TNT went off after ${t.age} ticks in the air")
                explode(t.by, at.add(0.0, 0.5, 0.0))
                continue
            }
            t.last = at
        }
        // Ice Bridges being laid, a block or two a tick, each with ice's own sound and bits.
        if (laying.isNotEmpty()) laying.removeIf { bridge ->
            repeat(bridge.aTick) { bridge.blocks.removeFirstOrNull()?.let { block -> if (icy(block)) here.playEffect(block.location, org.bukkit.Effect.STEP_SOUND, Material.ICE) } }
            bridge.blocks.isEmpty()
        }
        if (ticks % 20 == 0 && iced.isNotEmpty()) iced.entries.removeIf { ticks > it.value }
        // What is held: a use every few ticks for as long as a player's button is down, or for as long as a bot means to.
        for (p in game.allPlayers().mapNotNull { it.player }) {
            if (!p.isHandRaised || !playing(p) || (BotManager.isBot(p) && p.uniqueId !in BotManager.standIns)) continue
            if (ChestLoot.of(p.inventory.itemInMainHand) in LootRules.HELD) pulse(p, p.inventory.heldItemSlot)
        }
        for ((id, hold) in holds.entries.toList()) {
            val bot = Bukkit.getPlayer(id)
            val slot = bot?.takeIf { playing(it) && playing(hold.target) && ticks <= hold.until }
                ?.let { (0 until it.inventory.size).firstOrNull { s -> ChestLoot.of(it.inventory.getItem(s)) == hold.loot } }
            if (bot == null || slot == null) { holds.remove(id); continue }
            val aim = hold.target.location.add(0.0, 1.0, 0.0).toVector().subtract(bot.eyeLocation.toVector())
            pulse(bot, slot, aim.takeIf { it.lengthSquared() > 1e-4 }, hold.target)
        }
        if (ticks % 5 != 0) return
        val standing = game.allPlayers().mapNotNull { it.player }.filter(::playing)
        if (ticks % 10 == 0) standing.forEach(ChestLoot::stampTools)
        for (p in standing) {
            // Ground that will still be there: not an Ice Bridge, and not the edge of the world.
            if (p.isOnGround) {
                val under = here.getBlockAt(floor(p.location.x).toInt(), floor(p.location.y - 0.2).toInt(), floor(p.location.z).toInt())
                if (under.type.isSolid && under.type != Material.ICE) lastGround[p.uniqueId] = p.location.clone()
            }
            // In a fire somebody lit.
            val fire = fires[p.location.block] ?: fires[p.location.block.getRelative(0, -1, 0)]
            if (fire != null) ignite(p, 3, Bukkit.getPlayer(fire.by)?.takeIf { it != p && it in enemies(p) })
        }
        if (fires.isNotEmpty()) fires.entries.removeIf { (block, fire) ->
            val out = ticks >= fire.until || (block.type != Material.FIRE && block.type != Material.SOUL_FIRE)
            if (out && (block.type == Material.FIRE || block.type == Material.SOUL_FIRE)) block.type = Material.AIR
            out
        }
        // (A copy here too: the burn that kills the last but one ends the match.)
        if (ticks % 20 == 0) for ((id, burn) in burning.entries.toList()) {
            val victim = Bukkit.getPlayer(id)
            if (victim == null || !playing(victim) || ticks >= burn.until || victim.fireTicks <= 0) { victim?.takeIf { ticks >= burn.until }?.fireTicks = 0; burning.remove(id); continue }
            val by = burn.by?.let(Bukkit::getPlayer)?.takeIf { playing(it) }
            BrawlDamageEvent(victim, by?.let { Damager.DamagerLivingEntity(it) } ?: Damager.System, LootRules.BURN_DAMAGE, damageType = BrawlDamageType.Projectile,
                sourceName = "Fire", ignoreArmor = true).callEvent()
        }
    }

    /** Sets [victim] alight for [seconds]; [by] is who gets the credit, if anybody. The kits of fire do not burn. */
    fun ignite(victim: Player, seconds: Int, by: Player?) {
        if (KitService.getKitForPlayer(victim)?.id in FIREPROOF) return
        victim.fireTicks = maxOf(victim.fireTicks, seconds * 20)
        val until = ticks + seconds * 20
        val burn = burning[victim.uniqueId]
        if (burn == null) burning[victim.uniqueId] = Burn(by?.uniqueId, until) else burn.until = maxOf(burn.until, until)
    }

    /** A golden apple, eaten: hearts over the bar and a few seconds of healing, and no more than that for the enchanted one's four effects. */
    fun apple(player: Player, enchanted: Boolean) {
        listOf(PotionEffectType.ABSORPTION, PotionEffectType.REGENERATION, PotionEffectType.RESISTANCE, PotionEffectType.FIRE_RESISTANCE).forEach(player::removePotionEffect)
        val hearts = if (enchanted) LootRules.ENCHANTED_SHIELD else LootRules.APPLE_SHIELD
        val seconds = if (enchanted) LootRules.ENCHANTED_HEAL_SECONDS else LootRules.APPLE_HEAL_SECONDS
        // (An absorption effect of level n is 4n health points over the bar.)
        player.addPotionEffect(PotionEffect(PotionEffectType.ABSORPTION, 2400, (hearts / 4).toInt() - 1, false, false, true))
        player.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, seconds * 20, 1, false, false, true))
    }

    // ------------------------------------------------------------------ the special items

    /**
     * [player] uses [loot]. False when nothing came of it and the item is kept. A bot has no
     * crosshair to aim with: it says how a thing is thrown or shot ([aim]: the TNT's whole throw,
     * the way a fireball, the staff's fire or the tornado's gust goes) and who a Magnet is for
     * ([target]).
     */
    fun use(player: Player, loot: Loot, aim: Vector? = null, target: Player? = null): Boolean {
        val gap = if (loot in LootRules.HELD) LootRules.HOLD_TICKS else LootRules.USE_GAP_TICKS
        if (ticks - (lastUse[player.uniqueId] ?: -100) < gap) return false
        val used = when (loot) {
            Loot.ICE_BRIDGE -> iceBridge(player)
            Loot.SAFE_TELEPORT -> safeTeleport(player)
            Loot.INFERNO_STAFF -> inferno(player, aim)
            Loot.THROWABLE_TNT -> throwTnt(player, aim)
            Loot.POCKET_TORNADO -> tornado(player, aim)
            Loot.MAGNET -> magnet(player, target)
            Loot.REVERSE_MAGNET -> repel(player)
            Loot.FIRE_CHARGE -> fireball(player, aim)
            else -> false
        }
        if (used) {
            lastUse[player.uniqueId] = ticks
            CombatLogService.abilityUsed(player, loot.title ?: loot.id)
            if (loot !in LootRules.HELD) log("${BotManager.displayNameOf(player)} used ${loot.title ?: loot.id}")
        }
        return used
    }

    /**
     * One use of the held thing in [slot], if it is time for one: what it does, and one off what
     * it has left. A player's goes for as long as the button is down ([tick]); a bot's for as long
     * as it means to ([hold]).
     */
    private fun pulse(player: Player, slot: Int, aim: Vector? = null, target: Player? = null) {
        val loot = ChestLoot.of(player.inventory.getItem(slot))?.takeIf { it in LootRules.HELD } ?: return
        if (!use(player, loot, aim, target)) return
        val left = ChestLoot.spend(player, slot)
        if (left == LootRules.HELD_USES - 1) log("${BotManager.displayNameOf(player)} began on ${loot.title ?: loot.id}")
        if (left == 0) log("${BotManager.displayNameOf(player)} used up ${loot.title ?: loot.id}")
        if (!BotManager.isBot(player)) dev.betrix.superSmashMobsBrawl.services.EnergyHud.message(player,
            Component.text("${loot.title ?: loot.id}: ", NamedTextColor.WHITE).append(Component.text(if (left > 0) "$left uses left" else "used up", NamedTextColor.YELLOW)))
    }

    /** A bot holds [loot] on [target] for [forTicks]: a use every few ticks, as a player's held button gives. False if it has no such thing. */
    fun hold(bot: Player, loot: Loot, target: Player, forTicks: Int = 32): Boolean {
        if (loot !in LootRules.HELD || (0 until bot.inventory.size).none { ChestLoot.of(bot.inventory.getItem(it)) == loot }) return false
        holds[bot.uniqueId] = Hold(loot, target, ticks + forTicks)
        return true
    }

    /** Where somebody shoots: where a player is looking, or where a bot says ([aim]). */
    private fun front(player: Player, aim: Vector?): Vector = (aim ?: player.eyeLocation.direction).clone().normalize()

    /** The other side's fighters inside what [player] shoots [reach] blocks out along [dir] and [arc] degrees to each side of it, in plain sight. */
    private fun inFront(player: Player, dir: Vector, reach: Double, arc: Double): List<Player> {
        val eye = player.eyeLocation.toVector()
        return enemies(player).filter { enemy ->
            val to = enemy.location.add(0.0, 1.0, 0.0).toVector().subtract(eye)
            val far = to.length()
            LootRules.inCone(far, if (far < 1e-3) 0.0 else Math.toDegrees(dir.angle(to).toDouble()), reach, arc) && player.hasLineOfSight(enemy)
        }
    }

    private fun icy(block: Block): Boolean {
        if (protects(block) || (block.type.isSolid && block.type != Material.ICE)) return false
        if (!SmashService.arena(game).temporaryBlock(block, Material.ICE, LootRules.ICE_SECONDS * 20)) return false
        iced[block] = ticks + LootRules.ICE_SECONDS * 20 + 5
        return true
    }

    /**
     * An Ice Bridge is the Snowman's Ice Path (the user, 2026-12-01: "the ice bridge is supposed to
     * like like the ice bridge from the snowman kit"): ice, three blocks wide, laid a block at a
     * time away from whoever made it, each breaking into being with ice's own sound and bits, along
     * where they are looking (up or down no steeper than one in one; looking about level is level).
     * It was packed ice, two wide, all there at once.
     */
    private fun iceBridge(player: Player): Boolean {
        val from = player.location
        val look = from.direction
        val flat = kotlin.math.hypot(look.x, look.z)
        if (flat < 1e-3) { tell(player, "Look where the Ice Bridge is to go."); return false }
        val dir = Vector(look.x, if (kotlin.math.abs(from.pitch) < 15f) 0.0 else look.y.coerceIn(-flat, flat), look.z).normalize()
        // (Three lines side by side along the map's own grid, as the Snowman's: no gaps between them whichever way it runs.)
        val beside = if (kotlin.math.abs(look.x) > kotlin.math.abs(look.z)) Vector(0, 0, 1) else Vector(1, 0, 0)
        val cells = LinkedHashSet<Block>()
        for (offset in listOf(0.0, 1.0, -1.0)) {
            val at = from.clone().add(beside.clone().multiply(offset)).subtract(0.0, 1.0, 0.0).subtract(dir.clone().multiply(2.0))
            var far = 0.0
            while (far < LootRules.ICE_LENGTH) {
                far += 0.2
                at.add(dir.clone().multiply(0.2))
                val block = at.block
                if (!block.type.isSolid && !protects(block)) cells += block
            }
        }
        if (cells.isEmpty()) { tell(player, "There is no room for an Ice Bridge here."); return false }
        val middle = from.clone().add(0.0, -0.5, 0.0)
        laying += Laying(ArrayDeque(cells.sortedBy { it.location.add(.5, .5, .5).distanceSquared(middle) }), 2)
        from.world.playSound(from, Sound.BLOCK_GLASS_BREAK, 1f, 1.6f)
        return true
    }

    /** An Ice Bridge as a bot lays one: over the blocks of the bridge it had planned, from its end of it. */
    fun iceOver(cells: List<ChestRules.Cell>): Int {
        val here = world ?: return 0
        // (As wide as a player's: the block beside each, where there is nothing.)
        val blocks = cells.flatMap { listOf(here.getBlockAt(it.x, it.y, it.z), here.getBlockAt(it.x + 1, it.y, it.z)) }.filter { !it.type.isSolid && !protects(it) }
        if (blocks.isEmpty()) return 0
        laying += Laying(ArrayDeque(blocks), 4)
        cells.firstOrNull()?.let { here.playSound(Location(here, it.x + .5, it.y + 1.0, it.z + .5), Sound.BLOCK_GLASS_BREAK, 1f, 1.6f) }
        return blocks.size
    }

    private fun safeTeleport(player: Player): Boolean {
        val to = lastGround[player.uniqueId]?.takeIf { it.world == player.world }
        if (to == null) { tell(player, "You have not stood on solid ground yet."); return false }
        val at = to.clone().apply { yaw = player.location.yaw; pitch = player.location.pitch }
        player.world.spawnParticle(Particle.PORTAL, player.location.add(0.0, 1.0, 0.0), 40, 0.3, 0.6, 0.3, 0.2)
        player.velocity = Vector(0, 0, 0)
        player.fallDistance = 0f
        player.teleport(at)
        player.world.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f)
        player.world.spawnParticle(Particle.PORTAL, at.clone().add(0.0, 1.0, 0.0), 40, 0.3, 0.6, 0.3, 0.2)
        return true
    }

    /** Where a Safe Teleport would put [player] (a bot knows where it last stood, as a player does). */
    fun safeGround(player: Player): Location? = lastGround[player.uniqueId]

    /** For a test: [player] may use the next special item at once. */
    fun rest(player: Player) { lastUse.remove(player.uniqueId) }

    /** One use of the staff: fire shot out in front, and whoever it reaches is hurt a little and alight. */
    private fun inferno(player: Player, aim: Vector?): Boolean {
        val dir = front(player, aim)
        val from = player.eyeLocation.add(dir.clone().multiply(0.7)).subtract(0.0, 0.25, 0.0)
        val random = java.util.concurrent.ThreadLocalRandom.current()
        // (A particle sent with no count and a direction goes that way at that speed: the flames fly out as a stream.)
        repeat(12) {
            val way = dir.clone().add(Vector(random.nextDouble(-.13, .13), random.nextDouble(-.1, .1), random.nextDouble(-.13, .13)))
            from.world.spawnParticle(Particle.FLAME, from, 0, way.x, way.y, way.z, random.nextDouble(0.65, 1.1))
        }
        from.world.spawnParticle(Particle.SMALL_FLAME, from, 3, 0.1, 0.1, 0.1, 0.02)
        if (ticks % (LootRules.HOLD_TICKS * 2) < LootRules.HOLD_TICKS) from.world.playSound(from, Sound.ENTITY_BLAZE_SHOOT, 0.45f, 1.5f)
        for (enemy in inFront(player, dir, LootRules.INFERNO_REACH, LootRules.INFERNO_ARC)) {
            hit(enemy, player, LootRules.INFERNO_DAMAGE, "Inferno Staff", 0.0, player.location)
            if (playing(enemy)) ignite(enemy, LootRules.INFERNO_BURNS, player)
        }
        return true
    }

    /** One use of the tornado: a gust blown out in front, and whoever is in it goes along it and up. */
    private fun tornado(player: Player, aim: Vector?): Boolean {
        val dir = front(player, aim)
        val from = player.eyeLocation.add(dir.clone().multiply(0.7)).subtract(0.0, 0.2, 0.0)
        val right = dir.clone().crossProduct(Vector(0, 1, 0)).let { if (it.lengthSquared() < 1e-4) Vector(1, 0, 0) else it.normalize() }
        val up = right.clone().crossProduct(dir).normalize()
        val random = java.util.concurrent.ThreadLocalRandom.current()
        repeat(8) {
            val way = dir.clone().add(Vector(random.nextDouble(-.2, .2), random.nextDouble(-.12, .12), random.nextDouble(-.2, .2)))
            from.world.spawnParticle(Particle.CLOUD, from, 0, way.x, way.y, way.z, random.nextDouble(0.5, 0.9))
        }
        // The twist of it: a spiral that widens as it goes out and turns with every use.
        for (k in 1..10) {
            val far = k * 1.0; val angle = ticks * 0.7 + k * 1.3; val wide = 0.25 + far * 0.17
            val at = from.clone().add(dir.clone().multiply(far)).add(right.clone().multiply(Math.cos(angle) * wide)).add(up.clone().multiply(Math.sin(angle) * wide))
            from.world.spawnParticle(Particle.CLOUD, at, 1, 0.0, 0.0, 0.0, 0.01)
            from.world.spawnParticle(Particle.CLOUD, at.clone().subtract(right.clone().multiply(Math.cos(angle) * wide * 2)).subtract(up.clone().multiply(Math.sin(angle) * wide * 2)), 1, 0.0, 0.0, 0.0, 0.01)
        }
        if (ticks % (LootRules.HOLD_TICKS * 2) < LootRules.HOLD_TICKS) from.world.playSound(from, Sound.ENTITY_BREEZE_SHOOT, 0.5f, 0.8f)
        val along = Vector(dir.x, 0.0, dir.z).let { if (it.lengthSquared() < 1e-4) Vector(0, 0, 0) else it.normalize().multiply(LootRules.TORNADO_PUSH) }
        for (enemy in inFront(player, dir, LootRules.TORNADO_REACH, LootRules.TORNADO_ARC)) {
            CombatLogService.recordKnockback(enemy, player, "Pocket Tornado")
            enemy.fallDistance = 0f
            enemy.velocity = along.clone().setY(LootRules.TORNADO_LIFT)
            enemy.world.spawnParticle(Particle.CLOUD, enemy.location.add(0.0, 0.3, 0.0), 6, 0.3, 0.1, 0.3, 0.05)
        }
        return true
    }

    /** Whoever of the other side [player] is looking at, near enough and in plain sight, for a Magnet. */
    fun magnetTarget(player: Player): Player? {
        val eye = player.eyeLocation
        val look = eye.direction
        return enemies(player).filter { it.location.distanceSquared(eye) <= LootRules.MAGNET_REACH * LootRules.MAGNET_REACH && player.hasLineOfSight(it) }
            .map { it to Math.toDegrees(look.angle(it.location.add(0.0, 1.0, 0.0).toVector().subtract(eye.toVector())).toDouble()) }
            .filter { it.second <= LootRules.MAGNET_ARC }.minByOrNull { it.second }?.first
    }

    /** Said to [player] no more than once in a couple of seconds, however long the button is held. */
    private fun remind(player: Player, text: String) {
        if (ticks - (told[player.uniqueId] ?: -100) < 50) return
        told[player.uniqueId] = ticks
        tell(player, text)
    }

    /** One use of a Magnet: whoever it is pointed at comes a step nearer, harder the more metal they wear. With nobody there it sparks at nothing and no use goes. */
    private fun magnet(player: Player, chosen: Player? = null): Boolean {
        val target = chosen ?: magnetTarget(player)
        val eye = player.eyeLocation
        val here = player.world
        if (target == null) {
            val look = eye.direction
            for (i in 1..7) here.spawnParticle(Particle.ELECTRIC_SPARK, eye.clone().add(look.clone().multiply(i * 0.8)), 1, 0.06, 0.06, 0.06, 0.0)
            remind(player, "There is nobody in front of you to pull.")
            return false
        }
        val metal = target.inventory.armorContents.count { LootRules.metal(it?.type?.name) }
        val pull = eye.toVector().subtract(target.location.toVector())
        if (pull.lengthSquared() < 1e-4) return false
        pull.normalize().multiply(LootRules.magnetPull(metal))
        pull.setY(maxOf(pull.y, 0.12) + 0.1)
        CombatLogService.recordKnockback(target, player, "Magnet")
        target.fallDistance = 0f
        target.velocity = target.velocity.multiply(0.35).add(pull)
        // The pull is seen: a line of sparks from them to the magnet, a ring round them, and a few at the magnet itself.
        val from = target.location.add(0.0, 1.0, 0.0)
        val line = eye.toVector().subtract(from.toVector())
        val steps = (line.length() / 0.4).toInt().coerceIn(2, 60)
        for (i in 0..steps) {
            val at = from.clone().add(line.clone().multiply(i / steps.toDouble()))
            here.spawnParticle(Particle.ELECTRIC_SPARK, at, 1, 0.04, 0.04, 0.04, 0.0)
            if (i % 3 == 0) here.spawnParticle(Particle.CRIT, at, 1, 0.05, 0.05, 0.05, 0.0)
        }
        for (i in 0 until 12) {
            val angle = i * Math.PI / 6 + ticks * 0.3
            here.spawnParticle(Particle.ENCHANTED_HIT, from.clone().add(Math.cos(angle) * 0.8, 0.0, Math.sin(angle) * 0.8), 1, 0.0, 0.0, 0.0, 0.0)
        }
        here.spawnParticle(Particle.ELECTRIC_SPARK, eye.clone().add(eye.direction.multiply(0.6)), 5, 0.15, 0.15, 0.15, 0.02)
        if (ticks % (LootRules.HOLD_TICKS * 2) < LootRules.HOLD_TICKS) here.playSound(player.location, Sound.BLOCK_BEACON_ACTIVATE, 0.4f, 2f)
        if (ticks - (told[target.uniqueId] ?: -100) >= 60) { told[target.uniqueId] = ticks; tell(target, "${BotManager.displayNameOf(player)} is pulling you in with a Magnet.") }
        return true
    }

    /** One use of a Reverse Magnet: everybody near goes a step further off. With nobody near it rings out at nothing and no use goes. */
    private fun repel(player: Player): Boolean {
        val at = player.location
        val here = at.world
        val near = enemies(player).filter { it.location.distanceSquared(at) <= LootRules.REPEL_REACH * LootRules.REPEL_REACH }
        // A ring of sparks that goes outwards from use to use.
        val radius = 1.2 + ((ticks / LootRules.HOLD_TICKS) % 4) * (LootRules.REPEL_REACH - 1.2) / 3
        for (i in 0 until 30) {
            val angle = i * Math.PI / 15
            val spot = at.clone().add(Math.cos(angle) * radius, 0.9, Math.sin(angle) * radius)
            here.spawnParticle(Particle.ELECTRIC_SPARK, spot, 1, 0.04, 0.2, 0.04, 0.0)
            if (i % 3 == 0) here.spawnParticle(Particle.CRIT, spot, 1, 0.05, 0.1, 0.05, 0.1)
        }
        if (near.isEmpty()) { remind(player, "There is nobody near enough to push."); return false }
        for (enemy in near) {
            val out = enemy.location.toVector().subtract(at.toVector()).setY(0)
            if (out.lengthSquared() < 1e-4) out.setX(1)
            CombatLogService.recordKnockback(enemy, player, "Reverse Magnet")
            enemy.fallDistance = 0f
            enemy.velocity = out.normalize().multiply(LootRules.REPEL_PUSH).setY(LootRules.REPEL_LIFT)
            here.spawnParticle(Particle.ELECTRIC_SPARK, enemy.location.add(0.0, 1.0, 0.0), 8, 0.3, 0.5, 0.3, 0.05)
        }
        if (ticks % (LootRules.HOLD_TICKS * 2) < LootRules.HOLD_TICKS) here.playSound(at, Sound.BLOCK_BEACON_DEACTIVATE, 0.4f, 2f)
        return true
    }

    /** Something this class flies itself: a fireball, as big as one is ([size] times an item lying on the ground). */
    private fun toss(player: Player, material: Material, speed: Vector, gravity: Double, size: Float, land: (Location) -> Unit) {
        val at = player.eyeLocation.add(speed.clone().normalize().multiply(0.9))
        val display = at.world.spawn(at, ItemDisplay::class.java) {
            it.setItemStack(ItemStack.of(material))
            it.itemDisplayTransform = ItemDisplay.ItemDisplayTransform.FIXED
            it.transformation = org.bukkit.util.Transformation(org.joml.Vector3f(), org.joml.Quaternionf(), org.joml.Vector3f(size, size, size), org.joml.Quaternionf())
            // (Turned to whoever looks at it, as the game's own fireballs are, and lit by itself.)
            it.billboard = Display.Billboard.CENTER
            it.brightness = Display.Brightness(15, 15)
            it.teleportDuration = 1
            it.isPersistent = false
        }
        thrown += Thrown(player, at, speed, gravity, display, land)
    }

    /**
     * Throws a TNT where [player] is looking, or as [lob] says (a bot's whole throw, worked out to
     * come down on somebody). It is a real one, lit: the white-flashing block that tumbles through
     * the air, which is how the game these kits come from threw its TNT (and what the user meant by
     * "the throwable tnt looks bad look into how mineplex does it": it was an item's picture moved
     * a step a tick). There it went off when its fuse ran out; here on whatever it meets first, as
     * its tooltip says, and by this game's own blast, never the fuse.
     */
    private fun throwTnt(player: Player, lob: Vector?): Boolean {
        val here = world ?: return false
        val speed = lob ?: player.eyeLocation.direction.multiply(ChestGame.THROW_SPEED).add(Vector(0.0, 0.12, 0.0))
        val at = player.eyeLocation.add(speed.clone().normalize().multiply(0.9)).subtract(0.0, 0.5, 0.0)
        val tnt = runCatching { here.spawn(at, org.bukkit.entity.TNTPrimed::class.java) {
            it.fuseTicks = 600; it.source = player; it.yield = 0f; it.setIsIncendiary(false); it.isPersistent = false
        } }.getOrNull()?.takeIf { it.isValid } ?: return false
        tnt.velocity = speed
        tnts += Tnt(player, tnt, at.clone())
        here.playSound(player.location, Sound.ENTITY_TNT_PRIMED, 1f, 1.2f)
        return true
    }

    private fun explode(by: Player, at: Location) {
        val here = at.world
        here.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1)
        here.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2f, 1f)
        for (enemy in enemies(by)) {
            val share = LootRules.blast(enemy.location.add(0.0, 0.9, 0.0).distance(at), LootRules.TNT_REACH)
            if (share <= 0.0) continue
            hit(enemy, by, LootRules.TNT_DAMAGE * share, "Throwable TNT", LootRules.TNT_KNOCKBACK * share, at, BrawlDamageType.Explosion)
        }
        // The ground it went off on is gone for ten seconds, as after any blast in this game. Not a chest.
        if (game.worldManager.getWorld() == null) return
        val arena = SmashService.arena(game)
        val r = Math.ceil(LootRules.TNT_BREAKS).toInt()
        for (x in -r..r) for (y in -r..r) for (z in -r..r) {
            if (x * x + y * y + z * z > LootRules.TNT_BREAKS * LootRules.TNT_BREAKS) continue
            val block = at.clone().add(x.toDouble(), y.toDouble(), z.toDouble()).block
            if (block.isEmpty || block.type == Material.BEDROCK || block.type == Material.BARRIER || protects(block)) continue
            arena.changeBlock(block, Material.AIR)
        }
    }

    private fun fireball(player: Player, aim: Vector?): Boolean {
        player.world.playSound(player.location, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.3f)
        // (As big as a ghast's: "the fireball is too small", the user, 2026-12-01. It was an item's picture at the size it lies on the ground.)
        toss(player, Material.FIRE_CHARGE, (aim ?: player.eyeLocation.direction).clone().normalize().multiply(1.4), 0.0, FIREBALL_SIZE) { at ->
            at.world.spawnParticle(Particle.EXPLOSION, at, 3, 0.4, 0.4, 0.4, 0.0)
            at.world.spawnParticle(Particle.FLAME, at, 30, 0.6, 0.6, 0.6, 0.05)
            at.world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.5f)
            for (enemy in enemies(player)) {
                val share = LootRules.blast(enemy.location.add(0.0, 0.9, 0.0).distance(at), LootRules.FIREBALL_REACH)
                if (share <= 0.0) continue
                hit(enemy, player, LootRules.FIREBALL_DAMAGE * share, "Fireball", 1.2 * share, at, BrawlDamageType.Explosion)
                if (playing(enemy)) ignite(enemy, 3, player)
            }
        }
        return true
    }

    override fun teardown() {
        super.teardown()
        thrown.forEach { it.display.remove() }
        tnts.forEach { it.entity.remove() }
        thrown.clear(); tnts.clear(); laying.clear(); iced.clear(); holds.clear(); told.clear()
        lastGround.clear(); lastUse.clear(); burning.clear(); fires.clear()
    }

    companion object {
        /** Ticks a fire lit with flint and steel burns. */
        const val FIRE_TICKS = 160
        /** Kits that fire does nothing to (the same three the kits' own fire leaves alone). */
        val FIREPROOF = setOf("blaze", "magma_cube", "enderman")
        /** A fireball in the air, against an item in a frame: about a block across. */
        const val FIREBALL_SIZE = 2.2f
    }
}
