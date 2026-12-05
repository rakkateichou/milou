package com.santiifm.milou.ui.screens.browse

/**
 * Which result card takes the D-pad focus when the results show. Kept outside the screen because the browse
 * screen is recreated when you come back from a game's page, and B should land on the game you opened.
 */
object BrowseFocus {
    /** Focus the first card once it shows: at app start, and after L1/R1/Select. */
    const val FIRST = -1L

    /** Leave the focus where it is. */
    const val NONE = 0L

    /** A card id, [FIRST] or [NONE]. */
    var target: Long = FIRST
        private set

    /** Coming back from this game's page: focus its card. */
    fun returnTo(id: Long) {
        target = id
    }

    fun focusFirst() {
        target = FIRST
    }

    /**
     * The focus went somewhere on purpose (the filter panel). A first card that shows up later, say once the
     * catalog has loaded or a filter brings results back, must not take it from there.
     */
    fun focusTakenElsewhere() {
        if (target == FIRST) target = NONE
    }

    /**
     * The user took the focus somewhere (the search field, the filter panel): no card takes it, not even the game
     * come back to, which is still waiting when its page was left in touch mode. Returns that game's id, if any.
     */
    fun cancel(): Long? {
        val waiting = target.takeIf { it != FIRST && it != NONE }
        target = NONE
        return waiting
    }

    /** Whether the card [id] (the first one when [isFirst]) takes the focus now. Taking it clears the target. */
    fun claim(id: Long, isFirst: Boolean): Boolean {
        val take = id == target || (target == FIRST && isFirst)
        if (take) target = NONE
        return take
    }
}
