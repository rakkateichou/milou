package com.santiifm.milou.store.stage3d

/**
 * What [ObjectPrints.load] puts prints on: a [KitObject3d] (an interface, so JVM tests can stand in for one).
 */
interface PrintTarget<K> {
    /**
     * Shows the pool's print [key], with one more reference to it. False only when the pool doesn't have it and the
     * object wants it: it has to be drawn and uploaded ([ObjectPrints.load]). True when it is shown now or already, or
     * the object doesn't want it (it was destroyed).
     */
    fun attach(key: K): Boolean
}

/**
 * The prints one object shows, each held by one reference in [pool] (so the pool never evicts them) until it lets go
 * of them. Generic, so the bookkeeping runs in JVM tests. Main thread only.
 */
class PrintHolds<K : Any, T : Any>(private val pool: TexturePool<K, T>) {
    private val held = LinkedHashSet<K>()

    operator fun contains(key: K) = key in held

    /** What is held, in the order it was taken. */
    val keys: Set<K> get() = held

    /**
     * Holds [key] if the pool has it, handing its texture to [show] the first time. False when the pool doesn't have
     * it; true when it is held, now or already.
     */
    fun hold(key: K, show: (T) -> Unit): Boolean {
        if (key in held) return true
        val tex = pool.peek(key) ?: return false
        pool.acquire(key) { error("not reached: the pool has it") }
        held += key
        show(tex)
        return true
    }

    /** Lets go of [key] (nothing when it isn't held): the pool may evict it once nothing else holds it. */
    fun release(key: K) {
        if (held.remove(key)) pool.release(key)
    }

    fun releaseAll() {
        val all = held.toList()
        held.clear()
        all.forEach(pool::release)
    }
}
