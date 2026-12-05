package com.santiifm.milou.ui.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Milou r: the D-pad on a material3 Slider in a list.
 *
 * The Slider takes all four directions (Up and Right raise the value, Down and Left lower it) and keeps them at its
 * ends too, so in Settings the D-pad stopped on "Concurrent downloads" and only changed it. Here Up and Down move the
 * focus on, as everywhere else in the list. Left and Right still change the value, and at the end they can't go
 * past they move the focus on (Left at the lowest value goes back to the rail).
 *
 * Put it in the Slider's `modifier`: material3 places that outside the Slider's focus target, so this runs before
 * the Slider's own key handling.
 */
@Composable
fun Modifier.dpadSlider(value: Float, valueRange: ClosedFloatingPointRange<Float>): Modifier {
    val focus = LocalFocusManager.current
    val current by rememberUpdatedState(value)
    val range by rememberUpdatedState(valueRange)
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left.takeIf { current <= range.start }
            Key.DirectionRight -> FocusDirection.Right.takeIf { current >= range.endInclusive }
            else -> null
        } ?: return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
        true
    }
}
