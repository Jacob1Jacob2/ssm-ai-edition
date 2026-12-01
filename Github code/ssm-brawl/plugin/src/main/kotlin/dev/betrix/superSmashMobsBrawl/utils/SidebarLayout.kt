package dev.betrix.superSmashMobsBrawl.utils

/**
 * How the match sidebar is laid out for a given number of fighters still in it.
 *
 * Everything is one to a line, in one column: the match's four settings (items, smash,
 * difficulty, mode) each on a line of their own, and under them every fighter on theirs. That
 * keeps the board narrow. The client draws fifteen lines of a sidebar and no more, so a crowded
 * match first gives up its two blank lines, and what is still over fifteen is drawn under the box
 * as lines of the last one (see SidebarOverflow). Nothing and nobody is dropped or put side by side.
 *
 * But for one case: Survival Games starts with twenty-four, and a screen at the largest size of
 * the game's own menus (the user's: 240 pixels high, lines nine apart) has room for twenty-three
 * lines under the title whatever is done. So with more than sixteen still in it the settings give
 * up their lines to names, and with more than twenty-one the last of them are a count ("+4 more")
 * until enough are out. Sixteen or fewer is the board as it always was.
 */
object SidebarLayout {
    /** What the client draws of a sidebar. */
    const val LINES = 15

    /** The settings, one to a line. */
    const val SETTINGS = 4

    /** The most lines that are drawn under the box: a match of sixteen. */
    const val MAX_OVERFLOW = 8

    data class Shape(
        /** A blank line under the "Players" heading and one above the footer. */
        val blanks: Boolean,
        /** Lines that do not fit the fifteen and are drawn under the box. */
        val overflow: Int,
        /** The four settings and the line under them are on it. */
        val settings: Boolean = true,
        /** Fighters with no line of their own: counted on one line at the end of the list. */
        val unnamed: Int = 0,
    ) {
        /** Every line there is for [fighters] fighters: settings, divider, heading, fighters, footer, and the blanks. */
        fun rows(fighters: Int): Int = (if (settings) SETTINGS + 1 else 0) + 1 + (fighters - unnamed) + (if (unnamed > 0) 1 else 0) + 1 + if (blanks) 2 else 0
    }

    fun of(fighters: Int): Shape {
        val roomy = Shape(true, 0)
        if (roomy.rows(fighters) <= LINES) return roomy
        val most = LINES + MAX_OVERFLOW
        val tight = Shape(false, 0)
        if (tight.rows(fighters) <= most) return tight.copy(overflow = (tight.rows(fighters) - LINES).coerceAtLeast(0))
        val bare = Shape(false, 0, settings = false)
        // The heading, the count and the footer are the three lines that are not a name.
        val named = if (bare.rows(fighters) <= most) bare else bare.copy(unnamed = fighters - (most - 3))
        return named.copy(overflow = named.rows(fighters) - LINES)
    }
}
