package com.santiifm.milou.ui.input

import android.view.InputDevice
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyPress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A text field and the on-screen keyboard (FUTO on the Thor's second screen).
 *
 * While the on-screen keyboard shows, the window hands every key to the IME before the app's views; only the
 * pre-IME step comes earlier. On the Thor FUTO took the controller's D-pad there and sent it on as a keyboard's arrow
 * keys, so the field only moved its caret and the D-pad couldn't leave it. And the D-pad landing on a field opened
 * FUTO over the whole second screen, though the field was only on the way to the buttons below it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GamepadTextFieldKeyboardTest {
    @get:Rule
    val rule = createComposeRule()

    private val pad = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD
    private val fieldFocus = FocusRequester()
    private var text by mutableStateOf("mario")
    private var left = 0
    private lateinit var inputModes: InputModeManager

    private val field get() = rule.onNodeWithTag("field")
    private val view get() = (field.fetchSemanticsNode().root as ViewRootForTest).view
    private val keyboardShown: Boolean
        get() = shadowOf(view.context.getSystemService(InputMethodManager::class.java)).isSoftInputVisible

    @Before
    fun setUp() {
        rule.setContent {
            inputModes = LocalInputModeManager.current
            Column {
                Button(onClick = {}, modifier = Modifier.testTag("above")) { Text("Above") }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.focusRequester(fieldFocus).gamepadTextField(onLeave = { left++ }).testTag("field"),
                )
                Button(onClick = {}, modifier = Modifier.testTag("below")) { Text("Below") }
            }
        }
    }

    private fun key(code: Int, source: Int, action: Int = AndroidKeyEvent.ACTION_DOWN) =
        AndroidKeyEvent(0, 0, action, code, 0, 0, -1, 0, 0, source)

    /**
     * A key press as the window delivers it, the pre-IME step first: whether the app took the key there. (The up goes
     * to whatever has the focus by then.)
     */
    private fun preIme(code: Int, source: Int): Boolean {
        var taken = false
        rule.runOnUiThread { taken = view.dispatchKeyEventPreIme(key(code, source)) }
        rule.runOnUiThread { view.dispatchKeyEventPreIme(key(code, source, AndroidKeyEvent.ACTION_UP)) }
        rule.waitForIdle()
        return taken
    }

    private fun focusFieldIn(mode: InputMode) {
        if (mode == InputMode.Touch) touchModeChanged(true) else rule.runOnIdle { inputModes.requestInputMode(mode) }
        rule.runOnIdle {
            assertEquals(mode, inputModes.inputMode)
            fieldFocus.requestFocus()
        }
        field.assertIsFocused()
    }

    /** What the window manager tells the window when touch mode changes (Robolectric doesn't pass it on). */
    private fun touchModeChanged(inTouchMode: Boolean) {
        rule.runOnUiThread {
            val viewRoot = View::class.java.getMethod("getViewRootImpl").invoke(view)!!
            viewRoot.javaClass.getMethod("touchModeChanged", Boolean::class.javaPrimitiveType).invoke(viewRoot, inTouchMode)
        }
        rule.waitForIdle()
    }

    @Test
    fun `the hat's D-pad leaves the field before the on-screen keyboard gets it`() {
        focusFieldIn(InputMode.Keyboard)
        assertTrue(preIme(AndroidKeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_JOYSTICK))
        rule.onNodeWithTag("below").assertIsFocused()
        assertEquals("mario", text)
    }

    @Test
    fun `B leaves the field before the on-screen keyboard gets it`() {
        focusFieldIn(InputMode.Keyboard)
        assertTrue(preIme(AndroidKeyEvent.KEYCODE_BUTTON_B, pad))
        assertEquals(1, left)
    }

    @Test
    fun `a keyboard's arrow keys still go on to the on-screen keyboard and the field`() {
        focusFieldIn(InputMode.Keyboard)
        assertFalse(preIme(AndroidKeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_KEYBOARD))
        field.assertIsFocused()
    }

    @Test
    fun `the D-pad bringing the focus to the field doesn't open the on-screen keyboard`() {
        focusFieldIn(InputMode.Keyboard)
        rule.runOnIdle { assertFalse(keyboardShown) }
    }

    @Test
    fun `A opens the on-screen keyboard`() {
        focusFieldIn(InputMode.Keyboard)
        assertTrue(field.performKeyPress(KeyEvent(key(AndroidKeyEvent.KEYCODE_BUTTON_A, pad))))
        field.performKeyPress(KeyEvent(key(AndroidKeyEvent.KEYCODE_BUTTON_A, pad, AndroidKeyEvent.ACTION_UP)))
        rule.runOnIdle { assertTrue(keyboardShown) }
    }

    @Test
    fun `a tap still opens the on-screen keyboard`() {
        focusFieldIn(InputMode.Touch) // what a tap on the field does
        rule.runOnIdle { assertTrue(keyboardShown) }
    }
}
