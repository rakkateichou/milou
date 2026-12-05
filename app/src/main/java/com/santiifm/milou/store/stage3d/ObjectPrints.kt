package com.santiifm.milou.store.stage3d

import android.graphics.Bitmap
import com.santiifm.milou.store.stage3d.kit.BackFacts
import com.santiifm.milou.store.stage3d.kit.BackPrint
import com.santiifm.milou.store.stage3d.kit.CartridgePrints
import com.santiifm.milou.store.stage3d.kit.CaseGeometry
import com.santiifm.milou.store.stage3d.kit.CasePrints
import com.santiifm.milou.store.stage3d.kit.KitShapes

/**
 * One object's prints, from box art (or none) to the GPU: [keys] says which it needs, [draw] draws the ones the
 * pool doesn't have yet (any thread: Canvas only), [show] uploads them into the shared pool and puts them on the
 * object (main thread). Both screens' objects of a game share a tier's prints; every game of a format shares the
 * prints that don't depend on the game (the tray floor, a disc's data side, a card's back...).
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
     * The prints an object of [format] shows at [tier]: the front set (cover, its grey copy, spine; a jewel case's
     * hinge strip), and with [full] what an object that opens or turns round also shows (d-kit.js `tier` 2: the back,
     * the inside, the medium). A cartridge: its label and grey label, end label and the format's face; with [full]
     * its sticker and the format's back.
     */
    fun keys(gameId: String, format: KitFormat, tier: Int, full: Boolean = false): List<PrintKey> = buildList {
        if (format.kind == ObjectKind.CART) {
            add(PrintKey(gameId, PrintKind.LABEL, tier))
            add(PrintKey(gameId, PrintKind.LABEL_GREY, tier))
            add(PrintKey(gameId, PrintKind.SPINE, tier))
            add(shared(PrintKind.CART_FACE, format, tier))
            if (full) {
                add(PrintKey(gameId, PrintKind.BACK, tier))
                add(shared(PrintKind.CART_BACK, format, tier))
            }
            return@buildList
        }
        add(PrintKey(gameId, PrintKind.COVER, tier))
        add(PrintKey(gameId, PrintKind.COVER_GREY, tier))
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
                add(PrintKey(gameId, PrintKind.LABEL_GREY, tier))
                add(shared(PrintKind.MEDIUM_BACK, format, tier))
            }
            MediumKind.NONE -> Unit
        }
        if (format.medium != MediumKind.NONE) add(shared(PrintKind.SHADOW, format, tier))
    }

    /**
     * Draws [keys] for an object [w] x [h] x [d] dp at [px] dp per mm (its medium built [mz] times larger); [art] null
     * gives the placeholders. The back prints only [facts] (nothing when null but the title) and [shot] (an in-game
     * screenshot) if there is one; a cartridge's sticker prints the title and [facts]' region. Returns a bitmap per
     * key; the caller hands them to [show], which recycles them.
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
        val needCover = keys.any { it.kind == PrintKind.COVER || it.kind == PrintKind.COVER_GREY }
        val tier = keys.first().tier
        val cover = if (needCover) {
            val r = geo.coverRect()
            val (cw, ch) = PrintLayout.textureSize(r[2], r[3], tier).let { it[0] to it[1] }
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
        if (cover != null && PrintKey(keys.first().gameId, PrintKind.COVER, tier) !in keys) cover.recycle()
        return out
    }

    private fun cardSize(format: KitFormat, mpx: Float, tier: Int): IntArray {
        val kind = format.card ?: CardKind.DS
        return PrintLayout.textureSize(kind.w * mpx, kind.h * mpx, tier)
    }

    /**
     * Uploads [drawn] into [Store3dCore.prints] (those the pool got meanwhile from another object are dropped) and
     * shows every print of [keys] that is in the pool on [obj]. Main thread.
     */
    fun show(core: Store3dCore, obj: KitObject3d, keys: List<PrintKey>, drawn: Map<PrintKey, Bitmap>) {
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
