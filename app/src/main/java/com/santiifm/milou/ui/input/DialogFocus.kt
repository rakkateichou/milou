package com.santiifm.milou.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first

/**
 * The button a dialog starts on with a D-pad (call it inside the dialog's content, e.g. its dismissButton).
 *
 * The request waits until the dialog's window has focus. Made straight away it doesn't take, so the dialog opened
 * with nothing focused and the first D-pad press only picked a button.
 */
@Composable
fun rememberDialogStartFocus(enabled: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    LaunchedEffect(enabled, window) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { window.isWindowFocused }.first { it }
        withFrameNanos { }
        try { requester.requestFocus() } catch (_: Exception) {}
    }
    return requester
}
