package com.santiifm.milou.ui.screens.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BrowseFocusTest {
    @Before
    fun startOfApp() {
        BrowseFocus.focusFirst()
    }

    @Test
    fun `the first card takes the focus once`() {
        assertFalse(BrowseFocus.claim(7, isFirst = false))
        assertTrue(BrowseFocus.claim(5, isFirst = true))
        // The first card recomposing (new results, input mode change) must not pull the focus back.
        assertFalse(BrowseFocus.claim(5, isFirst = true))
        assertEquals(BrowseFocus.NONE, BrowseFocus.target)
    }

    @Test
    fun `coming back from a game focuses its card, not the first`() {
        BrowseFocus.returnTo(42)
        assertFalse(BrowseFocus.claim(5, isFirst = true))
        assertTrue(BrowseFocus.claim(42, isFirst = false))
        assertFalse(BrowseFocus.claim(42, isFirst = false))
    }

    @Test
    fun `filter panel opened before the results show keeps the focus`() {
        // X right after launch: the panel takes the focus, then the catalog or a filter change brings a first card.
        BrowseFocus.focusTakenElsewhere()
        assertFalse(BrowseFocus.claim(5, isFirst = true))
        assertFalse(BrowseFocus.claim(9, isFirst = true))
    }

    @Test
    fun `opening the panel does not forget the game to come back to`() {
        BrowseFocus.returnTo(42)
        BrowseFocus.focusTakenElsewhere()
        assertTrue(BrowseFocus.claim(42, isFirst = false))
    }

    @Test
    fun `the search field or the panel opened by hand cancel any target, and say which game was waiting`() {
        BrowseFocus.returnTo(42)
        assertEquals(42L, BrowseFocus.cancel())
        assertFalse(BrowseFocus.claim(42, isFirst = false))

        BrowseFocus.focusFirst()
        assertNull(BrowseFocus.cancel())
        assertFalse(BrowseFocus.claim(5, isFirst = true))
        assertNull(BrowseFocus.cancel())
    }

    @Test
    fun `L1, R1 and Select ask for the first card again`() {
        assertTrue(BrowseFocus.claim(5, isFirst = true))
        BrowseFocus.focusFirst()
        assertTrue(BrowseFocus.claim(8, isFirst = true))
    }
}
