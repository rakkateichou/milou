package com.santiifm.milou.store.stage3d

/**
 * A screen's SwapChain together with the reference to the native window it draws into, which this class holds.
 *
 * Filament 1.75.1's `Engine.createSwapChain(Surface)` takes a reference to the Surface's native window
 * (`ANativeWindow_fromSurface`) and `destroySwapChain` never gives it back, so every Surface a SwapChain was made for
 * stayed alive until the process died, and with it a sync_file fd (a fence the window still held).
 * On the Thor that was one fd for each screen every time the kit viewer opened, switched sets or got a new surface
 * (143 after about 90 set switches). Filament 1.81.0 fixed it (google/filament#10812), but 1.76 and later need
 * compileSdk 37.
 *
 * So the screen takes the reference itself ([acquire]), has the SwapChain made from the raw window ([create]: Filament
 * takes none for a raw pointer), and when it is done destroys the SwapChain, waits until the driver thread has done so
 * too ([flush]: queued commands may still use the window), and only then gives the reference back ([release]), as
 * 1.81.0 does inside Filament. Generic so that the order is tested on the JVM, where Filament never loads.
 *
 * Main thread only, like the Engine.
 */
class WindowSwapChain<W : Any, S : Any>(
    private val acquire: (W) -> Long,
    private val create: (window: Long) -> S,
    private val destroy: (S) -> Unit,
    private val flush: () -> Unit,
    private val release: (window: Long) -> Unit,
) {
    private var window = 0L

    /** The SwapChain while there is one. */
    var current: S? = null
        private set

    /** Makes a SwapChain for [surface] (in place of the one there was, which goes first). */
    fun attach(surface: W): S {
        detach()
        val w = acquire(surface)
        require(w != 0L) { "no native window for $surface" }
        val sc = try {
            create(w)
        } catch (e: Throwable) {
            // A command that got queued may still use the window: wait for the driver before giving it back.
            flush()
            release(w)
            throw e
        }
        window = w
        current = sc
        return sc
    }

    /** Destroys the SwapChain, waits for the driver to have destroyed it, then gives back its window. */
    fun detach() {
        val sc = current ?: return
        val w = window
        current = null
        window = 0L
        destroy(sc)
        flush()
        release(w)
    }
}
