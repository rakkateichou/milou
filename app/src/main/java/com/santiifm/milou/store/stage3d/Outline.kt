package com.santiifm.milou.store.stage3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 2D outlines of the kit's faces, in dp, CSS-style (x right, y down, origin at the face's top left), clockwise on
 * screen like d-kit.js's outlines. [MeshData] extrudes and caps them.
 */
object Outline {

    /**
     * d-kit.js `rr()`: a [w] x [h] rectangle with rounded corners [tl], [tr], [br], [bl] ([seg] segments per corner;
     * a corner of radius 0 is a single point).
     */
    fun roundedRect(w: Float, h: Float, tl: Float, tr: Float = tl, br: Float = tl, bl: Float = tl, seg: Int = 3): List<P2> {
        val p = ArrayList<P2>()
        fun arc(cx: Float, cy: Float, r: Float, a0: Float, a1: Float) {
            for (i in 0..seg) {
                val a = Math.toRadians((a0 + (a1 - a0) * i / seg).toDouble())
                p += P2(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat())
            }
        }
        if (tl > 0f) arc(tl, tl, tl, 180f, 270f) else p += P2(0f, 0f)
        if (tr > 0f) arc(w - tr, tr, tr, 270f, 360f) else p += P2(w, 0f)
        if (br > 0f) arc(w - br, h - br, br, 0f, 90f) else p += P2(w, h)
        if (bl > 0f) arc(bl, h - bl, bl, 90f, 180f) else p += P2(0f, h)
        return dedupe(p)
    }

    /** The same rounded rectangle moved [by] dp inward on every side (radius shrunk with it), in the outer one's frame. */
    fun insetRoundedRect(w: Float, h: Float, r: Float, by: Float, seg: Int = 3): List<P2> =
        roundedRect(w - 2 * by, h - 2 * by, max(0f, r - by), seg = seg).map { P2(it.x + by, it.y + by) }

    /** Consecutive points closer than 1/1000 dp merged (zero-length edges would make degenerate walls). */
    fun dedupe(pts: List<P2>): List<P2> {
        val out = ArrayList<P2>()
        for (q in pts) {
            val last = out.lastOrNull()
            if (last == null || abs(q.x - last.x) + abs(q.y - last.y) > 1e-3f) out += q
        }
        while (out.size > 2 && abs(out[0].x - out.last().x) + abs(out[0].y - out.last().y) <= 1e-3f) out.removeAt(out.lastIndex)
        return out
    }

    /** Signed area: positive for a clockwise outline on screen (y down). */
    fun area(pts: List<P2>): Float {
        var a = 0f
        for (i in pts.indices) {
            val p = pts[i]; val q = pts[(i + 1) % pts.size]
            a += p.x * q.y - q.x * p.y
        }
        return a / 2
    }

