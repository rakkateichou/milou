package com.santiifm.milou.store.stage3d.kit

import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.santiifm.milou.store.stage3d.KitFormat
import com.santiifm.milou.store.stage3d.KitObject3d
import com.santiifm.milou.store.stage3d.Mat4
import com.santiifm.milou.store.stage3d.MeshData
import com.santiifm.milou.store.stage3d.ObjLook
import com.santiifm.milou.store.stage3d.ObjState
import com.santiifm.milou.store.stage3d.PrintKey
import com.santiifm.milou.store.stage3d.PrintKind
import com.santiifm.milou.store.stage3d.RigPose
import com.santiifm.milou.store.stage3d.ScreenRenderer
import com.santiifm.milou.store.stage3d.Store3dCore
import com.santiifm.milou.store.stage3d.Tones
import com.santiifm.milou.store.stage3d.linearRgba

/**
 * A game as a loose cartridge (d-kit.js `Obj` with `buildCart`): its body from [CartridgeGeometry] dressed in the
 * prints of [CartridgePrints]. It opens by lifting toward the viewer and turning a little (d-kit.js `target()`, 640 ms:
 * there is nothing inside to show), and turns round to its back's sticker. [KitObject3d] has the motion, the contact
 * shadow and the prints it holds.
 *
 * Entities:
 * ```
 * root -> pose -> body: the front (the format's face print), the walls, the back (the format's back print), the end
 *                       label (the game's spine print) and the sticker on the back (the game's)
 *              -> label (split at the download fill), fill edge
 *              -> focus rings (the front's follows the outline; the end label's), end label veil
 *      -> contact shadow ([KitObject3d])
 * ```
 * The body is built whole from the start (the walls and back cost a few dozen triangles); what only an open or turned
 * cartridge shows is the back's prints, asked for by [ensureFull]. Main thread only.
 */
