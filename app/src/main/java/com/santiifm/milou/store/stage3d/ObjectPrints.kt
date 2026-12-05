package com.santiifm.milou.store.stage3d

import android.graphics.Bitmap

/**
 * One object's prints, from box art (or none) to the GPU: [keys] says which it needs, [draw] draws the ones the
 * pool doesn't have yet (any thread: Canvas only), [show] uploads them into the shared pool and puts them on the
 * object (main thread). Both screens' objects of a game share a tier's prints.
 */
object ObjectPrints {

    /** The prints an object of [format] shows at [tier]. */
    fun keys(gameId: String, format: KitFormat, tier: Int): List<PrintKey> = buildList {
        add(PrintKey(gameId, PrintKind.COVER, tier))
        add(PrintKey(gameId, PrintKind.COVER_GREY, tier))
        add(PrintKey(gameId, PrintKind.SPINE, tier))
        if (format.medium == MediumKind.DISC) add(PrintKey(gameId, PrintKind.LABEL, tier))
    }

    /**
     * Draws [keys] for an object [w] x [h] x [d] dp at [px] dp per mm; [art] null gives the placeholder cover (and
     * a plain label). Returns a bitmap per key; the caller hands them to [show], which recycles them.
     */
    fun draw(
        keys: List<PrintKey>,
        art: Bitmap?,
        title: String,
        format: KitFormat,
        tones: Tones,
        w: Float,
        h: Float,
        d: Float,
        px: Float,
    ): Map<PrintKey, Bitmap> {
        if (keys.isEmpty()) return emptyMap()
        val out = LinkedHashMap<PrintKey, Bitmap>()
        val needCover = keys.any { it.kind == PrintKind.COVER || it.kind == PrintKind.COVER_GREY }
        val tier = keys.first().tier
        val cover = if (needCover) {
            val (cw, ch) = PrintLayout.textureSize(w, h, tier).let { it[0] to it[1] }
            if (art != null) PrintShop.cover(art, cw, ch) else PrintShop.placeholder(title, format.band, tones, cw, ch)
        } else null
        for (k in keys) {
            out[k] = when (k.kind) {
                PrintKind.COVER -> cover!!
                PrintKind.COVER_GREY -> PrintShop.grey(cover!!)
                PrintKind.SPINE -> PrintLayout.textureSize(d, h, k.tier).let {
                    PrintShop.spine(title, format.band, tones, it[0], it[1], d, big = k.tier >= 1)
                }
                PrintKind.LABEL -> {
                    val dia = format.discMm * px
                    PrintShop.discLabel(art, format, tones, PrintLayout.textureSize(dia, dia, k.tier)[0])
                }
                PrintKind.BACK, PrintKind.SHADOW -> continue
            }
        }
        if (cover != null && PrintKey(keys.first().gameId, PrintKind.COVER, tier) !in keys) cover.recycle()
        return out
    }

    /**
     * Uploads [drawn] into [Store3dCore.prints] (those the pool got meanwhile from another object are dropped) and
     * shows every print of [keys] that is in the pool on [obj]. Main thread.
     */
    fun show(core: Store3dCore, obj: GameObject3d, keys: List<PrintKey>, drawn: Map<PrintKey, Bitmap>) {
        for (k in keys) {
            val bmp = drawn[k]
            if (bmp != null && k !in core.prints) {
                val bytes = TexturePool.bytesOf(bmp.width, bmp.height)
                // The pool's reference covers the moment between the upload and the object's own reference.
                core.prints.put(k, PrintShop.upload(core, bmp, recycle = true), bytes)
                obj.attach(k)
                core.prints.release(k)
            } else {
                bmp?.recycle()
                obj.attach(k)
            }
        }
    }
}
