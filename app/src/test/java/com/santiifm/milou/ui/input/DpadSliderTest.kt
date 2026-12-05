package com.santiifm.milou.ui.input

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyPress
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings' "Concurrent downloads" slider between other settings, with the rail on its left. material3's Slider took
 * all four D-pad directions, also at its ends, so the D-pad stopped on it and only changed the setting.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DpadSliderTest {
    @get:Rule
    val rule = createComposeRule()

    private val sliderFocus = FocusRequester()
    private var value by mutableFloatStateOf(1f)
    private lateinit var inputModes: InputModeManager

    private val slider get() = rule.onNodeWithTag("slider")

    @Before
    fun setUp() {
        rule.setContent {
            inputModes = LocalInputModeManager.current
            Row {
                Button(onClick = {}, modifier = Modifier.testTag("rail")) { Text("Rail") }
                Column {
                    Button(onClick = {}, modifier = Modifier.testTag("above")) { Text("Above") }
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        valueRange = 1f..10f,
                        steps = 8,
                        modifier = Modifier.focusRequester(sliderFocus).dpadSlider(value, 1f..10f).testTag("slider"),
                    )
                    Button(onClick = {}, modifier = Modifier.testTag("below")) { Text("Below") }
                }
            }
        }
    }

    private fun focusSliderAt(start: Float) {
        rule.runOnIdle {
            value = start
            inputModes.requestInputMode(InputMode.Keyboard)
            sliderFocus.requestFocus()
        }
        slider.assertIsFocused()
    }

    /** The Odin's hat: DPAD keys from a JOYSTICK source. */
    private fun press(code: Int) {
        for (action in listOf(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.ACTION_UP)) {
            slider.performKeyPress(KeyEvent(AndroidKeyEvent(0, 0, action, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_JOYSTICK)))
        }
        rule.waitForIdle()
    }

    @Test
    fun `Down moves on to the next setting and leaves the value as it was`() {
        focusSliderAt(3f)
        press(AndroidKeyEvent.KEYCODE_DPAD_DOWN)
        rule.onNodeWithTag("below").assertIsFocused()
        assertEquals(3f, value)
    }

    @Test
    fun `Up moves on to the setting above and leaves the value as it was`() {
        focusSliderAt(3f)
        press(AndroidKeyEvent.KEYCODE_DPAD_UP)
        rule.onNodeWithTag("above").assertIsFocused()
        assertEquals(3f, value)
    }

    @Test
    fun `Left and Right still change the value`() {
        focusSliderAt(3f)
        press(AndroidKeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(4f, value)
        press(AndroidKeyEvent.KEYCODE_DPAD_LEFT)
        press(AndroidKeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(2f, value)
        slider.assertIsFocused()
    }

    @Test
    fun `Left at the lowest value goes back to the rail`() {
        focusSliderAt(1f)
        press(AndroidKeyEvent.KEYCODE_DPAD_LEFT)
        rule.onNodeWithTag("rail").assertIsFocused()
        assertEquals(1f, value)
    }
}
