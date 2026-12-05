package com.santiifm.milou.store.stage3d.kit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.DiscData
import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.MediumKind
import com.santiifm.milou.store.stage3d.ObjectKind
import com.santiifm.milou.store.stage3d.PrintLayout
import com.santiifm.milou.store.stage3d.PrintShop
import com.santiifm.milou.store.stage3d.Tones
import kotlin.math.max
import kotlin.math.min

/**
 * The prints of the kit's cases and media, drawn with android.graphics.Canvas as d-kit.css paints them: a jewel case's
 * spine and hinge strip, the tray floors (hub, UMD seat, card slots), the inside of the lid (the insert's reverse and
 * the manual), a disc's data side, the UMD's face, a card's face and back, the store's mark, and the placeholders for
 * games with no box art. Any thread (Canvas only); [PrintShop.upload] puts them on the GPU.
 *
 * Sizes: a print is drawn for the face it covers, its pixels given; measurements in mm are scaled by the print's own
 * pixels per mm, so the same drawing serves every size of the object.
 */
object CasePrints {
    private const val ON_ACCENT = 0xFF241500.toInt()

    /** d-kit.css `.d3-logo`: the store's mark, an amber rounded square with a dark screen, [size] px at ([x], [y]). */
    fun mark(c: Canvas, x: Float, y: Float, size: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawRoundRect(RectF(x, y, x + size, y + size), 0.26f * size, 0.26f * size, p.apply { color = PrintShop.ACCENT })
        val r = RectF(x + 0.22f * size, y + 0.24f * size, x + 0.78f * size, y + 0.8f * size)
        c.drawRoundRect(r, 0.07f * size, 0.07f * size, p.apply { color = ON_ACCENT })
        // The screen's lit top band (inset .28em of the accent under a .1em dark frame).
        c.drawRect(r.left + 0.1f * size, r.top + 0.1f * size, r.right - 0.1f * size, r.top + 0.28f * size, p.apply { color = PrintShop.ACCENT })
    }

    // ---- spines ----

