package dev.betrix.superSmashMobsBrawl.abilities

import dev.betrix.superSmashMobsBrawl.disguises.VillagerDisguise
import dev.betrix.superSmashMobsBrawl.extensions.disguise
import gg.flyte.twilight.event.event
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.*
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Vector
import kotlin.random.Random

enum class VillagerArt(val damage: Double, val armor: Double, val speed: Float, val dye: Material) {
    NORMAL(6.0, 5.0, 0.2f, Material.WHITE_DYE),
    BUTCHER(7.0, 4.5, 0.2f, Material.RED_DYE),
    BLACKSMITH(5.0, 7.5, 0.17f, Material.GRAY_DYE),
    SPEEDSTER(4.0, 4.0, 0.3f, Material.LIME_DYE);
    val title get() = when(this) {NORMAL->"Normal";BUTCHER->"Attack";BLACKSMITH->"Defense";SPEEDSTER->"Speed"}
}

class VillagerArtsAbility(player: Player) : ClassicKitAbility("villager_arts", player) {
    var activeArt = VillagerArt.NORMAL
        private set
    var preparedArt = VillagerArt.BUTCHER
        private set
    private val originalSpeed = player.walkSpeed
    private val readyAt=mutableMapOf<VillagerArt,Long>()
    private var generation=0

    override fun setup() {
        super.setup()
        indicator()
        listeners.add(event<PlayerDropItemEvent> {
            if (this.player != this@VillagerArtsAbility.player || !isCorrectItemForAbility(itemDrop.itemStack)) return@event
            isCancelled = true
            applyPreparedArt()
        })
    }

