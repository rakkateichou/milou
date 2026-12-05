package com.santiifm.milou.store.stage3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural meshes for the physical objects: flat-shaded solids built from quads and convex caps (boxes, extruded
 * outlines, discs). Every face carries its own normal (as a packed tangent frame), UVs and a linear RGBA vertex
 * colour; faces are grouped into primitives, one material each (front print, spine print, shell plastic...).
 *
 * Units: dp of the CSS mockup (1 world unit = 1 dp at the stage plane), y up, z toward the viewer. Front faces wind
 * counter-clockwise (Filament's default). UVs: (0, 0) is the top left of a print, as in the bitmap.
 *
 * Plain Kotlin: nothing here touches Filament, so the builders run in JVM tests; [GpuMesh] uploads the result.
 */
class MeshData {
    private val pos = FloatList()
    private val tan = FloatList()
    private val uv = FloatList()
    private val col = FloatList()
    private val idx = Array(MAX_GROUPS) { IntList() }
    private val q = FloatArray(4)
    private val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    private val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

    var vertexCount = 0
        private set

    fun positions(): FloatArray = pos.toArray()
    fun tangents(): FloatArray = tan.toArray()
    fun uvs(): FloatArray = uv.toArray()
    fun colors(): FloatArray = col.toArray()
    fun indices(group: Int): IntArray = idx[group].toArray()
    fun isEmpty(group: Int) = idx[group].size == 0
    fun boundsMin() = lo.copyOf()
    fun boundsMax() = hi.copyOf()

    private fun vertex(p: V3, u: Float, v: Float, c: FloatArray) {
        pos.add(p.x); pos.add(p.y); pos.add(p.z)
        tan.add(q[0]); tan.add(q[1]); tan.add(q[2]); tan.add(q[3])
        uv.add(u); uv.add(v)
        col.add(c[0]); col.add(c[1]); col.add(c[2]); col.add(c[3])
        lo[0] = min(lo[0], p.x); lo[1] = min(lo[1], p.y); lo[2] = min(lo[2], p.z)
        hi[0] = max(hi[0], p.x); hi[1] = max(hi[1], p.y); hi[2] = max(hi[2], p.z)
        vertexCount++
    }

    /**
     * A flat quad. Corners in the order top left, top right, bottom right, bottom left as seen from the face's front;
     * the print's u runs from [a] to [b], its v from [a] to [d]. The colour shades from [color] on the top edge to
     * [bottom] on the bottom edge.
     */
    fun quad(
        group: Int, a: V3, b: V3, c: V3, d: V3,
        u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f,
        color: FloatArray = WHITE, bottom: FloatArray = color,
    ) = quad4(group, a, b, c, d, u0, v0, u1, v1, color, bottom)

    private fun quad4(
        group: Int, a: V3, b: V3, c: V3, d: V3,
        u0: Float, v0: Float, u1: Float, v1: Float,
        top: FloatArray, bottom: FloatArray,
    ) {
        val t = (b - a).norm()
        val down = (d - a).norm()
        val n = t.cross(down) * -1f // corners clockwise on screen when facing them: the normal points at the viewer
        TangentFrame.pack(t, n.cross(t), n, q)
        val base = vertexCount
        vertex(a, u0, v0, top); vertex(b, u1, v0, top); vertex(c, u1, v1, bottom); vertex(d, u0, v1, bottom)
        // The corners come clockwise on screen; Filament's front faces are counter-clockwise.
        idx[group].add(base, base + 2, base + 1)
        idx[group].add(base, base + 3, base + 2)
    }

    /** Overwrites the UVs of the last [count] vertices. */
    private fun setUvs(count: Int, f: (Int) -> Pair<Float, Float>) {
        for (k in 0 until count) {
            val i = vertexCount - count + k
            val (u, v) = f(i)
            uv[i * 2] = u; uv[i * 2 + 1] = v
        }
    }

    /** A box centred on the origin; [groups] picks the primitive of each face: +z, -z, -x, +x, +y, -y. */
    fun box(w: Float, h: Float, d: Float, groups: IntArray = IntArray(6), color: FloatArray = WHITE) {
        val x = w / 2; val y = h / 2; val z = d / 2
        quad(groups[0], V3(-x, y, z), V3(x, y, z), V3(x, -y, z), V3(-x, -y, z), color = color)     // front
        quad(groups[1], V3(x, y, -z), V3(-x, y, -z), V3(-x, -y, -z), V3(x, -y, -z), color = color) // back
        quad(groups[2], V3(-x, y, -z), V3(-x, y, z), V3(-x, -y, z), V3(-x, -y, -z), color = color) // left
        quad(groups[3], V3(x, y, z), V3(x, y, -z), V3(x, -y, -z), V3(x, -y, z), color = color)     // right
        quad(groups[4], V3(-x, y, -z), V3(x, y, -z), V3(x, y, z), V3(-x, y, z), color = color)     // top
        quad(groups[5], V3(-x, -y, z), V3(x, -y, z), V3(x, -y, -z), V3(-x, -y, -z), color = color) // bottom
    }

    /**
     * A disc (annulus) of radius [r] with a centre hole [hole], thickness [t], [seg] segments, centred on the origin
     * in the xy plane. [groups]: label side (+z, planar UVs so a square print maps onto the circle), data side (-z),
     * rim and hole wall.
     */
    fun disc(r: Float, hole: Float, t: Float, seg: Int = 72, groups: IntArray = intArrayOf(0, 1, 2)) {
        val z = t / 2
        fun uvOf(p: V3) = (0.5f + p.x / (2 * r)) to (0.5f - p.y / (2 * r))
        for (i in 0 until seg) {
            val a0 = i * TAU / seg; val a1 = (i + 1) * TAU / seg
            val o0 = V3(r * cos(a0), r * sin(a0), 0f); val o1 = V3(r * cos(a1), r * sin(a1), 0f)
            val i0 = V3(hole * cos(a0), hole * sin(a0), 0f); val i1 = V3(hole * cos(a1), hole * sin(a1), 0f)
            val lab = listOf(o1.at(z), o0.at(z), i0.at(z), i1.at(z))
            quad(groups[0], lab[0], lab[1], lab[2], lab[3])
            setUvs(4) { k -> uvOf(lab[k - (vertexCount - 4)]) }
            val dat = listOf(o0.at(-z), o1.at(-z), i1.at(-z), i0.at(-z))
            quad(groups[1], dat[0], dat[1], dat[2], dat[3])
            setUvs(4) { k -> uvOf(dat[k - (vertexCount - 4)]) }
            quad(groups[2], o0.at(z), o1.at(z), o1.at(-z), o0.at(-z), 0f, 0f, 0f, 0f) // rim, facing out
            quad(groups[2], i1.at(z), i0.at(z), i0.at(-z), i1.at(-z), 0f, 0f, 0f, 0f) // hole wall, facing the axis
        }
    }

    /**
     * The side walls of an [outline] (dp, clockwise on screen, in a [w] x [h] face centred on the origin) between
     * [zBack] and [zFront]. [inward]: the walls face into the outline (the inside of a tray). A straight wall on the
     * outline's left edge goes to [spineGroup] when that is not -1, with the spine print's UVs: u from the back to the
     * front, v from the top to the bottom of the face; one on the right edge to [sideGroup] (a jewel case's second
     * printed side), its print reading from the front to the back. [colorOf] shades a wall from its front edge to its
     * back edge (vertex colours), by the outline edge it stands on.
     */
    fun walls(
        outline: List<P2>, w: Float, h: Float, zBack: Float, zFront: Float, group: Int,
        inward: Boolean = false, spineGroup: Int = -1, color: FloatArray = WHITE,
        sideGroup: Int = -1, colorOf: ((P2, P2) -> Pair<FloatArray, FloatArray>)? = null,
    ) {
        val minX = outline.minOf { it.x }
        val maxX = outline.maxOf { it.x }
        for (i in outline.indices) {
            val a = outline[i]; val b = outline[(i + 1) % outline.size]
            val pa = world(a, w, h); val pb = world(b, w, h)
            val spine = spineGroup >= 0 && !inward && a.x - minX < 1e-3f && b.x - minX < 1e-3f && b.y < a.y
            val side = sideGroup >= 0 && !inward && maxX - a.x < 1e-3f && maxX - b.x < 1e-3f && b.y > a.y
            val g = if (spine) spineGroup else if (side) sideGroup else group
            // The colour may shade from the front edge to the back one (colorOf: front, back); a print is never tinted.
            val (cf, cb) = if (spine || side) WHITE to WHITE else colorOf?.invoke(a, b) ?: (color to color)
            if (inward) quad(g, pa.at(zFront), pb.at(zFront), pb.at(zBack), pa.at(zBack), 0f, 0f, 0f, 0f, cf, cb)
            else quad(g, pb.at(zFront), pa.at(zFront), pa.at(zBack), pb.at(zBack), 0f, 0f, 0f, 0f, cf, cb)
            if (spine || side) {
                val ys = floatArrayOf(b.y, a.y, a.y, b.y)
                val zs = floatArrayOf(zFront, zFront, zBack, zBack)
                // The spine (left) reads from the back to the front, the right side from the front to the back: each
                // as seen from its own side, top to bottom.
                setUvs(4) { k ->
                    val j = k - (vertexCount - 4)
                    val u = (zs[j] - zBack) / (zFront - zBack)
                    (if (spine) u else 1f - u) to ys[j] / h
                }
            }
        }
    }

    /**
     * A flat sheet at depth [z] between two outlines matched point for point ([inner] inside [outer], both clockwise
     * on screen, in a [w] x [h] face centred on the origin): a face with a hole, such as the UMD's back around its
     * window. Facing the viewer ([front]) or away; planar UVs over the face (mirrored when facing away, as [cap]);
     * the colour of each point from [shade] (outline coordinates).
     */
    fun sheet(
        group: Int, outer: List<P2>, inner: List<P2>, w: Float, h: Float, z: Float, front: Boolean,
        shade: (P2) -> FloatArray = { WHITE },
    ) {
        require(outer.size == inner.size) { "sheet outlines differ: ${outer.size} vs ${inner.size}" }
        val n = if (front) V3(0f, 0f, 1f) else V3(0f, 0f, -1f)
        val t = if (front) V3(1f, 0f, 0f) else V3(-1f, 0f, 0f)
        TangentFrame.pack(t, n.cross(t), n, q)
        fun put(p: P2) {
            val u = p.x / w
            vertex(world(p, w, h).at(z), if (front) u else 1f - u, p.y / h, shade(p))
        }
        for (i in outer.indices) {
            val j = (i + 1) % outer.size
            if (abs(outer[i].x - outer[j].x) + abs(outer[i].y - outer[j].y) < 1e-5f &&
                abs(inner[i].x - inner[j].x) + abs(inner[i].y - inner[j].y) < 1e-5f) continue
            val base = vertexCount
            put(outer[i]); put(outer[j]); put(inner[j]); put(inner[i])
            // The quad runs clockwise on screen: reversed for a face toward the viewer (as [band]).
            if (front) { idx[group].add(base, base + 2, base + 1); idx[group].add(base, base + 3, base + 2) }
            else { idx[group].add(base, base + 1, base + 2); idx[group].add(base, base + 2, base + 3) }
        }
    }

    /**
     * A flat cap of an [outline] (convex or not: [Outline.triangulate]) at depth [z], facing the viewer ([front]) or
     * away. Planar UVs over the [w] x [h] face ([front]: as printed; back: mirrored, so a print reads right when the
     * object is turned round).
     */
    fun cap(group: Int, outline: List<P2>, w: Float, h: Float, z: Float, front: Boolean, color: FloatArray = WHITE) {
        if (outline.size < 3) return
        val n = if (front) V3(0f, 0f, 1f) else V3(0f, 0f, -1f)
        val t = if (front) V3(1f, 0f, 0f) else V3(-1f, 0f, 0f)
        TangentFrame.pack(t, n.cross(t), n, q)
        val base = vertexCount
        for (p in outline) {
            val u = p.x / w
            vertex(world(p, w, h).at(z), if (front) u else 1f - u, p.y / h, color)
        }
        // The triangles run clockwise on screen, as the outline: reversed for a front face, as-is for one facing away.
        val tri = Outline.triangulate(outline)
        for (i in tri.indices step 3) {
            val a = base + tri[i]; val b = base + tri[i + 1]; val c = base + tri[i + 2]
            if (front) idx[group].add(a, c, b) else idx[group].add(a, b, c)
        }
    }

    /**
     * A flat band between two outlines with the same number of points ([inner] inside [outer], point for point) at
     * depth [z], facing the viewer: a rim, a frame, the focus ring. Colours shade from [outerColor] to [innerColor].
     */
    fun band(
        group: Int, outer: List<P2>, inner: List<P2>, w: Float, h: Float, z: Float,
        outerColor: FloatArray = WHITE, innerColor: FloatArray = outerColor,
    ) {
        require(outer.size == inner.size) { "band outlines differ: ${outer.size} vs ${inner.size}" }
        for (i in outer.indices) {
            val j = (i + 1) % outer.size
            val a = world(outer[i], w, h).at(z); val b = world(outer[j], w, h).at(z)
            val c = world(inner[j], w, h).at(z); val d = world(inner[i], w, h).at(z)
            if ((b - a).length() < 1e-4f) continue
            // Not quad(): the colour runs across the band (outer edge to inner edge), not along it.
            val t = (b - a).norm()
            val n = V3(0f, 0f, 1f)
            TangentFrame.pack(t, n.cross(t), n, q)
            val base = vertexCount
            vertex(a, 0f, 0f, outerColor); vertex(b, 1f, 0f, outerColor); vertex(c, 1f, 1f, innerColor); vertex(d, 0f, 1f, innerColor)
            idx[group].add(base, base + 2, base + 1)
            idx[group].add(base, base + 3, base + 2)
        }
    }

    /** A CSS-style outline point of a [w] x [h] face, in the face's centred world frame (y up). */
    private fun world(p: P2, w: Float, h: Float) = V3(p.x - w / 2, h / 2 - p.y, 0f)

    companion object {
        const val MAX_GROUPS = 8
        const val TAU = (Math.PI * 2).toFloat()
        val WHITE = floatArrayOf(1f, 1f, 1f, 1f)
    }
}

/**
 * Filament's `packTangentFrame` (math/mat3.h) in Kotlin: the TBN frame as a unit quaternion, w kept positive and
 * never 0 (16-bit storage bias), negated when the frame is a reflection. `MathUtils.packTangentFrame` does the same
 * through JNI; this one also runs in JVM tests.
 */
object TangentFrame {
    fun pack(t: V3, b: V3, n: V3, out: FloatArray, off: Int = 0) {
        val bb = n.cross(t) // orthonormal frame: (t, n x t, n)
        val m00 = t.x; val m10 = t.y; val m20 = t.z
        val m01 = bb.x; val m11 = bb.y; val m21 = bb.z
        val m02 = n.x; val m12 = n.y; val m22 = n.z
        var x: Float; var y: Float; var z: Float; var w: Float
        val trace = m00 + m11 + m22
        if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            w = 0.25f * s; x = (m21 - m12) / s; y = (m02 - m20) / s; z = (m10 - m01) / s
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            w = (m21 - m12) / s; x = 0.25f * s; y = (m01 + m10) / s; z = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            w = (m02 - m20) / s; x = (m01 + m10) / s; y = 0.25f * s; z = (m12 + m21) / s
        } else {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            w = (m10 - m01) / s; x = (m02 + m20) / s; y = (m12 + m21) / s; z = 0.25f * s
        }
        val l = sqrt(x * x + y * y + z * z + w * w)
        x /= l; y /= l; z /= l; w /= l
        if (w < 0f) { x = -x; y = -y; z = -z; w = -w }
        val bias = 1f / 32767f
        if (w < bias) { val f = sqrt(1f - bias * bias); w = bias; x *= f; y *= f; z *= f }
        if (n.cross(t).dot(b) < 0f) { x = -x; y = -y; z = -z; w = -w }
        out[off] = x; out[off + 1] = y; out[off + 2] = z; out[off + 3] = w
    }

    /** The normal a packed frame encodes (the quaternion applied to +z), as the shaders decode it. */
    fun normalOf(q: FloatArray, off: Int = 0): V3 {
        val x = q[off]; val y = q[off + 1]; val z = q[off + 2]; val w = q[off + 3]
        return V3(2f * (x * z + w * y), 2f * (y * z - w * x), 1f - 2f * (x * x + y * y))
    }
}

/** A growable FloatArray (no boxing). */
internal class FloatList {
    private var a = FloatArray(64)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == a.size) a = a.copyOf(size * 2)
        a[size++] = v
    }

    operator fun get(i: Int) = a[i]
    operator fun set(i: Int, v: Float) { a[i] = v }
    fun toArray(): FloatArray = a.copyOf(size)
}

/** A growable IntArray (no boxing). */
internal class IntList {
    private var a = IntArray(64)
    var size = 0
        private set

    fun add(vararg v: Int) {
        for (x in v) {
            if (size == a.size) a = a.copyOf(size * 2)
            a[size++] = x
        }
    }

    fun toArray(): IntArray = a.copyOf(size)
}
