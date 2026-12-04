package com.santiifm.milou.ui.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadShortcutsTest {
    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP

    @Test
    fun screenHandlerGetsShortcutButtonsWhateverHasFocus() {
        val s = GamepadShortcuts()
        val seen = mutableListOf<Int>()
        s.register { seen += it; true }
        assertTrue(s.onKey(down, KeyEvent.KEYCODE_BUTTON_X))
        assertTrue("the up of a taken key is taken too", s.onKey(up, KeyEvent.KEYCODE_BUTTON_X))
        assertTrue(s.onKey(down, KeyEvent.KEYCODE_BUTTON_Y))
        assertTrue("auto-repeat of a taken key", s.onKey(down, KeyEvent.KEYCODE_BUTTON_Y, repeatCount = 1))
        assertEquals("handler runs once per press", listOf(KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y), seen)
    }

    @Test
    fun aTakenPressSwitchesToKeyboardModeOnce() {
        // After a touch, X/L1/R1/Select must leave touch mode like a D-pad press, or nothing gets the focus.
        val s = GamepadShortcuts()
        var switches = 0
        s.register({ it != KeyEvent.KEYCODE_BUTTON_R1 }) { switches++ }
        s.onKey(down, KeyEvent.KEYCODE_BUTTON_X)
        assertEquals(1, switches)
        s.onKey(down, KeyEvent.KEYCODE_BUTTON_X, repeatCount = 1)
        s.onKey(up, KeyEvent.KEYCODE_BUTTON_X)
        assertEquals("not again for auto-repeat or the up", 1, switches)
        s.onKey(down, KeyEvent.KEYCODE_BUTTON_R1)
        s.onKey(down, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("declined and non-shortcut keys don't count", 1, switches)
        s.onKey(down, KeyEvent.KEYCODE_BUTTON_SELECT)
        assertEquals(2, switches)
        val other: (Int) -> Boolean = { true }
        s.unregister(other) // a screen that already left: ours stays, with its switch
        s.onKey(down, KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals(3, switches)
    }

    @Test
    fun otherKeysAndDeclinedButtonsPassThrough() {
        val s = GamepadShortcuts()
        s.register { it == KeyEvent.KEYCODE_BUTTON_L1 }
        assertFalse("D-pad and A/B stay with focus handling", s.onKey(down, KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(s.onKey(down, KeyEvent.KEYCODE_BUTTON_A))
        assertFalse(s.onKey(down, KeyEvent.KEYCODE_BACK))
        assertFalse("declined by the screen", s.onKey(down, KeyEvent.KEYCODE_BUTTON_R1))
        assertFalse(s.onKey(up, KeyEvent.KEYCODE_BUTTON_R1))
        assertTrue(s.onKey(down, KeyEvent.KEYCODE_BUTTON_L1))
    }

    @Test
    fun noScreenNoShortcut() {
        val s = GamepadShortcuts()
        assertFalse(s.onKey(down, KeyEvent.KEYCODE_BUTTON_X))
        assertFalse(s.onKey(up, KeyEvent.KEYCODE_BUTTON_X))
    }

    @Test
    fun aLeavingScreenDoesNotUnregisterTheNextOne() {
        val s = GamepadShortcuts()
        val old: (Int) -> Boolean = { false }
        val new: (Int) -> Boolean = { true }
        s.register(old)
        s.register(new) // the next screen composes before the old one is disposed
        s.unregister(old)
        assertTrue(s.onKey(down, KeyEvent.KEYCODE_BUTTON_SELECT))
        s.unregister(new)
        assertFalse(s.onKey(down, KeyEvent.KEYCODE_BUTTON_X))
    }
}
