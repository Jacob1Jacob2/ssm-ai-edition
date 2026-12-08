package dev.betrix.superSmashMobsBrawl.minigames

import kotlin.random.Random

/**
 * What is in the chests of Skywars and Survival Games, apart from the game itself so that it can
 * be tried without a server.
 *
 * The arena's own items were in them at first. The user, 2026-12-01, with a picture of a chest laid
 * out as an item menu (kept at `bot-testing\chest-items-mockup.webp`): "the point of having
 * different items is so its not super op. So theres only 3 raritys Common 60% Uncommon 30% Rare
 * 10%. Pretty standard like blocks, armor, tools, food etc it wont always be 8 or 16 that number
 * you see thats just around the amount you will get so it could be like 14 or whatever, and then
 * you get to the special items on the bottom". [Loot] is that picture, slot for slot: eight things
 * a row, two rows a rarity.
 *
 * Reworked 2026-12-08 (the user: "the items in skywars and survival games should be reworked
 * because other than the armor upgrades and weapons they kinda suck"; in 123 kills of sixteen test
 * matches 82 were hits by hand, 25 kit abilities, 13 the Inferno Staff, and one a Fireball out of 39
 * thrown, none a TNT out of 24, none a bow, an egg, a snowball, a rod). They took all four parts
 * offered: what is thrown and the special items hit about twice as hard and come in bigger stacks;
 * food heals; three finds that last for as long as they are carried ([UPGRADES]); the rod, the
 * shield, the bows, Safe Teleport and Ice Bridge reworked. Armor and weapons are as they were.
 * Still eight a row and two rows a rarity: raw porkchop, eggs and flint and steel made way for the
 * three new ones, and cooked beef and the rod came down a rarity, the shield and the Fireball too.
 */
object LootRules {
    enum class Rarity(val label: String, val weight: Int) { COMMON("Common", 60), UNCOMMON("Uncommon", 30), RARE("Rare", 10) }

    enum class Kind { BLOCK, ARMOR, WEAPON, TOOL, FOOD, THROWN, AMMO, SPECIAL, UPGRADE, OTHER }

