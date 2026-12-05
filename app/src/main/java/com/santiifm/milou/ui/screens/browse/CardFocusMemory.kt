package com.santiifm.milou.ui.screens.browse

import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

/**
 * The result cards composed right now, and the one that last had the D-pad focus: B out of the search field goes
 * back to that card when the search didn't change. Local to one Browse screen (unlike [BrowseFocus], which
 * outlives the trip to a game's page).
 */
internal class CardFocusMemory {
    private val requesters = HashMap<Long, FocusRequester>()

    /** The card with the focus now, if any. */
    var focusedId: Long? = null
        private set

    /** The card that last had the focus, until the results are replaced. */
    var lastFocusedId: Long? = null
        private set

    fun attach(id: Long, requester: FocusRequester) {
        requesters[id] = requester
    }

    /** Only drops [requester] if it's still the one for [id] (a card leaving after its replacement arrived). */
    fun detach(id: Long, requester: FocusRequester) {
        if (requesters[id] === requester) requesters.remove(id)
    }

    /**
     * A card's focus changed; true when it gained it. Each card reports "not focused" when it attaches, so a loss
     * only counts for the card that has the focus.
     */
    fun onFocusChanged(id: Long, focused: Boolean): Boolean {
        if (focused) {
            focusedId = id
            lastFocusedId = id
            return true
        }
        if (id == focusedId) focusedId = null
        return false
    }

    fun isAttached(id: Long): Boolean = id in requesters

    /** Focuses the card [id]; false when it isn't composed or the request didn't take. */
    fun focus(id: Long): Boolean {
        val requester = requesters[id] ?: return false
        return try { requester.requestFocus(FocusDirection.Enter) } catch (_: Exception) { false }
    }

    /** New results (search, filter, console, sort): the card to come back to is gone. */
    fun resultsReplaced() {
        lastFocusedId = null
    }
}
