package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.P2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The outlines of the kit's media (d-kit.js `SHAPES`), in millimetres, CSS-style (x right, y down, origin at the top
 * left), clockwise on screen. Scale them with [scaled] to dp.
 */
object KitShapes {
    /** The UMD's shell: 64 x 65 x 4.2 mm, a 60 mm disc inside behind a window on the back (d-kit.js `buildUMD`). */
    const val UMD_W = 64f
    const val UMD_H = 65f
    const val UMD_T = 4.2f
    const val UMD_DISC = 60f
    const val UMD_HOLE = 5.5f

    /** The label circle on the front and the window on the back, both centred on (32, 32). */
    const val UMD_LABEL_R = 26f
    const val UMD_WINDOW_R = 27.5f
    val UMD_CENTRE = P2(32f, 32f)

    /** d-kit.js `SHAPES.UMD`: a half circle on top, straight sides, chamfered bottom corners. */
    fun umd(): List<P2> {
        val p = ArrayList<P2>()
        p += P2(0f, 62f)
        for (i in 0..8) {
            val a = (180.0 + 180.0 * i / 8) * PI / 180
            p += P2((32 + 32 * cos(a)).toFloat(), (32 + 32 * sin(a)).toFloat())
        }
        p += P2(64f, 62f); p += P2(61f, 65f); p += P2(3f, 65f)
        return p
    }

    /** d-kit.js `SHAPES.CARD`: the DS / 3DS card, 35 x 33 mm, its top right corner cut off. */
    fun dsCard(): List<P2> = listOf(
        P2(0f, 1.5f), P2(1.5f, 0f), P2(31f, 0f), P2(35f, 4f), P2(35f, 31.5f), P2(33.5f, 33f), P2(1.5f, 33f), P2(0f, 31.5f),
    )

    /** PS Vita's card, 22 x 30 mm, SD-card-like: a 3 mm chamfer on the top right (which corner is unverified). */
    fun vitaCard(): List<P2> = listOf(
        P2(0f, 1f), P2(1f, 0f), P2(19f, 0f), P2(22f, 3f), P2(22f, 29f), P2(21f, 30f), P2(1f, 30f), P2(0f, 29f),
    )

    fun card(kind: CardKind): List<P2> = if (kind == CardKind.VITA) vitaCard() else dsCard()

    /** [pts] times [k] (mm to dp). */
    fun scaled(pts: List<P2>, k: Float): List<P2> = pts.map { P2(it.x * k, it.y * k) }

    /**
     * A flat face between an [outline] and a circle inside it (the UMD's back around its window), as two outlines
     * matched point for point, both clockwise on screen: for every angle about [c] (the outline's corners and [seg]
     * steps round the circle), the circle's point and where the ray from [c] leaves the outline. [outline] must be
     * star-shaped about [c] (every ray leaves it once), as a convex outline around its own window is.
     */
    fun aroundCircle(outline: List<P2>, c: P2, r: Float, seg: Int = 48): Pair<List<P2>, List<P2>> {
        val tau = 2 * PI
        fun norm(a: Double) = ((a % tau) + tau) % tau
        val angles = ArrayList<Double>()
        for (p in outline) angles += norm(atan2(p.y.toDouble() - c.y, p.x.toDouble() - c.x))
        for (i in 0 until seg) angles += tau * i / seg
        angles.sort()
        val uniq = ArrayList<Double>()
        for (a in angles) if (uniq.isEmpty() || a - uniq.last() > 1e-6) uniq += a
        if (uniq.size > 1 && tau - uniq.last() + uniq.first() <= 1e-6) uniq.removeAt(uniq.lastIndex)
        val outer = ArrayList<P2>(uniq.size)
        val inner = ArrayList<P2>(uniq.size)
        for (a in uniq) {
            val dx = cos(a); val dy = sin(a)
            outer += rayExit(outline, c, dx, dy)
            inner += P2((c.x + r * dx).toFloat(), (c.y + r * dy).toFloat())
        }
        return outer to inner
    }

    /**
     * Where the ray from [c] along ([dx], [dy]) crosses [outline] (the farthest crossing). In doubles from the points'
     * floats: a difference taken in floats rounds each edge its own way, and a ray through a corner then missed both of
     * its edges.
     */
    private fun rayExit(outline: List<P2>, c: P2, dx: Double, dy: Double): P2 {
        var best = -1.0
        for (i in outline.indices) {
            val a = outline[i]; val b = outline[(i + 1) % outline.size]
            val ex = b.x.toDouble() - a.x; val ey = b.y.toDouble() - a.y
            val den = dx * ey - dy * ex
            if (abs(den) < 1e-12) continue
            val ax = a.x.toDouble() - c.x; val ay = a.y.toDouble() - c.y
            val t = (ax * ey - ay * ex) / den // along the ray
            val s = (ax * dy - ay * dx) / den // along the edge
            if (t >= 0 && s >= -1e-9 && s <= 1 + 1e-9 && t > best) best = t
        }
        check(best >= 0) { "the ray leaves no edge: the outline doesn't surround its centre" }
        return P2((c.x + best * dx).toFloat(), (c.y + best * dy).toFloat())
    }

    /** Largest distance from [c] to any point of [pts]. */
    fun reach(pts: List<P2>, c: P2): Float = pts.maxOf { hypot(it.x - c.x, it.y - c.y) }
}