    /**
     * One thing a chest may hold. [material] is the game's own name for what it is made of;
     * [about] is the number in the picture (what a stack of it is, give or take a quarter);
     * [skywarsOnly] is for what is only of use where blocks can be put down and broken; [title]
     * and [text] are a special item's own name and what its tooltip says (the user's words).
     */
    enum class Loot(val material: String, val rarity: Rarity, val kind: Kind, val about: Int = 1, val skywarsOnly: Boolean = false,
                    val title: String? = null, val text: String? = null) {
        // Common, first row
        DIRT("DIRT", Rarity.COMMON, Kind.BLOCK, 16, skywarsOnly = true),
        COBBLESTONE("COBBLESTONE", Rarity.COMMON, Kind.BLOCK, 16, skywarsOnly = true),
        ARROWS("ARROW", Rarity.COMMON, Kind.AMMO, 8),
        LEATHER_HELMET("LEATHER_HELMET", Rarity.COMMON, Kind.ARMOR),
        LEATHER_CHESTPLATE("LEATHER_CHESTPLATE", Rarity.COMMON, Kind.ARMOR),
        LEATHER_LEGGINGS("LEATHER_LEGGINGS", Rarity.COMMON, Kind.ARMOR),
        LEATHER_BOOTS("LEATHER_BOOTS", Rarity.COMMON, Kind.ARMOR),
        OAK_PLANKS("OAK_PLANKS", Rarity.COMMON, Kind.BLOCK, 16, skywarsOnly = true),
        // Common, second row
        CHAINMAIL_HELMET("CHAINMAIL_HELMET", Rarity.COMMON, Kind.ARMOR),
        CHAINMAIL_CHESTPLATE("CHAINMAIL_CHESTPLATE", Rarity.COMMON, Kind.ARMOR),
        CHAINMAIL_LEGGINGS("CHAINMAIL_LEGGINGS", Rarity.COMMON, Kind.ARMOR),
        CHAINMAIL_BOOTS("CHAINMAIL_BOOTS", Rarity.COMMON, Kind.ARMOR),
        RAW_BEEF("BEEF", Rarity.COMMON, Kind.FOOD, 8),
        COOKED_BEEF("COOKED_BEEF", Rarity.COMMON, Kind.FOOD, 4),
        SNOWBALLS("SNOWBALL", Rarity.COMMON, Kind.THROWN, 16),
        FISHING_ROD("FISHING_ROD", Rarity.COMMON, Kind.OTHER),
        // Uncommon, first row
        BOW("BOW", Rarity.UNCOMMON, Kind.WEAPON),
        CROSSBOW("CROSSBOW", Rarity.UNCOMMON, Kind.WEAPON),
        SHIELD("SHIELD", Rarity.UNCOMMON, Kind.OTHER),
        JUMP_CHARM("RABBIT_FOOT", Rarity.UNCOMMON, Kind.UPGRADE, title = "Jump Charm", text = "While you carry it, your double jump is at full strength."),
        IRON_AXE("IRON_AXE", Rarity.UNCOMMON, Kind.WEAPON),
        IRON_PICKAXE("IRON_PICKAXE", Rarity.UNCOMMON, Kind.TOOL, skywarsOnly = true),
        ENDER_PEARLS("ENDER_PEARL", Rarity.UNCOMMON, Kind.THROWN, 8),
        IRON_SWORD("IRON_SWORD", Rarity.UNCOMMON, Kind.WEAPON),
        // Uncommon, second row
        GOLDEN_APPLE("GOLDEN_APPLE", Rarity.UNCOMMON, Kind.FOOD),
        FIRE_CHARGE("FIRE_CHARGE", Rarity.UNCOMMON, Kind.THROWN, 3, title = "Fireball", text = "Click to throw a ball of fire."),
        IRON_HELMET("IRON_HELMET", Rarity.UNCOMMON, Kind.ARMOR),
        IRON_CHESTPLATE("IRON_CHESTPLATE", Rarity.UNCOMMON, Kind.ARMOR),
        IRON_LEGGINGS("IRON_LEGGINGS", Rarity.UNCOMMON, Kind.ARMOR),
        IRON_BOOTS("IRON_BOOTS", Rarity.UNCOMMON, Kind.ARMOR),
        DIAMOND_AXE("DIAMOND_AXE", Rarity.UNCOMMON, Kind.WEAPON),
        DIAMOND_PICKAXE("DIAMOND_PICKAXE", Rarity.UNCOMMON, Kind.TOOL, skywarsOnly = true),
        // Rare, first row
        RECHARGE_CLOCK("CLOCK", Rarity.RARE, Kind.UPGRADE, title = "Recharge Clock", text = "While you carry it, your abilities recharge at normal speed."),
        DIAMOND_HELMET("DIAMOND_HELMET", Rarity.RARE, Kind.ARMOR),
        DIAMOND_CHESTPLATE("DIAMOND_CHESTPLATE", Rarity.RARE, Kind.ARMOR),
        DIAMOND_LEGGINGS("DIAMOND_LEGGINGS", Rarity.RARE, Kind.ARMOR),
        DIAMOND_BOOTS("DIAMOND_BOOTS", Rarity.RARE, Kind.ARMOR),
        ENCHANTED_GOLDEN_APPLE("ENCHANTED_GOLDEN_APPLE", Rarity.RARE, Kind.FOOD),
        HEART_CHARM("HEART_POTTERY_SHERD", Rarity.RARE, Kind.UPGRADE, title = "Heart Charm", text = "While you carry it, you have 2 extra hearts."),
        DIAMOND_SWORD("DIAMOND_SWORD", Rarity.RARE, Kind.WEAPON),
        // Rare, second row: the special items
        TRIDENT("TRIDENT", Rarity.RARE, Kind.WEAPON),
        ICE_BRIDGE("PACKED_ICE", Rarity.RARE, Kind.SPECIAL, 2, title = "Ice Bridge", text = "Click to create an ice bridge in front of you."),
        THROWABLE_TNT("TNT", Rarity.RARE, Kind.SPECIAL, 2, title = "Throwable TNT", text = "Click to throw a TNT that explodes upon impact."),
        SAFE_TELEPORT("NETHER_STAR", Rarity.RARE, Kind.SPECIAL, 2, title = "Safe Teleport", text = "Click to teleport where you were last touching the ground."),
        INFERNO_STAFF("BLAZE_ROD", Rarity.RARE, Kind.SPECIAL, title = "Inferno Staff", text = "Hold right-click to shoot fire in front of you, setting players alight."),
        POCKET_TORNADO("BREEZE_ROD", Rarity.RARE, Kind.SPECIAL, title = "Pocket Tornado", text = "Hold right-click to blow a gust in front of you that launches enemies into the air."),
        MAGNET("IRON_HORSE_ARMOR", Rarity.RARE, Kind.SPECIAL, title = "Magnet",
            text = "Hold right-click in the direction of a nearby player to pull them towards you. The more metal armor they are wearing, the greater the force."),
        REVERSE_MAGNET("GOLDEN_HORSE_ARMOR", Rarity.RARE, Kind.SPECIAL, title = "Reverse Magnet", text = "Hold right-click to push nearby players away from you.");

        val id: String get() = name.lowercase()

        /** Where it is in the item menu: the picture's own slot (the first of each row of nine is the rarity's glass, or the way back). */
        val guideSlot: Int get() = ordinal + 1 + ordinal / ROW

        companion object {
            const val ROW = 8
            fun of(id: String?): Loot? = entries.find { it.id == id }
        }
    }

