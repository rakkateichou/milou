package com.santiifm.milou.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

val LocalGamepadShortcuts = staticCompositionLocalOf { GamepadShortcuts() }

/** Handles the shortcut buttons while this composable is on screen. [onKey] gets the Android key code. */
@Composable
fun GamepadShortcutHandler(onKey: (Int) -> Boolean) {
    val shortcuts = LocalGamepadShortcuts.current
    val current by rememberUpdatedState(onKey)
    DisposableEffect(shortcuts) {
        val h: (Int) -> Boolean = { current(it) }
        shortcuts.register(h)
        onDispose { shortcuts.unregister(h) }
    }
}
