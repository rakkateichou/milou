package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.Outline
import com.santiifm.milou.store.stage3d.P2

/**
 * A patch of grip ridges on a cartridge's face (d-kit.js `CARTS` ridges): [x], [y], [w], [h] in mm on the face as seen
 * from the front, the lines running up and down ([vertical], d-kit's 'v') or across ('h').
 */
data class Ridges(val x: Float, val y: Float, val w: Float, val h: Float, val vertical: Boolean)

/**
 * A loose cartridge's face and back (d-kit.js `SHAPES` and `CARTS`, millimetres, CSS-style from the top left of the
 * face seen from the front): the [label] (x, y, w, h: the box art cropped for the format, where the download fills),
 * grip [ridges], a moulded [step] across the face (mm from the top, or none), the back's ridges and the [sticker] on
 * the back (both given as seen from the front; the back's print mirrors them, as d-kit.js `mirror()` does), and the
 * outline ([outline], clockwise on screen; [seg] segments per rounded corner).
 *
 * GB, GBC and SMS are not in the mockup: their sizes and faces are a first drawing from the cartridges' published
 * sizes (Game Boy 57 x 65.5 x 7.5 mm per Wikipedia's "Game Boy Game Pak"; Master System 108 x 69 x 16 mm per
 * ConsoleMods' table), unverified against a real cartridge, for the owner to look at in the kit viewer.
 */
enum class CartKind(
    val label: FloatArray,
    val ridges: List<Ridges>,
    val step: Float?,
    val backRidges: List<Ridges>,
    val sticker: FloatArray,
) {
    SNES(floatArrayOf(19f, 7f, 97f, 60f), listOf(Ridges(5f, 12f, 9f, 56f, true), Ridges(121f, 12f, 9f, 56f, true)), 80f,
        listOf(Ridges(14f, 8f, 107f, 18f, false)), floatArrayOf(36f, 44f, 63f, 34f)),
    NES(floatArrayOf(9f, 8f, 102f, 77f), listOf(Ridges(7f, 96f, 106f, 31f, false)), 89f,
        listOf(Ridges(7f, 100f, 106f, 27f, false)), floatArrayOf(22f, 20f, 76f, 40f)),
    N64(floatArrayOf(14f, 6f, 88f, 56f), listOf(Ridges(3f, 14f, 7f, 34f, false), Ridges(106f, 14f, 7f, 34f, false)), 66f,
        listOf(Ridges(14f, 6f, 88f, 20f, false)), floatArrayOf(30f, 34f, 56f, 28f)),
    MD(floatArrayOf(15f, 11f, 80f, 102f), listOf(Ridges(3f, 16f, 8f, 56f, false), Ridges(99f, 16f, 8f, 56f, false)), 122f,
        listOf(Ridges(12f, 10f, 86f, 24f, false)), floatArrayOf(26f, 50f, 58f, 40f)),
    GBA(floatArrayOf(4.5f, 7f, 46f, 25f), listOf(Ridges(4f, 1.2f, 49f, 3.4f, true)), null,
        listOf(Ridges(4f, 1.2f, 49f, 3.4f, true)), floatArrayOf(12f, 12f, 33f, 15f)),

    /**
     * The Game Boy Game Pak: the label under a band of ridges at the top, a step above the bottom edge, and the notch
     * the power switch's lock slides into, in the top right corner (unverified size: 6 x 3 mm).
     */
    GB(floatArrayOf(4.5f, 15f, 48f, 42f), listOf(Ridges(5f, 4.5f, 47f, 6.5f, false)), 60f,
        listOf(Ridges(6f, 4.5f, 45f, 6f, false)), floatArrayOf(10f, 22f, 37f, 24f)),

    /** The Master System cartridge: wide, the label on its upper part, horizontal grip ridges along the bottom. */
    SMS(floatArrayOf(7f, 6f, 94f, 42f), listOf(Ridges(7f, 53f, 94f, 12f, false)), 50f,
        listOf(Ridges(10f, 6f, 88f, 14f, false)), floatArrayOf(26f, 26f, 56f, 26f));

    /** The outline (d-kit.js `SHAPES`), [seg] segments per rounded corner (7 at page and turntable sizes, else 3). */
    fun outline(seg: Int = 3): List<P2> = when (this) {
        SNES -> Outline.roundedRect(135f, 105f, 12f, 12f, 3f, 3f, seg)
        NES -> Outline.roundedRect(120f, 133f, 3f, 3f, 2.5f, 2.5f, maxOf(2, seg - 1))
        N64 -> pts(10f to 0f, 106f to 0f, 116f to 10f, 116f to 73f, 114f to 75f, 2f to 75f, 0f to 73f, 0f to 10f)
        MD -> Outline.roundedRect(110f, 135f, 14f, 14f, 3f, 3f, seg)
        GBA -> pts(0f to 2.5f, 2.5f to 0f, 54.5f to 0f, 57f to 2.5f, 57f to 30f, 53.5f to 30f, 53.5f to 35f, 2.5f to 35f, 0f to 32.5f)
        GB -> pts(0f to 1.5f, 1.5f to 0f, 51f to 0f, 51f to 3f, 57f to 3f, 57f to 64f, 55.5f to 65.5f, 1.5f to 65.5f, 0f to 64f)
        SMS -> Outline.roundedRect(108f, 69f, 3f, 3f, 2f, 2f, seg)
    }

    /**
     * The longest straight wall on the outline's left edge, running up (d-kit.js `buildCart`: the end label for
     * spine-out shelves): the index of its first point, or -1.
     */
    fun spineEdge(pts: List<P2>): Int {
        var best = -1
        var bestL = 0f
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            val l = a.y - b.y
            if (kotlin.math.abs(b.x - a.x) < 1e-4f && l > bestL) { best = i; bestL = l }
        }
        return best
    }

    private fun pts(vararg p: Pair<Float, Float>) = p.map { P2(it.first, it.second) }
}
