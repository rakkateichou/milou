package com.santiifm.milou.ui.input

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * A plain outline around a chip or button while it has D-pad focus. Material's own focus tint on chips is too faint
 * to follow from across the room; this matches the outline the game cards get.
 */
@Composable
fun Modifier.focusRing(
    shape: Shape = RoundedCornerShape(8.dp),
    /** Use a contrasting colour on things that are already filled with the primary colour. */
    color: Color = MaterialTheme.colorScheme.primary,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, color, shape) else Modifier)
}