    /**
     * The part of a convex outline above ([keepAbove] true: y <= [cut]) or below ([keepAbove] false: y >= [cut]) a
     * horizontal line (one Sutherland-Hodgman pass). Keeps the clockwise order; empty when nothing is on that side.
     */
    fun clipAtY(pts: List<P2>, cut: Float, keepAbove: Boolean): List<P2> {
        fun inside(p: P2) = if (keepAbove) p.y <= cut else p.y >= cut
        val out = ArrayList<P2>()
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            val ina = inside(a); val inb = inside(b)
            if (ina) out += a
            if (ina != inb) {
                val t = (cut - a.y) / (b.y - a.y)
                out += P2(a.x + (b.x - a.x) * t, cut)
            }
        }
        // A line through a corner or along an edge leaves 2 points (or none): no area, no part.
        val d = dedupe(out)
        return if (d.size < 3) emptyList() else d
    }

    /**
     * Triangles covering a simple outline, convex or not (the GBA's notch, the Game Boy's corner), by ear clipping:
     * index triples into [pts], each in the outline's own turning sense (clockwise on screen for the kit's outlines).
     * A fan would do for a convex outline only: from a vertex that can't see the whole outline it folds triangles
     * back over the notch. Points on a straight run of the outline make no triangle of their own.
     */
    fun triangulate(pts: List<P2>): IntArray {
        val n = pts.size
        if (n < 3) return IntArray(0)
        val sign = if (area(pts) >= 0f) 1.0 else -1.0
        val b = bounds(pts)
        val eps = 1e-9 * ((b[2] - b[0]).toDouble() * (b[2] - b[0]) + (b[3] - b[1]).toDouble() * (b[3] - b[1]))
        // Twice the area of a, b, c in the outline's sense: > 0 where b is a convex corner.
        fun turn(a: P2, bb: P2, c: P2) =
            ((bb.x - a.x).toDouble() * (c.y - a.y) - (bb.y - a.y).toDouble() * (c.x - a.x)) * sign
        val ring = ArrayList<Int>(n).apply { for (i in 0 until n) add(i) }
        val out = ArrayList<Int>(3 * (n - 2))
        while (ring.size > 3) {
            var cut = -1
            for (k in ring.indices) {
                val ia = ring[(k + ring.size - 1) % ring.size]; val ib = ring[k]; val ic = ring[(k + 1) % ring.size]
                val t = turn(pts[ia], pts[ib], pts[ic])
                if (kotlin.math.abs(t) <= eps) { cut = k; break } // on a straight run: dropped, no triangle
                if (t < 0) continue // a reflex corner is never an ear
                // An ear holds no other corner of the outline, not even on its edges.
                val blocked = ring.any { j ->
                    j != ia && j != ib && j != ic && pts[j] != pts[ia] && pts[j] != pts[ib] && pts[j] != pts[ic] &&
                        turn(pts[ia], pts[ib], pts[j]) >= -eps && turn(pts[ib], pts[ic], pts[j]) >= -eps &&
                        turn(pts[ic], pts[ia], pts[j]) >= -eps
                }
                if (blocked) continue
                out += ia; out += ib; out += ic
                cut = k
                break
            }
            // No ear: the outline crosses itself; what is left stays open rather than covered wrongly.
            if (cut < 0) break
            ring.removeAt(cut)
        }
        if (ring.size == 3 && turn(pts[ring[0]], pts[ring[1]], pts[ring[2]]) > eps) out.addAll(ring)
        return out.toIntArray()
    }

    /** Whether [p] is inside [pts] (even-odd rule; a point on the outline may go either way). */
    fun contains(pts: List<P2>, p: P2): Boolean {
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * [pts] scaled about the centre of a [w] x [h] face so that its bounds grow by [off] on every side (d-kit.js
     * `halo` on a cartridge: its focus ring is the outline scaled out, not offset, so a notch stays a notch).
     */
    fun scaledOut(pts: List<P2>, w: Float, h: Float, off: Float): List<P2> {
        val sx = (w + 2 * off) / w; val sy = (h + 2 * off) / h
        return pts.map { P2(w / 2 + (it.x - w / 2) * sx, h / 2 + (it.y - h / 2) * sy) }
    }

    /** Bounding box: minX, minY, maxX, maxY. */
    fun bounds(pts: List<P2>): FloatArray {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (p in pts) { x0 = min(x0, p.x); y0 = min(y0, p.y); x1 = max(x1, p.x); y1 = max(y1, p.y) }
        return floatArrayOf(x0, y0, x1, y1)
    }
}

/**
 * The download fill of a print (d-kit.js `printHTML` and `--p`): the print turns grey and fills back up in colour
 * from the bottom. The cover's outline is split at the fill line into the grey part above it and the colour part
 * below it, each a face of its own; each progress tick moves the line.
 */
object ProgressFill {
    /** Where the fill line is on a face [h] tall at [progress] 0..1 (1 = all colour). */
    fun lineY(h: Float, progress: Float): Float = h * (1f - progress.coerceIn(0f, 1f))

    /** (grey part above the line, colour part below it) of a convex [outline] [h] tall. */
    fun split(outline: List<P2>, h: Float, progress: Float): Pair<List<P2>, List<P2>> = splitAt(outline, lineY(h, progress))

    /**
     * Where the fill line is when only a part of the face fills: a print [top] .. [top] + [h] (a game card's label
     * on the card's face, a jewel case's insert under its clear lid) at [progress].
     */
    fun lineY(top: Float, h: Float, progress: Float): Float = top + lineY(h, progress)

    /** (part above, part below) a horizontal line at [y] of a convex [outline]. */
    fun splitAt(outline: List<P2>, y: Float): Pair<List<P2>, List<P2>> =
        Outline.clipAtY(outline, y, keepAbove = true) to Outline.clipAtY(outline, y, keepAbove = false)
}
