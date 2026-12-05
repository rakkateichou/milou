package com.santiifm.milou.store.stage3d

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A 4x4 matrix in OpenGL's and Filament's layout (column-major: `m[column * 4 + row]`), with the post-multiplying
 * builders of `android.opengl.Matrix` (`translate` makes `M = M * T`, so the last call acts first on a point, as in a
 * CSS transform list). Plain Kotlin, so the kit's transforms, camera and picking maths run in JVM tests.
 */
class Mat4(val m: FloatArray = FloatArray(16).also { setIdentity(it) }) {

    fun identity(): Mat4 = apply { setIdentity(m) }

    fun set(o: Mat4): Mat4 = apply { o.m.copyInto(m) }

    fun translate(x: Float, y: Float, z: Float): Mat4 = apply {
        for (i in 0..3) m[12 + i] += m[i] * x + m[4 + i] * y + m[8 + i] * z
    }

    fun scale(x: Float, y: Float, z: Float): Mat4 = apply {
        for (i in 0..3) { m[i] *= x; m[4 + i] *= y; m[8 + i] *= z }
    }

    /** Right-handed rotation about +x by [deg] (counter-clockwise looking down the axis toward the origin). */
    fun rotateX(deg: Float): Mat4 = apply { mix(4, 8, deg) }

    fun rotateY(deg: Float): Mat4 = apply { mix(8, 0, deg) }

    fun rotateZ(deg: Float): Mat4 = apply { mix(0, 4, deg) }

    /** Columns a, b become (c a + s b, -s a + c b): the rotation in the a-b plane, applied on the right. */
    private fun mix(a: Int, b: Int, deg: Float) {
        if (deg == 0f) return
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        for (i in 0..3) {
            val ca = m[a + i]; val cb = m[b + i]
            m[a + i] = c * ca + s * cb
            m[b + i] = -s * ca + c * cb
        }
    }

    operator fun times(o: Mat4): Mat4 {
        val out = FloatArray(16)
        for (c in 0..3) for (r in 0..3) {
            var v = 0f
            for (k in 0..3) v += m[k * 4 + r] * o.m[c * 4 + k]
            out[c * 4 + r] = v
        }
        return Mat4(out)
    }

    /** This matrix applied to the point (x, y, z, 1): x, y, z and w (no division). */
    fun apply(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12],
        m[1] * x + m[5] * y + m[9] * z + m[13],
        m[2] * x + m[6] * y + m[10] * z + m[14],
        m[3] * x + m[7] * y + m[11] * z + m[15],
    )

    companion object {
        fun setIdentity(m: FloatArray) {
            m.fill(0f)
            m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
        }

        /** glFrustum, the projection Filament's `Camera.setProjection(PERSPECTIVE, l, r, b, t, n, f)` builds. */
        fun frustum(l: Double, r: Double, b: Double, t: Double, n: Double, f: Double): Mat4 {
            val m = FloatArray(16)
            m[0] = (2 * n / (r - l)).toFloat()
            m[5] = (2 * n / (t - b)).toFloat()
            m[8] = ((r + l) / (r - l)).toFloat()
            m[9] = ((t + b) / (t - b)).toFloat()
            m[10] = (-(f + n) / (f - n)).toFloat()
            m[11] = -1f
            m[14] = (-2 * f * n / (f - n)).toFloat()
            return Mat4(m)
        }

        /** The view matrix of a camera at [eye] looking at [center] (gluLookAt). */
        fun lookAt(eye: V3, center: V3, up: V3): Mat4 {
            val f = (center - eye).norm()
            val s = f.cross(up).norm()
            val u = s.cross(f)
            val m = FloatArray(16)
            m[0] = s.x; m[4] = s.y; m[8] = s.z
            m[1] = u.x; m[5] = u.y; m[9] = u.z
            m[2] = -f.x; m[6] = -f.y; m[10] = -f.z
            m[15] = 1f
            return Mat4(m).translate(-eye.x, -eye.y, -eye.z)
        }
    }
}

/** A point or direction in the kit's world: 1 unit = 1 dp at the stage plane, y up, z toward the viewer. */
data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = V3(x * s, y * s, z * s)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun norm(): V3 { val l = length(); return if (l == 0f) this else V3(x / l, y / l, z / l) }
    fun at(nz: Float) = V3(x, y, nz)
}

/** A point of a 2D outline, CSS-style: x right, y down, origin at the top left of the face. */
data class P2(val x: Float, val y: Float)
