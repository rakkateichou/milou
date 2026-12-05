package com.santiifm.milou.store.stage3d

import android.graphics.Bitmap
import com.santiifm.milou.store.stage3d.kit.BackFacts
import com.santiifm.milou.store.stage3d.kit.BackPrint
import com.santiifm.milou.store.stage3d.kit.CartridgePrints
import com.santiifm.milou.store.stage3d.kit.CaseGeometry
import com.santiifm.milou.store.stage3d.kit.CasePrints
import com.santiifm.milou.store.stage3d.kit.KitShapes

/**
 * One object's prints, from box art (or none) to the GPU: [keys] says which it needs, [load] puts on it those the
 * shared pool has and asks for the rest, [draw] draws them (any thread: Canvas only), and [load]'s callback uploads
 * them into the pool and puts them on the object (main thread). Both screens' objects of a game share a tier's
 * prints; every game of a format shares the prints that don't depend on the game (the tray floor, a disc's data
 * side, a card's back...).
 */
object ObjectPrints {

    /**
     * The scale (dp per mm) the shared prints are drawn at: they serve objects of every size, so they can't follow one
     * object's. About a case on the game page.
     */
    const val SHARED_PX = 1.2f

    /** The key of a print every game of [format] shares, or that every object shares ([format] null). */
    fun shared(kind: PrintKind, format: KitFormat?, tier: Int): PrintKey = when (kind) {
        PrintKind.FLOOR -> PrintKey("kit:floor:${format!!.key}", kind, tier)
        PrintKind.DATA -> {
            // The UMD's own disc is silver, 60 mm.
            val f = format!!
            if (f.medium == MediumKind.UMD) PrintKey("kit:data:${DiscData.SILVER}:${KitShapes.UMD_DISC.toInt()}", kind, tier)
            else PrintKey("kit:data:${f.data}:${f.discMm.toInt()}", kind, tier)
        }
        PrintKind.MEDIUM_BACK -> PrintKey("kit:cardback:${(format!!.card ?: CardKind.DS)}", kind, tier)
        PrintKind.HINGE -> PrintKey("kit:hinge", kind, 0)
        PrintKind.SHADOW -> PrintKey("kit:msh", kind, 0)
        PrintKind.CART_FACE -> PrintKey("kit:cartface:${format!!.key}", kind, tier)
        PrintKind.CART_BACK -> PrintKey("kit:cartback:${format!!.key}", kind, tier)
        else -> error("$kind is a game's own print")
    }

    /**
     * The prints an object of [format] shows at [tier]: the front set (cover, spine; a jewel case's hinge strip), and
     * with [full] what an object that opens or turns round also shows (d-kit.js `tier` 2: the back, the inside, the
     * medium). A cartridge: its label, end label and the format's face; with [full] its sticker and the format's back.
     * With [grey] (the game downloads or is queued: [KitObject3d.wantsGrey]) the grey copies too: the cover's, a
     * card's label's, a cartridge's label's. They are as large as the colour ones and show only during a download,
     * so a shelf doesn't keep them (three-d §5.5).
     */
    fun keys(gameId: String, format: KitFormat, tier: Int, full: Boolean = false, grey: Boolean = false): List<PrintKey> = buildList {
        if (format.kind == ObjectKind.CART) {
            add(PrintKey(gameId, PrintKind.LABEL, tier))
            if (grey) add(PrintKey(gameId, PrintKind.LABEL_GREY, tier))
            add(PrintKey(gameId, PrintKind.SPINE, tier))
            add(shared(PrintKind.CART_FACE, format, tier))
            if (full) {
                add(PrintKey(gameId, PrintKind.BACK, tier))
                add(shared(PrintKind.CART_BACK, format, tier))
            }
            return@buildList
        }
        add(PrintKey(gameId, PrintKind.COVER, tier))
        if (grey) add(PrintKey(gameId, PrintKind.COVER_GREY, tier))
        add(PrintKey(gameId, PrintKind.SPINE, tier))
        if (format.kind == ObjectKind.JEWEL) add(shared(PrintKind.HINGE, format, tier))
        if (!full) return@buildList
        add(PrintKey(gameId, PrintKind.BACK, tier))
        add(PrintKey(gameId, PrintKind.LID, tier))
        add(shared(PrintKind.FLOOR, format, tier))
        when (format.medium) {
            MediumKind.DISC, MediumKind.UMD -> {
                add(PrintKey(gameId, PrintKind.LABEL, tier))
                add(shared(PrintKind.DATA, format, tier))
            }
            MediumKind.CARD -> {
                add(PrintKey(gameId, PrintKind.LABEL, tier))
                if (grey) add(PrintKey(gameId, PrintKind.LABEL_GREY, tier))
                add(shared(PrintKind.MEDIUM_BACK, format, tier))
            }
            MediumKind.NONE -> Unit
        }
        if (format.medium != MediumKind.NONE) add(shared(PrintKind.SHADOW, format, tier))
    }

