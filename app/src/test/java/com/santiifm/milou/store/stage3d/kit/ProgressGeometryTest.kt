package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.KitFormats
import com.santiifm.milou.store.stage3d.MeshData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The download's geometry: the fill splits a print at the line for progress p (the cover, a card's label), its edge
 * sits on that line and never leaves the print, and the progress ring's done part is the index range for p, in order
 * clockwise from 12 o'clock.
 */
class ProgressGeometryTest {
    /** World y (up) of the vertices used by [group]. */
    private fun ys(m: MeshData, group: Int): List<Float> {
        val pos = m.positions()
        return m.indices(group).distinct().map { pos[it * 3 + 1] }
    }

    private fun ysAll(m: MeshData): List<Float> {
        val pos = m.positions()
        return (0 until m.vertexCount).map { pos[it * 3 + 1] }
    }

    @Test
    fun `the cover splits at the fill line, grey above and colour below`() {
        for (f in listOf(KitFormats.PS2, KitFormats.PS1, KitFormats.PSP)) {
            val g = CaseGeometry(f, 1.1f)
            val ch = g.coverRect()[3]
            for (p in floatArrayOf(0.1f, 0.25f, 0.5f, 0.62f, 0.9f)) {
                val m = g.cover(p)
                // The line in the print's own frame (centred, y up): (1 - p) of it from the top is grey.
                val line = ch / 2 - ch * (1 - p)
                assertEquals("$f at $p: grey part's bottom", line, ys(m, CaseGeometry.G_GREY).min(), 1e-3f)
                assertEquals("$f at $p: colour part's top", line, ys(m, CaseGeometry.G_COLOUR).max(), 1e-3f)
                assertEquals(ch / 2, ys(m, CaseGeometry.G_GREY).max(), 1e-3f)
                assertEquals(-ch / 2, ys(m, CaseGeometry.G_COLOUR).min(), 1e-3f)
            }
        }
    }

    @Test
    fun `no download is all colour, done is all colour, nothing done is all grey`() {
        val g = CaseGeometry(KitFormats.PS2, 1f)
        assertTrue(g.cover(null).isEmpty(CaseGeometry.G_GREY))
        assertTrue(g.cover(1f).isEmpty(CaseGeometry.G_GREY))
        assertTrue(g.cover(0f).isEmpty(CaseGeometry.G_COLOUR))
    }

    @Test
    fun `the fill edge lies under the line and never below the print`() {
        val g = CaseGeometry(KitFormats.PS2, 1f)
        val ch = g.coverRect()[3]
        val e = g.coverEdge(0.5f)
        val y = ysAll(e)
        assertEquals("the edge starts at the line", 0f, y.max(), 1e-3f)
        assertEquals("line and glow", -(CaseGeometry.EDGE_LINE + CaseGeometry.EDGE_GLOW), y.min(), 1e-3f)
        // Near the bottom it is cut off at the print's edge; at 0 there is nothing.
        val low = ysAll(g.coverEdge(0.01f))
        assertTrue(low.min() >= -ch / 2 - 1e-3f)
        assertEquals(0, g.coverEdge(0f).vertexCount)
    }

    @Test
    fun `a card's label fills within the label`() {
        val g = CaseGeometry(KitFormats.NDS, 1.2f)
        val mpx = g.mpx
        val l = CardKind.DS.label
        assertEquals((l[1] + l[3]) * mpx, g.cardFillY(0f), 1e-4f)
        assertEquals(l[1] * mpx, g.cardFillY(1f), 1e-4f)
        assertEquals((l[1] + l[3] * 0.5f) * mpx, g.cardFillY(0.5f), 1e-4f)
        // The split vertex: the colour part's top is at the line (card face centred, y up).
        val ch = 33f * mpx
        val m = g.cardFace(0.5f)
        assertEquals(ch / 2 - g.cardFillY(0.5f), ys(m, CaseGeometry.G_COLOUR).max(), 1e-3f)
        assertEquals(ch / 2 - g.cardFillY(0.5f), ys(m, CaseGeometry.G_GREY).min(), 1e-3f)
        // The edge spans the label's width only.
        val pos = g.cardEdge(0.5f).positions()
        val xs = (pos.indices step 3).map { pos[it] }
        assertEquals((l[0] - 35f / 2) * mpx, xs.min(), 1e-3f)
        assertEquals((l[0] + l[2] - 35f / 2) * mpx, xs.max(), 1e-3f)
    }

    @Test
    fun `the ring's done range is proportional to the progress`() {
        val n = ProgressRing.SEGMENTS
        val per = ProgressRing.INDICES_PER_SEGMENT
        for (p in floatArrayOf(0f, 0.1f, 0.25f, 0.5f, 0.62f, 1f)) {
            val (done, rest) = ProgressRing.ranges(p)
            assertEquals(0, done[0])
            assertEquals("done at $p", Math.round(p * n) * per, done[1])
            assertEquals(done[1], rest[0])
            assertEquals(n * per, done[1] + rest[1])
        }
        assertEquals(0, ProgressRing.ranges(-1f).first[1])
        assertEquals(n * per, ProgressRing.ranges(2f).first[1])
        assertEquals(n * per, ProgressRing.mesh(50f).indices(0).size)
    }

