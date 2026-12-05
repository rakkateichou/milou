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
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.ObjectKind
import com.santiifm.milou.store.stage3d.PrintLayout
import com.santiifm.milou.store.stage3d.Tones
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What a game's back cover may print (d-kit.js `backHTML`): only what the data has. Every field but the title may be
 * missing; a missing one is left out, never filled in.
 */
data class BackFacts(
    val title: String,
    val genre: String? = null,
    val year: Int? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val languages: List<String> = emptyList(),
    val description: String? = null,
    val region: String? = null,
    val sizeBytes: Long? = null,
)

/**
 * The back cover laid out (d-kit.js `backHTML`, d-kit.css `.d3-bk`): sizes in dp of the face, and every line of text
 * it prints. [shotHeight] 0: no screenshot, a type-only back ([typeOnly]: a large title, so it never reads as a second
 * front). [region] and [size] are the foot's two ends.
 */
data class BackLayout(
    val w: Float,
    val h: Float,
    val em: Float,
    val big: Boolean,
    val jewel: Boolean,
    val band: String,
    val title: String,
    val shotHeight: Float,
    val description: String?,
    val facts: List<String>,
    val region: String?,
    val size: String?,
) {
    val typeOnly: Boolean get() = shotHeight == 0f

    /** Every text the back prints (for tests: nothing here may be made up). */
    fun texts(): List<String> = listOfNotNull(band, title, description, region, size) + facts
}

/** The back cover print: [layout] is pure (tested), [draw] paints it with Canvas. */
object BackPrint {

    /**
     * d-kit.js `backHTML` for a back [w] x [h] dp of [format] ([big]: the turntable's print, larger type and only the
     * main facts), with a screenshot to show or not ([hasShot]).
     */
    fun layout(facts: BackFacts, format: KitFormat, w: Float, h: Float, big: Boolean, hasShot: Boolean): BackLayout {
        val jewel = format.kind == ObjectKind.JEWEL
        val fs = if (big) clamp(min(h * 0.062f, w * 0.085f), 5f, 22f) else clamp(min(h * 0.036f, w * 0.052f), 2.5f, 16f)
        // Square-ish backs (jewel, DS/3DS) keep the screenshot to 40 % of the height so the facts still fit.
        val inner = w - fs * 1.8f
        val sq = h < w * 1.25f
        val shotH = if (hasShot) min(inner * (if (jewel) 0.5f else 0.75f), if (sq) h * 0.4f else h * (if (big) 0.42f else 0.5f)) else 0f
        val dev = facts.developer?.trimEnd { it.isWhitespace() || it == '?' }.orEmpty()
        val pub = facts.publisher?.takeIf { it != facts.developer }?.trimEnd { it.isWhitespace() || it == '?' }.orEmpty()
        val genre = facts.genre?.replace(Regex("""\s*\(RPG\)"""), "")?.trim().orEmpty()
        val year = facts.year?.takeIf { it > 0 }?.toString().orEmpty()
        val gy = listOf(genre, year).filter { it.isNotEmpty() }.joinToString(" · ")
        val lines = if (big) listOf(gy, dev.ifEmpty { pub })
        else listOf(gy, listOf(dev, pub).filter { it.isNotEmpty() }.joinToString(" / "), languages(facts.languages))
        val desc = facts.description?.trim()?.takeIf { !big && it.length > 40 }
        return BackLayout(
            w = w, h = h, em = fs, big = big, jewel = jewel,
            band = format.band,
            title = name(facts.title),
            shotHeight = shotH,
            description = desc,
            facts = lines.filter { it.isNotEmpty() },
            region = facts.region?.trim()?.takeIf { it.isNotEmpty() },
            size = sizeText(facts.sizeBytes),
        )
    }

    /** d-kit.js `name()`: "Title - Subtitle" prints as "Title: Subtitle". */
    fun name(title: String): String = title.replace(" - ", ": ")

    /** d-kit.js `langList()`: up to six, then "+n". */
    fun languages(l: List<String>): String {
        val all = l.map { it.trim() }.filter { it.isNotEmpty() }
        return if (all.size > 6) all.take(6).joinToString(", ") + " +" + (all.size - 6) else all.joinToString(", ")
    }

    /** d-kit.js `sizeText()`: GB with one decimal under 10 GB, MB, at least 1 KB; null for no size. */
    fun sizeText(bytes: Long?): String? {
        val b = bytes ?: return null
        if (b <= 0) return null
        return when {
            b >= 1_000_000_000L -> String.format(Locale.US, if (b >= 10_000_000_000L) "%.0f GB" else "%.1f GB", b / 1e9)
            b >= 1_000_000L -> "${(b / 1e6).roundToInt()} MB"
            else -> "${max(1, (b / 1e3).roundToInt())} KB"
        }
    }

    private fun clamp(v: Float, a: Float, b: Float) = max(a, min(b, v))