    /** The grey copies of [keys] with [full]: what an object loads when its download starts ([KitObject3d.onNeedGrey]). */
    fun greyKeys(gameId: String, format: KitFormat, tier: Int, full: Boolean = false): List<PrintKey> =
        keys(gameId, format, tier, full, grey = true).filter { it.kind.grey }

    /**
     * Draws [keys] for an object [w] x [h] x [d] dp at [px] dp per mm (its medium built [mz] times larger); [art] null
     * gives the placeholders. The back prints only [facts] (nothing when null but the title) and [shot] (an in-game
     * screenshot) if there is one; a cartridge's sticker prints the title and [facts]' region. Returns a bitmap per
     * key; the caller hands them to [load]'s callback, which recycles them.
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
        mz: Float = 1f,
        facts: BackFacts? = null,
        shot: Bitmap? = null,
    ): Map<PrintKey, Bitmap> {
        if (keys.isEmpty()) return emptyMap()
        if (format.kind == ObjectKind.CART) return CartridgePrints.draw(keys, art, title, format, tones, px, facts?.region)
        val out = LinkedHashMap<PrintKey, Bitmap>()
        val geo = CaseGeometry(format, px, mz)
        // The cover, for itself or its grey copy, at their tier (whatever key comes first: a shared one is tier 0).
        val coverKey = keys.firstOrNull { it.kind == PrintKind.COVER || it.kind == PrintKind.COVER_GREY }
        val cover = if (coverKey != null) {
            val r = geo.coverRect()
            val (cw, ch) = PrintLayout.textureSize(r[2], r[3], coverKey.tier).let { it[0] to it[1] }
            if (art != null) PrintShop.cover(art, cw, ch) else PrintShop.placeholder(title, format.band, tones, cw, ch)
        } else null
        val mpx = px * mz
        for (k in keys) {
            val big = k.tier >= 1
            out[k] = when (k.kind) {
                PrintKind.COVER -> cover!!
                PrintKind.COVER_GREY -> PrintShop.grey(cover!!)
                PrintKind.SPINE -> PrintLayout.textureSize(d, h, k.tier).let {
                    if (format.kind == ObjectKind.JEWEL) CasePrints.jewelSpine(title, format.band, tones, it[0], it[1], d, big)
                    else PrintShop.spine(title, format.band, tones, it[0], it[1], d, big)
                }
                PrintKind.BACK -> PrintLayout.textureSize(w, h, k.tier).let {
                    val layout = BackPrint.layout(facts ?: BackFacts(title), format, w, h, big, hasShot = shot != null)
                    BackPrint.draw(layout, tones, shot, it[0], it[1])
                }
                PrintKind.LID -> PrintLayout.textureSize(w, h, k.tier).let { CasePrints.lidInside(art, title, format, tones, it[0], it[1]) }
                PrintKind.LABEL -> when (format.medium) {
                    MediumKind.DISC -> {
                        val dia = format.discMm * mpx
                        PrintShop.discLabel(art, format, tones, PrintLayout.textureSize(dia, dia, k.tier)[0], title)
                    }
                    MediumKind.UMD -> PrintLayout.textureSize(KitShapes.UMD_W * mpx, KitShapes.UMD_H * mpx, k.tier).let {
                        CasePrints.umdFace(art, title, format, tones, it[0], it[1])
                    }
                    MediumKind.CARD -> cardSize(format, mpx, k.tier).let { CasePrints.cardFace(art, title, format, tones, it[0], it[1], grey = false) }
                    MediumKind.NONE -> continue
                }
                PrintKind.LABEL_GREY -> cardSize(format, mpx, k.tier).let { CasePrints.cardFace(art, title, format, tones, it[0], it[1], grey = true) }
                PrintKind.FLOOR -> PrintLayout.textureSize(format.w * SHARED_PX, format.h * SHARED_PX, k.tier).let {
                    CasePrints.floor(format, it[0], it[1])
                }
                PrintKind.DATA -> {
                    val mm = if (format.medium == MediumKind.UMD) KitShapes.UMD_DISC else format.discMm
                    val data = if (format.medium == MediumKind.UMD) DiscData.SILVER else format.data
                    CasePrints.discData(data, mm, PrintLayout.textureSize(mm * SHARED_PX, mm * SHARED_PX, k.tier)[0])
                }
                PrintKind.HINGE -> CasePrints.hinge()
                PrintKind.MEDIUM_BACK -> cardSize(format, SHARED_PX, k.tier).let { CasePrints.cardBack(format.card ?: CardKind.DS, it[0], it[1]) }
                PrintKind.SHADOW -> CasePrints.mediumShadow()
                PrintKind.CART_FACE, PrintKind.CART_BACK -> continue
            }
        }
        // Drawn only for its grey copy (the colour one is in the pool already): not handed back.
        if (cover != null && keys.none { it.kind == PrintKind.COVER }) cover.recycle()
        return out
    }

    private fun cardSize(format: KitFormat, mpx: Float, tier: Int): IntArray {
        val kind = format.card ?: CardKind.DS
        return PrintLayout.textureSize(kind.w * mpx, kind.h * mpx, tier)
    }

    /**
     * Loads [keys] onto [obj] (main thread). First, at once, [obj] takes every print [Store3dCore.prints] already has:
     * the pool evicts only prints nothing holds, so no upload meanwhile (another object's) can take them while the
     * rest are drawn, and they show without waiting for the box art (a format's shared prints too). Then [draw] gets
     * the rest (not called when there is none): it draws them off the main thread ([ObjectPrints.draw]) and hands the
     * bitmaps, on the main thread, to its second argument, which uploads them, puts them on [obj] and returns the keys
     * it still couldn't show (neither drawn nor in the pool: draw those again). Every loader of the kit's objects goes
     * through here, so no print an object wants is left out.
     */
    fun load(
        core: Store3dCore,
        obj: KitObject3d,
        keys: List<PrintKey>,
        draw: (missing: List<PrintKey>, show: (Map<PrintKey, Bitmap>) -> List<PrintKey>) -> Unit,
    ) = load(core.prints, obj, keys, upload = { bmp ->
        val bytes = TexturePool.bytesOf(bmp.width, bmp.height)
        PrintShop.upload(core, bmp, recycle = true) to bytes
    }, recycle = { it.recycle() }, draw = draw)

