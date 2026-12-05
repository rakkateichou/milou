package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.MeshData
import com.santiifm.milou.store.stage3d.Outline
import com.santiifm.milou.store.stage3d.P2
import com.santiifm.milou.store.stage3d.ProgressFill
import com.santiifm.milou.store.stage3d.V3
import com.santiifm.milou.store.stage3d.linearRgba
import kotlin.math.max

/**
 * The geometry of a loose cartridge (d-kit.js `buildCart`, `buildCartShell`, `buildCartFull`) as [MeshData], tested on
 * the JVM; [CartridgeObject3d] uploads it.
 *
 * The body is the outline extruded [d] deep: the front face (the format's shared face print: shell, recess round the
 * label, ridges, step), the back face (the shared back print: shell and the back's ridges), the walls in the plastic's
 * two halves with the seam between them, the end label on the longest straight wall of the left edge (the game's spine
 * print, for spine-out shelves), and the sticker on the back (the game's: title and region). The label is its own
 * mesh, split at the download fill like a cover.
 *
 * dp throughout, [px] dp per mm; every face is centred on the cartridge's centre (y up, z toward the viewer).
 */
class CartridgeGeometry(val format: KitFormat, val px: Float) {
    val kind: CartKind = format.cart ?: error("${format.key} is not a cartridge")
    val w = format.w * px
    val h = format.h * px
    val d = max(2.5f, format.d * px)

    /** Finer corners at page and turntable sizes, where a 3-segment arc shows its facets (d-kit.js `buildCart`). */
    val seg = if (px > 1.5f) 7 else 3

    private val outlineMm = kind.outline(seg)

    /** The outline in dp, CSS-style from the face's top left, clockwise on screen. */
    val outline: List<P2> = KitShapes.scaled(outlineMm, px)

    /** The first point of the end label's wall in [outline] (its edge runs up the left side). */
    val spineIndex = kind.spineEdge(outlineMm)

    // ---- the body ----

    /** The body: front and back faces, walls, the end label, the sticker (groups [G_FACE] .. [G_STICKER]). */
    fun body(): MeshData = MeshData().apply {
        cap(G_FACE, outline, w, h, d / 2, front = true)
        cap(G_BACK, outline, w, h, -d / 2, front = false)
        // d-kit.css `.d3-cart .d3-e`: the back half 6 % darker than the shell, a dark seam (46..54 %), the front half 10 %.
        val seam = d * 0.04f
        val shell = format.shell
        walls(outline, w, h, -d / 2, -seam, G_WALL, color = linearRgba(GameObject3d.mixBlack(shell, 0.06f)))
        walls(outline, w, h, -seam, seam, G_WALL, color = linearRgba(GameObject3d.mixBlack(shell, 0.45f)))
        walls(outline, w, h, seam, d / 2, G_WALL, color = linearRgba(GameObject3d.mixBlack(shell, 0.10f)))
        endLabel(this)
        sticker(this)
    }

    /**
     * The end label's span on the face (CSS y of its top and bottom): d-kit.css `.d3-endlab .d3-sp { inset: 8% 0 }`
     * on the end label's wall. Empty when the outline has no straight left wall.
     */
    fun endLabelSpan(): FloatArray? {
        if (spineIndex < 0) return null
        val a = outline[spineIndex]; val b = outline[(spineIndex + 1) % outline.size]
        val l = a.y - b.y
        return floatArrayOf(b.y + l * END_INSET, a.y - l * END_INSET)
    }

    /** The end label's size: across the depth, along the wall (dp). */
    fun endLabelSize(): FloatArray? = endLabelSpan()?.let { floatArrayOf(d, it[1] - it[0]) }

    /**
     * The end label, just outside the left wall, facing -x: read from the side, its print runs from the back to the
     * front (u) and from the top of the cartridge down (v), as a case's spine.
     */
    private fun endLabel(m: MeshData) {
        val s = endLabelSpan() ?: return
        val x = -w / 2 - LIFT
        val top = h / 2 - s[0]; val bottom = h / 2 - s[1]
        m.quad(G_SPINE, V3(x, top, -d / 2), V3(x, top, d / 2), V3(x, bottom, d / 2), V3(x, bottom, -d / 2))
    }

