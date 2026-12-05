package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.MediumKind
import com.santiifm.milou.store.stage3d.MeshData
import com.santiifm.milou.store.stage3d.ObjectKind
import com.santiifm.milou.store.stage3d.Outline
import com.santiifm.milou.store.stage3d.P2
import com.santiifm.milou.store.stage3d.PrintLayout
import com.santiifm.milou.store.stage3d.ProgressFill
import com.santiifm.milou.store.stage3d.V3
import com.santiifm.milou.store.stage3d.linearRgba
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The geometry of a case and its medium (d-kit.js `buildCase`, `buildCaseShell`, `buildCaseFull`, `buildDisc`,
 * `buildUMD`, `buildCard`) as [MeshData]: plain Kotlin, so the faces' directions and the prints' placement are tested
 * on the JVM; [GameObject3d] uploads it and hangs it on its entities.
 *
 * dp throughout; [px] is dp per mm of the case, and the medium is built at [mpx] = [px] x [mz] (a page that shows a
 * small medium larger gets a sharp one; the rig scales it back). Every face is centred on its entity's origin.
 */
class CaseGeometry(val format: KitFormat, val px: Float, val mz: Float = 1f) {
    val jewel = format.kind == ObjectKind.JEWEL
    val w = format.w * px
    val h = format.h * px
    val d = max(2.5f, format.d * px)
    val radius = format.radius * px
    val seg = if (px > 1.5f) 7 else 3
    val mpx = px * mz

    /** The front, back and lid outline (a jewel case is square-cornered). */
    val outline: List<P2> = Outline.roundedRect(w, h, radius, seg = seg)

    /** The tray's inside: the outline [INSET] dp in. */
    val inner: List<P2> = Outline.insetRoundedRect(w, h, radius, INSET, seg)
    val floorZ = -d / 2 + 0.7f

    private val shell = format.shell

    // ---- the tray ----

    /**
     * The outside of the tray: the walls (the spine print on the left; a jewel case's second printed side on the
     * right), the back cover, and the rim round the opening. The plastic is vertex-coloured: a keep case's shell, a
     * jewel case's top and bottom lit from the front edge.
     */
    fun exterior(): MeshData = MeshData().apply {
        val plain = linearRgba(shell)
        val top0 = linearRgba(0xFF3B3D45.toInt()); val top1 = linearRgba(0xFF0F0F12.toInt())
        walls(outline, w, h, -d / 2, d / 2, G_SHELL, spineGroup = G_SPINE, sideGroup = if (jewel) G_SIDE else -1,
            colorOf = { _, _ -> if (jewel) top0 to top1 else plain to plain })
        cap(G_BACK, outline, w, h, -d / 2, front = false)
        band(G_SHELL, outline, inner, w, h, d / 2, if (jewel) top0 else plain)
    }

    /** The inside, seen only while open: the inner walls (in shadow) and the floor (its print: hub, seat or slots). */
    fun interior(): MeshData = MeshData().apply {
        walls(inner, w, h, floorZ, d / 2, G_WALL, inward = true, color = linearRgba(wallColor()))
        cap(G_FLOOR, inner, w, h, floorZ, front = true)
    }

    /** d-kit.css `.d3-wall`: the shell, 18 % darker (the white 3DS case's walls a mid grey). */
    fun wallColor(): Int = if (format.light) 0xFF8E9298.toInt() else GameObject3d.mixBlack(shell, 0.18f)

    // ---- the lid ----

    /** The inside of the lid (its print: the insert's reverse and the manual), facing away, [LID_INSIDE_Z]. */
    fun lidInside(): MeshData = MeshData().apply { cap(G_LID, outline, w, h, LID_INSIDE_Z, front = false) }

