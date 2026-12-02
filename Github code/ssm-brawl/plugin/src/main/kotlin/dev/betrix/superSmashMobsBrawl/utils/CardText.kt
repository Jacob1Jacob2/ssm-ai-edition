package dev.betrix.superSmashMobsBrawl.utils

/**
 * The wording of the card an ability's tool prints in chat when it is clicked in the lobby (the
 * user, 2026-12-01, with a picture of the same on another server: "in the lobby when you click the
 * ability it should show in the chat what it does like this"). Apart from the chat itself, so that
 * it can be tried without a server.
 */
object CardText {
    /** A line of the card is no longer than this: chat is wider (the bars are 53 characters), and a last word alone on a line is seldom left. */
    const val WIDTH = 48
    /** The rule above and below the card: as wide as the chat, struck through so that it reads as a bar. */
    const val RULE_LENGTH = 53

    /**
     * What an ability does is told in at most this many lines. With the two bars, the name, the gap
     * and the cooldown that makes ten, which is what the chat shows without being opened.
     */
    const val TEXT_LINES = 5

    /**
     * How the tool is used, for the card's first line. An ability on a sword is one that is held:
     * the sword blocks for as long as the button is down, and that is what those abilities go by
     * (Inferno, Egg Blaster, Block Toss and the rest). Every other tool is clicked once.
     */
    fun use(leftClick: Boolean, sword: Boolean): String = when {
        leftClick -> "Left-Click"
        sword -> "Hold Right-Click"
        else -> "Right-Click"
    }

    /** [text] in lines no wider than [width], broken between words. */
    fun wrap(text: String, width: Int = WIDTH): List<String> {
        val lines = ArrayList<String>()
        var line = StringBuilder()
        for (word in text.trim().split(Regex("\\s+"))) {
            if (word.isEmpty()) continue
            if (line.isNotEmpty() && line.length + 1 + word.length > width) { lines += line.toString(); line = StringBuilder() }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) lines += line.toString()
        return lines
    }

    /** "8 seconds", "2.5 seconds", "1 second". */
    fun seconds(value: Double): String {
        val number = if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(java.util.Locale.US, value)
        return "$number second${if (value == 1.0) "" else "s"}"
    }

    /** The last line of the card: the cooldown, or what an ability with none runs on. */
    fun cooldown(seconds: Double, usesBar: Boolean): String = when {
        usesBar -> "Uses the XP bar"
        seconds <= 0.0 -> "No cooldown"
        else -> "Cooldown: ${seconds(seconds)}"
    }
}