    /**
     * The sticker on the back (d-kit.js `buildCartFull`: its rect given as seen from the front, printed mirrored on
     * the back), just behind it, facing -z: seen from behind its print reads left to right.
     */
    private fun sticker(m: MeshData) {
        val s = kind.sticker
        val x0 = s[0] * px - w / 2; val x1 = (s[0] + s[2]) * px - w / 2
        val top = h / 2 - s[1] * px; val bottom = h / 2 - (s[1] + s[3]) * px
        val z = -d / 2 - LIFT
        m.quad(G_STICKER, V3(x1, top, z), V3(x0, top, z), V3(x0, bottom, z), V3(x1, bottom, z))
    }

    // ---- the label ----

    /** The label's size in dp. */
    fun labelSize(): FloatArray = kind.label.let { floatArrayOf(it[2] * px, it[3] * px) }

    /** The label's centre from the face's centre, world axes, on the front face (the label lies [LIFT] in front). */
    fun labelOffset(): V3 {
        val l = kind.label
        return V3((l[0] + l[2] / 2) * px - w / 2, -((l[1] + l[3] / 2) * px - h / 2), d / 2 + LIFT)
    }

    /**
     * The label split at the download fill ([progress] null: no download, all colour; d-kit.js: the label is a
     * `printHTML`, so it greys and fills like a cover): grey above the line ([CaseGeometry.G_GREY]), colour below
     * ([CaseGeometry.G_COLOUR]), in the label's own frame.
     */
    fun label(progress: Float?): MeshData {
        val (lw, lh) = labelSize().let { it[0] to it[1] }
        val o = listOf(P2(0f, 0f), P2(lw, 0f), P2(lw, lh), P2(0f, lh))
        val (grey, colour) = if (progress == null) emptyList<P2>() to o else ProgressFill.split(o, lh, progress)
        return MeshData().apply {
            cap(CaseGeometry.G_GREY, grey, lw, lh, 0f, front = true)
            cap(CaseGeometry.G_COLOUR, colour, lw, lh, 0f, front = true)
        }
    }

    /** The label's fill edge at [progress], in the label's own frame. */
    fun labelEdge(progress: Float): MeshData {
        val (lw, lh) = labelSize().let { it[0] to it[1] }
        return CaseGeometry.fillEdge(0f, lw, lh, ProgressFill.lineY(lh, progress), lw, lh)
    }

    // ---- the focus rings and the veil ----

    /** The ring on the front (d-kit.js `halo` with the outline: the outline scaled out, so it follows a notch). */
    fun frontRing(): MeshData = CaseGeometry.ringMesh(w, h, CaseGeometry.haloGap(h)) { off -> Outline.scaledOut(outline, w, h, off) }

    /** The ring round the end label's wall when spine-out (d-kit.js: a square ring, its gap from the wall's length). */
    fun spineRing(): MeshData? {
        if (spineIndex < 0) return null
        val l = wallLength()
        return CaseGeometry.rectRing(d, l, 0f, CaseGeometry.haloGap(l))
    }

    /** Where the spine ring sits: the middle of the end label's wall (world y from the face's centre). */
    fun spineRingY(): Float {
        val a = outline[spineIndex]; val b = outline[(spineIndex + 1) % outline.size]
        return -((a.y + b.y) / 2 - h / 2)
    }

    private fun wallLength(): Float {
        val a = outline[spineIndex]; val b = outline[(spineIndex + 1) % outline.size]
        return a.y - b.y
    }

    /** d-kit.css `.d3-veil` on the end label: a unit-tall quad facing -x across the depth; the object scales it. */
    fun veil(): MeshData = MeshData().apply {
        quad(0, V3(0f, 0f, -d / 2), V3(0f, 0f, d / 2), V3(0f, -1f, d / 2), V3(0f, -1f, -d / 2))
    }

    /** The veil's top (world y from the centre) and the end label's length; null without an end label. */
    fun veilSpan(): FloatArray? = endLabelSpan()?.let { floatArrayOf(h / 2 - it[0], it[1] - it[0]) }

    companion object {
        /** How far the label, end label and sticker lie off their face (no depth fighting with it). */
        const val LIFT = 0.08f

        /** d-kit.css `.d3-endlab .d3-sp { inset: 8% 0 }`. */
        const val END_INSET = 0.08f

        // Body groups.
        const val G_FACE = 0
        const val G_WALL = 1
        const val G_BACK = 2
        const val G_SPINE = 3
        const val G_STICKER = 4
    }
}
