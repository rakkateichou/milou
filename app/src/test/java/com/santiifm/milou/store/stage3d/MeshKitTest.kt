package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The kit's procedural meshes: every face points out of its solid (or into the tray, for the tray's inside), its
 * triangles wind counter-clockwise seen from the side its packed normal points to (Filament culls the other side),
 * and the prints map the right way round. With the winding reversed, three of five of these fail (as in the spike).
 */
class MeshKitTest {

    private class Tri(val a: V3, val b: V3, val c: V3, val packed: List<V3>) {
        /** The normal of the counter-clockwise winding (right-handed). */
        val wound: V3 get() = (b - a).cross(c - a).norm()
        val centre: V3 get() = (a + b + c) * (1f / 3f)
    }

    private fun tris(mesh: MeshData, group: Int? = null): List<Tri> {
        val pos = mesh.positions()
        val tan = mesh.tangents()
        fun p(i: Int) = V3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
        val groups = group?.let { listOf(it) } ?: (0 until MeshData.MAX_GROUPS).toList()
        return groups.flatMap { g ->
            mesh.indices(g).toList().chunked(3).map { (i, j, k) ->
                Tri(p(i), p(j), p(k), listOf(i, j, k).map { TangentFrame.normalOf(tan, it * 4) })
            }
        }
    }

    /** Every triangle's winding agrees with the normal its vertices carry, and they all carry the same one. */
    private fun assertWindingAgrees(tris: List<Tri>) {
        assertTrue(tris.isNotEmpty())
        for (t in tris) {
            for (n in t.packed) assertEquals("packed normal is unit", 1f, n.length(), 1e-3f)
            assertTrue("flat faces", t.packed.all { it.dot(t.packed[0]) > 0.999f })
            assertTrue("winding ${t.wound} vs packed normal ${t.packed[0]}", t.wound.dot(t.packed[0]) > 0.999f)
        }
    }

    private fun xy(v: V3) = V3(v.x, v.y, 0f)

    @Test
    fun `a box's faces point out of it, counter-clockwise`() {
        val mesh = MeshData().apply { box(10f, 20f, 4f) }
        val t = tris(mesh)
        assertEquals(12, t.size)
        assertWindingAgrees(t)
        for (tri in t) assertTrue("faces out", tri.centre.dot(tri.packed[0]) > 0f)
    }

    @Test
    fun `a keep case's tray has its walls, back and rim facing out and its inside facing in`() {
        val w = 96.6f; val h = 136f; val d = 10f; val r = 3.6f
        val outline = Outline.roundedRect(w, h, r, seg = 7)
        val inner = Outline.insetRoundedRect(w, h, r, 0.9f, 7)
        val outer = MeshData().apply { walls(outline, w, h, -d / 2, d / 2, 0, spineGroup = 1) }
        val back = MeshData().apply { cap(0, outline, w, h, -d / 2, front = false) }
        val rim = MeshData().apply { band(0, outline, inner, w, h, d / 2) }
        val inside = MeshData().apply { walls(inner, w, h, -d / 2 + 0.7f, d / 2, 0, inward = true) }
        val floor = MeshData().apply { cap(0, inner, w, h, -d / 2 + 0.7f, front = true) }

        for (m in listOf(outer, back, rim, inside, floor)) assertWindingAgrees(tris(m))
        for (t in tris(outer)) {
            assertEquals("walls are upright", 0f, t.packed[0].z, 1e-4f)
            assertTrue("outer walls face out", xy(t.centre).dot(t.packed[0]) > 0f)
        }
        for (t in tris(inside)) assertTrue("inner walls face the middle", xy(t.centre).dot(t.packed[0]) < 0f)
        for (t in tris(back)) assertEquals(-1f, t.packed[0].z, 1e-4f)
        for (t in tris(rim) + tris(floor)) assertEquals(1f, t.packed[0].z, 1e-4f)
        // The caps cover the outline: their triangles' areas add up to the outline's.
        val capArea = tris(back).sumOf { ((it.b - it.a).cross(it.c - it.a).length() / 2).toDouble() }
        assertEquals(Outline.area(outline).toDouble(), capArea, 0.01)
    }

    @Test
    fun `a disc has its label up, data down, rim out and the hole's wall facing the axis`() {
        val mesh = MeshData().apply { disc(50f, 4f, 1.2f, 48, intArrayOf(0, 1, 2)) }
        assertWindingAgrees(tris(mesh))
        for (t in tris(mesh, 0)) assertEquals(1f, t.packed[0].z, 1e-4f)
        for (t in tris(mesh, 1)) assertEquals(-1f, t.packed[0].z, 1e-4f)
        val edges = tris(mesh, 2)
        val rim = edges.filter { xy(it.centre).length() > 25f }
        val hole = edges.filter { xy(it.centre).length() < 25f }
        assertEquals(edges.size / 2, rim.size)
        for (t in rim) assertTrue("rim faces out", xy(t.centre).dot(t.packed[0]) > 0f)
        for (t in hole) assertTrue("hole wall faces the axis", xy(t.centre).dot(t.packed[0]) < 0f)
    }

