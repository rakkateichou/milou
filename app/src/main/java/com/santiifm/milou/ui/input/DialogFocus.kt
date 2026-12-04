package com.santiifm.milou.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first

/**
 * The button a dialog starts on with a D-pad (call it inside the dialog's content, e.g. its dismissButton) when
 * [enabled], i.e. when the screen under the dialog is in keyboard mode.
 *
 * A dialog is a window of its own and starts in the system's touch mode. On the Thor (Android 13, one touch mode
 * for both screens, held by the other screen) that stays "touch" however much the D-pad is used here, and in
 * touch mode a button can't take focus: the request did nothing and the dialog opened with nothing focused. So
 * the dialog's window first switches itself to keyboard mode, as the D-pad would, once it has window focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun rememberDialogStartFocus(enabled: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val inputModes = LocalInputModeManager.current
    LaunchedEffect(enabled, window, inputModes) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { window.isWindowFocused }.first { it }
        if (inputModes.inputMode != InputMode.Keyboard) inputModes.requestInputMode(InputMode.Keyboard)
        withFrameNanos { }
        try { requester.requestFocus() } catch (_: Exception) {}
    }
    return requester
}
