package com.santiifm.milou.ui.input

import android.view.KeyEvent

/**
 * Milou r: gamepad shortcut buttons (X, Y, L1, R1, Select...) for the screen on show, whatever has focus.
 *
 * Compose only hands key events to the focused node and its parents, so a screen's own key modifier misses the
 * buttons while focus sits in the navigation rail, or nowhere yet. The activity asks [dispatch] first instead.
 */
class GamepadShortcuts {
    private var handler: ((Int) -> Boolean)? = null
    private var onTaken: () -> Unit = {}
    private val consumedDowns = HashSet<Int>()

    /** Called by the activity for every key event; true when a screen took it. */
    fun dispatch(event: KeyEvent): Boolean = onKey(event.action, event.keyCode, event.repeatCount)

    /** [dispatch] without the event object. The up of a key goes where its down went. */
    fun onKey(action: Int, code: Int, repeatCount: Int = 0): Boolean {
        if (!isShortcutKey(code)) return false
        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount > 0) return code in consumedDowns
                val taken = handler?.invoke(code) == true
                if (taken) {
                    consumedDowns += code
                    onTaken()
                }
                taken
            }
            KeyEvent.ACTION_UP -> consumedDowns.remove(code)
            else -> false
        }
    }

    fun register(h: (Int) -> Boolean) = register(h) {}

    /** [h] gets the shortcut presses; [onTaken] runs after each one it takes (not for auto-repeat). */
    fun register(h: (Int) -> Boolean, onTaken: () -> Unit) {
        handler = h
        this.onTaken = onTaken
    }

    /** Only drops [h] if it's still the current handler (a screen leaving after the next one arrived). */
    fun unregister(h: (Int) -> Boolean) {
        if (handler === h) {
            handler = null
            onTaken = {}
        }
    }

    companion object {
        private val KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_SELECT,
        )
        fun isShortcutKey(code: Int) = code in KEYS
    }
}
