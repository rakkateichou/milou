package com.santiifm.milou.ui.input

import android.view.InputDevice
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class GamepadTextFieldKeysTest {
    /** The Odin Controller's hat D-pad and left stick: DPAD keys Android makes up, with source JOYSTICK. */
    private val hat = InputDevice.SOURCE_JOYSTICK

    /** The Odin Controller's buttons. */
    private val pad = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD

    /** Megingiard's virtual keyboard (uinput, KEY 1-255). */
    private val megingiard = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD

    private fun action(code: Int, source: Int, leaveOnB: Boolean = true) = GamepadTextFieldKeys.action(code, source, leaveOnB)

    @Test
    fun `the hat D-pad moves the focus`() {
        assertEquals(0x501, pad)
        assertEquals(0x301, megingiard)
        assertEquals(FieldKey.UP, action(KeyEvent.KEYCODE_DPAD_UP, hat))
        assertEquals(FieldKey.DOWN, action(KeyEvent.KEYCODE_DPAD_DOWN, hat))
        assertEquals(FieldKey.LEFT, action(KeyEvent.KEYCODE_DPAD_LEFT, hat))
        assertEquals(FieldKey.RIGHT, action(KeyEvent.KEYCODE_DPAD_RIGHT, hat))
        assertEquals("a gamepad's own D-pad keys too", FieldKey.DOWN, action(KeyEvent.KEYCODE_DPAD_DOWN, pad))
    }

    @Test
    fun `A and its DPAD_CENTER fallback open the keyboard`() {
        assertEquals(FieldKey.SHOW_KEYBOARD, action(KeyEvent.KEYCODE_BUTTON_A, pad))
        assertEquals(FieldKey.SHOW_KEYBOARD, action(KeyEvent.KEYCODE_DPAD_CENTER, pad))
        assertEquals(FieldKey.SHOW_KEYBOARD, action(KeyEvent.KEYCODE_DPAD_CENTER, hat))
    }

    @Test
    fun `B leaves only where the field asks for it`() {
        assertEquals(FieldKey.LEAVE, action(KeyEvent.KEYCODE_BUTTON_B, pad, leaveOnB = true))
        assertEquals("B keeps its Back fallback", FieldKey.PASS, action(KeyEvent.KEYCODE_BUTTON_B, pad, leaveOnB = false))
    }

    @Test
    fun `keyboards keep editing`() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL)) {
            assertEquals("Megingiard $code", FieldKey.PASS, action(code, megingiard))
        }
        // The on-screen keyboard's own key events (FUTO's arrows, delete, enter).
        for (source in listOf(InputDevice.SOURCE_KEYBOARD, 0)) {
            for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENTER)) {
                assertEquals("soft keyboard $source $code", FieldKey.PASS, action(code, source))
            }
        }
    }

    @Test
    fun `the controller still types its fallbacks and Back goes through`() {
        // Off Browse, X and Y fall back to DEL and SPACE.
        assertEquals(FieldKey.PASS, action(KeyEvent.KEYCODE_DEL, pad))
        assertEquals(FieldKey.PASS, action(KeyEvent.KEYCODE_SPACE, pad))
        assertEquals(FieldKey.PASS, action(KeyEvent.KEYCODE_BACK, pad))
        assertEquals(FieldKey.PASS, action(KeyEvent.KEYCODE_BUTTON_X, pad))
    }
}
