package dev.betrix.superSmashMobsBrawl.services

import dev.betrix.superSmashMobsBrawl.items.ArenaItem
import dev.betrix.superSmashMobsBrawl.minigames.LootRules
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import java.util.UUID

/** OP Mode: the switch is off until somebody turns it on, and what it hands out is every crystal and item, once, in pages that fit the backpack. */
class OpModeTest : StringSpec({
    "the switch is off for everybody until they turn it on, and is kept under its own name" {
        MiscSettings.forget()
        val somebody = UUID(3, 9)
        MiscSettings.Option.OP_MODE.default shouldBe false
        MiscSettings.Option.OP_MODE.key shouldBe "op-mode"
        MiscSettings.on(somebody, MiscSettings.Option.OP_MODE) shouldBe false
        MiscSettings.set(somebody, MiscSettings.Option.OP_MODE, true)
        MiscSettings.on(somebody, MiscSettings.Option.OP_MODE) shouldBe true
        // (Somebody else's is their own, and the other switches are as they were.)
        MiscSettings.on(UUID(3, 10), MiscSettings.Option.OP_MODE) shouldBe false
        MiscSettings.on(somebody, MiscSettings.Option.RAGE_QUITS) shouldBe false
        MiscSettings.forget()
    }

    "the normal game: the four crystals and every item that is held, each once" {
        val keys = OpRules.arena().flatten()
        keys.take(4) shouldBe listOf("star:0", "star:1", "star:2", "star:3")
        keys.drop(4) shouldContainExactlyInAnyOrder ArenaItem.entries.filter { it !in OpRules.WORN }.map { "item:${it.id}" }
        // (What is on a tool or on the head is not in a hand: it is simply on.)
        OpRules.WORN shouldBe setOf(ArenaItem.DIAMOND_AXE, ArenaItem.DIAMOND_SHOVEL, ArenaItem.DIAMOND_SWORD, ArenaItem.DIAMOND_HELMET)
        ArenaItem.entries.filter { it.tool || it == ArenaItem.DIAMOND_HELMET }.toSet() shouldBe OpRules.WORN
    }

    "the rarest things are on the first page" {
        fun rarity(key: String) = ArenaItem.entries.first { it.id == key.substringAfter(':') }.rarity
        val groups = OpRules.arena()
        groups[1].map(::rarity).toSet() shouldBe setOf(ArenaItem.entries.maxOf { it.rarity })
        groups.last().map(::rarity).toSet() shouldBe setOf(ArenaItem.entries.minOf { it.rarity })
        OpRules.pages(groups).first().containsAll(groups[0] + groups[1]) shouldBe true
    }

    "the chest modes: the crystals and what the chests of that mode hold, without the three finds that are carried" {
        for (skywars in listOf(true, false)) {
            val keys = OpRules.chests(skywars).flatten()
            keys.take(4) shouldBe OpRules.CRYSTALS
            keys.drop(4) shouldContainExactlyInAnyOrder LootRules.pool(skywars).filter { it !in LootRules.UPGRADES }.map { "loot:${it.id}" }
        }
    }

    "a page fits the backpack with the book that turns it, and no page loses or repeats a thing" {
        for (groups in listOf(OpRules.arena(), OpRules.chests(true), OpRules.chests(false))) {
            val pages = OpRules.pages(groups)
            pages.forEach { it.size shouldBeLessThanOrEqual OpRules.PAGE }
            pages.flatten() shouldBe groups.flatten()
            pages.flatten().toSet().size shouldBe groups.flatten().size
        }
        // 26 slots and the book are the 27 of the backpack.
        (OpRules.FIRST_SLOT + OpRules.PAGE) shouldBe OpRules.TURN_SLOT
        OpRules.TURN_SLOT shouldBe 35
    }

    "a rarity is not split over two pages unless it alone is more than a page" {
        OpRules.pages(listOf(List(20) { "a$it" }, List(10) { "b$it" })).map { it.size } shouldBe listOf(20, 10)
        OpRules.pages(listOf(List(4) { "a$it" }, List(7) { "b$it" }, List(7) { "c$it" }, List(10) { "d$it" })).map { it.size } shouldBe listOf(18, 10)
        OpRules.pages(listOf(List(30) { "a$it" })).map { it.size } shouldBe listOf(26, 4)
    }
})
