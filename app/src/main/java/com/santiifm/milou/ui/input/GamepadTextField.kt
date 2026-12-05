package com.santiifm.milou.ui.input

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** What a key does on a focused text field: [PASS] leaves it to the field (typing, keyboards). */
internal enum class FieldKey { PASS, UP, DOWN, LEFT, RIGHT, SHOW_KEYBOARD, LEAVE }

/**
 * Milou r: the controller's keys on a focused text field.
 *
 * Compose lets the D-pad out of a text field only for devices that report SOURCE_DPAD. The Thor's Odin Controller
 * doesn't: its buttons come as KEYBOARD|GAMEPAD (0x501), and its hat D-pad and left stick as DPAD keys that Android
 * makes up with source JOYSTICK. The field then took every direction as a caret move, and A as a no-op, so there
 * was no way out with the controller. Keyboards (the IME's own key events, Megingiard's virtual keyboard
 * KEYBOARD|DPAD 0x301) have neither bit and keep editing.
 */
internal object GamepadTextFieldKeys {
    fun fromController(source: Int): Boolean =
        (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

    fun action(keyCode: Int, source: Int, leaveOnB: Boolean): FieldKey =
        if (!fromController(source)) FieldKey.PASS else when (keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_UP -> FieldKey.UP
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> FieldKey.DOWN
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> FieldKey.LEFT
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> FieldKey.RIGHT
            // A, and the DPAD_CENTER that A and Start fall back to.
            AndroidKeyEvent.KEYCODE_BUTTON_A, AndroidKeyEvent.KEYCODE_DPAD_CENTER -> FieldKey.SHOW_KEYBOARD
            AndroidKeyEvent.KEYCODE_BUTTON_B -> if (leaveOnB) FieldKey.LEAVE else FieldKey.PASS
            else -> FieldKey.PASS // DEL/SPACE (X/Y's fallbacks off Browse), BACK, ENTER...
        }
}

/**
 * On a focused text field the controller navigates and never edits, as Compose already does for D-pad devices:
 * the D-pad moves the focus out (nothing that way: the key is used up, the caret stays), A opens the on-screen
 * keyboard, and B calls [onLeave]. With [onLeave] null, B keeps its Back meaning (the keyboard hides, then the
 * dialog closes or the page goes back).
 *
 * The keys are taken before the on-screen keyboard sees them. While it shows, the IME gets every key ahead of the
 * app, and on the Thor FUTO used the D-pad itself and sent it on as a keyboard's arrow keys (no controller source),
 * so the D-pad only moved the caret and there was no way out of the field until the keyboard was closed.
 *
 * The D-pad landing on the field doesn't open the on-screen keyboard either (A does, and so does a tap): a field
 * takes the focus on the way to the buttons around it, and on the Thor the keyboard then covered the whole second
 * screen.
 *
 * Put it in the field's own `modifier`: material3 places that outside the inner text field's focus target, so this
 * runs before the field's own key handling, and its focus callback after the field's.
 */
@Composable
fun Modifier.gamepadTextField(onLeave: (() -> Unit)? = null): Modifier {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val inputModes = LocalInputModeManager.current
    val leave by rememberUpdatedState(onLeave)
    val onKey: (KeyEvent) -> Boolean = handler@{ event ->
        val native = event.nativeKeyEvent
        val action = GamepadTextFieldKeys.action(native.keyCode, native.source, leaveOnB = leave != null)
        if (action == FieldKey.PASS) return@handler false
        if (event.type != KeyEventType.KeyDown) return@handler true // the up of a key taken here
        // A and B don't leave touch mode by themselves, and in touch mode the buttons around can't take the focus.
        if (inputModes.inputMode != InputMode.Keyboard) inputModes.requestInputMode(InputMode.Keyboard)
        when (action) {
            FieldKey.UP -> if (focus.moveFocus(FocusDirection.Up)) keyboard?.hide()
            FieldKey.DOWN -> if (focus.moveFocus(FocusDirection.Down)) keyboard?.hide()
            FieldKey.LEFT -> if (focus.moveFocus(FocusDirection.Left)) keyboard?.hide()
            FieldKey.RIGHT -> if (focus.moveFocus(FocusDirection.Right)) keyboard?.hide()
            FieldKey.SHOW_KEYBOARD -> keyboard?.show()
            FieldKey.LEAVE -> {
                keyboard?.hide()
                leave?.invoke()
            }
            FieldKey.PASS -> Unit
        }
        true
    }
    return this
        // The field's own focus callback has just started its input session, which asks for the keyboard. A hide
        // sent now goes out with it in one batch, so the keyboard doesn't even begin to show. The session stays, so
        // a hardware keyboard (Megingiard) still types.
        .onFocusChanged { if (it.isFocused && inputModes.inputMode == InputMode.Keyboard) keyboard?.hide() }
        .onPreInterceptKeyBeforeSoftKeyboard(onKey)
        .onPreviewKeyEvent(onKey) // keys handed to the view without the window's pre-IME step (tests)
}