    /**
     * A jewel case's printed side (d-kit.css `.d3-jewel .d3-spine`): the clear tray's grey ends and dark edge, and the
     * back insert's spine (`.d3-sp.j`: 19 % in from each long edge, 3.2 % from the ends) with the title. [wPx] x [hPx]
     * covers the face, [faceWDp] dp wide (the case's depth).
     */
    fun jewelSpine(title: String, band: String, tones: Tones, wPx: Int, hPx: Int, faceWDp: Float, big: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val caps = h * 0.032f
        val p = Paint()
        c.drawRect(0f, 0f, w, h, p.apply { color = 0xFF17181C.toInt() })
        c.drawRect(0f, 0f, w, caps, p.apply { color = 0xFF4A4C55.toInt() })
        c.drawRect(0f, h - caps, w, h, p)
        // The clear plastic's edges catch the light (linear-gradient 90deg, white .18 -> clear 25 %..75 % -> white .12).
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(Color.argb(46, 255, 255, 255), 0, 0, Color.argb(31, 255, 255, 255)),
                floatArrayOf(0f, 0.25f, 0.75f, 1f), Shader.TileMode.CLAMP)
        })
        val iw = (w * 0.62f).toInt().coerceAtLeast(1)
        val ih = (h - 2 * caps).toInt().coerceAtLeast(1)
        val inner = PrintShop.spine(title, band, tones, iw, ih, faceWDp * 0.62f, big, jewel = true)
        c.drawBitmap(inner, w * 0.19f, caps, Paint(Paint.FILTER_BITMAP_FLAG))
        inner.recycle()
        return bmp
    }

    /** d-kit.css `.d3-jw-hinge`: the jewel lid's ribbed hinge strip (ribs across, darkening toward the insert). */
    fun hinge(wPx: Int = 64, hPx: Int = 8): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0xFF2C2D34.toInt(), 0xFF15161A.toInt(), 0xFF0D0D10.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        // A rib every 3 dp of a 15 dp strip: 1/5 of the width each, a light 1/3 of it.
        val rib = Paint().apply { color = Color.argb(33, 255, 255, 255) }
        for (i in 0 until 5) c.drawRect(i * w / 5, 0f, i * w / 5 + w / 15, h, rib)
        c.drawRect(w - max(1f, w / 30), 0f, w, h, Paint().apply { color = Color.argb(77, 255, 255, 255) })
        return bmp
    }

    // ---- the tray floor ----

    /**
     * The tray's floor (d-kit.js `buildCaseFull`, d-kit.css `.d3-floor`, `.d3-hub`, `.d3-ring-mold`, `.d3-umd-seat`,
     * `.d3-card-slot`, `.d3-jw-notch`): the shell with a soft falloff and shade along the walls, and where the medium
     * rests, its seat. One print per format, [wPx] x [hPx] over the case's whole face.
     */
    fun floor(f: KitFormat, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / f.w
        val jewel = f.kind == ObjectKind.JEWEL
        val shell = f.shell
        val base = Paint(Paint.ANTI_ALIAS_FLAG)
        if (f.light) {
            base.shader = RadialGradient(w * 0.52f, h * 0.44f, max(w * 0.85f, h * 0.8f),
                intArrayOf(0xFFC9CCD1.toInt(), 0xFFB3B7BD.toInt(), 0xFF9A9EA5.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        } else {
            base.shader = RadialGradient(w * 0.55f, h * (if (jewel) 0.5f else 0.45f), max(w, h) * (if (jewel) 0.9f else 1f),
                GameObject3d.mixWhite(shell, if (jewel) 0.06f else 0.07f), shell, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, h, base)
        // Ambient occlusion along the walls (inset 0 0 8px 2px rgba(0, 0, 0, .4)).
        val ao = 8f * mm * 0.6f
        val dark = Color.argb(if (f.light) 77 else 102, 0, 0, 0)
        val edge = Paint()
        edge.shader = LinearGradient(0f, 0f, ao, 0f, dark, 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, ao, h, edge)
        edge.shader = LinearGradient(w, 0f, w - ao, 0f, dark, 0, Shader.TileMode.CLAMP); c.drawRect(w - ao, 0f, w, h, edge)
        edge.shader = LinearGradient(0f, 0f, 0f, ao, dark, 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, ao, edge)
        edge.shader = LinearGradient(0f, h, 0f, h - ao, dark, 0, Shader.TileMode.CLAMP); c.drawRect(0f, h - ao, w, h, edge)

        // Where the medium rests (CaseRig.medRest, in mm from the face's centre).
        val restX = when (f.medium) {
            MediumKind.DISC -> if (jewel) 7f else 2.5f
            MediumKind.UMD -> 3f
            MediumKind.CARD -> f.w * 0.2f
            MediumKind.NONE -> 0f
        }
        val restY = if (f.medium == MediumKind.CARD) -f.h * 0.14f else 0f
        val cx = w / 2 + restX * mm
        val cy = h / 2 + restY * mm
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (f.medium) {
            MediumKind.DISC -> {
                val hr = (if (f.discMm >= 100f) 18f else 15f) * mm
                hub(c, cx, cy, hr, shell)
                if (jewel) {
                    p.color = Color.argb(140, 0, 0, 0)
                    for (x in floatArrayOf(cx - 64f * mm, cx + 57f * mm)) {
                        val r = RectF(x, cy - 9f * mm, x + 7f * mm, cy + 9f * mm)
                        c.drawRoundRect(r, 0.45f * r.width(), 0.45f * r.height() * 0.4f, p)
                    }
                } else {
                    // The disc's moulded ring (inset 1px white .07, outline 1px black .45).
                    val r = f.discMm * mm / 2 + mm * 0.5f
                    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, 0.6f * mm) }
                    c.drawCircle(cx, cy, r + line.strokeWidth / 2, line.apply { color = Color.argb(115, 0, 0, 0) })
                    c.drawCircle(cx, cy, r - line.strokeWidth / 2, line.apply { color = Color.argb(18, 255, 255, 255) })
                }
            }
            MediumKind.UMD -> {
                val k = mm * 66f / 64f
                val seat = Path()
                KitShapes.umd().forEachIndexed { i, q ->
                    val x = cx - 33f * mm + q.x * k; val y = cy - 33.5f * mm + q.y * k
                    if (i == 0) seat.moveTo(x, y) else seat.lineTo(x, y)
                }
                seat.close()
                c.drawPath(seat, p.apply { color = GameObject3d.mixBlack(shell, 0.4f) })
            }
            MediumKind.CARD -> {
                val kind = f.card ?: CardKind.DS
                val cw = (kind.w + 3f) * mm; val ch = (kind.h + 3f) * mm
                val slot = if (f.light) GameObject3d.mixBlack(shell, 0.12f) else GameObject3d.mixBlack(shell, 0.3f)
                slot(c, RectF(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2), slot, mm, f.light)
                if (kind != CardKind.VITA) {
                    val top = cy + ch / 2 + 6f * mm
                    slot(c, RectF(cx - cw / 2, top, cx + cw / 2, top + ch * 0.62f), slot, mm, f.light)
                }
            }
            MediumKind.NONE -> Unit
        }
        return bmp
    }

    /** d-kit.css `.d3-hub`: a dark centre, a clear gap, then moulded ribs out to the hub's edge. */
    private fun hub(c: Canvas, cx: Float, cy: Float, r: Float, shell: Int) {
        val ribs = Paint(Paint.ANTI_ALIAS_FLAG)
        val light = GameObject3d.mixWhite(shell, 0.24f)
        val dark = GameObject3d.mixBlack(shell, 0.35f)
        // repeating-conic-gradient(light 0 8deg, dark 8deg 15deg): 24 ribs.
        val colors = ArrayList<Int>(); val stops = ArrayList<Float>()
        for (i in 0 until 24) {
            val a0 = i / 24f; val a1 = (i + 8f / 15f) / 24f
            colors += light; stops += a0; colors += light; stops += a1
            colors += dark; stops += a1; colors += dark; stops += (i + 1) / 24f
        }
        ribs.shader = SweepGradient(cx, cy, colors.toIntArray(), stops.toFloatArray())
        val ring = Path().apply {
            addCircle(cx, cy, r, Path.Direction.CW)
            addCircle(cx, cy, r * 0.43f, Path.Direction.CCW)
            fillType = Path.FillType.EVEN_ODD
        }
        c.drawPath(ring, ribs)
        c.drawCircle(cx, cy, r * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GameObject3d.mixBlack(shell, 0.55f) })
    }

    private fun slot(c: Canvas, r: RectF, color: Int, mm: Float, light: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawRoundRect(r, 2f * mm * 0.5f, 2f * mm * 0.5f, p.apply { this.color = color })
        // inset 0 1px 2px rgba(0, 0, 0, .7): shade under the top edge; a light lip under the bottom edge.
        p.shader = LinearGradient(0f, r.top, 0f, r.top + 2f * mm, Color.argb(if (light) 77 else 178, 0, 0, 0), 0, Shader.TileMode.CLAMP)
        c.drawRect(r.left, r.top, r.right, r.top + 2f * mm, p)
        p.shader = null
        c.drawRect(r.left, r.bottom, r.right, r.bottom + max(1f, 0.5f * mm), p.apply { this.color = Color.argb(31, 255, 255, 255) })
    }

    // ---- the inside of the lid ----

    /**
     * The inside of the lid (d-kit.js `buildCaseFull`: `.d3-lidin`, `.d3-lidin-p`, `.d3-man`, `.d3-clip`): the cover
     * insert's reverse in the game's back colours, a manual tucked under the clips showing its whole cover (the box
     * art fitted, or the placeholder cover), and a keep case's two clips by the hinge. As laid out on the face, seen
     * from inside the case.
     */
    fun lidInside(art: Bitmap?, title: String, f: KitFormat, tones: Tones, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / f.w
        c.drawColor(if (f.light) 0xFFBFC2C7.toInt() else f.shell)
        val ins = RectF(w * 0.025f, h * 0.025f, w * 0.975f, h * 0.975f)
        c.drawRoundRect(ins, 2f * mm, 2f * mm, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(ins.left, ins.top, ins.left + ins.width() * 0.34f, ins.bottom, tones.back, tones.back2, Shader.TileMode.CLAMP)
        })
        val man = RectF(w * 0.06f, h * 0.05f, w * 0.92f, h * 0.95f)
        // Its shadow on the insert, then the manual: the whole cover on the back colour, a little dimmer.
        c.drawRect(RectF(man.left, man.top + mm, man.right + mm, man.bottom + mm), Paint().apply { color = Color.argb(90, 0, 0, 0) })
        c.save()
        c.clipRect(man)
        c.drawColor(tones.back)
        val dim = ColorMatrix().apply { setSaturation(0.92f) }
        dim.postConcat(ColorMatrix().apply { setScale(0.86f, 0.86f, 0.86f, 1f) })
        val cover = if (art != null) null else PrintShop.placeholder(title, f.band, tones, man.width().toInt().coerceAtLeast(1), man.height().toInt().coerceAtLeast(1))
        val src = art ?: cover!!
        val k = if (art != null) min(man.width() / src.width, man.height() / src.height) else 1f
        c.translate(man.centerX() - src.width * k / 2, man.centerY() - src.height * k / 2)
        c.scale(k, k)
        c.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(dim) })
        c.restore()
        cover?.recycle()
        // Its edge: 1px light then 1px dark on the right (box-shadow 1px 0 white .55, 2px 0 black .35).
        c.drawRect(man.right, man.top, man.right + max(1f, 0.5f * mm), man.bottom, Paint().apply { color = Color.argb(140, 255, 255, 255) })
        if (f.kind == ObjectKind.KEEP) {
            val clip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GameObject3d.mixWhite(f.shell, 0.14f) }
            val cw = w * 0.04f; val ch = h * 0.08f
            for (top in floatArrayOf(h * 0.18f, h - h * 0.18f - ch)) {
                c.drawRoundRect(RectF(w - w * 0.04f - cw, top, w - w * 0.04f, top + ch), 2f * mm * 0.5f, 2f * mm * 0.5f, clip)
            }
        }
        return bmp
    }

    /**
     * d-kit.css `.d3-msh`: the lifted medium's soft shadow on the tray floor, radial-gradient(closest-side, black .7,
     * .38 at 52 %, .1 at 80 %, clear). One for every object; its opacity and place come from the motion.
     */
    fun mediumShadow(sizePx: Int = 64): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = sizePx / 2f
        c.drawCircle(r, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(r, r, r, intArrayOf(Color.argb(179, 0, 0, 0), Color.argb(97, 0, 0, 0), Color.argb(26, 0, 0, 0), 0),
                floatArrayOf(0f, 0.52f, 0.8f, 1f), Shader.TileMode.CLAMP)
        })
        return bmp
    }

    // ---- discs ----

    /**
     * A disc's data side (d-kit.css `.d3-ddat.d-*`): the coloured sheen of its data (a conic gradient from 10
     * degrees), the clear hub ring, a GD-ROM's second ring, and the hub's moulded line. One print per data colour,
     * square over the disc's diameter (as [com.santiifm.milou.store.stage3d.MeshData.disc] maps it).
     */
    fun discData(data: DiscData, discMm: Float, sizePx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = sizePx.toFloat()
        val r = s / 2
        val sheen = data.sheen + data.sheen[0]
        val shader = SweepGradient(r, r, sheen, null).apply {
            // CSS conic starts at 12 o'clock (+10 degrees), Android's sweep at 3 o'clock.
            setLocalMatrix(Matrix().apply { setRotate(-80f, r, r) })
        }
        c.drawCircle(r, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
        // radial-gradient(closest-side, hub 0 34 %, transparent 35 %): the clear centre.
        c.drawCircle(r, r, r * 0.345f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = data.hub })
        if (data.gdRing) {
            c.drawCircle(r, r, r * 0.5625f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = r * 0.015f; color = Color.argb(71, 40, 40, 60)
            })
        }
        val hub = PrintLayout.hubMm(discMm) * s / discMm
        c.drawCircle(r, r, hub * 0.64f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, 0.02f * hub); color = Color.argb(115, 255, 255, 255)
        })
        return bmp
    }

    // ---- the UMD ----

    /**
     * The UMD's face (d-kit.js `buildUMD`, d-kit.css `.d3-umd`, `.d3-umd-lab`, `.d3-umd-grip`): the grey shell, the
     * round label with the box art cropped like the format's labels (or the round placeholder), and the grip lines
     * under it. [wPx] x [hPx] over the 64 x 65 mm face.
     */
    fun umdFace(art: Bitmap?, title: String, f: KitFormat, tones: Tones, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / KitShapes.UMD_W
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(w * 0.33f, 0f, w * 0.67f, h, intArrayOf(0xFF9A9EA8.toInt(), 0xFF5D606A.toInt(), 0xFF393B43.toInt(), 0xFF2A2C32.toInt()),
                floatArrayOf(0f, 0.38f, 0.72f, 1f), Shader.TileMode.CLAMP)
        })
        val cx = KitShapes.UMD_CENTRE.x * mm; val cy = KitShapes.UMD_CENTRE.y * mm
        val lr = KitShapes.UMD_LABEL_R * mm
        roundLabel(c, art, title, f, tones, cx, cy, lr, 0f)
        c.drawCircle(cx, cy, lr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, 0.4f * mm); color = Color.argb(41, 255, 255, 255)
        })
        val grip = Paint().apply { color = Color.argb(51, 255, 255, 255) }
        val gy = 59f * mm; val gh = 4f * mm
        var x = w * 0.28f
        while (x < w * 0.72f) { c.drawRect(x, gy, x + max(1f, mm * 0.33f), gy + gh, grip); x += mm }
        return bmp
    }

    /**
     * A round label (a disc's, the UMD's): the box art cropped for the format inside a circle of radius [r] at ([cx],
     * [cy]) with a hole of [hole], or, without art, the game's colour and its title centred (d-kit.css `.d3-ph.c`).
     */
    fun roundLabel(c: Canvas, art: Bitmap?, title: String, f: KitFormat, tones: Tones, cx: Float, cy: Float, r: Float, hole: Float) {
        c.save()
        val ring = Path().apply {
            addCircle(cx, cy, r, Path.Direction.CW)
            if (hole > 0f) addCircle(cx, cy, hole, Path.Direction.CCW)
            fillType = Path.FillType.EVEN_ODD
        }
        c.clipPath(ring)
        val d = 2 * r
        if (art != null) {
            val l = PrintLayout.cover(art.width.toFloat(), art.height.toFloat(), d, d, f.cropZoom, f.cropX, f.cropY)
            c.translate(cx - r + l[0], cy - r + l[1])
            c.scale(l[2], l[2])
            c.drawBitmap(art, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else {
            val ph = roundPlaceholder(title, tones, d.toInt().coerceAtLeast(1))
            c.drawBitmap(ph, cx - r, cy - r, Paint(Paint.FILTER_BITMAP_FLAG))
            ph.recycle()
        }
        c.restore()
    }

    /** d-kit.css `.d3-ph.c`: a round label with no art, the game's colour, the title centred near the top. */
    fun roundPlaceholder(title: String, tones: Tones, sizePx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = sizePx.toFloat()
        PrintShop.placeholderGround(c, s, s, tones)
        val fs = (s * 0.11f).coerceIn(3f, 44f)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = fs; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setShadowLayer(0.25f * fs, 0f, 0.04f * fs, Color.argb(115, 0, 0, 0))
        }
        val tw = (s * 0.6f).toInt().coerceAtLeast(1)
        val t = BackPrint.name(title)
        val layout = StaticLayout.Builder.obtain(t, 0, t.length, tp, tw).setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.04f).setIncludePad(false).setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save()
        c.translate(s * 0.2f, s * 0.15f)
        layout.draw(c)
        c.restore()
        return bmp
    }

    // ---- game cards ----

    /**
     * A game card's face (d-kit.js `buildCard`, d-kit.css `.d3-card`, `.d3-card-grip`, `.d3-card-lab`): the shell,
     * the grip lines, and the label with the box art cropped for the format ([grey]: as it shows while downloading,
     * d-kit.css `grayscale(1) brightness(.5)`). [wPx] x [hPx] over the card's whole face.
     */
    fun cardFace(art: Bitmap?, title: String, f: KitFormat, tones: Tones, wPx: Int, hPx: Int, grey: Boolean): Bitmap {
        val kind = f.card ?: CardKind.DS
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / kind.w
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, kind.top, kind.bottom, Shader.TileMode.CLAMP) })
        kind.grip?.let { g ->
            val p = Paint().apply { color = Color.argb(56, 255, 255, 255) }
            var x = g[0] * mm
            while (x < (g[0] + g[2]) * mm) { c.drawRect(x, g[1] * mm, x + max(1f, 0.4f * mm), (g[1] + g[3]) * mm, p); x += 2.5f * mm * 0.5f }
        }
        val l = kind.label
        val r = RectF(l[0] * mm, l[1] * mm, (l[0] + l[2]) * mm, (l[1] + l[3]) * mm)
        val print = if (art != null) PrintShop.cover(art, r.width().toInt().coerceAtLeast(1), r.height().toInt().coerceAtLeast(1), f.cropZoom, f.cropX, f.cropY)
        else PrintShop.placeholder(title, f.band, tones, r.width().toInt().coerceAtLeast(1), r.height().toInt().coerceAtLeast(1))
        val shown = if (grey) PrintShop.grey(print).also { print.recycle() } else print
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, max(1f, 0.3f * mm), max(1f, 0.3f * mm), Path.Direction.CW) })
        c.drawBitmap(shown, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
        shown.recycle()
        return bmp
    }

    /** A game card's back (d-kit.css `.d3-card`, `.d3-pins`): the shell and its gold contacts along the bottom. */
    fun cardBack(kind: CardKind, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / kind.w
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, 0xFF4C4D55.toInt(), 0xFF2C2D33.toInt(), Shader.TileMode.CLAMP) })
        val pin = Paint(Paint.ANTI_ALIAS_FLAG)
        val ph = 4.5f * mm; val bottom = h - 1.2f * mm
        pin.shader = LinearGradient(0f, bottom - ph, 0f, bottom, 0xFFECC96C.toInt(), 0xFFA9832D.toInt(), Shader.TileMode.CLAMP)
        // The DS card's eight at 3.4 mm; any other card's spread across it the same way.
        val step = if (kind == CardKind.VITA) (kind.w - 4f) / kind.pins else 3.4f
        val x0 = if (kind == CardKind.VITA) 2f + (step - 1.4f) / 2 else 5f
        val pw = if (kind == CardKind.VITA) 1.4f else 2.2f
        for (i in 0 until kind.pins) {
            val x = (x0 + i * step) * mm
            c.drawRoundRect(RectF(x, bottom - ph, x + pw * mm, bottom), 0.5f * mm * 0.5f, 0.5f * mm * 0.5f, pin)
        }
        return bmp
    }
}
