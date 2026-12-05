package com.santiifm.milou.ui.input

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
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
import org.robolectric.annotation.Config

/** A text field in a dialog (Settings' folder dialog, Sources' Add dialogs): no B handler, so B stays Back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GamepadTextFieldDialogTest {
    @get:Rule
    val rule = createComposeRule()

    private val pad = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD
    private val fieldFocus = FocusRequester()
    private var text by mutableStateOf("snes")
    private var dismissed = 0
    private lateinit var dialogInputModes: InputModeManager

    private val field get() = rule.onNodeWithTag("field")

    @Before
    fun setUp() {
        rule.setContent {
            AlertDialog(
                onDismissRequest = { dismissed++ },
                title = { Text("Folder") },
                text = {
                    dialogInputModes = LocalInputModeManager.current // the dialog's own window
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus).gamepadTextField().testTag("field"),
                    )
                },
                confirmButton = { TextButton(onClick = {}, modifier = Modifier.testTag("confirm")) { Text("Save") } },
                dismissButton = { TextButton(onClick = {}, modifier = Modifier.testTag("cancel")) { Text("Cancel") } },
            )
        }
        rule.runOnIdle {
            dialogInputModes.requestInputMode(InputMode.Keyboard)
            fieldFocus.requestFocus()
        }
        field.assertIsFocused()
    }

    private fun key(code: Int, source: Int, action: Int = AndroidKeyEvent.ACTION_DOWN) =
        AndroidKeyEvent(0, 0, action, code, 0, 0, 29, 0, AndroidKeyEvent.FLAG_FALLBACK, source)

    @Test
    fun `hat down reaches the dialog's buttons`() {
        assertTrue(field.performKeyPress(KeyEvent(key(AndroidKeyEvent.KEYCODE_DPAD_DOWN, InputDevice.SOURCE_JOYSTICK))))
        rule.onNode(isFocused() and (hasTestTag("confirm") or hasTestTag("cancel"))).assertExists()
    }

    @Test
    fun `B is left to its Back fallback, which closes the dialog`() {
        assertFalse(field.performKeyPress(KeyEvent(key(AndroidKeyEvent.KEYCODE_BUTTON_B, pad))))
        assertFalse(field.performKeyPress(KeyEvent(key(AndroidKeyEvent.KEYCODE_BUTTON_B, pad, AndroidKeyEvent.ACTION_UP))))
        assertEquals("snes", text)
        assertEquals(0, dismissed)
        // The system then sends B's fallback, BACK, to the dialog's window.
        val window = (field.fetchSemanticsNode().root as ViewRootForTest).view.rootView
        rule.runOnUiThread {
            window.dispatchKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_BACK))
            window.dispatchKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_BACK))
        }
        rule.runOnIdle { assertEquals(1, dismissed) }
    }
}
