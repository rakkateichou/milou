package com.santiifm.milou.store.stage3d

/**
 * The prints on the GPU, shared by both screens (one Engine) and by every object that shows them: keyed by game,
 * print kind and size tier, reference-counted by the objects that show them, and evicted least recently used first
 * once the pool is over its budget. A print in use is never evicted (the pool may go over budget while the screens
 * really show that much); an unused one stays until the budget needs its room, so going back to a shelf is free.
 *
 * Generic over the texture type so the bookkeeping runs in JVM tests; [destroy] frees a texture on the GPU.
 * Main thread only.
 */
class TexturePool<K : Any, T : Any>(
    val budgetBytes: Long = DEFAULT_BUDGET,
    private val destroy: (T) -> Unit,
) {
    private class Entry<T>(val value: T, val bytes: Long) {
        var refs = 0
    }

    // Access order: the first entry is the least recently used.
    private val entries = LinkedHashMap<K, Entry<T>>(64, 0.75f, true)

    var usedBytes = 0L
        private set

    val size: Int get() = entries.size

    operator fun contains(key: K) = key in entries

    fun refs(key: K): Int = entries[key]?.refs ?: 0

    /**
     * The texture for [key], one more reference to it; made by [make] (texture and its size in bytes) when the pool
     * doesn't have it. Release it with [release] when the object no longer shows it.
     */
    fun acquire(key: K, make: () -> Pair<T, Long>): T {
        val e = entries[key] ?: make().let { (value, bytes) ->
            Entry(value, bytes).also { entries[key] = it; usedBytes += bytes }
        }
        e.refs++
        trim()
        return e.value
    }

    /** Adds [value] for [key] (made elsewhere, e.g. when an upload finished) with one reference, like [acquire]. */
    fun put(key: K, value: T, bytes: Long): T = acquire(key) { value to bytes }

    /** The texture for [key] if the pool has it, as most recently used, without a new reference. */
    fun peek(key: K): T? = entries[key]?.value

    fun release(key: K) {
        val e = entries[key] ?: return
        if (e.refs > 0) e.refs--
        trim()
    }

    /** Evicts unused prints, least recently used first, while the pool is over budget. */
    fun trim() {
        if (usedBytes <= budgetBytes) return
        val it = entries.entries.iterator()
        while (usedBytes > budgetBytes && it.hasNext()) {
            val (_, e) = it.next()
            if (e.refs > 0) continue
            it.remove()
            usedBytes -= e.bytes
            destroy(e.value)
        }
    }

    /** Frees everything (the Engine is going away). */
    fun clear() {
        for (e in entries.values) destroy(e.value)
        entries.clear()
        usedBytes = 0
    }

    companion object {
        /** Both screens together (three-d §5.5: a top screen of ~40 objects needs ~55 MB at the shelf tier). */
        const val DEFAULT_BUDGET = 96L * 1024 * 1024

        /** GPU bytes of an RGBA8 texture, with its full mip chain (4/3 of the base level) when [mipmapped]. */
        fun bytesOf(width: Int, height: Int, mipmapped: Boolean = true): Long {
            val base = width.toLong() * height * 4
            return if (mipmapped) base * 4 / 3 else base
        }
    }
}

/**
 * What a print is (d-kit.js: the cover, its grey download copy, the spine, a medium's label...). A game's own: COVER,
 * COVER_GREY, SPINE, BACK, LABEL (a disc's or the UMD's label, a card's face), LABEL_GREY (a card's face as it shows
 * while downloading), LID (the inside of the lid). Shared by every game of a format ([PrintKey.gameId] starting with
 * "kit:"): FLOOR (a tray's floor), DATA (a disc's data side), HINGE (a jewel case's hinge strip), MEDIUM_BACK (a
 * card's back), SHADOW (the lifted medium's shadow on the floor), CART_FACE and CART_BACK (a cartridge's front and
 * back: shell, recess, ridges). A cartridge's own: LABEL and LABEL_GREY (its label), SPINE (its end label), BACK (the
 * sticker on its back).
 */
enum class PrintKind {
    COVER, COVER_GREY, SPINE, LABEL, BACK, SHADOW, LABEL_GREY, LID, FLOOR, DATA, HINGE, MEDIUM_BACK, CART_FACE, CART_BACK;

    /** A grey copy, shown only while the game downloads: loaded while it downloads or is queued, let go after. */
    val grey: Boolean get() = this == COVER_GREY || this == LABEL_GREY
}

/** A print's key in the [TexturePool]: a game's print of a kind at a size [tier] (0 shelf, 1 page and turntable). */
data class PrintKey(val gameId: String, val kind: PrintKind, val tier: Int = 0)
