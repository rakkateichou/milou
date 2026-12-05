package com.santiifm.milou.store.stage3d

import com.google.android.filament.EntityManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Texture
import com.santiifm.milou.store.stage3d.kit.CaseGeometry
import com.santiifm.milou.store.stage3d.kit.ProgressRing

/**
 * One game as its physical object on a screen (d-kit.js `Obj`): a keep or jewel case with its medium (a disc, the
 * UMD, a game card), built from [CaseGeometry] and dressed in the prints of [ObjectPrints].
 *
 * Entities (meshes per object; prints shared through [Store3dCore.prints]):
 * ```
 * root (where it stands) -> pose (d-kit.js target(): tx..rz) -> tray: outer walls with the spine print (a jewel case
 *                                                                    also the right side), the back, the rim
 *                                                             -> spine veil (the part of the spine still to download)
 *                                                             -> lid (hinged on the spine edge) -> plate (a keep case's
 *                                                                    plastic, a jewel case's clear lid, hinge, tabs),
 *                                                                    cover (split by the download fill), fill edge,
 *                                                                    focus ring; inside of the lid*
 *                                                             -> spine ring (spine-focus)
 *                                                             -> inside*: inner walls, floor; the medium's shadow*
 *                                                             -> medium* -> spin -> disc, or the UMD (shell, window,
 *                                                                    its disc spinning behind the window), or the card
 *                                                                    (body, face split by the fill, fill edge); the
 *                                                                    progress rings (do not spin)
 *                        -> contact shadow (stays on the shelf, spreads and fades as the pose lifts)
 * ```
 * (*) built the first time the object opens or turns round (d-kit.js tier 2, [ensureFull]); drawn only while d-kit
 * would draw them ([RigPose.interior], [RigPose.mediumShown]).
 *
 * CSS to world: y flips, so translateY, rotateX and rotateZ change sign; rotateY keeps it.
 *
 * [set] changes the look (the [CaseRig] picks the motion); [advance] writes the frame's transforms; [attach] shows a
 * print once it is on the GPU (until then the slot shows a plain colour). Main thread only.
 */
