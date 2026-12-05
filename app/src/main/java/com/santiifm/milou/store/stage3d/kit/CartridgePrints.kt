package com.santiifm.milou.store.stage3d.kit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.ObjectPrints
import com.santiifm.milou.store.stage3d.PrintKey
import com.santiifm.milou.store.stage3d.PrintKind
import com.santiifm.milou.store.stage3d.PrintLayout
import com.santiifm.milou.store.stage3d.PrintShop
import com.santiifm.milou.store.stage3d.Tones
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A loose cartridge's prints, drawn with android.graphics.Canvas as d-kit.css paints them (`.d3-cart`, `.d3-rec`,
 * `.d3-rg`, `.d3-step`, `.d3-lbl`, `.d3-endlab`, `.d3-stk`): the format's face and back (shared by every game of the
 * format: the shell's light and shade, the recess round the label, the grip ridges, the step), and the game's own label
 * (the box art cropped for the format, with its sheen; grey while it downloads), end label and sticker. Any thread.
 *
 * Lengths d-kit.css gives in CSS px (a ridge line, the step) are dp of a cartridge at the format's place on a mixed
 * shelf ([KitFormat.mix] of a 190 dp case): a shared print serves every size of the object, so it can't follow one
 * object's scale.
 */
object CartridgePrints {
    /** d-kit.css `.d3-stk`: the sticker's paper. */
    const val STICKER = 0xFFE9E8E2.toInt()
    private const val STICKER_INK = 0xFF1D1D20.toInt()
    private const val STICKER_GREY = 0xFF55555C.toInt()

    /** The mixed shelf's case height the shared prints' CSS px are measured at. */
    private const val REF_CASE_H = 190f

    /**
     * dp per mm the shared prints are drawn at: [ObjectPrints.SHARED_PX], more for the small cartridges (a GBA's face
     * at the shelf scale would be a smudge of a texture on the page).
     */
    fun sharedPx(f: KitFormat): Float = ObjectPrints.SHARED_PX * max(1f, 135f / max(f.w, f.h))

    /** Draws [keys] for a cartridge of [format] at [px] dp per mm (see [ObjectPrints.draw]). */
    fun draw(
        keys: List<PrintKey>,
        art: Bitmap?,
        title: String,
        format: KitFormat,
        tones: Tones,
        px: Float,
        region: String?,
    ): Map<PrintKey, Bitmap> {
        val out = LinkedHashMap<PrintKey, Bitmap>()
        val geo = CartridgeGeometry(format, px)
        val kind = geo.kind
        val sp = sharedPx(format)
        for (k in keys) {
            out[k] = when (k.kind) {
                PrintKind.LABEL, PrintKind.LABEL_GREY -> {
                    val s = geo.labelSize()
                    val t = PrintLayout.textureSize(s[0], s[1], k.tier)
                    label(art, title, format, tones, t[0], t[1], t[0] / s[0], grey = k.kind == PrintKind.LABEL_GREY)
                }
                PrintKind.SPINE -> {
                    val s = geo.endLabelSize() ?: continue
                    val t = PrintLayout.textureSize(s[0], s[1], k.tier)
                    endLabel(title, tones, t[0], t[1], s[0])
                }
                PrintKind.BACK -> {
                    val sw = kind.sticker[2] * px; val sh = kind.sticker[3] * px
                    val t = PrintLayout.textureSize(sw, sh, k.tier)
                    sticker(title, region, t[0], t[1], t[0] / sw, sh)
                }
                PrintKind.CART_FACE -> PrintLayout.textureSize(format.w * sp, format.h * sp, k.tier).let { face(format, it[0], it[1]) }
                PrintKind.CART_BACK -> PrintLayout.textureSize(format.w * sp, format.h * sp, k.tier).let { back(format, it[0], it[1]) }
                else -> continue
            }
        }
        return out
    }

    // ---- the format's face and back ----

