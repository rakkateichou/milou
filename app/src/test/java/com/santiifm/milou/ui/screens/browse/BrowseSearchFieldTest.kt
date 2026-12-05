package com.santiifm.milou.ui.screens.browse

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Browse's search field with the Odin Controller's keys. Device 29 doesn't exist here, so Compose's own D-pad
 * rule for text fields bails out exactly as it does for the Odin (no SOURCE_DPAD).
 *
 * The window starts in touch mode, as the Thor's does (its other screen holds the system's touch mode).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BrowseSearchFieldTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    private val touchMode = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().setInTouchMode(true) // before the window is added
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(touchMode).around(rule)

    private val hat = InputDevice.SOURCE_JOYSTICK
    private val pad = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD
    private val megingiard = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD
    private val odin = 29

    private class FakeKeyboard : SoftwareKeyboardController {
        var shows = 0
        var hides = 0
        override fun show() { shows++ }
        override fun hide() { hides++ }
    }

    private val keyboard = FakeKeyboard()
    private val fieldFocus = FocusRequester()
    private var query by mutableStateOf("mario")
    private var leaves = 0
    private var leaveOnBack by mutableStateOf(true)
    private var backsElsewhere = 0
    private lateinit var inputModes: InputModeManager

    private val field get() = rule.onNodeWithTag("browse_search")

    @Before
    fun setUp() {
        assertTrue(
            "the Odin has no SOURCE_DPAD, so Compose doesn't move the focus out by itself",
            InputDevice.getDevice(odin)?.supportsSource(InputDevice.SOURCE_DPAD) != true,
        )
        rule.setContent {
            inputModes = LocalInputModeManager.current
            BackHandler { backsElsewhere++ } // the screen's own Back, under the field's
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                Column {
                    Row {
                        Button(onClick = {}, modifier = Modifier.testTag("left")) { Text("L") }
                        BrowseSearchField(
                            query = query,
                            onQueryChange = { query = it },
                            onLeave = { leaves++ },
                            onFocusChange = {},
                            focusRequester = fieldFocus,
                            modifier = Modifier.weight(1f),
                            leaveOnBack = leaveOnBack,
                        )
                        Button(onClick = {}, modifier = Modifier.testTag("right")) { Text("R") }
                    }
                    Button(onClick = {}, modifier = Modifier.testTag("below")) { Text("Below") }
                }
            }
        }
    }

    private fun focusField(keyboardMode: Boolean = true) {
        keyboard.hides = 0
        rule.runOnIdle {
            if (keyboardMode) inputModes.requestInputMode(InputMode.Keyboard)
            fieldFocus.requestFocus()
        }
        field.assertIsFocused()
        // Taking the focus in keyboard mode, the field keeps the on-screen keyboard closed (GamepadTextFieldKeyboardTest).
        // The cases here count what the keys do from then on.
        rule.runOnIdle { assertEquals(if (keyboardMode) 1 else 0, keyboard.hides) }
        keyboard.hides = 0
        keyboard.shows = 0
    }

    private fun press(code: Int, source: Int, action: Int = AndroidKeyEvent.ACTION_DOWN, device: Int = odin): Boolean =
        field.performKeyPress(
            KeyEvent(AndroidKeyEvent(0, 0, action, code, 0, 0, device, 0, AndroidKeyEvent.FLAG_FALLBACK, source))
        )

    private fun selection(): TextRange = field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private fun text(): String = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun `hat down moves the focus out`() {
        focusField()
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_DOWN, hat))
        rule.onNodeWithTag("below").assertIsFocused()
        assertEquals("the keyboard hides when the focus leaves", 1, keyboard.hides)
    }

    @Test
    fun `left and right move the focus whatever the caret`() {
        focusField()
        field.performTextInputSelection(TextRange(2))
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_LEFT, hat))
        rule.onNodeWithTag("left").assertIsFocused()
        assertEquals("mario", text())
        assertEquals(TextRange(2), selection())

        focusField()
        field.performTextInputSelection(TextRange(2))
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_RIGHT, hat))
        rule.onNodeWithTag("right").assertIsFocused()
        assertEquals("mario", text())
        assertEquals(TextRange(2), selection())
    }

    @Test
    fun `taking the focus puts the caret after the query, so typing adds to the search`() {
        focusField()
        assertEquals(TextRange(5), selection())
        field.performTextInput("x")
        assertEquals("mariox", query)

        // also when the caret was left elsewhere, or the query changed while the field didn't have the focus
        field.performTextInputSelection(TextRange(1))
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_DOWN, hat))
        rule.runOnIdle { query = "zelda" }
        focusField()
        assertEquals(TextRange(5), selection())
        field.performTextInput("s")
        assertEquals("zeldas", query)
    }

    @Test
    fun `up with nothing above stays put and keeps the caret`() {
        focusField()
        field.performTextInputSelection(TextRange(3))
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_UP, hat))
        field.assertIsFocused()
        assertEquals("no jump to the start", TextRange(3), selection())
        assertEquals(0, keyboard.hides)
    }

    @Test
    fun `B leaves the field and is used up`() {
        focusField()
        assertTrue(press(AndroidKeyEvent.KEYCODE_BUTTON_B, pad))
        assertEquals(1, leaves)
        assertEquals(1, keyboard.hides)
        assertTrue("the up goes with the down (no Back fallback)", press(AndroidKeyEvent.KEYCODE_BUTTON_B, pad, AndroidKeyEvent.ACTION_UP))
        assertEquals(1, leaves)
    }

    @Test
    fun `A and DPAD_CENTER open the keyboard`() {
        focusField()
        assertTrue(press(AndroidKeyEvent.KEYCODE_BUTTON_A, pad))
        assertEquals(1, keyboard.shows)
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_CENTER, hat))
        assertEquals(2, keyboard.shows)
        field.assertIsFocused()
    }

    @Test
    fun `keyboards keep editing`() {
        focusField()
        field.performTextInputSelection(TextRange(5))
        // Megingiard's virtual keyboard: its arrow moves the caret, as before.
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_LEFT, megingiard, device = 0))
        field.assertIsFocused()
        assertEquals(TextRange(4), selection())
        // The on-screen keyboard types through the input connection.
        field.performTextInput("x")
        assertEquals("marixo", query)
        assertEquals(0, leaves)
    }

    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `Back with the on-screen keyboard closed leaves the field, not the screen`() {
        focusField()
        back()
        assertEquals(1, leaves)
        assertEquals(0, backsElsewhere)
    }

    @Test
    fun `Back elsewhere, or with the filters open, isn't the field's`() {
        back()
        assertEquals(0, leaves)
        assertEquals(1, backsElsewhere)

        leaveOnBack = false
        focusField()
        back()
        assertEquals(0, leaves)
        assertEquals(2, backsElsewhere)
    }

    @Test
    fun `the keyboard's Search key leaves the field`() {
        focusField()
        field.performImeAction()
        assertEquals(1, leaves)
    }

    @Test
    fun `from touch mode the hat switches to keyboard mode and moves out`() {
        focusField(keyboardMode = false)
        assertEquals("precondition", InputMode.Touch, rule.runOnIdle { inputModes.inputMode })
        assertTrue(press(AndroidKeyEvent.KEYCODE_DPAD_DOWN, hat))
        assertEquals(InputMode.Keyboard, rule.runOnIdle { inputModes.inputMode })
        rule.onNodeWithTag("below").assertIsFocused()
        assertFalse(leaves > 0)
    }
}
