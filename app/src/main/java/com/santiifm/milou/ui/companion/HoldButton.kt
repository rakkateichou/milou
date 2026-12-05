package com.santiifm.milou.ui.companion

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** How long a press must last before it starts or stops anything. */
const val HOLD_MS = 600L

/** How long "Keep holding" shows after a press that was too short. */
const val KEEP_HOLDING_MS = 1_500L

/** Where an icon button says "Keep holding" (it has no room of its own); the companion shows it in its legend. */
val LocalKeepHolding = staticCompositionLocalOf<() -> Unit> { {} }

private enum class HoldOutcome { HELD, RELEASED, CANCELLED }

/**
 * Milou r: a button that acts only after a [HOLD_MS] press. Thumbs rest beside the bottom screen, and stopping a
 * torrent loses its progress, so a brush mustn't start or stop anything. A fill grows across it while held; letting
 * go early shows "Keep holding" and does nothing, as does a press that slides off it or turns into a scroll.
 */
@Composable
fun HoldButton(
    label: String,
    onHeld: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    var pressed by remember { mutableStateOf(false) }
    var tooShort by remember { mutableIntStateOf(0) }
    var keepHolding by remember { mutableStateOf(false) }
    LaunchedEffect(tooShort) {
        if (tooShort == 0) return@LaunchedEffect
        keepHolding = true
        delay(KEEP_HOLDING_MS)
        keepHolding = false
    }
    val fill = holdFill(pressed)
    val colors = MaterialTheme.colorScheme
    val container = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.12f)
    val content = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f)
    val shape = RoundedCornerShape(16.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (!enabled) disabled()
            }
            .clip(shape)
            .background(container)
            .drawBehind { drawRect(content.copy(alpha = 0.28f), size = Size(size.width * fill(), size.height)) }
            .holdToConfirm(enabled, onPressed = { pressed = it }, onHeld = onHeld, onTooShort = { tooShort++ }),
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                if (icon != null && !keepHolding) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    if (keepHolding) "Keep holding" else label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** [HoldButton] as a 48 dp round icon; the fill is a ring. "Keep holding" goes to [LocalKeepHolding]. */
@Composable
fun HoldIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onHeld: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var pressed by remember { mutableStateOf(false) }
    val keepHolding = LocalKeepHolding.current
    val fill = holdFill(pressed)
    val colors = MaterialTheme.colorScheme
    val container = if (enabled) colors.primaryContainer else colors.onSurface.copy(alpha = 0.08f)
    val content = if (enabled) colors.onPrimaryContainer else colors.onSurface.copy(alpha = 0.38f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
                if (!enabled) disabled()
            }
            .clip(CircleShape)
            .background(container)
            .holdToConfirm(enabled, onPressed = { pressed = it }, onHeld = onHeld, onTooShort = keepHolding),
    ) {
        if (pressed) {
            CircularProgressIndicator(
                progress = fill,
                strokeWidth = 3.dp,
                color = colors.primary,
                trackColor = Color.Transparent,
                modifier = Modifier.size(46.dp),
            )
        }
        Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
    }
}

/** 0 to 1 over [HOLD_MS] while [pressed], back to 0 quickly after. */
@Composable
private fun holdFill(pressed: Boolean): () -> Float {
    val fill = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) fill.animateTo(1f, tween(HOLD_MS.toInt(), easing = LinearEasing))
        else fill.animateTo(0f, tween(150))
    }
    return { fill.value }
}

/**
 * The hold gesture. The press is consumed, so a row under the button doesn't take it as a tap of its own; a list
 * that scrolls consumes the moves, which cancels the hold.
 *
 * A hold does what the button did when the thumb went down, not what it shows by the time the hold is complete (a
 * download can finish or fail meanwhile). Callers whose button can come to mean another game or another action
 * mid-press key it on those, so such a press is cancelled.
 */
@Composable
private fun Modifier.holdToConfirm(
    enabled: Boolean,
    onPressed: (Boolean) -> Unit,
    onHeld: () -> Unit,
    onTooShort: () -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val pressed by rememberUpdatedState(onPressed)
    val held by rememberUpdatedState(onHeld)
    val tooShort by rememberUpdatedState(onTooShort)
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            awaitFirstDown().consume()
            val action = held // as pressed
            pressed(true)
            val outcome = try {
                withTimeoutOrNull(HOLD_MS) {
                    val up = waitForUpOrCancellation()
                    if (up != null) {
                        up.consume()
                        HoldOutcome.RELEASED
                    } else HoldOutcome.CANCELLED
                } ?: HoldOutcome.HELD
            } finally {
                pressed(false)
            }
            when (outcome) {
                HoldOutcome.HELD -> {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    action()
                    waitForUpOrCancellation()?.consume()
                }
                HoldOutcome.RELEASED -> tooShort()
                HoldOutcome.CANCELLED -> Unit
            }
        }
    }
}
