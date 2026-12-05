package com.santiifm.milou.store.stage3d

import android.view.Surface
import com.google.android.filament.NativeSurface

/**
 * A [Surface]'s native window (`ANativeWindow`), as a reference this app holds and gives back itself: the app's own
 * JNI (libstore3d, app/src/main/cpp/native_windows.c). [WindowSwapChain] says why. Main thread only, like the Engine.
 */
object NativeWindows {
    init {
        System.loadLibrary("store3d")
    }

    /** The window of [surface], with one reference on it that [release] gives back; 0 for a released Surface. */
    fun acquire(surface: Surface): Long = nAcquire(surface)

    /** Gives back a reference [acquire] took (nothing for 0). */
    fun release(window: Long) = nRelease(window)

    /**
     * [window] as Filament's [NativeSurface], for `Engine.createSwapChainFromNativeSurface`: Filament makes the
     * SwapChain from that raw pointer without taking a reference of its own (its getNativeObject() is the pointer).
     * The window must outlive the SwapChain.
     */
    fun nativeSurface(window: Long): NativeSurface = Window(window)

    // NativeSurface(0, 0) makes no native object: on Android its natives are libstore3d's stubs (loaded above).
    private class Window(private val window: Long) : NativeSurface(0, 0) {
        override fun getNativeObject(): Long = window
    }

    @JvmStatic private external fun nAcquire(surface: Surface): Long

    @JvmStatic private external fun nRelease(window: Long)
}