class GameObject3d(
    private val screen: ScreenRenderer,
    val gameId: String,
    val title: String,
    val format: KitFormat,
    /** dp per mm. */
    val px: Float,
    val tones: Tones,
    /** The medium is built this many times larger (a page that zooms it gets sharp prints); the rig scales it back. */
    val mz: Float = 1f,
) : Animated {
    private val core = screen.core
    private val engine = core.engine
    private val em = EntityManager.get()
    private val tm = engine.transformManager
    private val rm = engine.renderableManager
    private val scene = screen.scene

    val rig = CaseRig(format, px, mz)
    val geo = CaseGeometry(format, px, mz)
    val w = rig.w
    val h = rig.h
    val d = rig.d
    private val jewel = format.kind == ObjectKind.JEWEL

    /**
     * Called once, when the object first needs more than its front (it opens, or turns round): the caller loads the
     * full set of prints ([ObjectPrints.keys] with full = true).
     */
    var onNeedFull: (() -> Unit)? = null

    /** Whether the inside, the back's print, the lid's inside and the medium are built (d-kit.js tier 2). */
    var full = false
        private set

    private val entities = ArrayList<Int>()
    private val materials = ArrayList<MaterialInstance>()
    private val meshes = ArrayList<GpuMesh>()
    private fun mi(m: MaterialInstance) = m.also { materials += it }
    private fun upload(m: MeshData) = GpuMesh.upload(engine, m).also { meshes += it }

    private fun node(parent: Int?, at: Mat4 = Mat4()): Int {
        val e = em.create()
        entities += e
        if (parent == null) tm.create(e) else tm.create(e, tm.getInstance(parent), at.m)
        return e
    }

    /** Makes [e] show [mesh] with [mats] and puts it in the scene. */
    private fun show(e: Int, mesh: GpuMesh, mats: Map<Int, MaterialInstance>, blended: Boolean = false, shadows: Boolean = !blended) {
        mesh.renderable(engine, e, mats, blended, shadows)
        scene.addEntity(e)
    }

    // ---- materials (all made up front: cheap uniform blocks; a print only sets its map) ----

    private val white = Store3dCore.WHITE
    private val shellMi = mi(core.material(Store3dCore.Finish.PLASTIC, null)) // vertex-coloured
    private val backMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(tones.back)))
    private val spineMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(tones.spine)))
    private val plateMi = mi(core.material(if (jewel) Store3dCore.Finish.GLOSSY_SLEEVE else Store3dCore.Finish.PLASTIC, null))
    private val hingeMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(0xFF2C2D34.toInt())))
    private val coverMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(format.shell)))
    private val greyMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(0xFF2A2A2E.toInt())))
    private val edgeMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val veilMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null, VEIL))
    private val shadowMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, core.contactShadow, floatArrayOf(0f, 0f, 0f, 0.9f)))
    private val ringFMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val ringSMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val lidMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(tones.back)))
    private val wallMi = mi(core.material(Store3dCore.Finish.PLASTIC, null)) // vertex-coloured
    private val floorMi = mi(core.material(Store3dCore.Finish.PLASTIC, core.white, linearRgba(GameObject3d.mixWhite(format.shell, 0.07f))))
    private val mshMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, core.white, floatArrayOf(0f, 0f, 0f, 0f)))
    // The medium: its label (a disc's, the UMD's face, a card's face) and its grey copy (a card's), the data side,
    // the edges, a card's back, the UMD's window; the progress rings.
    private val labelMi = mi(core.material(
        if (format.medium == MediumKind.UMD) Store3dCore.Finish.GLOSSY_SLEEVE else Store3dCore.Finish.MATTE_PRINT,
        core.white, linearRgba(if (format.medium == MediumKind.CARD) (format.card ?: CardKind.DS).top else 0xFFC9CED6.toInt())))
    private val labelGreyMi = mi(core.material(Store3dCore.Finish.MATTE_PRINT, core.white, linearRgba(0xFF2A2A2E.toInt())))
    private val dataMi = mi(core.material(Store3dCore.Finish.DISC_DATA, core.white, linearRgba(dataArgb())))
    private val dataEdgeMi = mi(core.material(Store3dCore.Finish.DISC_DATA, null, linearRgba(dataArgb())))
    private val mediumEdgeMi = mi(core.material(Store3dCore.Finish.PLASTIC, null)) // vertex-coloured
    private val mediumBackMi = mi(core.material(
        if (format.medium == MediumKind.CARD) Store3dCore.Finish.MATTE_PRINT else Store3dCore.Finish.PLASTIC,
        if (format.medium == MediumKind.CARD) core.white else null,
        if (format.medium == MediumKind.CARD) linearRgba(0xFF3A3B42.toInt()) else white))
    private val glassMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val ringDoneMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null, linearRgba(ProgressRing.DONE_ARGB)))
    private val ringRestMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null, floatArrayOf(1f, 1f, 1f, ProgressRing.REST_ALPHA)))

    private fun dataArgb() = if (format.medium == MediumKind.UMD) DiscData.SILVER.argb else format.data.argb

    // ---- entities ----

    val root = node(null)
    private val pose = node(root)
    private val tray = node(pose)
    private val lid = node(pose, Mat4().translate(-w / 2, 0f, d / 2))
    private val plate = node(lid, Mat4().translate(w / 2, 0f, 0f))
    private val coverAt = geo.coverOffset()
    private val cover = node(lid, Mat4().translate(w / 2 + coverAt.x, coverAt.y, CaseGeometry.COVER_Z))
    private val coverEdge = node(lid, Mat4().translate(w / 2 + coverAt.x, coverAt.y, CaseGeometry.COVER_Z + EDGE_LIFT))
    private val ringF = node(lid, Mat4().translate(w / 2, 0f, 1.4f))
    private val ringS = node(pose, Mat4().translate(-w / 2 - 1f, 0f, 0f).rotateY(-90f))
    private val veil = node(pose)
    private val shadow = node(root)

    // Built by ensureFull().
    private var interior = 0
    private var lidIn = 0
    private var msh = 0
    private var medium = 0
    private var spin = 0
    private var cardFace = 0
    private var cardEdge = 0
    private val interiorParts = ArrayList<Int>()
    private val mediumParts = ArrayList<Int>()
    private val rings = ArrayList<Ring>()

    private var coverMesh: GpuMesh? = null
    private var coverEdgeMesh: GpuMesh? = null
    private var cardFaceMesh: GpuMesh? = null
    private var cardEdgeMesh: GpuMesh? = null
    private var coverTexture: Texture? = null
    private var mshTexture = false

    private val held = ArrayList<PrintKey>()
    private val frame = RigPose()
    private val m = Mat4()
    private var look = ObjLook()
    private var fill: Float? = null
    private var shadowDepth = 0f

    // What is drawn now (layer masks), so a frame only touches what changed.
    private val visible = HashMap<Int, Boolean>()
    private var interiorOn = false
    private var mediumOn = false
    private var mshOn = false

    /** Set by [destroy]: prints that arrive later are not shown (and not held). */
    var destroyed = false
        private set

    init {
        show(tray, upload(geo.exterior()), mapOf(
            CaseGeometry.G_SHELL to shellMi, CaseGeometry.G_SPINE to spineMi, CaseGeometry.G_SIDE to spineMi, CaseGeometry.G_BACK to backMi))
        show(plate, upload(geo.lidFront()), mapOf(
            CaseGeometry.G_PLATE to plateMi, CaseGeometry.G_HINGE to hingeMi, CaseGeometry.G_TAB to plateMi))
        buildCover(null)

        // Focus rings: on the front (on the lid, 1.4 dp in front of it) and around the spine (spine-focus).
        show(ringF, upload(geo.focusRing(w, h, geo.radius)), mapOf(0 to ringFMi), blended = true)
        show(ringS, upload(geo.focusRing(d, h, geo.radius)), mapOf(0 to ringSMi), blended = true)
        setVisible(ringF, false)
        setVisible(ringS, false)

        // The spine's download veil (scaled to the part still to download by set()).
        show(veil, upload(geo.veil()), mapOf(0 to veilMi), blended = true)
        setVisible(veil, false)

        // The contact shadow, lying on the shelf under the object.
        val sw = w * 1.34f
        val sd = d + maxOf(18f, minOf(w, h) * 0.5f)
        shadowDepth = sd
        show(shadow, upload(MeshData().apply {
            quad(0, V3(-sw / 2, sd / 2, 0f), V3(sw / 2, sd / 2, 0f), V3(sw / 2, -sd / 2, 0f), V3(-sw / 2, -sd / 2, 0f))
        }), mapOf(0 to shadowMi), blended = true)
        screen.add(this)
    }

    /** The cover split at the download fill line ([progress] null: no download, all colour), and its fill edge. */
    private fun buildCover(progress: Float?) {
        coverMesh = rebuild(cover, coverMesh, geo.cover(progress), mapOf(CaseGeometry.G_GREY to greyMi, CaseGeometry.G_COLOUR to coverMi))
        coverEdgeMesh = rebuild(coverEdge, coverEdgeMesh, if (progress == null) MeshData() else geo.coverEdge(progress),
            mapOf(0 to edgeMi), blended = true)
    }

    /** The card's face split at its label's fill line, and the label's fill edge (once the card is built). */
    private fun buildCardFace(progress: Float?) {
        if (cardFace == 0) return
        cardFaceMesh = rebuild(cardFace, cardFaceMesh, geo.cardFace(progress),
            mapOf(CaseGeometry.G_GREY to labelGreyMi, CaseGeometry.G_COLOUR to labelMi), shadows = false)
        cardEdgeMesh = rebuild(cardEdge, cardEdgeMesh, if (progress == null) MeshData() else geo.cardEdge(progress),
            mapOf(0 to edgeMi), blended = true)
        // A rebuilt renderable comes back drawn: it follows the medium's visibility.
        visible.remove(cardFace); visible.remove(cardEdge)
        setVisible(cardFace, mediumOn)
        setVisible(cardEdge, mediumOn)
    }

    /** Replaces [e]'s renderable with [mesh] (none when it is empty); returns the new GPU mesh. */
    private fun rebuild(e: Int, old: GpuMesh?, mesh: MeshData, mats: Map<Int, MaterialInstance>, blended: Boolean = false, shadows: Boolean = !blended): GpuMesh? {
        scene.removeEntity(e)
        if (rm.hasComponent(e)) rm.destroy(e)
        old?.destroy(engine)
        visible.remove(e)
        if (mesh.vertexCount == 0) return null
        val gm = GpuMesh.upload(engine, mesh)
        show(e, gm, mats, blended, shadows)
        return gm
    }

    /**
     * Builds what only an open or turned object shows (d-kit.js `buildCaseFull`): the inside of the tray and of the
     * lid, the medium's shadow on the floor, and the medium with its progress rings. Once; asks for the full prints.
     */
    fun ensureFull() {
        if (full || destroyed) return
        full = true
        if (format.kind != ObjectKind.CART) {
            interior = node(pose)
            show(interior, upload(geo.interior()), mapOf(CaseGeometry.G_WALL to wallMi, CaseGeometry.G_FLOOR to floorMi))
            interiorParts += interior
            lidIn = node(lid, Mat4().translate(w / 2, 0f, 0f))
            show(lidIn, upload(geo.lidInside()), mapOf(CaseGeometry.G_LID to lidMi))
            interiorParts += lidIn
            if (format.medium != MediumKind.NONE) {
                msh = node(pose)
                show(msh, upload(geo.mediumShadow()), mapOf(0 to mshMi), blended = true)
                setVisible(msh, false)
            }
            buildMedium()
        }
        interiorParts.forEach { setVisible(it, false) }
        mediumParts.forEach { setVisible(it, false) }
        interiorOn = false; mediumOn = false; mshOn = false
        applyRings()
        screen.invalidate()
        screen.requestFrame()
        onNeedFull?.invoke()
    }

    private fun buildMedium() {
        if (format.medium == MediumKind.NONE) return
        medium = node(pose)
        // The medium casts no shadow of its own: the floor gets the mockup's soft one (msh), placed from its height.
        when (format.medium) {
            MediumKind.DISC -> {
                spin = node(medium)
                val disc = node(spin)
                show(disc, upload(geo.disc()), mapOf(CaseGeometry.G_LABEL to labelMi, CaseGeometry.G_DATA to dataMi, CaseGeometry.G_EDGE to dataEdgeMi), shadows = false)
                mediumParts += disc
            }
            MediumKind.UMD -> {
                val body = node(medium)
                show(body, upload(geo.umd()), mapOf(CaseGeometry.G_LABEL to labelMi, CaseGeometry.G_BACK to mediumBackMi, CaseGeometry.G_EDGE to mediumEdgeMi), shadows = false)
                val c = geo.umdCentre()
                val grp = node(medium, Mat4().translate(c.x, c.y, 0f))
                spin = node(grp)
                val disc = node(spin, Mat4().translate(0f, 0f, geo.umdDiscZ()))
                show(disc, upload(geo.umdDisc()), mapOf(CaseGeometry.G_DATA to dataMi, CaseGeometry.G_EDGE to dataEdgeMi), shadows = false)
                // The window last: blended, over the disc.
                val glass = node(medium)
                show(glass, upload(geo.umdWindow()), mapOf(0 to glassMi), blended = true)
                mediumParts += body; mediumParts += disc; mediumParts += glass
            }
            MediumKind.CARD -> {
                val body = node(medium)
                show(body, upload(geo.card()), mapOf(CaseGeometry.G_BACK to mediumBackMi, CaseGeometry.G_EDGE to mediumEdgeMi), shadows = false)
                cardFace = node(medium)
                cardEdge = node(medium, Mat4().translate(0f, 0f, geo.cardThickness() / 2 + EDGE_LIFT))
                mediumParts += body
                buildCardFace(fill)
            }
            MediumKind.NONE -> Unit
        }
        geo.rings()?.let { r ->
            rings += Ring(r.front, r.frontAt, back = false)
            rings += Ring(r.back, r.backAt, back = true)
        }
    }

    /**
     * A progress ring (d-kit.css `.d3-ring`): one annulus mesh drawn as two renderables, the done part in the accent
     * and the rest faint, each over its own index range of the same buffers (see [ProgressRing]).
     */
    private inner class Ring(r: Float, at: V3, back: Boolean) {
        val mesh = upload(ProgressRing.mesh(r))
        private val place = Mat4().translate(at.x, at.y, at.z).also { if (back) it.rotateY(180f) }
        val done = node(medium, Mat4().set(place))
        val rest = node(medium, Mat4().set(place))

        init {
            show(done, mesh, mapOf(0 to ringDoneMi), blended = true)
            show(rest, mesh, mapOf(0 to ringRestMi), blended = true)
        }

        /** Sets the split at [progress]; [on]: drawn at all (downloading or queued, the medium out). */
        fun update(progress: Float, on: Boolean) {
            val (a, b) = ProgressRing.ranges(progress)
            range(done, a, on)
            range(rest, b, on)
        }

        private fun range(e: Int, r: IntArray, on: Boolean) {
            if (r[1] > 0) rm.setGeometryAt(rm.getInstance(e), 0, RenderableManager.PrimitiveType.TRIANGLES, mesh.vb, mesh.ib, r[0], r[1])
            setVisible(e, on && r[1] > 0)
        }
    }

    /** The rings' split and whether they show: downloading or queued (queued: an empty ring), with the medium drawn. */
    private fun applyRings() {
        val dl = look.progress != null || look.queued
        val p = if (look.queued) 0f else (look.progress ?: 0f)
        rings.forEach { it.update(p, dl && mediumOn) }
    }

    /** Where the object stands: its bottom left at stage ([x], [line]) dp (CSS, y down), [z] dp toward the viewer. */
    fun placeAt(x: Float, line: Float, z: Float) {
        // A hair above the plank, so no face of the object crosses the plank's top (dir-d.js `top = -h - 1`).
        tm.setTransform(tm.getInstance(root), Mat4().translate(x + w / 2, -(line - 1f - h / 2), z).m)
        screen.invalidate()
    }

    /** d-kit.js `set()`: the object takes [look] now ([instant]: no motion). */
    fun set(look: ObjLook, nowNanos: Long = System.nanoTime(), instant: Boolean = false) {
        this.look = look
        // d-kit.js tierNow(): open or turned objects need everything.
        if (look.state == ObjState.OPEN || look.turn % 360f != 0f) ensureFull()
        rig.set(look, nowNanos, instant)
        // The fill steps with the progress (d-kit.css: no glide inside a 3D object). Queued: muted, no fill yet.
        val f = if (look.progress != null && !look.queued) look.progress.coerceIn(0f, 1f) else null
        if (f != fill) { fill = f; buildCover(f); buildCardFace(f) }
        val muted = look.queued && look.state != ObjState.FOCUS && look.state != ObjState.OPEN
        val k = if (coverTexture == null) 1f else if (muted) 0.8f else 1f
        val base = if (coverTexture == null) linearRgba(format.shell) else Store3dCore.WHITE
        coverMi.setParameter("baseColorFactor", base[0] * k, base[1] * k, base[2] * k, 1f)
        // The spine's veil: the part still to download, from the top (queued: the whole spine, lighter).
        val dl = look.progress != null || look.queued
        val p = if (look.queued) 0f else (look.progress ?: 1f).coerceIn(0f, 1f)
        val span = geo.veilSpan()
        val vh = span[1] * (1f - p)
        if (dl && vh > 0.01f) {
            tm.setTransform(tm.getInstance(veil), Mat4().translate(-w / 2 - VEIL_LIFT, span[0], 0f).scale(1f, vh, 1f).m)
            veilMi.setParameter("baseColorFactor", VEIL[0], VEIL[1], VEIL[2], if (look.queued) VEIL_QUEUED else VEIL[3])
            setVisible(veil, true)
        } else setVisible(veil, false)
        applyRings()
        screen.invalidate()
        screen.requestFrame()
    }

    /**
     * Shows a print that is in [Store3dCore.prints] under [key] (one more reference to it, released by [destroy]).
     * Shared prints (a tray's floor, a disc's data side...) are attached the same way.
     */
    fun attach(key: PrintKey) {
        if (destroyed || key in held) return
        val tex = core.prints.peek(key) ?: return
        core.prints.acquire(key) { error("not reached") }
        held += key
        fun map(mi: MaterialInstance) {
            mi.setParameter("baseColorMap", tex, core.printSampler)
            mi.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
        }
        when (key.kind) {
            PrintKind.COVER -> { coverTexture = tex; map(coverMi) }
            PrintKind.COVER_GREY -> map(greyMi)
            PrintKind.SPINE -> map(spineMi)
            PrintKind.BACK -> map(backMi)
            PrintKind.HINGE -> map(hingeMi)
            PrintKind.LID -> map(lidMi)
            PrintKind.FLOOR -> map(floorMi)
            PrintKind.LABEL -> map(labelMi)
            PrintKind.LABEL_GREY -> map(labelGreyMi)
            PrintKind.DATA -> map(dataMi)
            PrintKind.MEDIUM_BACK -> map(mediumBackMi)
            PrintKind.SHADOW -> {
                // Black, its alpha the print's times the opacity the motion gives it.
                mshMi.setParameter("baseColorMap", tex, core.printSampler)
                mshTexture = true
            }
        }
        screen.invalidate()
    }

    override fun advance(frameTimeNanos: Long): Boolean {
        val moving = rig.sample(frameTimeNanos, frame)
        val p = frame
        tm.setTransform(tm.getInstance(pose),
            m.identity().translate(p.tx, -p.ty, p.tz).rotateX(-p.rx).rotateY(p.ry).rotateZ(-p.rz).m)
        tm.setTransform(tm.getInstance(lid), m.identity().translate(-w / 2, 0f, d / 2).rotateY(p.lid).m)
        if (full) {
            if (medium != 0) {
                tm.setTransform(tm.getInstance(medium),
                    m.identity().translate(p.mx, -p.my, p.mz).rotateY(p.mry).rotateX(-p.mrx).scale(p.msc, p.msc, p.msc).m)
            }
            if (spin != 0) tm.setTransform(tm.getInstance(spin), m.identity().rotateZ(-p.spin).m)
            if (p.interior != interiorOn) {
                interiorOn = p.interior
                interiorParts.forEach { setVisible(it, interiorOn) }
            }
            if (p.mediumShown != mediumOn) {
                mediumOn = p.mediumShown
                mediumParts.forEach { setVisible(it, mediumOn) }
                if (cardFace != 0) { setVisible(cardFace, mediumOn); setVisible(cardEdge, mediumOn) }
                applyRings()
            }
            if (msh != 0) {
                // The lifted medium's shadow on the floor: away from the light, softer and fainter the higher it is.
                tm.setTransform(tm.getInstance(msh), m.identity().translate(p.mshX, -p.mshY, 0f).scale(p.mshScale, p.mshScale, 1f).m)
                mshMi.setParameter("baseColorFactor", 0f, 0f, 0f, p.mshOpacity)
                val on = mshTexture && p.interior && p.mshOpacity > 0.001f
                if (on != mshOn) { mshOn = on; setVisible(msh, on) }
            }
        }
        // The shadow stays on the shelf, under the object, toward the viewer as it lifts; it turns with the pose.
        tm.setTransform(tm.getInstance(shadow),
            m.identity().translate(0f, -(h / 2 - 0.6f), p.tz + shadowDepth * 0.16f).rotateY(p.ry).rotateX(-90f)
                .scale(p.shadowScale, p.shadowScale, 1f).m)
        shadowMi.setParameter("baseColorFactor", 0f, 0f, 0f, p.shadowOpacity)
        ringFMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringFront)
        ringSMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringSpine)
        setVisible(ringF, p.ringFront > 0f)
        setVisible(ringS, p.ringSpine > 0f)
        return moving
    }

    private fun setVisible(e: Int, on: Boolean) {
        if (e == 0 || !rm.hasComponent(e) || visible[e] == on) return
        visible[e] = on
        rm.setLayerMask(rm.getInstance(e), 0xFF, if (on) 0xFF else 0)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        screen.remove(this)
        for (e in entities) {
            scene.removeEntity(e)
            if (rm.hasComponent(e)) rm.destroy(e)
            if (tm.hasComponent(e)) tm.destroy(e)
            em.destroy(e)
        }
        entities.clear()
        materials.forEach { engine.destroyMaterialInstance(it) }
        materials.clear()
        meshes.forEach { it.destroy(engine) }
        meshes.clear()
        listOfNotNull(coverMesh, coverEdgeMesh, cardFaceMesh, cardEdgeMesh).forEach { it.destroy(engine) }
        coverMesh = null; coverEdgeMesh = null; cardFaceMesh = null; cardEdgeMesh = null
        held.forEach { core.prints.release(it) }
        held.clear()
        screen.invalidate()
    }

    companion object {
        /** d-kit.css `.d3-veil`: rgba(6, 6, 8, .7); queued .32. */
        private val VEIL = linearRgba(0xFF060608.toInt(), 0.7f)
        private const val VEIL_QUEUED = 0.32f

        /** How far in front of their face the fill edge and the veil sit (no depth fighting with the print). */
        private const val EDGE_LIFT = 0.06f
        private const val VEIL_LIFT = 0.08f

        /** CSS `color-mix(in srgb, c, #fff k)`, rounded to the nearest 8-bit value as a browser does. */
        fun mixWhite(argb: Int, k: Float): Int {
            fun ch(s: Int) = (((argb shr s) and 255) * (1 - k) + 255 * k + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** CSS `color-mix(in srgb, c, #000 k)`, rounded as [mixWhite]. */
        fun mixBlack(argb: Int, k: Float): Int {
            fun ch(s: Int) = (((argb shr s) and 255) * (1 - k) + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
