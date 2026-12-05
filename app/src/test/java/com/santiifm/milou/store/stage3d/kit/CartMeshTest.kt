package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormats
import com.santiifm.milou.store.stage3d.MeshData
import com.santiifm.milou.store.stage3d.Outline
import com.santiifm.milou.store.stage3d.P2
import com.santiifm.milou.store.stage3d.TangentFrame
import com.santiifm.milou.store.stage3d.V3
import com.santiifm.milou.store.stage3d.linearRgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * A cartridge's meshes ([CartridgeGeometry], d-kit.js `buildCart`): the outline extruded, its front and back covering
 * exactly the outline (the GBA's and the Game Boy's notches too), every face wound toward the side it faces, the
 * walls in the plastic's halves with the seam, the end label on the longest left wall reading as a spine, the sticker
 * on the back reading from behind, the label where d-kit puts it, and the focus ring following the outline.
 */
class CartMeshTest {
    private class Tri(val a: V3, val b: V3, val c: V3, val n: V3) {
        val wound: V3 get() = (b - a).cross(c - a).norm()
        val centre: V3 get() = (a + b + c) * (1f / 3f)
        val area: Float get() = (b - a).cross(c - a).length() / 2
    }

    private fun tris(mesh: MeshData, group: Int): List<Tri> {
        val pos = mesh.positions(); val tan = mesh.tangents()
        fun p(i: Int) = V3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
        return mesh.indices(group).toList().chunked(3).map { (i, j, k) -> Tri(p(i), p(j), p(k), TangentFrame.normalOf(tan, i * 4)) }
    }

    private fun geos() = KitFormats.CARTS.flatMap { f -> listOf(CartridgeGeometry(f, f.fit(150f, 136f)), CartridgeGeometry(f, 2f)) }

