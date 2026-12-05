package com.santiifm.milou.ui.screens.browse

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardFocusMemoryTest {
    @Test
    fun `a gain sets the focused and the last card`() {
        val cards = CardFocusMemory()
        assertTrue(cards.onFocusChanged(5, true))
        assertEquals(5L, cards.focusedId)
        assertEquals(5L, cards.lastFocusedId)
        assertFalse(cards.onFocusChanged(5, false))
        assertNull(cards.focusedId)
        assertEquals("the last card stays for B out of the search", 5L, cards.lastFocusedId)
    }

    @Test
    fun `the not-focused report of another card attaching changes nothing`() {
        val cards = CardFocusMemory()
        cards.onFocusChanged(5, true)
        assertFalse(cards.onFocusChanged(9, false))
        assertEquals(5L, cards.focusedId)
        assertEquals(5L, cards.lastFocusedId)
    }

    @Test
    fun `the game come back to counts as the last card, unless one was focused here`() {
        val cards = CardFocusMemory()
        cards.cameBackFrom(42)
        assertEquals(42L, cards.lastFocusedId)

        val focusedHere = CardFocusMemory()
        focusedHere.onFocusChanged(5, true)
        focusedHere.cameBackFrom(42)
        assertEquals(5L, focusedHere.lastFocusedId)
    }

    @Test
    fun `new results forget the last card`() {
        val cards = CardFocusMemory()
        cards.onFocusChanged(5, true)
        cards.onFocusChanged(5, false)
        cards.resultsReplaced()
        assertNull(cards.lastFocusedId)
    }

    @Test
    fun `detach drops the card, but only its own requester`() {
        val cards = CardFocusMemory()
        val first = FocusRequester()
        val second = FocusRequester()
        cards.attach(5, first)
        assertTrue(cards.isAttached(5))
        cards.attach(5, second) // the card composed again before the old one was disposed
        cards.detach(5, first)
        assertTrue(cards.isAttached(5))
        cards.detach(5, second)
        assertFalse(cards.isAttached(5))
        assertFalse(cards.focus(5))
        assertFalse("never composed", cards.focus(7))
    }

    @Test
    fun `a loss to touch mode is remembered once, a loss to the D-pad isn't`() {
        val cards = CardFocusMemory()
        cards.onFocusChanged(5, true)
        cards.onFocusChanged(5, false, touchMode = false)
        assertNull("the D-pad moved on", cards.restoreId)

        cards.onFocusChanged(5, true)
        cards.onFocusChanged(5, false, touchMode = true)
        assertEquals(5L, cards.restoreId)
        assertEquals(5L, cards.takeRestore())
        assertNull("only once", cards.takeRestore())
    }

    @Test
    fun `another card's attach report in touch mode isn't a loss`() {
        val cards = CardFocusMemory()
        cards.onFocusChanged(5, true)
        cards.onFocusChanged(9, false, touchMode = true)
        assertNull(cards.restoreId)
    }

    @Test
    fun `what clears the card to give back`() {
        val cards = CardFocusMemory()
        fun lose() {
            cards.onFocusChanged(5, true)
            cards.onFocusChanged(5, false, touchMode = true)
            assertEquals(5L, cards.restoreId)
        }
        lose()
        cards.clearRestore() // the search field, the filter panel, L1/R1/Select
        assertNull(cards.restoreId)
        lose()
        cards.resultsReplaced()
        assertNull(cards.restoreId)
        lose()
        cards.onFocusChanged(7, true) // the focus is on a card again
        assertNull(cards.restoreId)

        val requester = FocusRequester()
        cards.attach(5, requester)
        lose()
        cards.detach(5, FocusRequester()) // another card's requester: still composed
        assertEquals(5L, cards.restoreId)
        cards.detach(5, requester) // gone: nothing to give back
        assertNull(cards.restoreId)
    }

    @Test
    fun `search exit`() {
        // Y by accident (nothing typed) goes back to the card, whatever the rest says.
        assertEquals(SearchExit.LAST_CARD, searchExit(specChanged = false, loading = false, hasRows = true, lastCardComposed = true))
        assertEquals(SearchExit.LAST_CARD, searchExit(specChanged = false, loading = true, hasRows = false, lastCardComposed = true))
        // A new search: only ever the results, never the old card.
        assertEquals(SearchExit.FIRST_WHEN_LOADED, searchExit(specChanged = true, loading = true, hasRows = true, lastCardComposed = true))
        assertEquals(SearchExit.FIRST_RESULT, searchExit(specChanged = true, loading = false, hasRows = true, lastCardComposed = true))
        assertEquals(SearchExit.CHIPS, searchExit(specChanged = true, loading = false, hasRows = false, lastCardComposed = false))
        // No card to go back to.
        assertEquals(SearchExit.FIRST_RESULT, searchExit(specChanged = false, loading = false, hasRows = true, lastCardComposed = false))
        assertEquals(SearchExit.FIRST_WHEN_LOADED, searchExit(specChanged = false, loading = true, hasRows = false, lastCardComposed = false))
        assertEquals(SearchExit.CHIPS, searchExit(specChanged = false, loading = false, hasRows = false, lastCardComposed = false))
    }
}
