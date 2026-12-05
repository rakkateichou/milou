package com.santiifm.milou.store.stage3d

import com.santiifm.milou.store.stage3d.kit.CartKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Outlines, their triangulation (concave ones too: the GBA's and the Game Boy's notches), the focus ring that follows
 * a cartridge's outline, and the download fill's split of the cover (grey above the line, colour below).
 */
class OutlineTest {
    private val w = 96.6f
    private val h = 136f
    private val r = 3.6f
    private val outline = Outline.roundedRect(w, h, r, seg = 7)

    @Test
    fun `a rounded rectangle is clockwise on screen with the area of its rounded corners`() {
        val area = Outline.area(outline)
        assertTrue(area > 0f)
        val exact = w * h - (4 - Math.PI.toFloat()) * r * r
        assertEquals(exact, area, 0.5f)
        val b = Outline.bounds(outline)
        assertEquals(0f, b[0], 1e-4f); assertEquals(0f, b[1], 1e-4f)
        assertEquals(w, b[2], 1e-4f); assertEquals(h, b[3], 1e-4f)
    }

    @Test
    fun `the fill line rises with the progress`() {
        assertEquals(h, ProgressFill.lineY(h, 0f), 0f)
        assertEquals(h * 0.38f, ProgressFill.lineY(h, 0.62f), 1e-3f)
        assertEquals(0f, ProgressFill.lineY(h, 1.5f), 0f)
    }

    @Test
    fun `the split cuts the cover at the line, both parts clockwise, nothing lost`() {
        for (p in listOf(0.1f, 0.37f, 0.62f, 0.99f)) {
            val (grey, colour) = ProgressFill.split(outline, h, p)
            val y = ProgressFill.lineY(h, p)
            assertEquals(Outline.area(outline), Outline.area(grey) + Outline.area(colour), 0.05f)
            assertTrue(Outline.area(grey) > 0f && Outline.area(colour) > 0f)
            assertEquals(y, Outline.bounds(grey)[3], 1e-3f)
            assertEquals(y, Outline.bounds(colour)[1], 1e-3f)
            assertEquals("the colour part is p of the height", w * h * p, Outline.area(colour), w * h * 0.01f)
        }
    }

    @Test
    fun `no download left is all colour, none done is all grey`() {
        val (g1, c1) = ProgressFill.split(outline, h, 1f)
        assertTrue(g1.isEmpty())
        assertEquals(Outline.area(outline), Outline.area(c1), 1e-2f)
        val (g0, c0) = ProgressFill.split(outline, h, 0f)
        assertTrue(c0.isEmpty())
        assertEquals(Outline.area(outline), Outline.area(g0), 1e-2f)
    }

    // ---- triangulation ----

    /** Each triangle's area in the outline's own sense (> 0: wound as the outline, not flipped). */
    private fun areas(pts: List<P2>, tri: IntArray) = tri.toList().chunked(3).map { (a, b, c) -> Outline.area(listOf(pts[a], pts[b], pts[c])) }

    /** [pts] starting at its [k]th point (the same outline). */
    private fun from(pts: List<P2>, k: Int) = pts.drop(k) + pts.take(k)

    private fun assertCovers(name: String, pts: List<P2>) {
        val tri = Outline.triangulate(pts)
        assertEquals("$name: whole triangles", 0, tri.size % 3)
        val a = areas(pts, tri)
        assertTrue("$name: a flipped or empty triangle in $a", a.all { it > 1e-6f })
        assertEquals("$name: the triangles cover the outline's area", Outline.area(pts), a.sum(), Outline.area(pts) * 1e-5f)
        // Nothing outside the outline: every triangle's centre is inside it (a fan across a notch fails here).
        for ((i, j, k) in tri.toList().chunked(3)) {
            val c = P2((pts[i].x + pts[j].x + pts[k].x) / 3, (pts[i].y + pts[j].y + pts[k].y) / 3)
            assertTrue("$name: triangle $i $j $k is outside the outline", Outline.contains(pts, c))
        }
    }

    @Test
    fun `the GBA's notched outline is covered exactly from every starting corner, no triangle flipped`() {
        // d-kit.js SHAPES.GBA: the notch is a reflex corner at (53.5, 30); a fan from (57, 30) would cover the notch.
        val gba = CartKind.GBA.outline()
        assertEquals(9, gba.size)
        // Its box less three 2.5 mm chamfers and the 3.5 x 5 mm notch.
        assertEquals(57f * 35f - 3 * 2.5f * 2.5f / 2 - 3.5f * 5f, Outline.area(gba), 1e-3f)
        for (k in gba.indices) assertCovers("GBA from $k", from(gba, k))
    }

    @Test
    fun `the Game Boy's notch and every cartridge outline are covered exactly`() {
        val gb = CartKind.GB.outline()
        for (k in gb.indices) assertCovers("GB from $k", from(gb, k))
        for (c in CartKind.entries) for (seg in listOf(3, 7)) assertCovers("$c seg $seg", c.outline(seg))
        // A convex outline: n - 2 triangles.
        val n64 = CartKind.N64.outline()
        assertEquals(3 * (n64.size - 2), Outline.triangulate(n64).size)
    }

    @Test
    fun `points on a straight run make no triangle, and either winding is covered`() {
        val sq = listOf(P2(0f, 0f), P2(5f, 0f), P2(10f, 0f), P2(10f, 10f), P2(0f, 10f))
        assertCovers("square with a midpoint", sq)
        // Counter-clockwise on screen: the triangles keep the outline's sense.
        val ccw = CartKind.GBA.outline().reversed()
        val tri = Outline.triangulate(ccw)
        val a = areas(ccw, tri)
        assertTrue(a.all { it < 0f })
        assertEquals(Outline.area(ccw), a.sum(), 1e-3f)
    }

    @Test
    fun `contains is inside the outline and not in its notch`() {
        val gb = CartKind.GB.outline()
        assertTrue(Outline.contains(gb, P2(30f, 30f)))
        assertFalse("the notch", Outline.contains(gb, P2(54f, 1.5f)))
        assertTrue(Outline.contains(gb, P2(49f, 1.5f)))
        assertFalse(Outline.contains(gb, P2(60f, 30f)))
    }

    @Test
    fun `a ring scaled out grows the bounds by its offset and keeps the notch a notch`() {
        val w = KitFormats.GB.w; val h = KitFormats.GB.h
        val gb = CartKind.GB.outline()
        val out = Outline.scaledOut(gb, w, h, 4f)
        val b = Outline.bounds(out)
        assertEquals(-4f, b[0], 1e-4f); assertEquals(-4f, b[1], 1e-4f)
        assertEquals(w + 4f, b[2], 1e-4f); assertEquals(h + 4f, b[3], 1e-4f)
        // The notch's inner corner (51, 3) moves out with the scale, still inside the ring's box, still a reflex corner.
        val k = gb.indexOfFirst { it.x == 51f && it.y == 3f }
        assertEquals(w / 2 + (51f - w / 2) * (w + 8f) / w, out[k].x, 1e-4f)
        assertEquals(h / 2 + (3f - h / 2) * (h + 8f) / h, out[k].y, 1e-4f)
        assertFalse(Outline.contains(out, P2(out[k].x + 1f, out[k].y - 1f)))
        assertEquals(gb.size, out.size)
    }
}
