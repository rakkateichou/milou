package com.santiifm.milou.store.stage3d.kit

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What the glossy faces reflect (d-kit.css `.d3-gl`: a soft band of warm light that slides across a sleeve, a clear
 * lid or a disc as it turns): a dark room with one warm soft box above and in front, where the key light is, a faint
 * fill from the viewer's side and a dark floor. Made here as a small cubemap (no environment files to ship), so the
 * highlight comes from the renderer's own reflections and follows every turn without a texture of its own.
 *
 * Pure: [radiance] and [faces] are tested; the stage set uploads [faces] and prefilters it into the reflections.
 * The room is symmetric left to right, so a cubemap mirrored either way shows the same.
 */
object RoomLight {
    /** The cubemap's side in pixels (a power of two: the prefilter needs one). */
    const val SIZE = 64

    /** Where the soft box is, world axes (y up, z toward the viewer): above the objects and in front of them. */
    private val BOX = norm(floatArrayOf(0f, 0.8f, 0.6f))

    private val WARM = floatArrayOf(1.0f, 0.86f, 0.70f)

    /** Linear RGB coming from direction [dx], [dy], [dz] (world axes, any length). */
    fun radiance(dx: Float, dy: Float, dz: Float): FloatArray {
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        val x = dx / l; val y = dy / l; val z = dz / l
        val box = 2.0f * max(0f, x * BOX[0] + y * BOX[1] + z * BOX[2]).pow(10)
        val fill = 0.12f * max(0f, z).pow(3)
        val room = 0.035f * (0.6f + 0.4f * y) // a little lighter toward the ceiling, darker toward the floor
        return FloatArray(3) { i -> room * (if (i == 0) 1f else if (i == 1) 0.95f else 0.9f) + (box + fill) * WARM[i] }
    }

    /**
     * The direction of pixel centre ([u], [v]) 0..1 (v down) of cubemap [face] (0..5: +x, -x, +y, -y, +z, -z), in the
     * OpenGL cubemap convention.
     */
    fun direction(face: Int, u: Float, v: Float): FloatArray {
        val s = 2 * u - 1; val t = 2 * v - 1
        return when (face) {
            0 -> floatArrayOf(1f, -t, -s)
            1 -> floatArrayOf(-1f, -t, s)
            2 -> floatArrayOf(s, 1f, t)
            3 -> floatArrayOf(s, -1f, -t)
            4 -> floatArrayOf(s, -t, 1f)
            5 -> floatArrayOf(-s, -t, -1f)
            else -> error("cubemap face $face")
        }
    }

    /** All six faces, [size] x [size] RGB floats each, one after the other in face order. */
    fun faces(size: Int = SIZE): FloatArray {
        val out = FloatArray(6 * size * size * 3)
        var i = 0
        for (f in 0 until 6) for (y in 0 until size) for (x in 0 until size) {
            val d = direction(f, (x + 0.5f) / size, (y + 0.5f) / size)
            val c = radiance(d[0], d[1], d[2])
            out[i++] = c[0]; out[i++] = c[1]; out[i++] = c[2]
        }
        return out
    }

    private fun norm(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }
}