class CartridgeObject3d(
    screen: ScreenRenderer,
    gameId: String,
    title: String,
    format: KitFormat,
    px: Float,
    tones: Tones,
) : KitObject3d(screen, gameId, title, format, px, tones, 1f) {
    val geo = CartridgeGeometry(format, px)

    // ---- materials ----

    private val faceMi = mi(core.material(Store3dCore.Finish.PLASTIC, core.white, linearRgba(format.shell)))
    private val backMi = mi(core.material(Store3dCore.Finish.PLASTIC, core.white, linearRgba(format.shell)))
    private val wallMi = mi(core.material(Store3dCore.Finish.PLASTIC, null)) // vertex-coloured
    private val spineMi = mi(core.material(Store3dCore.Finish.MATTE_PRINT, core.white, linearRgba(tones.spine)))
    private val stickerMi = mi(core.material(Store3dCore.Finish.MATTE_PRINT, core.white, linearRgba(CartridgePrints.STICKER)))
    private val labelMi = mi(core.material(Store3dCore.Finish.MATTE_PRINT, core.white, linearRgba(tones.ph)))
    private val greyMi = mi(core.material(Store3dCore.Finish.MATTE_PRINT, core.white, linearRgba(0xFF2A2A2E.toInt())))
    private val edgeMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val veilMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null, VEIL))
    private val ringFMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val ringSMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))

    // ---- entities ----

    private val body = node(pose)
    private val labelAt = geo.labelOffset()
    private val label = node(pose, Mat4().translate(labelAt.x, labelAt.y, labelAt.z))
    private val labelEdge = node(pose, Mat4().translate(labelAt.x, labelAt.y, labelAt.z + EDGE_LIFT))
    private val ringF = node(pose, Mat4().translate(0f, 0f, d / 2 + 1f))
    private val ringS = if (geo.spineIndex >= 0) node(pose, Mat4().translate(-w / 2 - 1f, geo.spineRingY(), 0f).rotateY(-90f)) else 0
    private val veil = node(pose)

    private var labelTexture: Texture? = null
    private val frame = RigPose()
    private var look = ObjLook()
    private var fill: Float? = null

    init {
        show(body, upload(geo.body()), mapOf(
            CartridgeGeometry.G_FACE to faceMi, CartridgeGeometry.G_WALL to wallMi, CartridgeGeometry.G_BACK to backMi,
            CartridgeGeometry.G_SPINE to spineMi, CartridgeGeometry.G_STICKER to stickerMi))
        buildLabel(null)
        show(ringF, upload(geo.frontRing()), mapOf(0 to ringFMi), blended = true)
        setVisible(ringF, false)
        geo.spineRing()?.let { show(ringS, upload(it), mapOf(0 to ringSMi), blended = true); setVisible(ringS, false) }
        show(veil, upload(geo.veil()), mapOf(0 to veilMi), blended = true)
        setVisible(veil, false)
        register()
    }

    /** The label split at the download fill ([progress] null: no download, all colour), and its fill edge. */
    private fun buildLabel(progress: Float?) {
        rebuild(label, geo.label(progress), mapOf(CaseGeometry.G_GREY to greyMi, CaseGeometry.G_COLOUR to labelMi))
        rebuild(labelEdge, if (progress == null) MeshData() else geo.labelEdge(progress), mapOf(0 to edgeMi), blended = true)
    }

    /** d-kit.js tier 2 for a cartridge (`buildCartFull`): only its back's prints are missing. Once. */
    override fun ensureFull() {
        if (full || destroyed) return
        full = true
        onNeedFull?.invoke()
    }

    override fun set(look: ObjLook, nowNanos: Long, instant: Boolean) {
        this.look = look
        if (look.state == ObjState.OPEN || look.turn % 360f != 0f) ensureFull()
        rig.set(look, nowNanos, instant)
        // The label fills as a cover does (d-kit.js printHTML); queued: muted, no fill yet.
        val f = if (look.progress != null && !look.queued) look.progress.coerceIn(0f, 1f) else null
        if (f != fill) { fill = f; buildLabel(f) }
        val muted = look.queued && look.state != ObjState.FOCUS && look.state != ObjState.OPEN
        val k = if (labelTexture == null) 1f else if (muted) 0.8f else 1f
        val base = if (labelTexture == null) linearRgba(tones.ph) else Store3dCore.WHITE
        labelMi.setParameter("baseColorFactor", base[0] * k, base[1] * k, base[2] * k, 1f)
        // The end label's veil: the part still to download, from the top (queued: all of it, lighter).
        val span = geo.veilSpan()
        val dl = look.progress != null || look.queued
        val p = if (look.queued) 0f else (look.progress ?: 1f).coerceIn(0f, 1f)
        val vh = (span?.get(1) ?: 0f) * (1f - p)
        if (span != null && dl && vh > 0.01f) {
            tm.setTransform(tm.getInstance(veil),
                Mat4().translate(-w / 2 - CartridgeGeometry.LIFT - EDGE_LIFT, span[0], 0f).scale(1f, vh, 1f).m)
            veilMi.setParameter("baseColorFactor", VEIL[0], VEIL[1], VEIL[2], if (look.queued) VEIL_QUEUED else VEIL[3])
            setVisible(veil, true)
        } else setVisible(veil, false)
        screen.invalidate()
        screen.requestFrame()
    }

    override fun map(key: PrintKey, tex: Texture) {
        fun map(mi: MaterialInstance) = printOn(mi, tex)
        when (key.kind) {
            PrintKind.LABEL -> { labelTexture = tex; map(labelMi) }
            PrintKind.LABEL_GREY -> map(greyMi)
            PrintKind.SPINE -> map(spineMi)
            PrintKind.BACK -> map(stickerMi)
            PrintKind.CART_FACE -> map(faceMi)
            PrintKind.CART_BACK -> map(backMi)
            // A case's prints: never on a cartridge.
            else -> Unit
        }
    }

    override fun advance(frameTimeNanos: Long): Boolean {
        val moving = rig.sample(frameTimeNanos, frame)
        val p = frame
        placePose(p)
        placeShadow(p)
        ringFMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringFront)
        ringSMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringSpine)
        setVisible(ringF, p.ringFront > 0f)
        setVisible(ringS, p.ringSpine > 0f)
        return moving
    }

    private companion object {
        /** d-kit.css `.d3-veil`: rgba(6, 6, 8, .7); queued .32. */
        val VEIL = linearRgba(0xFF060608.toInt(), 0.7f)
        const val VEIL_QUEUED = 0.32f

        /** How far in front of the label its fill edge sits, and the veil in front of the end label. */
        const val EDGE_LIFT = 0.06f
    }
}