    /**
     * The lid's front under the print: a keep case's plastic behind its sleeve; a jewel case's clear lid (dark, with a
     * light edge), the ribbed hinge strip on the left (its own print) and the two tabs on the right edge.
     */
    fun lidFront(): MeshData = MeshData().apply {
        if (!jewel) {
            cap(G_PLATE, outline, w, h, PLATE_Z, front = true, color = linearRgba(shell))
            return@apply
        }
        val plate = linearRgba(JEWEL_PLATE)
        cap(G_PLATE, outline, w, h, PLATE_Z, front = true, color = plate)
        // d-kit.css: inset 0 0 0 1px rgba(255, 255, 255, .26): a light edge round the clear lid.
        val edge = Outline.insetRoundedRect(w, h, 0f, 0.7f, 1)
        band(G_PLATE, outline, edge, w, h, PLATE_Z + 0.04f, linearRgba(GameObject3d.mixWhite(JEWEL_PLATE, 0.26f)))
        val hw = HINGE_MM * px
        quad(G_HINGE, V3(-w / 2, h / 2, HINGE_Z), V3(-w / 2 + hw, h / 2, HINGE_Z), V3(-w / 2 + hw, -h / 2, HINGE_Z), V3(-w / 2, -h / 2, HINGE_Z))
        val tab = linearRgba(GameObject3d.mixWhite(JEWEL_PLATE, 0.2f))
        val tw = w * 0.022f
        for (top in floatArrayOf(4f * px, h - 13f * px)) {
            val y0 = h / 2 - top; val y1 = y0 - 9f * px
            quad(G_TAB, V3(w / 2 - tw, y0, HINGE_Z), V3(w / 2, y0, HINGE_Z), V3(w / 2, y1, HINGE_Z), V3(w / 2 - tw, y1, HINGE_Z), color = tab)
        }
    }

    /**
     * Where the cover print sits on the lid's face, CSS-style from its top left: x, y, w, h (d-kit.js `buildCase`: a
     * keep case's print inset by max(1, 1.6 px) under the sleeve; a jewel case's insert right of the hinge strip).
     */
    fun coverRect(): FloatArray =
        if (jewel) {
            val ix = 17f * px; val iy = 2.5f * px
            floatArrayOf(ix, iy, w - ix - 3f * px, h - 2 * iy)
        } else {
            val m = max(1f, 1.6f * px)
            floatArrayOf(m, m, w - 2 * m, h - 2 * m)
        }

    /** The cover print's outline in its own frame (d-kit.css `.d3-keep .d3-front .d3-pr`: 2 dp corners). */
    fun coverOutline(): List<P2> {
        val r = coverRect()
        return Outline.roundedRect(r[2], r[3], if (jewel) 0f else COVER_RADIUS, seg = seg)
    }

    /** The cover print's centre relative to the face's centre, world axes (y up). */
    fun coverOffset(): V3 {
        val r = coverRect()
        return V3(r[0] + r[2] / 2 - w / 2, -(r[1] + r[3] / 2 - h / 2), 0f)
    }

    /**
     * The cover split at the download fill ([progress] null: no download, all colour): the grey part above the line
     * in [G_GREY], the colour part below it in [G_COLOUR], in the print's own frame.
     */
    fun cover(progress: Float?): MeshData {
        val o = coverOutline()
        val r = coverRect()
        val (grey, colour) = if (progress == null) emptyList<P2>() to o else ProgressFill.split(o, r[3], progress)
        return MeshData().apply {
            cap(G_GREY, grey, r[2], r[3], 0f, front = true)
            cap(G_COLOUR, colour, r[2], r[3], 0f, front = true)
        }
    }

    /** The cover's fill edge at [progress], in the cover print's own frame. */
    fun coverEdge(progress: Float): MeshData {
        val r = coverRect()
        return fillEdge(0f, r[2], r[3], ProgressFill.lineY(r[3], progress), r[2], r[3])
    }

    /** The card label's fill edge at [progress], in the card's frame. */
    fun cardEdge(progress: Float): MeshData {
        val kind = format.card ?: CardKind.DS
        val l = kind.label
        return fillEdge(l[0] * mpx, (l[0] + l[2]) * mpx, (l[1] + l[3]) * mpx, cardFillY(progress), kind.w * mpx, kind.h * mpx)
    }