    @Test
    fun `the ring runs clockwise from 12 o'clock, seen from the front`() {
        val r = 40f
        val m = ProgressRing.mesh(r)
        val pos = m.positions()
        val idx = m.indices(0)
        val per = ProgressRing.INDICES_PER_SEGMENT
        var last = -1.0
        for (s in 0 until ProgressRing.SEGMENTS) {
            // The segment's points: their mean angle, clockwise from +y (12 o'clock) toward +x (3 o'clock).
            val pts = (s * per until (s + 1) * per).map { idx[it] }.distinct()
            val x = pts.map { pos[it * 3].toDouble() }.average()
            val y = pts.map { pos[it * 3 + 1].toDouble() }.average()
            val a = (Math.toDegrees(atan2(x, y)) + 360) % 360
            assertTrue("segment $s at $a after $last", a > last)
            last = a
            for (i in pts) assertTrue(hypot(pos[i * 3], pos[i * 3 + 1]) <= r + 1e-3f)
        }
        // The first segment just right of 12 o'clock, a quarter of them at 3 o'clock.
        assertTrue(last > 355)
        // Faces the viewer: every triangle counter-clockwise seen from +z.
        for (t in idx.indices step 3) {
            val (a, b, c) = Triple(idx[t], idx[t + 1], idx[t + 2])
            val cross = (pos[b * 3] - pos[a * 3]) * (pos[c * 3 + 1] - pos[a * 3 + 1]) - (pos[b * 3 + 1] - pos[a * 3 + 1]) * (pos[c * 3] - pos[a * 3])
            assertTrue("triangle $t faces +z", cross > 0f)
        }
    }

    @Test
    fun `the rings sit round the disc and round the UMD's label and window`() {
        val disc = CaseGeometry(KitFormats.PS2, 1f).rings()!!
        assertEquals((120f + 8f) / 2, disc.front, 1e-4f)
        assertEquals(disc.front, disc.back, 0f)
        assertEquals(CaseGeometry.RING_Z, disc.frontAt.z, 0f)
        assertEquals(-CaseGeometry.RING_Z, disc.backAt.z, 0f)
        val g = CaseGeometry(KitFormats.PSP, 1f)
        val umd = g.rings()!!
        assertEquals((2 * 26f + 7f) / 2, umd.front, 1e-4f)
        assertEquals((2 * 27.5f + 7f) / 2, umd.back, 1e-4f)
        // Centred on the label (32, 32) of the 64 x 65 face: half a mm above the face's centre.
        assertEquals(0f, umd.frontAt.x, 1e-4f)
        assertEquals(0.5f, umd.frontAt.y, 1e-4f)
        assertEquals(g.umdThickness() / 2 + 0.8f, umd.frontAt.z, 1e-4f)
        assertEquals(-(g.umdThickness() / 2 + 0.8f), umd.backAt.z, 1e-4f)
        assertEquals(null, CaseGeometry(KitFormats.NDS, 1f).rings())
    }

    @Test
    fun `the veil covers the spine print and hangs from its top`() {
        val keep = CaseGeometry(KitFormats.PS2, 1f)
        val s = keep.veilSpan()
        assertEquals(keep.h / 2 - 1f, s[0], 1e-4f)
        assertEquals(keep.h - 2f, s[1], 1e-4f)
        val v = keep.veil()
        val y = ysAll(v)
        assertEquals(0f, y.max(), 0f); assertEquals(-1f, y.min(), 0f)
        val jewel = CaseGeometry(KitFormats.PS1, 1f)
        val pos = jewel.veil().positions()
        val zs = (pos.indices step 3).map { pos[it + 2] }
        assertEquals(-jewel.d / 2 + jewel.d * 0.19f, zs.min(), 1e-4f)
        assertTrue(abs(zs.max() - (jewel.d / 2 - jewel.d * 0.19f)) < 1e-4f)
    }

    @Test
    fun `a cartridge's label fills as a cover does, its edge on the line`() {
        for (f in KitFormats.CARTS) {
            val g = CartridgeGeometry(f, f.fit(150f, 136f))
            val lh = g.labelSize()[1]
            for (p in floatArrayOf(0.1f, 0.5f, 0.62f, 0.9f)) {
                val m = g.label(p)
                val line = lh / 2 - lh * (1 - p)
                assertEquals("${f.key} at $p: grey part's bottom", line, ys(m, CaseGeometry.G_GREY).min(), 1e-3f)
                assertEquals("${f.key} at $p: colour part's top", line, ys(m, CaseGeometry.G_COLOUR).max(), 1e-3f)
                assertEquals(lh / 2, ys(m, CaseGeometry.G_GREY).max(), 1e-3f)
                assertEquals(-lh / 2, ys(m, CaseGeometry.G_COLOUR).min(), 1e-3f)
                val e = ysAll(g.labelEdge(p))
                assertEquals("${f.key} edge at the line", line, e.max(), 1e-3f)
                assertTrue("${f.key} edge inside the label", e.min() >= -lh / 2 - 1e-3f)
            }
            assertTrue(g.label(null).isEmpty(CaseGeometry.G_GREY))
            assertTrue(g.label(0f).isEmpty(CaseGeometry.G_COLOUR))
            assertTrue(g.label(1f).isEmpty(CaseGeometry.G_GREY))
        }
    }
}