    /** What may be in a chest of this mode: everything in Skywars; in Survival Games, where nothing is built or dug, not the blocks and pickaxes. */
    fun pool(skywars: Boolean): List<Loot> = Loot.entries.filter { skywars || !it.skywarsOnly }

    /** One thing for a chest: a rarity by its weight, then any of that rarity's things. */
    fun roll(skywars: Boolean, random: Random = Random.Default): Loot {
        val pool = pool(skywars)
        var pick = random.nextInt(Rarity.entries.sumOf { it.weight })
        val rarity = Rarity.entries.first { pick -= it.weight; pick < 0 }
        return pool.filter { it.rarity == rarity }.random(random)
    }

    /**
     * How many of it a stack found in a chest holds: the picture's number, give or take a quarter
     * ("it could be like 14 or whatever"). The two or three of a special item are that many exactly.
     */
    fun amount(loot: Loot, random: Random = Random.Default): Int = when {
        loot.about <= 1 -> 1
        loot.about <= EXACT -> loot.about
        else -> random.nextInt(loot.about * 3 / 4, loot.about * 5 / 4 + 1)
    }
    const val EXACT = 3

    /**
     * What else goes into a chest with [loot]: a bow or a crossbow has arrows beside it, so that
     * the one found is one that can be shot (a bow with no arrows was most bows).
     */
    fun comesWith(loot: Loot): Loot? = if (loot == Loot.BOW || loot == Loot.CROSSBOW) Loot.ARROWS else null

    /**
     * How many things a chest holds, for the item interval picked in Game Settings (the user,
     * 2026-12-01: "Theres hardly any items in there it should be for 120 seconds = 1-2 items,
     * 30 seconds = 3-4, 12 seconds = 5-8, 3 seconds = 9-12"). None with items off.
     */
    fun chestRange(items: Boolean, seconds: Int): IntRange = when {
        !items -> 0..0
        seconds <= 3 -> 9..12
        seconds <= 12 -> 5..8
        seconds <= 30 -> 3..4
        else -> 1..2
    }

    /** The interval a match is played with: the one picked, or for Random (less than 0) one of the four, drawn once. */
    fun interval(seconds: Int, random: Random = Random.Default): Int = if (seconds < 0) INTERVALS.random(random) else seconds
    val INTERVALS = listOf(3, 12, 30, 120)

    fun chestItems(items: Boolean, seconds: Int, random: Random = Random.Default): Int = chestRange(items, seconds).random(random)

