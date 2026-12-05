package com.santiifm.milou.store.stage3d

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * d-kit.js `drag()`: dragging sideways turns an object (the turntable) [k] degrees per dp, and on release it settles
 * on the nearest quarter turn, carried a little further by the release speed. A touch that never moved 6 dp
 * sideways is a tap. Pure: positions in dp, times in ms; the caller sets the object's turn.
 */
class TurnDrag(private val k: Float = 0.75f, private val snap: Boolean = true) {
    private var active = false
    private var x0 = 0f
    private var y0 = 0f
    private var lx = 0f
    private var lt = 0L
    private var vel = 0f // dp per ms, smoothed
    private var t0 = 0f

    /** Whether this touch turned the object (it is not a tap). */
    var moved = false
        private set

    /** Whether it moved vertically before it moved sideways (a scroll, not a tap either). */
    var slid = false
        private set

    /** A finger went down at ([x], [y]) on an object turned [turn] degrees; false while another touch is active. */
    fun down(x: Float, y: Float, timeMs: Long, turn: Float): Boolean {
        if (active) return false
        active = true
        x0 = x; lx = x; y0 = y; lt = timeMs; vel = 0f; t0 = turn
        moved = false; slid = false
        return true
    }

    /** The turn to show now, without motion; null until the finger has moved [SLOP] dp sideways. */
    fun move(x: Float, y: Float, timeMs: Long): Float? {
        if (!active) return null
        val dx = x - x0
        if (!moved && abs(dx) < SLOP) {
            if (abs(y - y0) >= SLOP) slid = true
            return null
        }
        moved = true
        vel = vel * 0.6f + 0.4f * ((x - lx) / max(8f, (timeMs - lt).toFloat()))
        lx = x; lt = timeMs
        return t0 + dx * k
    }

    /** The finger lifted, the object turned [current]: the turn to settle on (with motion), or null for a tap. */
    fun up(current: Float): Float? {
        if (!active) return null
        active = false
        if (!moved) return null
        var t = current + (vel * 180f * k).coerceIn(-MAX_FLING, MAX_FLING)
        if (snap) t = floor(t / 90f + 0.5f) * 90f // JS Math.round
        return t
    }

    /** A cancelled touch: it settles like a release. */
    fun cancel(current: Float): Float? = up(current)

    companion object {
        const val SLOP = 6f
        const val MAX_FLING = 120f
    }
}
