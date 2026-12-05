package com.santiifm.milou.store.stage3d

import kotlin.math.abs

/**
 * The mockup's motion, ported from d-kit.js and dir-d.js: CSS cubic-bezier easings, transitions that retarget from
 * where the value is now when a new target arrives mid-flight (as CSS does when a transitioned property changes), with
 * delays (the staged open: pose, then the lid, then the medium), and glides whose lag behind the target is capped.
 *
 * Times are System.nanoTime() nanoseconds: the Choreographer's frame times are on the same clock.
 */
class CubicBezier(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    // Control points on the diagonal: the curve is the diagonal (CSS `linear`), no solving needed.
    private val identity = x1 == y1 && x2 == y2

    /** The eased progress at time fraction [t] 0..1 (x(u) = t solved by Newton, as dir-d.js `bez()` does). */
    fun at(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        if (identity) return t
        var u = t
        for (i in 0 until 8) {
            val x = 3 * (1 - u) * (1 - u) * u * x1 + 3 * (1 - u) * u * u * x2 + u * u * u - t
            val dx = 3 * (1 - u) * (1 - u) * x1 + 6 * (1 - u) * u * (x2 - x1) + 3 * u * u * (1 - x2)
            if (abs(x) < 1e-4f || dx == 0f) break
            u = (u - x / dx).coerceIn(0f, 1f)
        }
        return 3 * (1 - u) * (1 - u) * u * y1 + 3 * (1 - u) * u * u * y2 + u * u * u
    }
}

/** The mockup's easing curves (d-kit.css `--eP`, `--eL`, `--eM`; dir-d.js `EASE` and `SWING`). */
object Ease {
    val POSE = CubicBezier(.2f, .8f, .25f, 1f)      // the object's pose
    val LID = CubicBezier(.45f, .05f, .2f, 1f)      // the lid on its hinge
    val MEDIUM = CubicBezier(.25f, .8f, .25f, 1f)   // the disc, UMD or card
    val GLIDE = CubicBezier(.2f, .75f, .25f, 1f)    // camera and shelf tracks
    val SWING = CubicBezier(.3f, .72f, .2f, 1f)     // the world's swing on a tab change
    val SPIN_STOP = CubicBezier(.2f, .6f, .35f, 1f) // a spinning medium finishing its turn
    val CSS_EASE = CubicBezier(.25f, .1f, .25f, 1f) // CSS `ease` (the focus ring fading out)
    val LINEAR = CubicBezier(0f, 0f, 1f, 1f)
}

private const val MS = 1_000_000L

/**
 * One animated value, a CSS transition: [set] starts a transition to a new target from the value it has now, after an
 * optional delay; [value] samples it. Like CSS, a target equal to the current one changes nothing, and a transition
 * back to where the running one started (an open interrupted by a close) is shortened by how far the running one got
 * (the CSS Transitions "reversing shortening factor"), so a quick reversal is quick.
 */
class Tween(initial: Float) {
    private var from = initial
    private var to = initial
    private var t0 = 0L
    private var dur = 0L
    private var delay = 0L
    private var ease = Ease.POSE
    private var reverseStart = initial
    private var factor = 1f

    val target: Float get() = to

    fun set(target: Float, nowNanos: Long, durMs: Long, delayMs: Long = 0, easing: CubicBezier = Ease.POSE) {
        if (target == to) return
        val current = value(nowNanos)
        if (running(nowNanos) && target == reverseStart) {
            // Back to where the running transition came from: shortened in proportion to the distance covered.
            factor = abs(progress(nowNanos) * factor + 1f - factor).coerceIn(0f, 1f)
            reverseStart = to
        } else {
            factor = 1f
            reverseStart = current
        }
        from = current
        to = target
        t0 = nowNanos
        dur = (durMs * MS * factor).toLong()
        delay = if (delayMs >= 0) delayMs * MS else (delayMs * MS * factor).toLong()
        ease = easing
    }