    /**
     * Chest Items, the two chest modes' own setting in Other Gamemodes (the user, 2026-12-01, to "give
     * the two chest modes their own items switch": "start with the first 2"). Until then the chests
     * were as full as the Items setting of Game Settings said, and with Items off, which is how the
     * user plays the normal game, they were empty. It is said in the seconds of that setting, so
     * that a chest is filled by the one rule ([chestRange]): off, or 1 to 2, 3 to 4, 5 to 8, 9 to 12
     * things a chest. What the game starts out with is its own default for items, every 12 seconds.
     */
    val CHEST_LEVELS = listOf(0, 120, 30, 12, 3)
    const val CHEST_DEFAULT = 12
    /** "Off", "5 to 8 a chest". */
    fun chestLabel(seconds: Int): String = chestRange(seconds > 0, seconds).let { if (it.last <= 0) "Off" else "${it.first} to ${it.last} a chest" }
    /** The level after [seconds] (or before it, [back]), round and round. */
    fun chestNext(seconds: Int, back: Boolean = false): Int {
        val at = CHEST_LEVELS.indexOf(seconds).takeIf { it >= 0 } ?: CHEST_LEVELS.indexOf(CHEST_DEFAULT)
        return CHEST_LEVELS[(at + (if (back) -1 else 1) + CHEST_LEVELS.size) % CHEST_LEVELS.size]
    }

    // ------------------------------------------------------------------ armor

    private val PIECES = listOf("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS")
    private val POINTS = mapOf(
        "LEATHER" to listOf(1, 3, 2, 1), "CHAINMAIL" to listOf(2, 5, 4, 1), "IRON" to listOf(2, 6, 5, 2),
        "GOLDEN" to listOf(2, 5, 3, 1), "DIAMOND" to listOf(3, 8, 6, 3), "NETHERITE" to listOf(3, 8, 6, 3))

    /** The armor points of one piece, by the game's name for it ("iron_helmet"); 0 for anything that is not armor. */
    fun armorPoints(material: String?): Int {
        val name = material?.uppercase() ?: return 0
        if (name == "TURTLE_HELMET") return 2
        val piece = PIECES.indexOfFirst { name.endsWith("_$it") }
        return if (piece < 0) 0 else POINTS[name.substringBeforeLast('_')]?.get(piece) ?: 0
    }

    /**
     * The armor icons of what is worn: an icon is two points, as on the bar over the hotbar. This
     * is how a kit's own number comes about (a Skeleton's four pieces of chainmail are twelve
     * points, six icons), so where armor can be changed it is counted from what is on.
     */
    fun armorIcons(worn: List<String?>): Double = worn.sumOf { armorPoints(it) } / 2.0

    /** Is this piece better than that one (which may be nothing)? */
    fun betterArmor(found: String?, worn: String?): Boolean = armorPoints(found) > armorPoints(worn)

    /** Which of the four armor slots a piece goes in (0 helmet .. 3 boots), or -1. */
    fun armorSlot(material: String?): Int = material?.uppercase()?.let { name -> PIECES.indexOfFirst { name.endsWith("_$it") } } ?: -1

    /** Iron, chainmail and gold are metal; leather and diamond are not. What a Magnet pulls on. */
    fun metal(material: String?): Boolean = material?.uppercase()?.let { armorSlot(it) >= 0 && (it.startsWith("IRON_") || it.startsWith("CHAINMAIL_") || it.startsWith("GOLDEN_")) } ?: false

    // ------------------------------------------------------------------ weapons

    /**
     * What a hit with a weapon out of a chest does, before armor: the numbers of the game these
     * kits come from (its swords and axes, before axes were made slow and heavy). A fighter's own
     * hit is used instead when that is harder ([hit]). 0 for what is not a weapon.
     */
    fun weaponDamage(material: String?): Double = when (material?.uppercase()) {
        "DIAMOND_SWORD" -> 8.0
        "IRON_SWORD", "DIAMOND_AXE", "TRIDENT" -> 7.0
        "IRON_AXE", "DIAMOND_PICKAXE" -> 6.0
        "IRON_PICKAXE" -> 5.0
        else -> 0.0
    }

    fun hit(own: Double, held: String?): Double = maxOf(own, weaponDamage(held))

    /**
     * "SWORD", "AXE" or "PICKAXE" for a tool of that kind, whatever it is made of, and null for
     * anything else. A found tool does what the kit's own tool of the same kind does (an iron sword
     * out of a chest is used as the kit's gold one is: ChestLoot.stampTools).
     */
    fun toolKind(material: String?): String? = material?.uppercase()?.substringAfterLast('_')?.takeIf { it in TOOL_KINDS }
    private val TOOL_KINDS = setOf("SWORD", "AXE", "PICKAXE")

