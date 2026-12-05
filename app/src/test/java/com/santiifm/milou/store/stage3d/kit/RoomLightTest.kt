package com.santiifm.milou.store.stage3d.kit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the glossy faces reflect: a dark room with the warm soft box above and in front (where d-kit's key light is),
 * symmetric left to right, laid out on the cubemap's faces in the OpenGL order.
 */
class RoomLightTest {
    private fun lum(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    @Test
    fun `the soft box is above and in front, the floor dark`() {
        val box = lum(RoomLight.radiance(0f, 0.8f, 0.6f))
        val up = lum(RoomLight.radiance(0f, 1f, 0f))
        val front = lum(RoomLight.radiance(0f, 0f, 1f))
        val back = lum(RoomLight.radiance(0f, 0f, -1f))
        val floor = lum(RoomLight.radiance(0f, -1f, 0f))
        assertTrue(box > up && box > front)
        assertTrue(up > back && front > back)
        assertTrue(floor < 0.05f)
        assertTrue("the box is bright enough to read as a highlight", box > 1.5f)
        // Warm: more red than blue.
        val c = RoomLight.radiance(0f, 0.8f, 0.6f)
        assertTrue(c[0] > c[2])
    }

    @Test
    fun `left and right are the same, so a mirrored cubemap shows the same room`() {
        for (d in listOf(floatArrayOf(0.3f, 0.5f, 0.6f), floatArrayOf(0.9f, -0.2f, 0.1f), floatArrayOf(0.2f, 0.9f, -0.3f))) {
            assertArrayEquals(RoomLight.radiance(d[0], d[1], d[2]), RoomLight.radiance(-d[0], d[1], d[2]), 1e-6f)
        }
    }

    @Test
    fun `each face looks along its axis, v down`() {
        val axes = listOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 0f, -1f))
        for (f in 0 until 6) assertArrayEquals(axes[f], RoomLight.direction(f, 0.5f, 0.5f), 0f)
        // On the side faces the top row (v 0) looks up.
        for (f in listOf(0, 1, 4, 5)) assertEquals(1f, RoomLight.direction(f, 0.5f, 0f)[1], 0f)
        // +z's right edge looks to +x; +y's bottom edge (v 1) toward the viewer (+z).
        assertEquals(1f, RoomLight.direction(4, 1f, 0.5f)[0], 0f)
        assertEquals(1f, RoomLight.direction(2, 0.5f, 1f)[2], 0f)
    }

    @Test
    fun `the faces hold the room, face by face`() {
        val n = 8
        val all = RoomLight.faces(n)
        assertEquals(6 * n * n * 3, all.size)
        fun mean(face: Int, rows: IntRange): Float {
            var s = 0f; var k = 0
            for (y in rows) for (x in 0 until n) {
                val i = ((face * n + y) * n + x) * 3
                s += lum(floatArrayOf(all[i], all[i + 1], all[i + 2])); k++
            }
            return s / k
        }
        // The front face (+z) is brighter at its top than at its bottom; the ceiling (+y) than the floor (-y).
        assertTrue(mean(4, 0 until n / 2) > mean(4, n / 2 until n))
        assertTrue(mean(2, 0 until n) > mean(3, 0 until n))
        // Every value is a finite, non-negative radiance.
        assertTrue(all.all { it >= 0f && it.isFinite() })
        // The power of two the prefilter needs.
        val s = RoomLight.SIZE
        assertTrue(s > 0 && s and (s - 1) == 0)
    }
}