    /** Jumps to [target] with no transition. */
    fun snap(target: Float) {
        from = target; to = target; dur = 0; delay = 0; reverseStart = target; factor = 1f
    }

    /**
     * The eased progress 0..1 of the transition (0 during its delay). A time before the transition was set (a frame
     * whose vsync came before the press) counts as its start.
     */
    private fun progress(nowNanos: Long): Float {
        val elapsed = maxOf(nowNanos, t0) - t0 - delay
        if (elapsed < 0) return 0f
        if (dur == 0L) return 1f
        return ease.at((elapsed.toFloat() / dur).coerceIn(0f, 1f))
    }

    /** The value at [nowNanos]; exactly the target once the transition is over. */
    fun value(nowNanos: Long): Float {
        val p = progress(nowNanos)
        return if (p >= 1f) to else from + (to - from) * p
    }

    /** Still changing at [nowNanos] (its delay included). */
    fun running(nowNanos: Long) = maxOf(nowNanos, t0) < t0 + delay + dur

    /** When the running transition ends (its start when nothing runs). */
    fun endNanos(): Long = t0 + delay + dur
}

/**
 * dir-d.js `glide()`: a value (a shelf's track, the camera) that eases to each new target from where it is now, its
 * lag behind the target capped at [lag] (a held D-pad can never outrun the view), always with the glide curve.
 */
class Glide(initial: Float) {
    private var from = initial
    private var to = initial
    private var t0 = 0L
    private var dur = 0L

    val target: Float get() = to

    fun set(target: Float, nowNanos: Long, durMs: Long, lag: Float = 0f) {
        if (target == to) return
        var cur = value(nowNanos)
        if (lag > 0f) cur = cur.coerceIn(target - lag, target + lag)
        from = cur
        to = target
        t0 = nowNanos
        dur = if (abs(cur - target) < 0.5f) 0L else durMs * MS
    }

    fun snap(target: Float) { from = target; to = target; dur = 0 }

    fun value(nowNanos: Long): Float {
        if (dur == 0L) return to
        val t = ((maxOf(nowNanos, t0) - t0).toFloat() / dur).coerceIn(0f, 1f)
        return if (t >= 1f) to else from + (to - from) * Ease.GLIDE.at(t)
    }

    fun running(nowNanos: Long) = dur != 0L && maxOf(nowNanos, t0) < t0 + dur

    companion object {
        /** dir-d.js: a shelf's track (240 ms, 150 ms while the D-pad is held) and the camera (270 ms, 190 ms). */
        const val TRACK_MS = 240L
        const val TRACK_FAST_MS = 150L
        const val CAMERA_MS = 270L
        const val CAMERA_FAST_MS = 190L

        /** Presses closer together than this count as a held D-pad (the fast glides). */
        const val FAST_PRESS_MS = 150L
    }
}

/**
 * d-kit.js `TIMES`: for one change of state, the durations (t) and delays (d) in ms of the pose (P), the lid (L)
 * and the medium (M); [all] is when the last of them ends.
 */
data class Timing(val tP: Long, val dP: Long, val tL: Long, val dL: Long, val tM: Long, val dM: Long) {
    val all: Long get() = maxOf(tP + dP, tL + dL, tM + dM)

    /** "A press during a running open/close retargets at once: no staged delays." */
    fun undelayed() = copy(dP = 0, dL = 0, dM = 0)

    companion object {
        val MOVE = Timing(220, 0, 220, 0, 220, 0)
        val TURN = Timing(420, 0, 300, 0, 300, 0)
        val OPEN = Timing(480, 0, 430, 110, 400, 300)
        val OPEN_CART = Timing(640, 0, 0, 0, 0, 0)
        val CLOSE = Timing(380, 120, 300, 60, 260, 0)
        val ZERO = Timing(0, 0, 0, 0, 0, 0)
    }
}