    /**
     * The front (d-kit.css `.d3-cart .d3-front` and its `::before`, d-kit.js `buildCart`): the shell lit from above,
     * the recess round the label, the grip ridges, the step, and the light falling off toward the right edge. [wPx] x
     * [hPx] over the face's bounds (the outline clips it).
     */
    fun face(f: KitFormat, wPx: Int, hPx: Int): Bitmap {
        val kind = f.cart ?: error("${f.key} is not a cartridge")
        val bmp = shell(f, wPx, hPx)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val mm = w / f.w
        val dp = mm / f.mix(REF_CASE_H)
        // The recess the label sits in: the label's rect grown by max(.8, 1.4 px) dp, the shell 22 % darker, shaded
        // inside at the top (inset 0 1px 1.5px rgba(0, 0, 0, .55)) and lit along the bottom (inset 0 -1px 0 white .2).
        val l = kind.label
        val rec = max(0.8f, 1.4f * f.mix(REF_CASE_H)) * dp
        val r = RectF(l[0] * mm - rec, l[1] * mm - rec, (l[0] + l[2]) * mm + rec, (l[1] + l[3]) * mm + rec)
        val rr = 1.5f * dp
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, rr, rr, Path.Direction.CW) })
        c.drawRect(r, Paint().apply { color = GameObject3d.mixBlack(f.shell, 0.22f) })
        c.drawRect(r.left, r.top, r.right, r.top + 2.5f * dp, Paint().apply {
            shader = LinearGradient(0f, r.top, 0f, r.top + 2.5f * dp, Color.argb(140, 0, 0, 0), 0, Shader.TileMode.CLAMP)
        })
        c.drawRect(r.left, r.bottom - dp, r.right, r.bottom, Paint().apply { color = Color.argb(51, 255, 255, 255) })
        c.restore()
        for (g in kind.ridges) ridges(c, f, g, g.x, mm, dp)
        // d-kit.css `.d3-step`: 1.5 % in from each side, 2 px, shade over light.
        kind.step?.let { s ->
            val y = s * mm
            c.drawRect(w * 0.015f, y, w * 0.985f, y + 2f * dp, Paint().apply {
                shader = LinearGradient(0f, y, 0f, y + 2f * dp, Color.argb(102, 0, 0, 0), Color.argb(41, 255, 255, 255), Shader.TileMode.CLAMP)
            })
        }
        // `::before`: linear-gradient(90deg, white .1, transparent 8% 92%, black .16) over the whole face.
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(Color.argb(26, 255, 255, 255), 0, 0, Color.argb(41, 0, 0, 0)),
                floatArrayOf(0f, 0.08f, 0.92f, 1f), Shader.TileMode.CLAMP)
        })
        return bmp
    }

    /**
     * The back (d-kit.js `buildCartFull`): the shell and the back's ridges ([ridges], the format's), printed as seen
     * from behind (d-kit.js `mirror()`: a patch at x on the front's frame is at w - x - its width here). The sticker is
     * the game's own print.
     */
    fun back(f: KitFormat, wPx: Int, hPx: Int, ridges: List<Ridges> = (f.cart ?: error("${f.key} is not a cartridge")).backRidges): Bitmap {
        val bmp = shell(f, wPx, hPx)
        val c = Canvas(bmp)
        val mm = wPx.toFloat() / f.w
        val dp = mm / f.mix(REF_CASE_H)
        for (g in ridges) ridges(c, f, g, f.w - g.x - g.w, mm, dp)
        return bmp
    }

    /**
     * d-kit.css `.d3-cart .d3-front, .d3-back`: linear-gradient(180deg, shell + 18 % white, shell 12 %, shell 72 %,
     * shell + 16 % black).
     */
    private fun shell(f: KitFormat, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val h = hPx.toFloat()
        Canvas(bmp).drawRect(0f, 0f, wPx.toFloat(), h, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h,
                intArrayOf(GameObject3d.mixWhite(f.shell, 0.18f), f.shell, f.shell, GameObject3d.mixBlack(f.shell, 0.16f)),
                floatArrayOf(0f, 0.12f, 0.72f, 1f), Shader.TileMode.CLAMP)
        })
        return bmp
    }

    /**
     * d-kit.css `.d3-rg`: a patch of moulded grip lines, every max(1.6, 2.3 px) dp a 1 px shade then a 1 px light
     * (across for 'h', up and down for 'v'); the Mega Drive's black plastic catches the light first, then the shade,
     * always across. [x] in mm (the back mirrors it).
     */
    private fun ridges(c: Canvas, f: KitFormat, g: Ridges, x: Float, mm: Float, dp: Float) {
        val r = RectF(x * mm, g.y * mm, (x + g.w) * mm, (g.y + g.h) * mm)
        val gap = max(1.6f, 2.3f * f.mix(REF_CASE_H)) * dp
        val md = f.cart == CartKind.MD
        val vertical = g.vertical && !md
        val first = Paint().apply { color = if (md) Color.argb(33, 255, 255, 255) else Color.argb(115, 0, 0, 0) }
        val second = Paint().apply { color = if (md) Color.argb(153, 0, 0, 0) else Color.argb(51, 255, 255, 255) }
        val line = max(1f, dp)
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, dp, dp, Path.Direction.CW) })
        var s = if (vertical) r.left else r.top
        val end = if (vertical) r.right else r.bottom
        while (s < end) {
            if (vertical) {
                c.drawRect(s, r.top, s + line, r.bottom, first)
                c.drawRect(s + line, r.top, s + 2 * line, r.bottom, second)
            } else {
                c.drawRect(r.left, s, r.right, s + line, first)
                c.drawRect(r.left, s + line, r.right, s + 2 * line, second)
            }
            s += max(gap, 2 * line + 1f)
        }
        c.restore()
    }

    // ---- the game's prints ----

    /**
     * The label (d-kit.js `buildCart`: the box art cropped for the format, `.d3-lbl::after` its sheen, linear-gradient
     * (160deg, white .16, transparent 35 %)); without art, d-kit.js `placeholder(..., 'lbl')`: the game's colour and
     * only its title, centred, large enough to read. [grey]: as it shows while downloading (CSS `grayscale(1)
     * brightness(.5)`, the sheen over it). [dpPx]: print pixels per dp.
     */
    fun label(art: Bitmap?, title: String, f: KitFormat, tones: Tones, wPx: Int, hPx: Int, dpPx: Float, grey: Boolean): Bitmap {
        val base = if (art != null) PrintShop.cover(art, wPx, hPx, f.cropZoom, f.cropX, f.cropY)
        else placeholder(title, tones, wPx, hPx, dpPx)
        val bmp = if (grey) PrintShop.grey(base).also { base.recycle() } else base
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        val g = css(160f, w, h)
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(g[0], g[1], g[2], g[3], intArrayOf(Color.argb(41, 255, 255, 255), 0), floatArrayOf(0f, 0.35f), Shader.TileMode.CLAMP)
        })
        return bmp
    }

    /**
     * d-kit.js `placeholder(g, bw, bh, 'lbl')`, d-kit.css `.d3-ph.lbl`: the placeholder's ground, the title centred
     * (two lines at most, condensed bold, font clamp(min(w .15, h .3), 4, 40) dp, a soft shadow).
     */
    private fun placeholder(title: String, tones: Tones, wPx: Int, hPx: Int, dpPx: Float): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        PrintShop.placeholderGround(c, w, h, tones)
        val fs = (min(w / dpPx * 0.15f, h / dpPx * 0.3f)).coerceIn(4f, 40f) * dpPx
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = fs; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setShadowLayer(0.25f * fs, 0f, 0.04f * fs, Color.argb(128, 0, 0, 0))
        }
        val t = BackPrint.name(title)
        val tw = (w - 0.8f * fs).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(t, 0, t.length, tp, tw).setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.04f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save()
        c.translate(0.4f * fs, (h - layout.height) / 2)
        layout.draw(c)
        c.restore()
        return bmp
    }

    /**
     * The end label (d-kit.js `buildCart`, d-kit.css `.d3-sp.e`): the game's colour as a gradient across, its title
     * reading top to bottom, centred, ellipsized, at clamp(D .5, 2, 30) dp for a cartridge [depthDp] deep. [wPx] x
     * [hPx] across the depth by along the wall.
     */
    fun endLabel(title: String, tones: Tones, wPx: Int, hPx: Int, depthDp: Float): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(tones.spine2, tones.spine, tones.spineHi, tones.spine, tones.spine2),
                floatArrayOf(0f, 0.24f, 0.5f, 0.76f, 1f), Shader.TileMode.CLAMP)
        })
        val em = (depthDp * 0.5f).coerceIn(2f, 30f) * (w / depthDp)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.WHITE; textSize = em; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setShadowLayer(0.3f * em, 0f, 0f, Color.argb(89, 0, 0, 0))
        }
        val t = TextUtils.ellipsize(BackPrint.name(title), tp, h * 0.96f, TextUtils.TruncateAt.END).toString()
        // vertical-rl, centred along the wall (justify-content: center) and across it.
        val fm = tp.fontMetrics
        c.save()
        c.translate(w / 2, h / 2)
        c.rotate(90f)
        c.drawText(t, -tp.measureText(t) / 2, -(fm.ascent + fm.descent) / 2, tp)
        c.restore()
        return bmp
    }

    /**
     * The sticker on the back (d-kit.js `buildCartFull`, d-kit.css `.d3-stk`): paper with the title in bold, the region
     * under it when the game has one, and the store's mark at the foot; type clamp(sticker height .16, 2, 12) dp.
     * [dpPx]: print pixels per dp; [heightDp]: the sticker's height in dp.
     */
    fun sticker(title: String, region: String?, wPx: Int, hPx: Int, dpPx: Float, heightDp: Float): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = wPx.toFloat(); val h = hPx.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply { color = STICKER })
        val em = (heightDp * 0.16f).coerceIn(2f, 12f) * dpPx
        val padX = 0.7f * em; val padY = 0.55f * em
        val mark = em
        // The column: title, region, then the mark pushed to the foot (margin: auto 0 0); what doesn't fit is cut.
        val bottom = h - padY - mark - 0.25f * em
        var y = padY
        val tw = (w - 2 * padX).toInt().coerceAtLeast(1)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = STICKER_INK; textSize = em; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val lineH = 1.1f * em
        val reg = region?.takeIf { it.isNotBlank() }
        val room = bottom - y - (if (reg != null) lineH + 0.25f * em else 0f)
        val lines = floor(room / lineH).toInt().coerceAtLeast(1)
        val t = BackPrint.name(title)
        val layout = StaticLayout.Builder.obtain(t, 0, t.length, tp, tw).setLineSpacing(0f, 1.1f).setIncludePad(false)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save()
        c.clipRect(0f, 0f, w, h)
        c.translate(padX, y)
        layout.draw(c)
        c.restore()
        y += layout.height + 0.25f * em
        if (reg != null && y + lineH <= bottom + 0.25f * em) {
            val rp = TextPaint(tp).apply { color = STICKER_GREY; typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL) }
            val fm = rp.fontMetrics
            c.drawText(TextUtils.ellipsize(reg, rp, w - 2 * padX, TextUtils.TruncateAt.END).toString(), padX, y - fm.ascent, rp)
        }
        CasePrints.mark(c, padX, h - padY - mark, mark)
        return bmp
    }

    /**
     * The start and end of a CSS `linear-gradient([deg]deg, ...)` over a [w] x [h] box: 0deg points up, 90deg right;
     * the gradient line runs through the centre, as long as the box's projection on it.
     */
    fun css(deg: Float, w: Float, h: Float): FloatArray {
        val a = Math.toRadians(deg.toDouble())
        val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
        val half = (abs(w * dx) + abs(h * dy)) / 2
        return floatArrayOf(w / 2 - dx * half, h / 2 - dy * half, w / 2 + dx * half, h / 2 + dy * half)
    }
}