    @Test
    fun `the front and back cover exactly the outline, every face wound toward its side`() {
        for (g in geos()) {
            val name = "${g.format.key} px ${g.px}"
            val m = g.body()
            val area = Outline.area(g.outline)
            val front = tris(m, CartridgeGeometry.G_FACE)
            val back = tris(m, CartridgeGeometry.G_BACK)
            for (t in front) {
                assertEquals("$name front faces the viewer", 1f, t.wound.z, 1e-4f)
                assertEquals(1f, t.n.z, 1e-4f)
                assertEquals(g.d / 2, t.a.z, 1e-4f)
            }
            for (t in back) {
                assertEquals("$name back faces away", -1f, t.wound.z, 1e-4f)
                assertEquals(-1f, t.n.z, 1e-4f)
            }
            assertEquals("$name front area", area, front.sumOf { it.area.toDouble() }.toFloat(), area * 1e-4f)
            assertEquals("$name back area", area, back.sumOf { it.area.toDouble() }.toFloat(), area * 1e-4f)
            // Nothing of the faces outside the outline (a fan across the GBA's notch would cover it).
            for (t in front) {
                val c = P2(t.centre.x + g.w / 2, g.h / 2 - t.centre.y)
                assertTrue("$name front triangle at $c outside", Outline.contains(g.outline, c))
            }
            // The walls face out of the outline, round its whole perimeter, as deep as the cartridge.
            val walls = tris(m, CartridgeGeometry.G_WALL)
            for (t in walls) {
                assertTrue("$name wall winding", t.wound.dot(t.n) > 0.999f)
                assertTrue("$name walls out", V3(t.centre.x, t.centre.y, 0f).dot(t.n) > 0f)
            }
            val perimeter = g.outline.indices.sumOf { i ->
                val a = g.outline[i]; val b = g.outline[(i + 1) % g.outline.size]
                kotlin.math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble())
            }.toFloat()
            assertEquals("$name walls", perimeter * g.d, walls.sumOf { it.area.toDouble() }.toFloat(), perimeter * g.d * 1e-4f)
        }
    }

    @Test
    fun `the walls are the plastic's halves with a dark seam between them`() {
        val g = CartridgeGeometry(KitFormats.SNES, 1f)
        val m = g.body()
        val pos = m.positions(); val col = m.colors()
        val shell = KitFormats.SNES.shell
        // d-kit.css `.d3-cart .d3-e`: the back half 6 % darker, the seam (46..54 %) 45 %, the front half 10 %.
        fun colourAt(z: Float) = m.indices(CartridgeGeometry.G_WALL).toSet().filter { abs(pos[it * 3 + 2] - z) < 1e-3f }.map { i -> col.copyOfRange(i * 4, i * 4 + 4).toList() }.toSet()
        val seam = g.d * 0.04f
        assertTrue(linearRgba(GameObject3d.mixBlack(shell, 0.06f)).toList() in colourAt(-g.d / 2))
        assertTrue(linearRgba(GameObject3d.mixBlack(shell, 0.45f)).toList() in colourAt(-seam))
        assertTrue(linearRgba(GameObject3d.mixBlack(shell, 0.45f)).toList() in colourAt(seam))
        assertTrue(linearRgba(GameObject3d.mixBlack(shell, 0.10f)).toList() in colourAt(g.d / 2))
    }

    @Test
    fun `the end label is on the longest left wall, 8 percent in from its ends, reading as a spine`() {
        for (g in geos()) {
            val name = g.format.key
            val m = g.body()
            val i = g.spineIndex
            assertTrue("$name has a left wall", i >= 0)
            val a = g.outline[i]; val b = g.outline[(i + 1) % g.outline.size]
            assertEquals(0f, a.x, 1e-4f); assertEquals(0f, b.x, 1e-4f)
            assertTrue("$name goes up", b.y < a.y)
            // No longer straight wall on the left.
            for (k in g.outline.indices) {
                val p = g.outline[k]; val q = g.outline[(k + 1) % g.outline.size]
                if (abs(p.x - q.x) < 1e-4f && p.y > q.y) assertTrue(p.y - q.y <= a.y - b.y + 1e-4f)
            }
            val l = a.y - b.y
            val label = tris(m, CartridgeGeometry.G_SPINE)
            assertEquals(2, label.size)
            val pos = m.positions(); val uv = m.uvs()
            val idx = m.indices(CartridgeGeometry.G_SPINE).toSet()
            for (t in label) assertEquals("$name faces left", -1f, t.wound.x, 1e-4f)
            val ys = idx.map { pos[it * 3 + 1] }
            assertEquals(g.h / 2 - (b.y + l * 0.08f), ys.max(), 1e-3f)
            assertEquals(g.h / 2 - (a.y - l * 0.08f), ys.min(), 1e-3f)
            for (v in idx) {
                assertEquals(-g.w / 2 - CartridgeGeometry.LIFT, pos[v * 3], 1e-4f)
                // u from the back to the front, v from the top down, as a case's spine.
                assertEquals((pos[v * 3 + 2] + g.d / 2) / g.d, uv[v * 2], 1e-4f)
                assertEquals(if (pos[v * 3 + 1] == ys.max()) 0f else 1f, uv[v * 2 + 1], 1e-4f)
            }
            assertEquals(g.d, g.endLabelSize()!![0], 0f)
            assertEquals(l * 0.84f, g.endLabelSize()!![1], 1e-3f)
        }
    }

    @Test
    fun `the sticker is on the back where d-kit puts it, reading from behind`() {
        for (g in geos()) {
            val s = g.kind.sticker
            val m = g.body()
            val pos = m.positions(); val uv = m.uvs()
            for (t in tris(m, CartridgeGeometry.G_STICKER)) assertEquals(-1f, t.wound.z, 1e-4f)
            val idx = m.indices(CartridgeGeometry.G_STICKER).toSet()
            assertEquals(4, idx.size)
            // Its rect given as seen from the front: the same place in the world, mirrored in the back's own frame.
            val x0 = s[0] * g.px - g.w / 2; val x1 = (s[0] + s[2]) * g.px - g.w / 2
            for (v in idx) {
                val x = pos[v * 3]; val y = pos[v * 3 + 1]
                assertEquals(-g.d / 2 - CartridgeGeometry.LIFT, pos[v * 3 + 2], 1e-4f)
                assertTrue(abs(x - x0) < 1e-3f || abs(x - x1) < 1e-3f)
                // Seen from behind, its left edge (u 0) is the world's right: x1.
                assertEquals(if (abs(x - x1) < 1e-3f) 0f else 1f, uv[v * 2], 1e-4f)
                assertEquals(if (abs(y - (g.h / 2 - s[1] * g.px)) < 1e-3f) 0f else 1f, uv[v * 2 + 1], 1e-4f)
            }
        }
    }

    @Test
    fun `the label sits on the front where d-kit puts it`() {
        val g = CartridgeGeometry(KitFormats.SNES, 1.2f)
        val l = CartKind.SNES.label
        assertEquals(97f * 1.2f, g.labelSize()[0], 1e-4f)
        assertEquals(60f * 1.2f, g.labelSize()[1], 1e-4f)
        val at = g.labelOffset()
        assertEquals((l[0] + l[2] / 2) * 1.2f - g.w / 2, at.x, 1e-4f)
        assertEquals(g.h / 2 - (l[1] + l[3] / 2) * 1.2f, at.y, 1e-4f)
        assertEquals(g.d / 2 + CartridgeGeometry.LIFT, at.z, 1e-4f)
        // Its print over its own rect, the right way up.
        val m = g.label(null)
        assertTrue(m.isEmpty(CaseGeometry.G_GREY))
        val t = tris(m, CaseGeometry.G_COLOUR)
        assertEquals(g.labelSize()[0] * g.labelSize()[1], t.sumOf { it.area.toDouble() }.toFloat(), 1e-2f)
        for (x in t) assertEquals(1f, x.wound.z, 1e-4f)
        // Every format's label lies inside its outline.
        for (f in KitFormats.CARTS) {
            val k = f.cart!!.label
            val o = f.cart!!.outline()
            for (p in listOf(P2(k[0], k[1]), P2(k[0] + k[2], k[1]), P2(k[0] + k[2], k[1] + k[3]), P2(k[0], k[1] + k[3]))) {
                assertTrue("${f.key} label corner $p", Outline.contains(o, p))
            }
        }
    }

    @Test
    fun `the focus ring follows the outline, notch and all, and the end label has its own`() {
        for (g in geos()) {
            val ring = g.frontRing()
            val pos = ring.positions()
            val xs = (0 until ring.vertexCount).map { pos[it * 3] }
            val ys = (0 until ring.vertexCount).map { pos[it * 3 + 1] }
            // The ring stands out of the cartridge on every side: from the halo's gap to its glow.
            val gap = CaseGeometry.haloGap(g.h)
            assertTrue(xs.min() < -g.w / 2 - gap + 1e-3f && xs.max() > g.w / 2 + gap - 1e-3f)
            assertTrue(ys.min() < -g.h / 2 - gap + 1e-3f && ys.max() > g.h / 2 + gap - 1e-3f)
            assertNotNull(g.spineRing())
            assertEquals(g.h / 2 - (g.outline[g.spineIndex].y + g.outline[(g.spineIndex + 1) % g.outline.size].y) / 2, g.spineRingY(), 1e-4f)
        }
        // The Game Boy's ring keeps the notch: its inner edge has the notch's inner corner (51, 3), scaled out.
        val gb = CartridgeGeometry(KitFormats.GB, 1f)
        val ring = gb.frontRing()
        val pos = ring.positions()
        val gap = CaseGeometry.haloGap(gb.h)
        val k = gb.outline.indexOfFirst { it.x == 51f && it.y == 3f }
        val notch = Outline.scaledOut(gb.outline, gb.w, gb.h, gap - 1.2f)[k]
        var found = false
        for (v in 0 until ring.vertexCount) {
            val x = pos[v * 3] + gb.w / 2; val y = gb.h / 2 - pos[v * 3 + 1]
            if (abs(x - notch.x) < 1e-3f && abs(y - notch.y) < 1e-3f) found = true
        }
        assertTrue("the ring has the notch's corner", found)
    }
}