    /**
     * An arrow from a bow drawn [force] of the way (0 to 1), a crossbow's bolt, a thrown trident, a
     * fireball. (Until 2026-12-08 an arrow was 2 to 6 and a bolt 6, with a hit by hand's shove; a
     * fireball 5 within 3 blocks, alight for 3 seconds. Nobody was killed by any of them.)
     */
    fun arrowDamage(force: Double): Double = 3.0 + 6.0 * force.coerceIn(0.0, 1.0)
    const val BOLT_DAMAGE = 10.0
    /** How hard an arrow shoves, against a hit by hand of the same damage. */
    const val ARROW_KNOCKBACK = 1.6
    const val TRIDENT_THROWN = 7.0
    const val FIREBALL_DAMAGE = 9.0
    const val FIREBALL_REACH = 4.5
    const val FIREBALL_KNOCKBACK = 2.4
    const val FIREBALL_BURNS = 4
    /**
     * A snowball is a real shove and a little damage. (Half a point and a nudge until 2026-12-08,
     * "as it always was": about as far as a sword's hit throws somebody now, and further the more
     * hurt they are.)
     */
    const val PELLET_DAMAGE = 1.5
    const val PELLET_KNOCKBACK = 3.0

    /**
     * The fishing rod: whoever the hook lands on is yanked to whoever cast it, most of the way and
     * off the ground, and the rod is no use again for [ROD_GAP_TICKS]. (The hook was a small shove
     * the other way until 2026-12-08.)
     */
    const val ROD_DAMAGE = 1.0
    const val ROD_GAP_TICKS = 80
    /** The yank on somebody [far] blocks off: along the ground, and up. */
    fun rodPull(far: Double): Double = (0.45 + 0.085 * far).coerceIn(0.6, 1.9)
    fun rodLift(far: Double): Double = (0.32 + 0.012 * far).coerceAtMost(0.6)

    // ------------------------------------------------------------------ food

    /** Hunger points a bite gives back (the game's own numbers); 0 for what is not eaten. */
    fun food(material: String?): Int = when (material?.uppercase()) {
        "BEEF" -> 3
        "COOKED_BEEF" -> 8
        "GOLDEN_APPLE", "ENCHANTED_GOLDEN_APPLE" -> 4
        else -> 0
    }

    /**
     * Health a bite gives back at once, of [max] (the user, 2026-12-08, took "every bite of food
     * heals a heart or two as well as filling hunger; a golden apple heals 3 hearts at once, an
     * enchanted one heals you fully"). Food did nothing for health before. It can be eaten with the
     * hunger bar full, since that is no longer all it is for.
     */
    fun heals(material: String?, max: Double = 20.0): Double = when (material?.uppercase()) {
        "BEEF" -> 2.0
        "COOKED_BEEF" -> 4.0
        "GOLDEN_APPLE" -> 6.0
        "ENCHANTED_GOLDEN_APPLE" -> max
        else -> 0.0
    }

    /** What a golden apple gives on top: hearts over the bar (in health points), and seconds of healing. An enchanted one, twice that and no more. */
    const val APPLE_SHIELD = 4.0
    const val APPLE_HEAL_SECONDS = 5
    const val ENCHANTED_SHIELD = 8.0
    const val ENCHANTED_HEAL_SECONDS = 10

    // ------------------------------------------------------------------ what lasts

    /**
     * The three finds that are not used but carried (the user, 2026-12-08, took "new finds you keep
     * until you die, like armor: abilities recharge at normal speed (not 2x slower), full-strength
     * double jump, +2 hearts"). Each undoes one of the things these modes take off a kit, or adds
     * to it, for as long as it is somewhere in the inventory; it lies where its owner fell like
     * anything else out of a chest. One is as good as two.
     */
    val UPGRADES: Set<Loot> = setOf(Loot.RECHARGE_CLOCK, Loot.JUMP_CHARM, Loot.HEART_CHARM)
    /** The Heart Charm's two hearts, in health points. */
    const val CHARM_HEALTH = 4.0

    // ------------------------------------------------------------------ the shield and the special items