    @Test
    fun `the label side maps a square print over the disc, upright`() {
        val mesh = MeshData().apply { disc(50f, 4f, 1.2f, 48, intArrayOf(0, 1, 2)) }
        val pos = mesh.positions(); val uv = mesh.uvs()
        val label = mesh.indices(0).toSet()
        for (i in label) {
            val x = pos[i * 3]; val y = pos[i * 3 + 1]
            assertEquals(0.5f + x / 100f, uv[i * 2], 1e-4f)
            assertEquals("v grows downward, as in the bitmap", 0.5f - y / 100f, uv[i * 2 + 1], 1e-4f)
        }
    }

    @Test
    fun `the spine wall takes the spine print, from the back to the front and top to bottom`() {
        val w = 96.6f; val h = 136f; val d = 10f
        val outline = Outline.roundedRect(w, h, 3.6f, seg = 7)
        val mesh = MeshData().apply { walls(outline, w, h, -d / 2, d / 2, 0, spineGroup = 1) }
        assertFalse(mesh.isEmpty(1))
        val pos = mesh.positions(); val uv = mesh.uvs()
        val spine = tris(mesh, 1)
        for (t in spine) assertEquals("the spine faces left", -1f, t.packed[0].x, 1e-4f)
        for (i in mesh.indices(1).toSet()) {
            assertEquals(-w / 2, pos[i * 3], 1e-4f)
            val y = pos[i * 3 + 1]; val z = pos[i * 3 + 2]
            assertEquals("u: back 0, front 1", (z + d / 2) / d, uv[i * 2], 1e-4f)
            assertEquals("v: top 0, bottom 1", (h / 2 - y) / h, uv[i * 2 + 1], 1e-4f)
        }
        // Only the straight part of the left edge: the rounded corners stay shell.
        val ys = mesh.indices(1).map { pos[it * 3 + 1] }
        assertEquals(h / 2 - 3.6f, ys.max(), 1e-3f)
        assertEquals(-h / 2 + 3.6f, ys.min(), 1e-3f)
    }

    @Test
    fun `a front cap prints as the bitmap, a back cap mirrored so it reads from behind`() {
        val w = 40f; val h = 60f
        val outline = Outline.roundedRect(w, h, 0f)
        val front = MeshData().apply { cap(0, outline, w, h, 0f, front = true) }
        val back = MeshData().apply { cap(0, outline, w, h, 0f, front = false) }
        fun uvAt(m: MeshData, x: Float, y: Float): Pair<Float, Float> {
            val pos = m.positions(); val uv = m.uvs()
            val i = (0 until m.vertexCount).first { abs(pos[it * 3] - x) < 1e-4f && abs(pos[it * 3 + 1] - y) < 1e-4f }
            return uv[i * 2] to uv[i * 2 + 1]
        }
        assertEquals(0f to 0f, uvAt(front, -w / 2, h / 2)) // top left
        assertEquals(1f to 1f, uvAt(front, w / 2, -h / 2)) // bottom right
        // Seen from behind, the face's right edge (x = +w/2) is on the viewer's left: the print's left edge.
        assertEquals(0f to 0f, uvAt(back, w / 2, h / 2))
    }

    @Test
    fun `the packed tangent frame gives back its normal, reflected frames too`() {
        val q = FloatArray(4)
        val frames = listOf(
            Triple(V3(1f, 0f, 0f), V3(0f, 1f, 0f), V3(0f, 0f, 1f)),
            Triple(V3(-1f, 0f, 0f), V3(0f, 1f, 0f), V3(0f, 0f, -1f)),
            Triple(V3(0f, 0f, 1f), V3(0f, 1f, 0f), V3(-1f, 0f, 0f)),
            Triple(V3(0.6f, 0.8f, 0f), V3(0f, 0f, 1f), V3(0.8f, -0.6f, 0f)),
            Triple(V3(1f, 0f, 0f), V3(0f, -1f, 0f), V3(0f, 0f, 1f)), // a reflection
        )
        for ((t, b, n) in frames) {
            TangentFrame.pack(t, b, n, q)
            val back = TangentFrame.normalOf(q)
            assertEquals(1f, back.dot(n), 1e-4f)
            assertTrue("w is never 0 (16-bit storage)", abs(q[3]) > 0f)
            assertEquals("reflection flags the sign of w", n.cross(t).dot(b) < 0f, q[3] < 0f)
        }
    }
}
