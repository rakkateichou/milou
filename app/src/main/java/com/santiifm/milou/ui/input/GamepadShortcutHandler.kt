package com.santiifm.milou.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager

val LocalGamepadShortcuts = staticCompositionLocalOf { GamepadShortcuts() }

/**
 * Handles the shortcut buttons while this composable is on screen. [onKey] gets the Android key code.
 *
 * A shortcut the screen takes also switches Compose to keyboard mode, as a D-pad press would. The activity takes
 * these keys before Compose sees them, so after a touch (or right after launch) X would otherwise open the filters
 * with nothing focused, and the first game would not get the focus after L1/R1/Select.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GamepadShortcutHandler(onKey: (Int) -> Boolean) {
    val shortcuts = LocalGamepadShortcuts.current
    val inputModes = LocalInputModeManager.current
    val current by rememberUpdatedState(onKey)
    DisposableEffect(shortcuts, inputModes) {
        val h: (Int) -> Boolean = { current(it) }
        shortcuts.register(h) {
            if (inputModes.inputMode != InputMode.Keyboard) inputModes.requestInputMode(InputMode.Keyboard)
        }
        onDispose { shortcuts.unregister(h) }
    }
}
