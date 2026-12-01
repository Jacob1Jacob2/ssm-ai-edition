package dev.betrix.superSmashMobsBrawl.utils

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class CardTextTest : StringSpec({
    "what an ability does is broken between words into lines the chat does not break again" {
        val lines = CardText.wrap("You become invulnerable and fly through the sky in the direction you are looking.", 42)
        lines shouldBe listOf("You become invulnerable and fly through", "the sky in the direction you are looking.")
        lines.forEach { (it.length <= 42) shouldBe true }
        CardText.wrap("Blast close foes with a spread of ink pellets") shouldBe listOf("Blast close foes with a spread of ink pellets")
        CardText.wrap("Short") shouldBe listOf("Short")
        CardText.wrap("  two   spaces ") shouldBe listOf("two spaces")
        CardText.wrap("") shouldBe emptyList()
    }

    "a cooldown is said in seconds, whole where it is whole" {
        CardText.seconds(8.0) shouldBe "8 seconds"
        CardText.seconds(2.5) shouldBe "2.5 seconds"
        CardText.seconds(1.0) shouldBe "1 second"
        CardText.cooldown(8.0, usesBar = false) shouldBe "Cooldown: 8 seconds"
        CardText.cooldown(0.0, usesBar = false) shouldBe "No cooldown"
        CardText.cooldown(0.0, usesBar = true) shouldBe "Uses the XP bar"
    }
})
