package com.santiifm.milou.store.stage3d

import android.view.Choreographer

/**
 * The one frame clock of the 3D layer, for every screen: frames only on demand, nothing while nothing moves.
 *
 * Each tick advances every screen's animations once, then draws the screens that changed: one that was invalidated
 * (its surface came, a print arrived, an object was set), one that is moving, and one that stopped moving in this
 * tick (its final pose still has to be drawn). The next tick is asked for only while something moves or a draw was
 * skipped (`Renderer.beginFrame` returns false while the GPU is behind). Main thread only, like everything Filament.
 */
class FrameClock(private val scheduler: FrameScheduler) {

    /** A screen the clock drives (a [ScreenRenderer]). */
    interface Screen {
        /** Moves the animations to [frameTimeNanos]; true while anything is still moving. */
        fun advance(frameTimeNanos: Long): Boolean

        /** Draws a frame; false when it couldn't (the GPU is behind) and should be tried again. */
        fun draw(frameTimeNanos: Long): Boolean
    }

    private class Entry(val screen: Screen) {
        var invalid = true
        var moving = false
    }

    private val entries = ArrayList<Entry>()
    private var posted = false

    /** Ticks run so far, and frames drawn (all screens): the viewer shows them, so idle frames are easy to spot. */
    var ticks = 0L
        private set
    var draws = 0L
        private set

    /** Whether a tick is waiting for the next vsync. */
    val pending: Boolean get() = posted

    fun add(screen: Screen) {
        if (entries.none { it.screen === screen }) entries += Entry(screen)
        requestFrame()
    }

    fun remove(screen: Screen) {
        entries.removeAll { it.screen === screen }
    }

    /** [screen] changed and is drawn in the next tick. */
    fun invalidate(screen: Screen) {
        entries.firstOrNull { it.screen === screen }?.invalid = true
        requestFrame()
    }

    /** Asks for one tick (animations started); a no-op while one is already waiting. */
    fun requestFrame() {
        if (posted) return
        posted = true
        scheduler.post(::tick)
    }

    private fun tick(frameTimeNanos: Long) {
        posted = false
        ticks++
        var again = false
        for (e in entries.toList()) {
            val wasMoving = e.moving
            e.moving = e.screen.advance(frameTimeNanos)
            if (e.moving || wasMoving) e.invalid = true
            if (e.invalid) {
                if (e.screen.draw(frameTimeNanos)) {
                    e.invalid = false
                    draws++
                }
            }
            if (e.moving || e.invalid) again = true
        }
        if (again) requestFrame()
    }

    fun stop() {
        if (posted) scheduler.cancel()
        posted = false
    }
}

/** Where ticks come from: the main thread's Choreographer on the device, a fake in tests. */
interface FrameScheduler {
    fun post(callback: (frameTimeNanos: Long) -> Unit)
    fun cancel()
}

/** One Choreographer callback at a time (the main thread's; it follows the default display's vsync). */
class ChoreographerScheduler : FrameScheduler, Choreographer.FrameCallback {
    private var callback: ((Long) -> Unit)? = null

    override fun post(callback: (frameTimeNanos: Long) -> Unit) {
        this.callback = callback
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun cancel() {
        callback = null
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val cb = callback ?: return
        callback = null
        cb(frameTimeNanos)
    }
}