    // ---- the focus rings ----

    /**
     * The focus ring around a [fw] x [fh] face with corners [r] (d-kit.js `halo`, d-kit.css `.d3-halo`), its gap from
     * the case's height: see [rectRing].
     */
    fun focusRing(fw: Float, fh: Float, r: Float): MeshData = rectRing(fw, fh, r, haloGap(h))

    // ---- the spine's download veil ----

    /**
     * Where the spine print is on the spine face (d-kit.css: `.d3-keep .d3-spine .d3-sp { inset: 1px .5px }`, a jewel
     * case's insert `left/right 19 %, top/bottom 3.2 %`): inset from the back and front edges, and from the top and
     * bottom.
     */
    fun spinePrintInset(): FloatArray = if (jewel) floatArrayOf(d * 0.19f, h * 0.032f) else floatArrayOf(0.5f, 1f)

    /**
     * d-kit.css `.d3-veil`: the part of the spine still to download, darkened from the top. A unit-tall quad on the
     * spine face (facing -x), hanging from the print's top edge; the object scales it to the veil's height.
     */
    fun veil(): MeshData = MeshData().apply {
        val (iz, _) = spinePrintInset().let { it[0] to it[1] }
        val z0 = -d / 2 + iz; val z1 = d / 2 - iz
        quad(0, V3(0f, 0f, z0), V3(0f, 0f, z1), V3(0f, -1f, z1), V3(0f, -1f, z0))
    }

    /** The veil's top (world y, from the case's centre) and full height. */
    fun veilSpan(): FloatArray {
        val iy = spinePrintInset()[1]
        return floatArrayOf(h / 2 - iy, h - 2 * iy)
    }

    // ---- the medium ----

    /** A disc: label up (its print), data down (its sheen print), rim and hole (d-kit.js `buildDisc`). */
    fun disc(): MeshData = MeshData().apply {
        disc(format.discMm * mpx / 2, PrintLayout.HOLE_MM * mpx, discThickness(), 72, intArrayOf(G_LABEL, G_DATA, G_EDGE))
    }

    fun discThickness() = max(0.8f, 1.2f * mpx)

    /** The UMD's shell (d-kit.js `buildUMD`): its front print, the back round the window, the edge. */
    fun umd(): MeshData = MeshData().apply {
        val k = mpx
        val o = KitShapes.scaled(KitShapes.umd(), k)
        val uw = KitShapes.UMD_W * k; val uh = KitShapes.UMD_H * k
        val t = umdThickness()
        cap(G_LABEL, o, uw, uh, t / 2, front = true)
        val c = P2(KitShapes.UMD_CENTRE.x * k, KitShapes.UMD_CENTRE.y * k)
        val (outer, inner) = KitShapes.aroundCircle(o, c, KitShapes.UMD_WINDOW_R * k)
        // d-kit.css `.d3-umd`: linear-gradient(160deg, #9a9ea8, #5d606a 38%, #393b43 72%, #2a2c32), seen from behind.
        sheet(G_BACK, outer, inner, uw, uh, -t / 2, front = false) { p -> umdShade(1f - p.x / uw, p.y / uh) }
        walls(o, uw, uh, -t / 2, t / 2, G_EDGE, color = linearRgba(0xFF575A63.toInt()))
    }

    fun umdThickness() = max(1.8f, KitShapes.UMD_T * mpx)

    /** The UMD's window (d-kit.css `.d3-umd-b` mask, `.d3-umd-win`): smoked clear plastic with a light rim, blended. */
    fun umdWindow(): MeshData = MeshData().apply {
        val k = mpx
        val uw = KitShapes.UMD_W * k; val uh = KitShapes.UMD_H * k
        val c = P2(KitShapes.UMD_CENTRE.x * k, KitShapes.UMD_CENTRE.y * k)
        val r = KitShapes.UMD_WINDOW_R * k
        val z = -umdThickness() / 2
        val disc = circle(c, r, 48)
        val smoke = linearRgba(0xFF393B43.toInt(), 0.28f)
        cap(0, disc, uw, uh, z, front = false, color = smoke)
        sheet(0, disc, circle(c, r - 0.8f, 48), uw, uh, z - 0.02f, front = false) { linearRgba(0xFFFFFFFF.toInt(), 0.3f) }
    }

