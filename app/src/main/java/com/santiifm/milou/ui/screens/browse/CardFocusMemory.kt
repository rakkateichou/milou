package com.santiifm.milou.ui.screens.browse

import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

/**
 * The result cards composed right now, and the one that last had the D-pad focus: B out of the search field goes
 * back to that card when the search didn't change. Local to one Browse screen (unlike [BrowseFocus], which
 * outlives the trip to a game's page).
 *
 * It also remembers a card that lost the focus to touch mode ([restoreId]): a tap on the second screen can put the
 * top screen in touch mode, and the next D-pad press should carry on from that card, not start over in the rail.
 */
internal class CardFocusMemory {
    private val requesters = HashMap<Long, FocusRequester>()

    /** The card with the focus now, if any. */
    var focusedId: Long? = null
        private set

    /** The card that last had the focus, until the results are replaced. */
    var lastFocusedId: Long? = null
        private set

    /** The card that lost the focus to touch mode, to get it back when the D-pad is used again. */
    var restoreId: Long? = null
        private set

    fun attach(id: Long, requester: FocusRequester) {
        requesters[id] = requester
    }

    /**
     * Only drops [requester] if it's still the one for [id] (a card leaving after its replacement arrived). A card
     * that's gone has nothing to restore.
     */
    fun detach(id: Long, requester: FocusRequester) {
        if (requesters[id] === requester) {
            requesters.remove(id)
            if (restoreId == id) restoreId = null
        }
    }

    /**
     * A card's focus changed; true when it gained it. Each card reports "not focused" when it attaches, so a loss
     * only counts for the card that has the focus. [touchMode]: the screen is in touch mode now (a loss then is
     * remembered in [restoreId]).
     */
    fun onFocusChanged(id: Long, focused: Boolean, touchMode: Boolean = false): Boolean {
        if (focused) {
            focusedId = id
            lastFocusedId = id
            restoreId = null
            return true
        }
        if (id == focusedId) {
            focusedId = null
            if (touchMode) restoreId = id
        }
        return false
    }

    /**
     * Browse came back from the game [id]'s page and its card never got the focus (touch mode): B out of the search
     * field goes back to it, as to a card focused here. A card focused here since counts for more.
     */
    fun cameBackFrom(id: Long) {
        if (lastFocusedId == null) lastFocusedId = id
    }

    fun isAttached(id: Long): Boolean = id in requesters

    /** Focuses the card [id]; false when it isn't composed or the request didn't take. */
    fun focus(id: Long): Boolean {
        val requester = requesters[id] ?: return false
        return try { requester.requestFocus(FocusDirection.Enter) } catch (_: Exception) { false }
    }

    /** The card to give the focus back to, once: later calls return null. */
    fun takeRestore(): Long? = restoreId.also { restoreId = null }

    /** The focus went somewhere on purpose (the search field, the filters, a new console): nothing to give back. */
    fun clearRestore() {
        restoreId = null
    }

    /** New results (search, filter, console, sort): the card to come back to is gone. */
    fun resultsReplaced() {
        lastFocusedId = null
        restoreId = null
    }
}