    override fun activate() {
        if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"villager:3"))return
        setCooldown()
        preparedArt = when (preparedArt) {
            VillagerArt.BUTCHER -> VillagerArt.BLACKSMITH
            VillagerArt.BLACKSMITH -> VillagerArt.SPEEDSTER
            else -> VillagerArt.BUTCHER
        }
        indicator()
        player.sendMessage(Component.text("Game> ", NamedTextColor.BLUE)
            .append(Component.text("Prepared ", NamedTextColor.GRAY))
            .append(Component.text(preparedArt.title, NamedTextColor.GREEN))
            .append(Component.text(". Press drop with the shovel to activate.", NamedTextColor.GRAY)))
        player.playSound(player.location, Sound.ENTITY_VILLAGER_AMBIENT, 0.6f, 1.2f)
    }

    fun applyPreparedArt() {
        if (player.gameMode != GameMode.SURVIVAL || game == null) return
        if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"villager:3"))return
        val now=System.currentTimeMillis()
        if(now<readyAt.getOrDefault(preparedArt,0L)) {
            player.sendMessage(Component.text("Recharge> ",NamedTextColor.BLUE).append(
                Component.text("${preparedArt.title} is still recharging.",NamedTextColor.GRAY)))
            return
        }
        dev.betrix.superSmashMobsBrawl.items.ItemService.beginCast(player, id)
        readyAt[preparedArt]=now+15000
        activeArt = preparedArt
        updateAppearance()
        val cast=++generation
        val duration = (200 * itemBoost).toInt()
        val color=when(activeArt) {VillagerArt.BUTCHER->Color.RED;VillagerArt.BLACKSMITH->Color.GRAY;else->Color.LIME}
        dev.betrix.superSmashMobsBrawl.utils.ClassicEffects.fireworkBurst(player.location.add(0.0,1.0,0.0),color)
        loop {
            if(cast!=generation)return@loop false
            if(dev.betrix.superSmashMobsBrawl.smash.SmashService.has(player,"villager:3"))return@loop false
            player.exp=(1.0-it/duration.toDouble()).coerceIn(0.0,1.0).toFloat()
            if(it==duration-40 || it==duration-20)player.playSound(player.location,Sound.ENTITY_EXPERIENCE_ORB_PICKUP,1f,0.3f)
            if(it<duration)true else {
                activeArt=VillagerArt.NORMAL;updateAppearance()
                player.playSound(player.location,Sound.ENTITY_EXPERIENCE_ORB_PICKUP,1f,0.5f)
                false
            }
        }
        player.sendMessage(Component.text("Game> ", NamedTextColor.BLUE)
            .append(Component.text("You activated ", NamedTextColor.GRAY))
            .append(Component.text(activeArt.title, NamedTextColor.GREEN))
            .append(Component.text(".", NamedTextColor.GRAY)))
    }

    fun perfection() {
        generation++;activeArt=VillagerArt.NORMAL
        player.walkSpeed=VillagerArt.SPEEDSTER.speed
        wear(arrayOf(Material.DIAMOND_BOOTS,Material.DIAMOND_LEGGINGS,Material.IRON_CHESTPLATE,Material.AIR))
        showDye(ItemStack.of(Material.MAGENTA_DYE).apply {editMeta {it.displayName(Component.text("Perfection",NamedTextColor.LIGHT_PURPLE))}})
    }
    private fun updateAppearance() {
        player.walkSpeed = activeArt.speed
        val armor = when (activeArt) {
            VillagerArt.NORMAL -> arrayOf(Material.CHAINMAIL_BOOTS, Material.CHAINMAIL_LEGGINGS, Material.CHAINMAIL_CHESTPLATE, Material.AIR)
            VillagerArt.BUTCHER -> arrayOf(Material.GOLDEN_BOOTS, Material.GOLDEN_LEGGINGS, Material.GOLDEN_CHESTPLATE, Material.AIR)
            VillagerArt.BLACKSMITH -> arrayOf(Material.DIAMOND_BOOTS, Material.DIAMOND_LEGGINGS, Material.IRON_CHESTPLATE, Material.AIR)
            VillagerArt.SPEEDSTER -> arrayOf(Material.AIR, Material.AIR, Material.DIAMOND_CHESTPLATE, Material.AIR)
        }
        wear(armor)
        (player.disguise as? VillagerDisguise)?.setArt(activeArt)
        indicator()
    }

    /** Skywars and Survival Games, where the inventory and the armor are the player's own to arrange. */
    private val loose get() = matchMode?.weakened == true
    private val artKey = NamespacedKey("ssm", "villager_art")
    private fun marked(item: ItemStack?) = item?.itemMeta?.persistentDataContainer?.has(artKey, org.bukkit.persistence.PersistentDataType.BYTE) == true
    private fun mark(item: ItemStack) = item.apply { if (!type.isAir) editMeta { it.persistentDataContainer.set(artKey, org.bukkit.persistence.PersistentDataType.BYTE, 1) } }

    /**
     * An art's armor (boots, leggings, chestplate, helmet). In the normal game it is all the
     * Villager wears. In Skywars and Survival Games what was found in a chest and put on stays on,
     * and counts (the user, 2026-12-01, asked what an art should do to it: "Found armour stays"):
     * the art changes the kit's own pieces and covers what is bare. Before that an art took a found
     * diamond helmet off for good. The art's pieces are marked there: they come off and go on like
     * any armor (a found piece is put on in their place), but they are the Villager's and do not
     * leave its inventory (ChestLoot.free), and one that was taken off is gone at the next change
     * of art, so that nobody ends up with a diamond set a piece at a time.
     */
    private fun wear(pieces: Array<Material>) {
        if (!loose) { player.inventory.armorContents = pieces.map { ItemStack.of(it) }.toTypedArray(); return }
        for (slot in 0..35) player.inventory.getItem(slot)?.let { if (marked(it) && !it.type.name.endsWith("_DYE")) player.inventory.setItem(slot, null) }
        val worn = player.inventory.armorContents
        player.inventory.armorContents = Array(4) { i ->
            worn.getOrNull(i)?.takeIf { dev.betrix.superSmashMobsBrawl.minigames.ChestLoot.of(it) != null } ?: mark(ItemStack.of(pieces[i]))
        }
    }

    /**
     * The dye that says which art is on. It has always been the fourth thing in the hotbar, and
     * was written there whatever was in that slot: a Villager's compass, which was put in the same
     * slot (it is in the next one now: MatchCompass), and in Skywars and Survival Games whatever
     * the player had put there. Now it is one marked thing: it is changed where it lies, wherever
     * the player has moved it to, and only before there is one does it go into the fourth slot (or,
     * where that slot may hold something else, into a free one).
     */
    private fun showDye(dye: ItemStack) {
        val inv = player.inventory
        fun open(slot: Int) = inv.getItem(slot).let { it == null || it.type.isAir }
        val has = (0 until inv.size).filter { marked(inv.getItem(it)) && inv.getItem(it)?.type?.name?.endsWith("_DYE") == true }
        has.drop(1).forEach { inv.setItem(it, null) }
        val at = has.firstOrNull() ?: 3.takeIf { !loose || open(3) } ?: (0..35).firstOrNull(::open) ?: return
        inv.setItem(at, mark(dye))
    }

    private fun indicator() {
        showDye(ItemStack.of(activeArt.dye).apply {
            val meta = itemMeta
            meta.displayName(Component.text("${activeArt.title} Art", NamedTextColor.GREEN))
            meta.lore(listOf(Component.text("Prepared: ${preparedArt.title} â€” drop the shovel to activate", NamedTextColor.GRAY)))
            itemMeta = meta
        })
    }
    override fun teardown() {
        player.walkSpeed = originalSpeed
        val inv = player.inventory
        for (slot in 0 until inv.size) if (marked(inv.getItem(slot))) inv.setItem(slot, null)
        super.teardown()
    }
}

