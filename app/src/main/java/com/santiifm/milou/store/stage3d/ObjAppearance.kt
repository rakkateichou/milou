package com.santiifm.milou.store.stage3d

/**
 * What an object of the kit shows for its look, apart from its motion ([CaseRig]): the other half of d-kit.js `set()`
 * and d-kit.css's download styles, as the rules [GameObject3d] and
 * [com.santiifm.milou.store.stage3d.kit.CartridgeObject3d] follow. Pure Kotlin, so JVM tests check them (Filament never
 * loads there).
 *
 * [set] takes each new look and says what the object has to do about it ([Change]); the rest is read off the current
 * look: the main print's tint, the veil, the progress rings, the medium's shadow.
 */
class ObjAppearance {
    var look = ObjLook()
        private set

    /**
     * d-kit.js tier 2 (the back, the inside, the medium) was asked for: by the first look that opens or turns the
     * object round ([set]), or by [takeFull]. Once.
     */
    var full = false
        private set

    /** The download fill line 0..1 the main print is split at; null: no fill (no download, or queued: none yet). */
    var fill: Float? = null
        private set

    /**
     * Whether the grey copies of the prints are wanted: while the game downloads or is queued (the grey shows only
     * during the fill; queued, the next download is ready). Loaded when it turns on, let go when it turns off.
     */
    var grey = false
        private set

    /**
     * Whether the main print (a case's cover, a cartridge's label) is on its material: until then the slot shows its
     * plain colour. Set by the object when the print arrives, which may be after any look.
     */
    var printed = false

    /**
     * What a new look asks of the object: build tier 2 and load its prints ([full]), rebuild the fill ([refill]),
     * load the grey copies ([greyOn]) or let go of them ([greyOff]).
     */
    data class Change(val full: Boolean, val refill: Boolean, val greyOn: Boolean = false, val greyOff: Boolean = false)

    /** Takes [next]. */
    fun set(next: ObjLook): Change {
        look = next
        val needFull = !full && needsFull(next)
        if (needFull) full = true
        val f = fillOf(next)
        val refill = f != fill
        fill = f
        val g = downloading(next)
        val greyOn = g && !grey
        val greyOff = !g && grey
        grey = g
        return Change(needFull, refill, greyOn, greyOff)
    }

    /** Asks for tier 2 without a look that needs it (a turntable shows every side at once): true the first time. */
    fun takeFull(): Boolean {
        if (full) return false
        full = true
        return true
    }

    /** Queued and not under the cursor: the main print in muted colour (d-kit.css `.is-q`: brightness .8). */
    val muted: Boolean get() = look.queued && look.state != ObjState.FOCUS && look.state != ObjState.OPEN

    /**
     * The main print's colour factor (linear RGBA): [plain] (opaque) until the print is on; then white, 80 % while
     * [muted]. The object sets it whenever the look changes and when the print arrives.
     */
    fun tint(plain: FloatArray): FloatArray {
        if (!printed) return floatArrayOf(plain[0], plain[1], plain[2], 1f)
        val k = if (muted) MUTED else 1f
        return floatArrayOf(k, k, k, 1f)
    }

    /** The veil over the spine (a cartridge's end label): how tall (dp, from the top of the span) and how dark. */
    data class Veil(val height: Float, val alpha: Float)

    /**
     * The veil over a spine whose span is [span] dp tall: the part still to download, from the top (d-kit.css
     * `.d3-veil`, `--p`), all of it and lighter while queued; null when there is none (no download, or done).
     */
    fun veil(span: Float): Veil? {
        if (!downloading(look)) return null
        val p = if (look.queued) 0f else (look.progress ?: 1f).coerceIn(0f, 1f)
        val h = span * (1f - p)
        if (h <= 0.01f) return null
        return Veil(h, if (look.queued) VEIL_QUEUED else VEIL_ALPHA)
    }

    /** How much of the progress rings is done: the progress, nothing while queued. */
    val ringPart: Float get() = if (look.queued) 0f else (look.progress ?: 0f)

    /** Whether the progress rings are drawn: downloading or queued (an empty ring), with the medium out. */
    fun ringsOn(mediumShown: Boolean): Boolean = downloading(look) && mediumShown

    companion object {
        /** d-kit.css `.d3-veil`: rgba(6, 6, 8, .7); queued .32. */
        const val VEIL_ALPHA = 0.7f
        const val VEIL_QUEUED = 0.32f

        /** d-kit.css `.is-q`: brightness(.8). */
        const val MUTED = 0.8f

        /** d-kit.js `tierNow()`: an open or turned object needs everything. */
        fun needsFull(look: ObjLook): Boolean = look.state == ObjState.OPEN || look.turn % 360f != 0f

        /** The fill steps with the progress (no glide inside a 3D object); queued: muted, no fill yet. */
        fun fillOf(look: ObjLook): Float? = if (look.progress != null && !look.queued) look.progress.coerceIn(0f, 1f) else null

        /** d-kit.js `dl`: downloading or queued. */
        fun downloading(look: ObjLook): Boolean = look.progress != null || look.queued

        /**
         * The lifted medium's shadow on the tray floor is drawn once its print is on ([printed]), while the inside
         * shows ([interior]) and while it isn't see-through ([opacity]).
         */
        fun mediumShadowOn(printed: Boolean, interior: Boolean, opacity: Float): Boolean = printed && interior && opacity > 0.001f
    }
}