    /** Where the UMD's window and label are centred, from the medium's centre (world axes). */
    fun umdCentre(): V3 {
        val k = mpx
        return V3(0f, KitShapes.UMD_H * k / 2 - KitShapes.UMD_CENTRE.y * k, 0f)
    }

    /** The silver disc inside the UMD, its data side toward the back window. */
    fun umdDisc(): MeshData = MeshData().apply {
        disc(KitShapes.UMD_DISC * mpx / 2, KitShapes.UMD_HOLE * mpx, 0.4f, 60, intArrayOf(G_DATA, G_DATA, G_EDGE))
    }

    /** The UMD disc's depth: just inside the back (d-kit.js `translateZ(t / 2 - .7)` on the turned face). */
    fun umdDiscZ() = -(umdThickness() / 2 - 0.7f)

    /** A game card's body (d-kit.js `buildCard`): the back (its contacts print) and the edge; the face is [cardFace]. */
    fun card(): MeshData = MeshData().apply {
        val kind = format.card ?: CardKind.DS
        val k = mpx
        val o = KitShapes.scaled(KitShapes.card(kind), k)
        val cw = kind.w * k; val ch = kind.h * k
        val t = cardThickness()
        cap(G_BACK, o, cw, ch, -t / 2, front = false)
        walls(o, cw, ch, -t / 2, t / 2, G_EDGE, color = linearRgba(0xFF26272C.toInt()))
    }

    fun cardThickness(): Float {
        val kind = format.card ?: CardKind.DS
        return max(if (kind == CardKind.VITA) 1f else 1.6f, kind.t * mpx)
    }

    /**
     * The card's face split at its label's download fill (d-kit.js: the label is a `printHTML`, so it greys and fills
     * like a cover): the face above the line from the grey print, below it from the colour one.
     */
    fun cardFace(progress: Float?): MeshData {
        val kind = format.card ?: CardKind.DS
        val k = mpx
        val o = KitShapes.scaled(KitShapes.card(kind), k)
        val cw = kind.w * k; val ch = kind.h * k
        val (grey, colour) = if (progress == null) emptyList<P2>() to o
        else ProgressFill.splitAt(o, cardFillY(progress))
        return MeshData().apply {
            cap(G_GREY, grey, cw, ch, cardThickness() / 2, front = true)
            cap(G_COLOUR, colour, cw, ch, cardThickness() / 2, front = true)
        }
    }

    /** The card's fill line (CSS y on the card's face) at [progress]: within its label. */
    fun cardFillY(progress: Float): Float {
        val l = (format.card ?: CardKind.DS).label
        return ProgressFill.lineY(l[1] * mpx, l[3] * mpx, progress)
    }

    /** The medium's size across in dp as built (d-kit.js `medSize()` x mz). */
    fun mediumDp(): Float = format.mediumMm * mpx

    /**
     * The progress rings' outer radii and where they are (d-kit.js: a disc's ring on both faces, the disc plus 8 dp;
     * the UMD's round its label on the front and its window on the back, plus 7 dp; a card has none). Null: none.
     */
    fun rings(): Rings? = when (format.medium) {
        MediumKind.DISC -> {
            val r = ProgressRing.radiusFor(format.discMm * mpx, 8f)
            Rings(r, r, V3(0f, 0f, RING_Z), V3(0f, 0f, -RING_Z))
        }
        MediumKind.UMD -> {
            val c = umdCentre()
            val t = umdThickness()
            Rings(ProgressRing.radiusFor(2 * KitShapes.UMD_LABEL_R * mpx, 7f), ProgressRing.radiusFor(2 * KitShapes.UMD_WINDOW_R * mpx, 7f),
                V3(c.x, c.y, t / 2 + 0.8f), V3(c.x, c.y, -(t / 2 + 0.8f)))
        }
        else -> null
    }

