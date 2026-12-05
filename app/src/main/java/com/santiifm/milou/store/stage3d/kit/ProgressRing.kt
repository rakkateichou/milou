package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.MeshData
import com.santiifm.milou.store.stage3d.V3
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The progress ring on a medium's rim (d-kit.css `.d3-ring`: a conic gradient, amber from 12 o'clock clockwise to the
 * progress, faint white for the rest, in the outer [WIDTH] dp of a circle): one annulus mesh of [SEGMENTS] segments,
 * in order from 12 o'clock clockwise as seen from its front (+z). Drawn as two primitives over the same buffers, the
 * done part (indices 0 until the progress) and the rest, so a progress tick only moves where one ends and the other
 * begins: no new geometry, no texture.
 */
object ProgressRing {
    const val SEGMENTS = 96
    const val INDICES_PER_SEGMENT = 6

    /** d-kit.css: the mask leaves the outer 3.4 dp (soft over the last .5): 3.15 dp of solid ring. */
    const val WIDTH = 3.15f

    /** d-kit.css `.d3-ring` colours: the accent, and white at 18 %. */
    const val DONE_ARGB = 0xFFFFB547.toInt()
    const val REST_ALPHA = 0.18f

    /** The ring's annulus, outer radius [r], [width] wide, centred on the origin in the xy plane, facing +z. */
    fun mesh(r: Float, width: Float = WIDTH, seg: Int = SEGMENTS): MeshData = MeshData().apply {
        val ri = r - width
        for (i in 0 until seg) {
            val a0 = i * MeshData.TAU / seg
            val a1 = (i + 1) * MeshData.TAU / seg
            // From 12 o'clock clockwise, seen from the front: (sin a, cos a).
            val o0 = V3(r * sin(a0), r * cos(a0), 0f); val o1 = V3(r * sin(a1), r * cos(a1), 0f)
            val i0 = V3(ri * sin(a0), ri * cos(a0), 0f); val i1 = V3(ri * sin(a1), ri * cos(a1), 0f)
            quad(0, o0, o1, i1, i0)
        }
    }

    /** How many segments are done at [progress] 0..1 (queued: 0). */
    fun doneSegments(progress: Float, seg: Int = SEGMENTS): Int =
        (progress.coerceIn(0f, 1f) * seg).roundToInt().coerceIn(0, seg)

    /** The (first index, index count) of the done part and of the rest at [progress]. */
    fun ranges(progress: Float, seg: Int = SEGMENTS): Pair<IntArray, IntArray> {
        val k = doneSegments(progress, seg)
        return intArrayOf(0, k * INDICES_PER_SEGMENT) to intArrayOf(k * INDICES_PER_SEGMENT, (seg - k) * INDICES_PER_SEGMENT)
    }

    /**
     * The ring's outer radius around a medium [mediumDp] dp across, as d-kit builds it: a disc's ring is the disc
     * plus 8 dp across, the UMD's (round its label or its window) the circle plus 7 dp.
     */
    fun radiusFor(mediumDp: Float, extra: Float) = (mediumDp + extra) / 2
}