    /** [load] over any pool (JVM tests): [upload] turns a drawn print into a texture and its bytes, [recycle] drops one. */
    fun <K : Any, T : Any, B : Any> load(
        pool: TexturePool<K, T>,
        obj: PrintTarget<K>,
        keys: List<K>,
        upload: (B) -> Pair<T, Long>,
        recycle: (B) -> Unit,
        draw: (missing: List<K>, show: (Map<K, B>) -> List<K>) -> Unit,
    ) {
        val missing = keys.filterNot(obj::attach)
        if (missing.isEmpty()) return
        draw(missing) { drawn -> show(pool, obj, missing, drawn, upload, recycle) }
    }

    /**
     * Uploads [drawn] into [pool] (one the pool got meanwhile from another object is dropped) and shows every print
     * of [keys] on [obj]; returns those it couldn't (neither drawn nor in the pool). Main thread.
     */
    fun <K : Any, T : Any, B : Any> show(
        pool: TexturePool<K, T>,
        obj: PrintTarget<K>,
        keys: List<K>,
        drawn: Map<K, B>,
        upload: (B) -> Pair<T, Long>,
        recycle: (B) -> Unit,
    ): List<K> {
        val missed = ArrayList<K>()
        for (k in keys) {
            val bmp = drawn[k]
            if (bmp != null && k !in pool) {
                val (tex, bytes) = upload(bmp)
                // The pool's reference covers the moment between the upload and the object's own reference.
                pool.put(k, tex, bytes)
                obj.attach(k)
                pool.release(k)
            } else {
                bmp?.let(recycle)
                if (!obj.attach(k)) missed += k
            }
        }
        return missed
    }
}