    /** A shield held up takes this share of a hit from in front; from behind, none of it. (Half, within 80 degrees, until 2026-12-08.) */
    const val SHIELD_BLOCKS = 0.75
    /** In front is within this many degrees of where the fighter is looking. */
    const val SHIELD_ARC = 90.0

    fun shielded(damage: Double, blocking: Boolean, angle: Double): Double =
        if (blocking && angle <= SHIELD_ARC) damage * (1 - SHIELD_BLOCKS) else damage

    /** Seconds between two uses of special items by one fighter. */
    const val USE_GAP_TICKS = 10

    const val ICE_LENGTH = 22
    /** Seconds a block of an Ice Bridge lasts. */
    const val ICE_SECONDS = 15

    /** (8 within 4.5 blocks and a shove of 2.2 until 2026-12-08: twenty-four were thrown in sixteen matches and nobody died of one.) */
    const val TNT_DAMAGE = 14.0
    const val TNT_REACH = 6.0
    const val TNT_KNOCKBACK = 3.2
    /** How far from where it goes off a thrown TNT takes blocks out (for ten seconds, as every blast in this game does). */
    const val TNT_BREAKS = 2.6

    /** What goes off [far] blocks away within [reach] does this share of its full damage: all of it at the middle, a fifth at the edge. */
    fun blast(far: Double, reach: Double): Double = if (far >= reach) 0.0 else 1.0 - 0.8 * (far / reach).coerceIn(0.0, 1.0)

    /**
     * The staff, the tornado and the two magnets are held, not clicked once (the user, 2026-12-01:
     * they "should shoot in front of you instead of just spawning an aura and should have multiple
     * uses like 30 that goes down the more you hold it same with the magnets"). Each has [HELD_USES]
     * uses, shown on the item as a tool's wear is; with the button held one goes every [HOLD_TICKS]
     * ticks, so a whole one lasts six seconds of holding. What one use does is a part of what the
     * single click used to do.
     */
    val HELD: Set<Loot> = setOf(Loot.INFERNO_STAFF, Loot.POCKET_TORNADO, Loot.MAGNET, Loot.REVERSE_MAGNET)
    const val HELD_USES = 30
    const val HOLD_TICKS = 4
    /** How many uses a thing has when it is found: 30 for what is held, none (it is used up one of a stack at a time) for the rest. */
    fun uses(loot: Loot): Int = if (loot in HELD) HELD_USES else 0

    /** Is somebody [far] blocks off and [angle] degrees from where the holder is looking inside what is shot [reach] blocks out and [arc] degrees to each side? */
    fun inCone(far: Double, angle: Double, reach: Double, arc: Double): Boolean = far <= reach && (far < 1.2 || angle <= arc)

    /** The staff's fire: out to [INFERNO_REACH] in front, [INFERNO_ARC] degrees to each side, this much a use to whoever is in it, alight for [INFERNO_BURNS] seconds. */
    /** (Eight until the user, 2026-12-01: "make the fire staff reach 50% longer and make the torado staff the same and more effective".) */
    /** (One a use until 2026-12-08. Half as much again and not twice: it was already the one chest item that killed, 13 of 123.) */
    const val INFERNO_REACH = 12.0
    const val INFERNO_ARC = 16.0
    const val INFERNO_DAMAGE = 1.5
    const val INFERNO_BURNS = 3
    /** A burning fighter loses this much a second, whatever they wear. */
    const val BURN_DAMAGE = 1.0

    /** The tornado's gust: whoever is in it is blown [TORNADO_PUSH] along it and [TORNADO_LIFT] up, a use. */
    const val TORNADO_REACH = 10.5
    const val TORNADO_ARC = 26.0
    const val TORNADO_LIFT = 0.85
    const val TORNADO_PUSH = 0.9

    const val MAGNET_REACH = 18.0
    /** A Magnet takes whoever is nearest the middle of the screen, within this many degrees of it. */
    const val MAGNET_ARC = 25.0
    /** How hard a Magnet pulls, a use: more for every piece of metal its target has on ("the more metal armor they are wearing the greater the force"). */
    fun magnetPull(metalPieces: Int): Double = 0.4 + 0.1 * metalPieces.coerceIn(0, 4)

    const val REPEL_REACH = 6.0
    const val REPEL_PUSH = 0.75
    const val REPEL_LIFT = 0.3
}
