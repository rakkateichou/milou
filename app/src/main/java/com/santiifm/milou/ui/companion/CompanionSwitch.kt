package com.santiifm.milou.ui.companion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** A companion window on screen. */
interface CompanionWindow {
    val displayId: Int
    fun dismiss()
}

/**
 * Milou r: when the companion window shows, as a plain state machine (no Android objects). [CompanionHost] feeds it
 * the activity's lifecycle, the setting and the displays.
 *
 * There is at most one window. It shows on [target] while the activity is [started], the companion is [enabled]
 * and not [hidden]. [open] returns null when the window couldn't be shown (the display went away meanwhile).
 */
class CompanionSwitch(
    private val open: (displayId: Int) -> CompanionWindow?,
    private val now: () -> Long,
) {
    var started = false
        private set
    var enabled = true
    var hidden = false
    var target: Int? = null

    var window: CompanionWindow? = null
        private set

    private val reshows = ArrayDeque<Long>()

    fun start() {
        started = true
        reshows.clear()
        update()
    }

    fun stop() {
        started = false
        update()
    }

    /** Shows, moves or dismisses the window to match the state. */
    fun update() {
        val want = if (started && enabled && !hidden) target else null
        val w = window
        if (w != null && w.displayId == want) return
        if (w != null) {
            window = null
            w.dismiss()
        }
        if (want != null) window = open(want)
    }

    /**
     * The system dismissed [w] (its display was removed or changed). Shows it again, unless that keeps happening:
     * after 3 re-shows within 10 s it waits for the next start, display or setting event.
     */
    fun onSelfDismissed(w: CompanionWindow) {
        if (window !== w) return
        window = null
        if (!started) return
        val t = now()
        while (reshows.isNotEmpty() && t - reshows.first() > RESHOW_WINDOW_MS) reshows.removeFirst()
        if (reshows.size >= MAX_RESHOWS) return
        reshows.addLast(t)
        update()
    }

    companion object {
        const val MAX_RESHOWS = 3
        const val RESHOW_WINDOW_MS = 10_000L
    }
}

/**
 * The companion's Hide button: it stays hidden until Milou r next comes to the front, but not across a recreation
 * (rotation), which stops and starts the activity without the user leaving. Turning the Settings switch on shows it
 * again at once ([followSwitch]).
 */
class CompanionHide {
    private val _hidden = MutableStateFlow(false)
    val hidden: StateFlow<Boolean> = _hidden.asStateFlow()
    private var recreating = false

    fun hide() {
        _hidden.value = true
    }

    /** Ends Hide whenever [enabled] (the Settings switch) turns on, for as long as [scope] lives. */
    fun followSwitch(enabled: StateFlow<Boolean>, scope: CoroutineScope): Job =
        scope.launch { enabled.drop(1).collect { on -> if (on) _hidden.value = false } }

    fun onForeground() {
        if (!recreating) _hidden.value = false
        recreating = false
    }

    fun onBackground(recreating: Boolean) {
        this.recreating = recreating
    }
}