    /** The front ring (radius [front], at [frontAt]) and the back one, turned to face the back. */
    data class Rings(val front: Float, val back: Float, val frontAt: V3, val backAt: V3)

    /** The lifted medium's shadow on the floor (d-kit.css `.d3-msh`): a quad 1.15 x the medium, facing up off the floor. */
    fun mediumShadow(): MeshData = MeshData().apply {
        val s = format.mediumMm * px * 1.15f / 2
        val z = floorZ + 0.08f
        quad(0, V3(-s, s, z), V3(s, s, z), V3(s, -s, z), V3(-s, -s, z))
    }

    private fun circle(c: P2, r: Float, n: Int): List<P2> =
        (0 until n).map { i -> val a = 2 * PI * i / n; P2((c.x + r * cos(a)).toFloat(), (c.y + r * sin(a)).toFloat()) }

    companion object {
        /** How far in the tray's inside is from its outside (d-kit.js `ins`). */
        const val INSET = 0.9f
        const val COVER_RADIUS = 2f
        const val HINGE_MM = 15f
        const val JEWEL_PLATE = 0xFF0A0A0C.toInt()
        const val LID_INSIDE_Z = 0.15f
        const val PLATE_Z = 0.35f
        const val HINGE_Z = 0.45f
        const val COVER_Z = 0.5f
        const val RING_Z = 1.6f

        /** d-kit.css `--accent`, the fill edge's colour; its line and glow in dp. */
        const val EDGE_ARGB = 0xFFFFB547.toInt()
        const val EDGE_LINE = 2f
        const val EDGE_GLOW = 5f

        /**
         * d-kit.css `.d3-fl-edge`: the fill's edge, a 2 dp accent line just under the fill line [lineY] with a soft glow
         * under it (the glow above is cut off with the grey part), across [left]..[right] of a face [faceW] x [faceH] (CSS
         * y from its top, the face centred on the origin), never below the print's [bottom]: at progress 0 the line is at
         * the bottom and nothing shows.
         */
        fun fillEdge(left: Float, right: Float, bottom: Float, lineY: Float, faceW: Float, faceH: Float): MeshData = MeshData().apply {
            val accent = linearRgba(EDGE_ARGB)
            val glow = linearRgba(EDGE_ARGB, 0.55f)
            val clear = linearRgba(EDGE_ARGB, 0f)
            fun y(css: Float) = faceH / 2 - css
            val x0 = left - faceW / 2; val x1 = right - faceW / 2
            val lineEnd = minOf(lineY + EDGE_LINE, bottom)
            if (lineEnd - lineY < 0.05f) return@apply
            quad(0, V3(x0, y(lineY), 0f), V3(x1, y(lineY), 0f), V3(x1, y(lineEnd), 0f), V3(x0, y(lineEnd), 0f), color = accent)
            val glowEnd = minOf(lineEnd + EDGE_GLOW, bottom)
            if (glowEnd - lineEnd < 0.05f) return@apply
            // The glow fades over EDGE_GLOW dp; cut short by the print's bottom, it stops at the colour it has there.
            val k = (glowEnd - lineEnd) / EDGE_GLOW
            val end = FloatArray(4) { i -> glow[i] + (clear[i] - glow[i]) * k }
            quad(0, V3(x0, y(lineEnd), 0f), V3(x1, y(lineEnd), 0f), V3(x1, y(glowEnd), 0f), V3(x0, y(glowEnd), 0f), color = glow, bottom = end)
        }

        /**
         * A focus ring around a [fw] x [fh] face with corners [r], [gap] dp out (d-kit.js `halo` with no outline: a
         * rounded rectangle). Facing +z, centred on the origin.
         */
        fun rectRing(fw: Float, fh: Float, r: Float, gap: Float): MeshData = ringMesh(fw, fh, gap) { off ->
            Outline.roundedRect(fw + 2 * off, fh + 2 * off, ringRadius(r, off, gap), seg = 5).map { P2(it.x - off, it.y - off) }
        }

        /**
         * d-kit.css `.d3-halo`: a 2.2 dp white line [gap] dp outside a [fw] x [fh] face's outline, with dark keylines on
         * both sides (so it shows on white plastic) and a soft glow fading outward. [ring] gives the outline [off] dp out,
         * in the face's frame (CSS-style, from its top left). Facing +z, centred on the origin.
         */
        fun ringMesh(fw: Float, fh: Float, gap: Float, ring: (Float) -> List<P2>): MeshData {
            val key = floatArrayOf(0f, 0f, 0f, 0.5f)
            val white = floatArrayOf(1f, 1f, 1f, 1f)
            val glow = floatArrayOf(1f, 1f, 1f, 0.3f)
            val clear = floatArrayOf(1f, 1f, 1f, 0f)
            return MeshData().apply {
                band(0, ring(gap), ring(gap - 1.2f), fw, fh, 0f, key, key)
                band(0, ring(gap + HALO_LINE), ring(gap), fw, fh, 0f, white, white)
                band(0, ring(gap + HALO_LINE + 1.4f), ring(gap + HALO_LINE), fw, fh, 0f, key, key)
                band(0, ring(gap + HALO_LINE + 7f), ring(gap + HALO_LINE + 1.4f), fw, fh, -0.01f, clear, glow)
            }
        }

        /** d-kit.js `halo`: the white line's width, and its gap from a face [faceH] tall. */
        const val HALO_LINE = 2.2f
        fun haloGap(faceH: Float) = (faceH * 0.022f).coerceIn(2.5f, 4.5f)

        /**
         * The focus ring's corner radius [off] dp outside the outline (d-kit.js `halo`: `border-radius` is the case's
         * corners plus gap plus line on a keep case, gap + 1 on a square jewel case, both at the line's outer edge).
         */
        fun ringRadius(r: Float, off: Float, gap: Float): Float =
            if (r > 0f) r + off else max(0.5f, off - (gap + HALO_LINE) + gap + 1f)

        // Exterior groups.
        const val G_SHELL = 0
        const val G_SPINE = 1
        const val G_SIDE = 2
        const val G_BACK = 3

        // Interior groups.
        const val G_WALL = 0
        const val G_FLOOR = 1

        // Lid groups.
        const val G_LID = 0
        const val G_PLATE = 1
        const val G_HINGE = 2
        const val G_TAB = 3

        // Print split groups (cover, card face).
        const val G_GREY = 0
        const val G_COLOUR = 1

        // Medium groups.
        const val G_LABEL = 0
        const val G_DATA = 1
        const val G_EDGE = 2
        // G_BACK (3) for the UMD's back and the card's back.

        /** d-kit.css `.d3-umd`'s gradient at (u, v) of the face: 160 degrees, light top left to dark bottom right. */
        fun umdShade(u: Float, v: Float): FloatArray {
            // The gradient line of a 160-degree CSS gradient over a near-square face: mostly downward, a little right.
            val a = Math.toRadians(160.0)
            val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
            val len = kotlin.math.abs(dx) + kotlin.math.abs(dy)
            val t = (((u - 0.5f) * dx + (v - 0.5f) * dy) / len + 0.5f).coerceIn(0f, 1f)
            val stops = floatArrayOf(0f, 0.38f, 0.72f, 1f)
            val cols = intArrayOf(0xFF9A9EA8.toInt(), 0xFF5D606A.toInt(), 0xFF393B43.toInt(), 0xFF2A2C32.toInt())
            var i = 0
            while (i < stops.size - 2 && t > stops[i + 1]) i++
            val k = ((t - stops[i]) / (stops[i + 1] - stops[i])).coerceIn(0f, 1f)
            val c0 = linearRgba(cols[i]); val c1 = linearRgba(cols[i + 1])
            return FloatArray(4) { j -> if (j == 3) 1f else c0[j] + (c1[j] - c0[j]) * k }
        }
    }
}
