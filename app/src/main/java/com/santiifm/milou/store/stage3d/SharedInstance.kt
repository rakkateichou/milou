package com.santiifm.milou.store.stage3d

/**
 * One instance shared by everything that [acquire]s it (the Filament Engine of the process: both screens, the
 * activity across a configuration change). Made on the first acquire; destroyed once the last holder has released
 * it, but only after a [post]ed turn of the main loop, so an activity recreated for a configuration change (released
 * by the old one, acquired by the new one in the same relaunch) keeps the engine and every texture on it.
 *
 * Main thread only.
 */
class SharedInstance<T : Any>(
    private val create: () -> T,
    private val destroy: (T) -> Unit,
    private val post: (Runnable) -> Unit,
    private val cancel: (Runnable) -> Unit,
) {
    private var value: T? = null
    private var holders = 0
    private val destroyLater = Runnable {
        if (holders == 0) value?.let { v -> value = null; destroy(v) }
    }

    val current: T? get() = value
    val holderCount: Int get() = holders

    fun acquire(): T {
        // Made before it is counted: a create() that throws (no GPU, no EGL) leaves no holder that nothing releases.
        val v = value ?: create().also { value = it }
        cancel(destroyLater)
        holders++
        return v
    }

    fun release() {
        check(holders > 0) { "released more often than acquired" }
        holders--
        if (holders == 0) post(destroyLater)
    }
}