class SonicHurrAbility(player: Player) : ClassicKitAbility("sonic_hurr", player) {
    override fun activate() { super.activate(); sonic() }
    fun sonic(multiplier:Double=1.0, extraRange:Double=0.0) {
        val at = player.eyeLocation
        val direction = at.direction
        player.world.playSound(at, Sound.ENTITY_VILLAGER_AMBIENT, 1.5f, 1.2f)
        player.world.spawnParticle(Particle.ANGRY_VILLAGER, at, 1, 0.3, 0.3, 0.3, 0.0)
        val range = upgradedValue("range", 6.0)*multiplier+extraRange
        targets(at, range).forEach { target ->
            val delta = target.eyeLocation.toVector().subtract(at.toVector())
            if (delta.lengthSquared() < 0.01 || delta.normalize().dot(direction) >= 0.55) {
                if (player.hasLineOfSight(target)) hit(target, (metadata.double("damage") ?: 6.0)*multiplier, 2.0*multiplier)
            }
        }
        val right=direction.clone().crossProduct(Vector(0,1,0)).let {if(it.lengthSquared()<.001)Vector(1,0,0)else it.normalize()}
        val up=right.clone().crossProduct(direction).normalize()
        for(step in 0..(range*12).toInt()) {
            val distance=step/12.0;val angle=distance*5
            val point=at.clone().add(direction.clone().multiply(distance))
                .add(right.clone().multiply(kotlin.math.cos(angle)*(.15+distance*.12)))
                .add(up.clone().multiply(kotlin.math.sin(angle)*(.15+distance*.12)))
            player.world.spawnParticle(Particle.CLOUD,point,1,0.0,0.0,0.0,0.0)
        }
    }
}

class TradeScatterAbility(player: Player) : ClassicKitAbility("trade_scatter", player) {
    override fun activate() {
        super.activate()
        val art = (ownerKit?.getAbility("villager_arts") as? VillagerArtsAbility)?.activeArt ?: VillagerArt.NORMAL
        val forward = player.eyeLocation.direction
        val movement = if (art == VillagerArt.BUTCHER || art == VillagerArt.BLACKSMITH) -0.9 else 1.1
        player.velocity = forward.clone().multiply(movement * itemBoost)
        val firing = forward.clone().multiply(if (movement > 0) -1.0 else 1.0)
        val material = when (art) {
            VillagerArt.BUTCHER -> Material.BEEF
            VillagerArt.BLACKSMITH -> Material.IRON_INGOT
            VillagerArt.SPEEDSTER -> Material.FEATHER
            else -> Material.EMERALD
        }
        val hits = mutableMapOf<java.util.UUID, Int>()
        player.world.playSound(player.location, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.5f, 1f)
        repeat(metadata.int("pellets") ?: 12) {
            var at = player.eyeLocation.add(firing)
            val velocity = firing.clone().add(Vector(Random.nextDouble(-0.3, 0.3), Random.nextDouble(-0.3, 0.3), Random.nextDouble(-0.3, 0.3))).normalize().multiply(itemBoost)
            val pellet = item(at, material)
            loop(finish = { remove(pellet) }) { age ->
                if (age >= 25) false
                else {
                    val collision = collision(at, velocity, 0.25)
                    if (collision != null) {
                        collision.second?.let { target ->
                            val count = hits.getOrDefault(target.uniqueId, 0)
                            if (count < 4 && hit(target, metadata.double("damagePerPellet") ?: 1.5, if (count == 0) 1.3 else 0.0, hitSound = false)) {
                                hits[target.uniqueId] = count + 1
                                player.playSound(player.eyeLocation,Sound.ENTITY_EXPERIENCE_ORB_PICKUP,.7f,1.4f)
                            }
                        }
                        false
                    } else {
                        at = at.add(velocity)
                        pellet.teleport(at)
                        pellet.velocity = Vector()
                        val trail=when(art) {VillagerArt.BUTCHER->Particle.FLAME;VillagerArt.BLACKSMITH->Particle.FIREWORK;VillagerArt.SPEEDSTER->Particle.ENCHANT;else->Particle.HAPPY_VILLAGER}
                        at.world.spawnParticle(trail,at,1,0.0,0.0,0.0,0.0)
                        velocity.y -= 0.025
                        true
                    }
                }
            }
        }
    }
}
