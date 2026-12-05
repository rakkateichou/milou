package com.santiifm.milou.store.stage3d

import com.google.android.filament.EntityManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import kotlin.math.max

/**
 * One game as its physical object on a screen (d-kit.js `Obj`): in this step of the kit, a keep case with its disc.
 *
 * Entities (meshes per object; prints shared through [Store3dCore.prints]):
 * ```
 * root (where it stands)  -> pose (d-kit.js target(): tx..rz)  -> tray: outer walls with the spine print, the back,
 *                                                                     the rim, the inner walls and the floor
 *                                                              -> lid (hinged on the spine edge) -> cover (the print,
 *                                                                     split by the download fill), inside, focus ring
 *                                                              -> spine ring (spine-focus)
 *                                                              -> medium -> spin -> disc (made on the first open)
 *                         -> contact shadow (stays on the shelf, spreads and fades as the pose lifts)
 * ```
 * CSS to world: y flips, so translateY, rotateX and rotateZ change sign; rotateY keeps it.
 *
 * [set] changes the look (the [CaseRig] picks the motion); [advance] writes the frame's transforms; [attach] shows a
 * print once it is on the GPU (until then the slot shows the shell's colour). Main thread only.
 */
class GameObject3d(
    private val screen: ScreenRenderer,
    val gameId: String,
    val title: String,
    val format: KitFormat,
    /** dp per mm. */
    val px: Float,
    val tones: Tones,
) : Animated {
    private val core = screen.core
    private val engine = core.engine
    private val em = EntityManager.get()
    private val tm = engine.transformManager
    private val rm = engine.renderableManager
    private val scene = screen.scene

    val rig = CaseRig(format, px)
    val w = rig.w
    val h = rig.h
    val d = rig.d
    private val radius = format.radius * px
    private val seg = if (px > 1.5f) 7 else 3
    private val outline = Outline.roundedRect(w, h, radius, seg = seg)

    val root = em.create()
    private val pose = em.create()
    private val tray = em.create()
    private val lid = em.create()
    private val lidFace = em.create()
    private val cover = em.create()
    private val ringF = em.create()
    private val ringS = em.create()
    private val medium = em.create()
    private val spin = em.create()
    private val disc = em.create()
    private val shadow = em.create()
    private val entities = intArrayOf(root, pose, tray, lid, lidFace, cover, ringF, ringS, medium, spin, disc, shadow)

    private val materials = ArrayList<MaterialInstance>()
    private fun mi(m: MaterialInstance) = m.also { materials += it }

    private val shellRgba = linearRgba(format.shell)
    private val shellMi = mi(core.material(Store3dCore.Finish.PLASTIC, null, shellRgba))
    private val floorMi = mi(core.material(Store3dCore.Finish.PLASTIC, null, linearRgba(mixWhite(format.shell, 0.07f))))
    private val backMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, null, linearRgba(tones.back)))
    private val spineMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(tones.spine)))
    private val coverMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, shellRgba))
    private val greyMi = mi(core.material(Store3dCore.Finish.GLOSSY_SLEEVE, core.white, linearRgba(0xFF2A2A2E.toInt())))
    private val shadowMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, core.contactShadow, floatArrayOf(0f, 0f, 0f, 0.9f)))
    private val ringFMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private val ringSMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, null))
    private var labelMi: MaterialInstance? = null
    private var dataMi: MaterialInstance? = null

    private val meshes = ArrayList<GpuMesh>()
    private var coverMesh: GpuMesh? = null
    private var discBuilt = false
    private var coverTexture: Texture? = null
    private var labelTexture: Texture? = null

    private val held = ArrayList<PrintKey>()
    private val frame = RigPose()
    private val m = Mat4()
    private var fill: Float? = null
    private var ringFOn = false
    private var ringSOn = false
    private var shadowDepth = 0f

    /** Set by [destroy]: prints that arrive later are not shown (and not held). */
    var destroyed = false
        private set

    init {
        // The tray: outer walls (the spine on the left), the back, the rim, and inside it the walls and the floor.
        val ins = 0.9f
        val inner = Outline.insetRoundedRect(w, h, radius, ins, seg)
        val floorZ = -d / 2 + 0.7f
        val trayMesh = MeshData().apply {
            walls(outline, w, h, -d / 2, d / 2, G_SHELL, spineGroup = G_SPINE)
            cap(G_BACK, outline, w, h, -d / 2, front = false)
            band(G_SHELL, outline, inner, w, h, d / 2)
            walls(inner, w, h, floorZ, d / 2, G_FLOOR, inward = true)
            cap(G_FLOOR, inner, w, h, floorZ, front = true)
        }.let { GpuMesh.upload(engine, it) }.also { meshes += it }
        trayMesh.renderable(engine, tray, mapOf(G_SHELL to shellMi, G_SPINE to spineMi, G_BACK to backMi, G_FLOOR to floorMi))

        // The lid's inside (the reverse of the cover insert, in the game's back colour), a hair behind the cover.
        val lidMesh = MeshData().apply { cap(G_BACK, outline, w, h, 0.15f, front = false) }
            .let { GpuMesh.upload(engine, it) }.also { meshes += it }
        lidMesh.renderable(engine, lidFace, mapOf(G_BACK to backMi))

        buildCover(null)

        // Focus rings: on the front (on the lid, 1.4 dp in front of it) and around the spine (spine-focus).
        val gap = (h * 0.022f).coerceIn(2.5f, 4.5f)
        ringMesh(w, h, radius, gap).renderable(engine, ringF, mapOf(0 to ringFMi), blended = true)
        ringMesh(d, h, 0f, gap).renderable(engine, ringS, mapOf(0 to ringSMi), blended = true)

        // The contact shadow, lying on the shelf under the object.
        val sw = w * 1.34f
        val sd = d + max(18f, minOf(w, h) * 0.5f)
        shadowDepth = sd
        MeshData().apply { quad(0, V3(-sw / 2, sd / 2, 0f), V3(sw / 2, sd / 2, 0f), V3(sw / 2, -sd / 2, 0f), V3(-sw / 2, -sd / 2, 0f)) }
            .let { GpuMesh.upload(engine, it) }.also { meshes += it }
            .renderable(engine, shadow, mapOf(0 to shadowMi), blended = true)

        tm.create(root)
        tm.create(pose, tm.getInstance(root), Mat4().m)
        tm.create(tray, tm.getInstance(pose), Mat4().m)
        tm.create(lid, tm.getInstance(pose), Mat4().m)
        tm.create(lidFace, tm.getInstance(lid), Mat4().translate(w / 2, 0f, 0f).m)
        tm.create(cover, tm.getInstance(lid), Mat4().translate(w / 2, 0f, 0.5f).m)
        tm.create(ringF, tm.getInstance(lid), Mat4().translate(w / 2, 0f, 1.4f).m)
        tm.create(ringS, tm.getInstance(pose), Mat4().translate(-w / 2 - 1f, 0f, 0f).rotateY(-90f).m)
        tm.create(medium, tm.getInstance(pose), Mat4().m)
        tm.create(spin, tm.getInstance(medium), Mat4().m)
        tm.create(disc, tm.getInstance(spin), Mat4().m)
        tm.create(shadow, tm.getInstance(root), Mat4().m)
        for (e in intArrayOf(tray, lidFace, cover, ringF, ringS, shadow)) scene.addEntity(e)
        setRingVisible(ringF, false)
        setRingVisible(ringS, false)
        screen.add(this)
    }

    /**
     * The focus ring around a [fw] x [fh] face (d-kit.css `.d3-halo`): a 2.2 dp white line [gap] outside the
     * outline, dark keylines on both sides of it (so it shows on white plastic), and a soft glow fading outward.
     */
    private fun ringMesh(fw: Float, fh: Float, r: Float, gap: Float): GpuMesh {
        val bw = 2.2f
        fun ring(off: Float) = Outline.roundedRect(fw + 2 * off, fh + 2 * off, max(0.5f, r + off), seg = 5)
            .map { P2(it.x - off, it.y - off) }
        val key = floatArrayOf(0f, 0f, 0f, 0.5f)
        val white = floatArrayOf(1f, 1f, 1f, 1f)
        val glow = floatArrayOf(1f, 1f, 1f, 0.3f)
        val clear = floatArrayOf(1f, 1f, 1f, 0f)
        val mesh = MeshData().apply {
            band(0, ring(gap), ring(gap - 1.2f), fw, fh, 0f, key, key)
            band(0, ring(gap + bw), ring(gap), fw, fh, 0f, white, white)
            band(0, ring(gap + bw + 1.4f), ring(gap + bw), fw, fh, 0f, key, key)
            band(0, ring(gap + bw + 7f), ring(gap + bw + 1.4f), fw, fh, -0.01f, clear, glow)
        }
        return GpuMesh.upload(engine, mesh).also { meshes += it }
    }

    /** The cover, split at the download fill line ([progress] null: no download, all colour). */
    private fun buildCover(progress: Float?) {
        val (greyPart, colourPart) = if (progress == null) emptyList<P2>() to outline else ProgressFill.split(outline, h, progress)
        val mesh = MeshData().apply {
            cap(G_GREY, greyPart, w, h, 0f, front = true)
            cap(G_COLOUR, colourPart, w, h, 0f, front = true)
        }
        scene.removeEntity(cover)
        if (rm.hasComponent(cover)) rm.destroy(cover)
        coverMesh?.destroy(engine)
        coverMesh = null
        if (mesh.vertexCount > 0) {
            val gm = GpuMesh.upload(engine, mesh)
            gm.renderable(engine, cover, mapOf(G_GREY to greyMi, G_COLOUR to coverMi))
            coverMesh = gm
            scene.addEntity(cover)
        }
    }

    /** The disc, its label and data side: built on the first open (a closed case never shows it). */
    private fun ensureDisc() {
        if (discBuilt || format.medium != MediumKind.DISC) return
        discBuilt = true
        val label = mi(core.material(Store3dCore.Finish.MATTE_PRINT, labelTexture ?: core.white, if (labelTexture != null) Store3dCore.WHITE else linearRgba(0xFFC9CED6.toInt())))
        val data = mi(core.material(Store3dCore.Finish.DISC_DATA, null, linearRgba(format.data.argb)))
        labelMi = label; dataMi = data
        val r = format.discMm * px / 2
        val mesh = MeshData().apply { disc(r, PrintLayout.HOLE_MM * px, max(0.8f, 1.2f * px), 72, intArrayOf(0, 1, 2)) }
        GpuMesh.upload(engine, mesh).also { meshes += it }.renderable(engine, disc, mapOf(0 to label, 1 to data, 2 to data))
        scene.addEntity(disc)
    }

    /** Where the object stands: its bottom left at stage ([x], [line]) dp (CSS, y down), [z] dp toward the viewer. */
    fun placeAt(x: Float, line: Float, z: Float) {
        // A hair above the plank, so no face of the object crosses the plank's top (dir-d.js `top = -h - 1`).
        tm.setTransform(tm.getInstance(root), Mat4().translate(x + w / 2, -(line - 1f - h / 2), z).m)
        screen.invalidate()
    }

    /** d-kit.js `set()`: the object takes [look] now ([instant]: no motion). */
    fun set(look: ObjLook, nowNanos: Long = System.nanoTime(), instant: Boolean = false) {
        if (look.state == ObjState.OPEN) ensureDisc()
        rig.set(look, nowNanos, instant)
        // The fill steps with the progress (d-kit.css: no glide inside a 3D object). Queued: muted, no fill yet.
        val f = if (look.progress != null && !look.queued) look.progress.coerceIn(0f, 1f) else null
        if (f != fill) { fill = f; buildCover(f) }
        val muted = look.queued && look.state != ObjState.FOCUS && look.state != ObjState.OPEN
        val k = if (coverTexture == null) 1f else if (muted) 0.8f else 1f
        val base = if (coverTexture == null) shellRgba else Store3dCore.WHITE
        coverMi.setParameter("baseColorFactor", base[0] * k, base[1] * k, base[2] * k, 1f)
        screen.invalidate()
        screen.requestFrame()
    }

    /**
     * Shows a print that is in [Store3dCore.prints] under [key] (one more reference to it, released by [destroy]).
     * COVER also gives the download fill's colour half; COVER_GREY its grey half.
     */
    fun attach(key: PrintKey) {
        if (destroyed || key in held) return
        val tex = core.prints.peek(key) ?: return
        core.prints.acquire(key) { error("not reached") }
        held += key
        when (key.kind) {
            PrintKind.COVER -> {
                coverTexture = tex
                coverMi.setParameter("baseColorMap", tex, core.printSampler)
                coverMi.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
            }
            PrintKind.COVER_GREY -> {
                greyMi.setParameter("baseColorMap", tex, core.printSampler)
                greyMi.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
            }
            PrintKind.SPINE -> {
                spineMi.setParameter("baseColorMap", tex, core.printSampler)
                spineMi.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
            }
            PrintKind.LABEL -> {
                labelTexture = tex
                labelMi?.let {
                    it.setParameter("baseColorMap", tex, core.printSampler)
                    it.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
                }
            }
            PrintKind.BACK, PrintKind.SHADOW -> Unit
        }
        screen.invalidate()
    }

    override fun advance(frameTimeNanos: Long): Boolean {
        val moving = rig.sample(frameTimeNanos, frame)
        val p = frame
        tm.setTransform(tm.getInstance(pose),
            m.identity().translate(p.tx, -p.ty, p.tz).rotateX(-p.rx).rotateY(p.ry).rotateZ(-p.rz).m)
        tm.setTransform(tm.getInstance(lid), m.identity().translate(-w / 2, 0f, d / 2).rotateY(p.lid).m)
        tm.setTransform(tm.getInstance(medium),
            m.identity().translate(p.mx, -p.my, p.mz).rotateY(p.mry).rotateX(-p.mrx).scale(p.msc, p.msc, p.msc).m)
        tm.setTransform(tm.getInstance(spin), m.identity().rotateZ(-p.spin).m)
        // The shadow stays on the shelf, under the object, toward the viewer as it lifts; it turns with the pose.
        tm.setTransform(tm.getInstance(shadow),
            m.identity().translate(0f, -(h / 2 - 0.6f), p.tz + shadowDepth * 0.16f).rotateY(p.ry).rotateX(-90f)
                .scale(p.shadowScale, p.shadowScale, 1f).m)
        shadowMi.setParameter("baseColorFactor", 0f, 0f, 0f, p.shadowOpacity)
        ringFMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringFront)
        ringSMi.setParameter("baseColorFactor", 1f, 1f, 1f, p.ringSpine)
        if ((p.ringFront > 0f) != ringFOn) { ringFOn = p.ringFront > 0f; setRingVisible(ringF, ringFOn) }
        if ((p.ringSpine > 0f) != ringSOn) { ringSOn = p.ringSpine > 0f; setRingVisible(ringS, ringSOn) }
        return moving
    }

    private fun setRingVisible(e: Int, on: Boolean) = rm.setLayerMask(rm.getInstance(e), 0xFF, if (on) 0xFF else 0)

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
        materials.forEach { engine.destroyMaterialInstance(it) }
        materials.clear()
        meshes.forEach { it.destroy(engine) }
        meshes.clear()
        coverMesh?.destroy(engine)
        coverMesh = null
        held.forEach { core.prints.release(it) }
        held.clear()
        screen.invalidate()
    }

    companion object {
        private const val G_SHELL = 0
        private const val G_SPINE = 1
        private const val G_BACK = 2
        private const val G_FLOOR = 3
        private const val G_GREY = 0
        private const val G_COLOUR = 1

        /** CSS `color-mix(in srgb, c, #fff k)`. */
        fun mixWhite(argb: Int, k: Float): Int {
            fun ch(s: Int) = (((argb shr s) and 255) * (1 - k) + 255 * k).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
