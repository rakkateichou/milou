package com.santiifm.milou.store.stage3d

import kotlin.math.ceil
import kotlin.math.max

/** The measurements of the prints (pure, so they are tested): crops, type sizes and texture sizes. */
object PrintLayout {

    /**
     * Where box art [artW] x [artH] goes in a print [outW] x [outH] laid out like CSS `background-size: cover`,
     * zoomed by [zoom] and placed at [fx], [fy] (background-position as 0..1): left, top and scale.
     */
    fun cover(artW: Float, artH: Float, outW: Float, outH: Float, zoom: Float = 1f, fx: Float = 0.5f, fy: Float = 0.5f): FloatArray {
        val s = max(outW / artW, outH / artH) * zoom
        return floatArrayOf((outW - artW * s) * fx, (outH - artH * s) * fy, s)
    }

    /** d-kit.js `spineHTML`: the spine's type size (dp) on a spine [spineW] dp wide ([big]: the turntable's print). */
    fun spineFont(spineW: Float, jewel: Boolean = false, big: Boolean = false): Float =
        (spineW * if (jewel) (if (big) 0.8f else 0.62f) else (if (big) 0.6f else 0.5f)).coerceIn(2f, 30f)

    /**
     * Texture pixels per dp of a print: the shelf tier is sharp on a focused object (x1.14, ~2.3 px/dp screen), the
     * big tier on the turntable resting on its spine (x1.9).
     */
    fun pxPerDp(tier: Int): Float = if (tier >= 1) 6.4f else 3.8f

    /** The texture size of a print [wDp] x [hDp] at [tier], each side within [minPx]..[maxPx]. */
    fun textureSize(wDp: Float, hDp: Float, tier: Int, minPx: Int = 16, maxPx: Int = 1024): IntArray {
        val k = pxPerDp(tier)
        var w = wDp * k; var h = hDp * k
        val over = max(w / maxPx, h / maxPx)
        if (over > 1f) { w /= over; h /= over }
        return intArrayOf(ceil(w).toInt().coerceIn(minPx, maxPx), ceil(h).toInt().coerceIn(minPx, maxPx))
    }

    /** A disc's hub (the clear centre ring) radius in mm (d-kit.js `buildDisc`). */
    fun hubMm(discMm: Float) = if (discMm >= 100f) 21f else 17f

    /** The disc's centre hole radius in mm. */
    const val HOLE_MM = 7.5f
}