    /**
     * Paints [l] into a [wPx] x [hPx] print in the game's back colours ([tones]), with [shot] (an in-game screenshot,
     * cropped like CSS `cover`) where the layout has room for it.
     */
    fun draw(l: BackLayout, tones: Tones, shot: Bitmap?, wPx: Int, hPx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val k = wPx / l.w // pixels per dp
        val em = l.em * k
        c.drawColor(0xFF0C0C0F.toInt())
        // The printed sheet: a jewel case's back insert under its clear tray (inset 2.5 % 2 %), a keep case's sleeve.
        val sheet = if (l.jewel) RectF(wPx * 0.02f, hPx * 0.025f, wPx * 0.98f, hPx * 0.975f) else RectF(k, k, wPx - k, hPx - k)
        c.save()
        c.clipRect(sheet)
        c.drawRect(sheet, Paint().apply { shader = LinearGradient(0f, sheet.top, 0f, sheet.bottom, tones.back, tones.back2, Shader.TileMode.CLAMP) })
        val padX = (if (l.big) 0.8f else 0.9f) * em
        val padB = (if (l.big) 0.7f else if (l.jewel) 0.6f else 0.75f) * em
        val gap = (if (l.big) 0.45f else 0.5f) * em
        val left = sheet.left + padX
        val inner = sheet.width() - 2 * padX
        var y = sheet.top

        // The band: the format word in the store's type on black.
        val bandH = (if (l.big) 2.1f else 2.5f) * 0.7f * em
        c.drawRect(sheet.left, y, sheet.right, y + bandH, Paint().apply { color = Color.BLACK })
        val bandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(199, 255, 255, 255); textSize = 0.7f * em; letterSpacing = 0.16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val fmBand = bandPaint.fontMetrics
        c.drawText(TextUtils.ellipsize(l.band, bandPaint, inner, TextUtils.TruncateAt.END).toString(), sheet.left + 0.98f * em,
            y + bandH / 2 - (fmBand.ascent + fmBand.descent) / 2, bandPaint)
        y += bandH + gap

        // The foot and the facts, from the bottom up.
        val footSize = 0.82f * em
        val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFDCDCE2.toInt(); textSize = footSize; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val fm = footPaint.fontMetrics
        val footLine = fm.descent - fm.ascent
        val markSize = 1.3f * footSize
        val footH = 0.45f * em + max(footLine, markSize)
        val footTop = sheet.bottom - padB - footH
        c.drawRect(left, footTop, left + inner, footTop + max(1f, 0.07f * em), Paint().apply { color = Color.argb(61, 255, 255, 255) })
        val footMid = footTop + 0.45f * em + max(footLine, markSize) / 2
        val baseline = footMid - (fm.ascent + fm.descent) / 2
        l.region?.let { c.drawText(TextUtils.ellipsize(it, footPaint, inner * 0.4f, TextUtils.TruncateAt.END).toString(), left, baseline, footPaint) }
        l.size?.let {
            val t = TextUtils.ellipsize(it, footPaint, inner * 0.4f, TextUtils.TruncateAt.END).toString()
            c.drawText(t, left + inner - footPaint.measureText(t), baseline, footPaint)
        }
        CasePrints.mark(c, left + inner / 2 - markSize / 2, footMid - markSize / 2, markSize)

        val factSize = (if (l.typeOnly) 1.05f else if (l.big) 1f else 0.86f) * em
        val factGap = (if (l.typeOnly) 0.3f else 0.12f) * em
        val factPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (l.big) 0xFFDCDCE2.toInt() else 0xFFC4C4CC.toInt(); textSize = factSize
            typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        }
        val ffm = factPaint.fontMetrics
        val factLine = (ffm.descent - ffm.ascent)
        var fy = footTop - gap
        val factBase = ArrayList<Float>()
        for (i in l.facts.indices.reversed()) {
            factBase += fy - ffm.descent
            fy -= factLine + factGap
        }
        factBase.reverse()
        val factsTop = fy + factGap

        // Title, screenshot and blurb, from the top down, in the room left above the facts.
        val titleSize = (if (l.big) (if (l.typeOnly) 1.9f else 1.35f) else if (l.typeOnly) 2.3f else 1.5f) * em
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFECECF0.toInt(); textSize = titleSize; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        if (l.typeOnly) y += 0.3f * titleSize
        val titleLines = if (l.typeOnly) 4 else if (l.big) 2 else 3
        val title = text(l.title, titlePaint, inner, titleLines, 1.04f)
        val room = factsTop - gap - y
        if (title.height <= room || room > titleSize) {
            c.save(); c.translate(left, y); c.clipRect(0f, 0f, inner, room.coerceAtLeast(0f)); title.draw(c); c.restore()
            y += title.height + gap
        }
        if (l.shotHeight > 0f && shot != null) {
            val sh = min(l.shotHeight * k, factsTop - gap - y)
            if (sh > em) {
                val r = RectF(left, y, left + inner, y + sh)
                c.save()
                c.clipPath(Path().apply { addRoundRect(r, 0.25f * em, 0.25f * em, Path.Direction.CW) })
                val lay = PrintLayout.cover(shot.width.toFloat(), shot.height.toFloat(), r.width(), r.height())
                c.translate(r.left + lay[0], r.top + lay[1]); c.scale(lay[2], lay[2])
                c.drawBitmap(shot, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                c.restore()
                c.drawRoundRect(r, 0.25f * em, 0.25f * em, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = max(1f, 0.08f * em); color = Color.argb(51, 255, 255, 255)
                })
                y += sh + gap
            }
        }
        l.description?.let { d ->
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD2D2DA.toInt(); textSize = 0.9f * em }
            val lineH = p.fontMetrics.let { it.descent - it.ascent }
            val fit = ((factsTop - gap - y) / lineH).toInt()
            val lines = min(if (l.jewel) 2 else 6, fit)
            if (lines > 0) {
                val t = text(d, p, inner, lines, 1.2f)
                c.save(); c.translate(left, y); t.draw(c); c.restore()
            }
        }
        for (i in l.facts.indices) {
            if (factBase[i] - factLine < y - gap && l.facts.size > 1) continue // no room left: the top facts give way
            c.drawText(TextUtils.ellipsize(l.facts[i], factPaint, inner, TextUtils.TruncateAt.END).toString(), left, factBase[i], factPaint)
        }
        c.restore()
        return bmp
    }

    private fun text(s: String, p: TextPaint, width: Float, maxLines: Int, spacing: Float): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
}
