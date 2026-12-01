package dev.betrix.superSmashMobsBrawl.utils

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class HungerRulesTest : StringSpec({
    "every 2 damage dealt gives half a hunger bar back, so a Chicken Missile's 8 gives two bars" {
        HungerRules.restored(8.0) shouldBe 4
        HungerRules.restored(2.0) shouldBe 1
        HungerRules.restored(7.0) shouldBe 3
        HungerRules.restored(4.5) shouldBe 2
    }

    "any hit that lands gives at least half a bar, and a miss gives nothing" {
        HungerRules.restored(0.5) shouldBe 1
        HungerRules.restored(1.9) shouldBe 1
        HungerRules.restored(0.0) shouldBe 0
        HungerRules.restored(-3.0) shouldBe 0
    }

    "half a bar goes every 6.25 seconds, so a full bar lasts 125 seconds without a hit" {
        HungerRules.DRAIN_SECONDS shouldBe 6.25
        HungerRules.secondsUntilEmpty(20) shouldBe 125.0
        HungerRules.secondsUntilEmpty(1) shouldBe 6.25
        HungerRules.secondsUntilEmpty(0) shouldBe 0.0
    }

    "the normal game shows three and a half bars while the double jump is spent, so nobody stops running" {
        HungerRules.shown(4, jumpInHand = false, grounded = false) shouldBe 7
        HungerRules.shown(6, jumpInHand = false, grounded = false) shouldBe 7
        HungerRules.shown(4, jumpInHand = true, grounded = false) shouldBe 4
        HungerRules.shown(7, jumpInHand = false, grounded = false) shouldBe 7
        HungerRules.shown(15, jumpInHand = false, grounded = false) shouldBe 15
    }

    "Skywars and Survival Games show the bar as it is, all the way down" {
        for (points in 0..20) {
            HungerRules.shown(points, jumpInHand = false, grounded = true) shouldBe points
            HungerRules.shown(points, jumpInHand = true, grounded = true) shouldBe points
        }
    }

    "a bot runs wherever a player would: always in the normal game, above three bars where the bar is real" {
        HungerRules.runs(0, mayFly = false, grounded = false) shouldBe true
        HungerRules.runs(7, mayFly = false, grounded = true) shouldBe true
        HungerRules.runs(6, mayFly = false, grounded = true) shouldBe false
        HungerRules.runs(0, mayFly = false, grounded = true) shouldBe false
        HungerRules.runs(2, mayFly = true, grounded = true) shouldBe true
    }
})