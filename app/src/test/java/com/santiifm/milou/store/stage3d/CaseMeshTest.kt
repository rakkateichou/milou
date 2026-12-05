package com.santiifm.milou.store.stage3d

import com.santiifm.milou.store.stage3d.kit.CaseGeometry
import com.santiifm.milou.store.stage3d.kit.KitShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * The cases' and media's meshes ([CaseGeometry]): every face points out of its solid (the tray's inside into it),
 * winds counter-clockwise from the side it faces, and covers what it should: the UMD's back is its outline less the
 * window, a jewel case prints its spine on both sides, a jewel case's focus ring has d-kit's corners.
 */
class CaseMeshTest {
    private class Tri(val a: V3, val b: V3, val c: V3, val n: V3) {
        val wound: V3 get() = (b - a).cross(c - a).norm()
        val centre: V3 get() = (a + b + c) * (1f / 3f)
        val area: Double get() = ((b - a).cross(c - a).length() / 2).toDouble()
    }

    private fun tris(mesh: MeshData, group: Int): List<Tri> {
        val pos = mesh.positions(); val tan = mesh.tangents()
        fun p(i: Int) = V3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
        return mesh.indices(group).toList().chunked(3).map { (i, j, k) -> Tri(p(i), p(j), p(k), TangentFrame.normalOf(tan, i * 4)) }
    }

    private fun allTris(mesh: MeshData) = (0 until MeshData.MAX_GROUPS).flatMap { tris(mesh, it) }

    private fun assertWinding(t: List<Tri>) {
        assertTrue(t.isNotEmpty())
        for (x in t) assertTrue("winding ${x.wound} vs normal ${x.n}", x.wound.dot(x.n) > 0.999f)
    }

    private fun xy(v: V3) = V3(v.x, v.y, 0f)

    @Test
    fun `every case's outside faces out, its inside in`() {
        for (f in KitFormats.ALL) {
            val g = CaseGeometry(f, f.fit(150f, 136f))
            val ext = g.exterior()
            assertWinding(allTris(ext))
            for (t in tris(ext, CaseGeometry.G_SHELL).filter { abs(it.n.z) < 1e-3f }) assertTrue("${f.key} walls out", xy(t.centre).dot(t.n) > 0f)
            for (t in tris(ext, CaseGeometry.G_BACK)) assertEquals(-1f, t.n.z, 1e-4f)
            val int = g.interior()
            assertWinding(allTris(int))
            for (t in tris(int, CaseGeometry.G_WALL)) assertTrue("${f.key} inner walls in", xy(t.centre).dot(t.n) < 0f)
            for (t in tris(int, CaseGeometry.G_FLOOR)) assertEquals(1f, t.n.z, 1e-4f)
            assertWinding(allTris(g.lidFront()))
            for (t in tris(g.lidInside(), CaseGeometry.G_LID)) assertEquals("the lid's inside faces into the case", -1f, t.n.z, 1e-4f)
        }
    }

    @Test
    fun `a jewel case prints its spine on both sides, each reading from its own side`() {
        val g = CaseGeometry(KitFormats.PS1, 1f)
        val m = g.exterior()
        val pos = m.positions(); val uv = m.uvs()
        val left = tris(m, CaseGeometry.G_SPINE)
        val right = tris(m, CaseGeometry.G_SIDE)
        for (t in left) assertEquals(-1f, t.n.x, 1e-4f)
        for (t in right) assertEquals(1f, t.n.x, 1e-4f)
        // Seen from its own side, each reads from the left edge: the spine from the back (u 0) to the front, the right
        // side from the front (u 0) to the back.
        for (i in m.indices(CaseGeometry.G_SPINE).toSet()) assertEquals((pos[i * 3 + 2] + g.d / 2) / g.d, uv[i * 2], 1e-4f)
        for (i in m.indices(CaseGeometry.G_SIDE).toSet()) assertEquals(1f - (pos[i * 3 + 2] + g.d / 2) / g.d, uv[i * 2], 1e-4f)
        // A keep case has one printed side only.
        assertTrue(CaseGeometry(KitFormats.PS2, 1f).exterior().isEmpty(CaseGeometry.G_SIDE))
    }

    @Test
    fun `the plastic is vertex-coloured, the prints never tinted`() {
        val g = CaseGeometry(KitFormats.PS1, 1f)
        val m = g.exterior()
        val col = m.colors()
        fun rgba(i: Int) = col.copyOfRange(i * 4, i * 4 + 4).toList()
        val white = listOf(1f, 1f, 1f, 1f)
        for (grp in listOf(CaseGeometry.G_SPINE, CaseGeometry.G_SIDE)) for (i in m.indices(grp).toSet()) assertEquals(white, rgba(i))
        // A jewel case's top and bottom: lit at the front edge, dark at the back (d-kit.css `.d3-jewel .d3-top`).
        val pos = m.positions()
        val shell = m.indices(CaseGeometry.G_SHELL).toSet().filter { abs(pos[it * 3 + 1]) > g.h / 2 - 1e-3f }
        assertTrue(shell.isNotEmpty())
        val front = linearRgba(0xFF3B3D45.toInt()).toList(); val back = linearRgba(0xFF0F0F12.toInt()).toList()
        for (i in shell) {
            val z = pos[i * 3 + 2]
            if (z > 0f) assertEquals(front, rgba(i)) else if (z < 0f && abs(z + g.d / 2) < 1e-3f) assertEquals(back, rgba(i))
        }
        // A keep case's walls are its shell; inside, 18 % darker (the white 3DS case a mid grey).
        val keep = CaseGeometry(KitFormats.PS2, 1f).exterior()
        val kc = keep.colors()
        for (i in keep.indices(CaseGeometry.G_SHELL).toSet()) assertEquals(linearRgba(KitFormats.PS2.shell).toList(), kc.copyOfRange(i * 4, i * 4 + 4).toList())
        assertEquals(GameObject3d.mixBlack(KitFormats.PS2.shell, 0.18f), CaseGeometry(KitFormats.PS2, 1f).wallColor())
        assertEquals(0xFF8E9298.toInt(), CaseGeometry(KitFormats.N3DS, 1f).wallColor())
    }

    @Test
    fun `colour mixes as CSS color-mix in sRGB`() {
        assertEquals(0xFF323232.toInt(), GameObject3d.mixBlack(0xFF646464.toInt(), 0.5f))
        assertEquals(0xFF000000.toInt(), GameObject3d.mixBlack(0xFFFFFFFF.toInt(), 1f))
        // 0x65 x .5 = 50.5: a browser rounds it to 51 (0x33), truncating gives 0x32.
        assertEquals(0xFF333333.toInt(), GameObject3d.mixBlack(0xFF656565.toInt(), 0.5f))
        assertEquals(0xFFB2B2B2.toInt(), GameObject3d.mixWhite(0xFF646464.toInt(), 0.5f))
    }

    @Test
    fun `the UMD's back is its outline less the window, facing back`() {
        val g = CaseGeometry(KitFormats.PSP, 1.3f)
        val k = g.mpx
        val m = g.umd()
        assertWinding(allTris(m))
        val back = tris(m, CaseGeometry.G_BACK)
        for (t in back) assertEquals(-1f, t.n.z, 1e-4f)
        val outline = Outline.area(KitShapes.scaled(KitShapes.umd(), k)).toDouble()
        val window = PI * (KitShapes.UMD_WINDOW_R * k).let { it * it }
        assertEquals(outline - window, back.sumOf { it.area }, (outline - window) * 0.01)
        for (t in tris(m, CaseGeometry.G_LABEL)) assertEquals(1f, t.n.z, 1e-4f)
        for (t in tris(m, CaseGeometry.G_EDGE)) {
            assertEquals(0f, t.n.z, 1e-4f)
            assertTrue("the edge faces out", xy(t.centre).dot(t.n) > 0f)
        }
        // The window's centre: (32, 32) mm of the 64 x 65 face.
        val c = g.umdCentre()
        assertEquals(0f, c.x, 1e-4f)
        assertEquals((65f / 2 - 32f) * k, c.y, 1e-4f)
        // The disc inside shows its data side through the window.
        for (t in tris(g.umdDisc(), CaseGeometry.G_DATA).filter { it.n.z < 0f }) assertEquals(-1f, t.n.z, 1e-4f)
        assertTrue(g.umdDiscZ() < 0f && g.umdDiscZ() > -g.umdThickness() / 2)
    }

    /**
     * The Thor's kit viewer died building the PSP case on the turntable (148 x 160 dp: 0.889 dp/mm): two of the UMD's
     * arc corners lie on the window's 48 steps, and the ray through such a corner missed both of its edges by float
     * rounding. Every size a page or shelf can give must build.
     */
    @Test
    fun `the UMD builds at every size, the turntable's too`() {
        val sizes = listOf(KitFormats.PSP.fit(148f, 160f), KitFormats.PSP.fit(150f, 136f)) +
            (0 until 3000).map { 0.3f + it * 0.0009f }
        for (px in sizes) for (mz in listOf(1f, 1.3f)) {
            val g = CaseGeometry(KitFormats.PSP, px, mz)
            val o = KitShapes.scaled(KitShapes.umd(), g.mpx)
            val c = P2(KitShapes.UMD_CENTRE.x * g.mpx, KitShapes.UMD_CENTRE.y * g.mpx)
            val (outer, inner) = KitShapes.aroundCircle(o, c, KitShapes.UMD_WINDOW_R * g.mpx)
            assertEquals(outer.size, inner.size)
            // Each outer point is on the outline: no farther from the centre than the outline reaches.
            val reach = KitShapes.reach(o, c)
            for (p in outer) assertTrue("px $px: $p beyond the outline", Math.hypot((p.x - c.x).toDouble(), (p.y - c.y).toDouble()) <= reach + 1e-3)
            g.umd()
        }
    }

    @Test
    fun `a game card has its face up, its back and edge out`() {
        for (f in listOf(KitFormats.NDS, KitFormats.N3DS, KitFormats.VITA)) {
            val g = CaseGeometry(f, 1f)
            val body = g.card()
            assertWinding(allTris(body))
            for (t in tris(body, CaseGeometry.G_BACK)) assertEquals(-1f, t.n.z, 1e-4f)
            val face = g.cardFace(null)
            assertWinding(allTris(face))
            assertTrue(face.isEmpty(CaseGeometry.G_GREY))
            val kind = f.card!!
            val area = allTris(face).sumOf { it.area }
            assertEquals(Outline.area(KitShapes.card(kind)).toDouble(), area, 0.01)
        }
    }

    @Test
    fun `a disc's data side and rim are their own groups`() {
        val m = CaseGeometry(KitFormats.PS2, 1f).disc()
        for (t in tris(m, CaseGeometry.G_LABEL)) assertEquals(1f, t.n.z, 1e-4f)
        for (t in tris(m, CaseGeometry.G_DATA)) assertEquals(-1f, t.n.z, 1e-4f)
        for (t in tris(m, CaseGeometry.G_EDGE)) assertEquals(0f, t.n.z, 1e-4f)
    }

    @Test
    fun `the focus ring's corners follow d-kit's halo`() {
        val gap = CaseGeometry.haloGap(190f)
        assertEquals(4.18f, gap, 1e-4f)
        assertEquals(2.5f, CaseGeometry.haloGap(50f), 0f)
        // A keep case: the case's corners plus the offset.
        assertEquals(5f + gap + CaseGeometry.HALO_LINE, CaseGeometry.ringRadius(5f, gap + CaseGeometry.HALO_LINE, gap), 1e-4f)
        // A jewel case (square): gap + 1 at the line's outer edge, less further in.
        assertEquals(gap + 1f, CaseGeometry.ringRadius(0f, gap + CaseGeometry.HALO_LINE, gap), 1e-4f)
        assertEquals(gap + 1f - CaseGeometry.HALO_LINE, CaseGeometry.ringRadius(0f, gap, gap), 1e-4f)
        assertEquals(0.5f, CaseGeometry.ringRadius(0f, 0f, gap), 0f)
        val ring = CaseGeometry(KitFormats.PS1, 1f).focusRing(142f, 125f, 0f)
        assertFalse(ring.isEmpty(0))
        for (t in tris(ring, 0)) assertEquals(1f, t.n.z, 1e-4f)
    }

    @Test
    fun `a jewel case's lid has the hinge strip on the left and two tabs on the right`() {
        val g = CaseGeometry(KitFormats.DC, 1f)
        val m = g.lidFront()
        val pos = m.positions()
        val hx = m.indices(CaseGeometry.G_HINGE).map { pos[it * 3] }
        assertEquals(-g.w / 2, hx.min(), 1e-4f)
        assertEquals(-g.w / 2 + CaseGeometry.HINGE_MM, hx.max(), 1e-4f)
        assertEquals(2 * 6, m.indices(CaseGeometry.G_TAB).size)
        val tx = m.indices(CaseGeometry.G_TAB).map { pos[it * 3] }
        assertEquals(g.w / 2, tx.max(), 1e-4f)
        // The insert right of the hinge.
        val r = g.coverRect()
        assertEquals(17f, r[0], 1e-4f)
        assertEquals(g.w - 20f, r[2], 1e-4f)
        assertTrue(CaseGeometry(KitFormats.PS2, 1f).lidFront().isEmpty(CaseGeometry.G_HINGE))
    }
}
