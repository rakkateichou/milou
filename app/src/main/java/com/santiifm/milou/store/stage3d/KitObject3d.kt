package com.santiifm.milou.store.stage3d

import com.google.android.filament.EntityManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import kotlin.math.max
import kotlin.math.min

/**
 * One game as its physical object on a screen (d-kit.js `Obj`): what every object of the kit shares, whatever it is
 * ([GameObject3d]: a case and its medium; [com.santiifm.milou.store.stage3d.kit.CartridgeObject3d]: a cartridge). Its
 * motion ([rig], d-kit.js `set()` / `target()`), its entities with their meshes and materials (made here, freed by
 * [destroy]), the contact shadow on the shelf, and the prints it shows ([attach]).
 *
 * Entities: root (where it stands) -> pose (d-kit.js target(): tx..rz) -> the object's own parts; root -> contact
 * shadow (stays on the shelf, spreads and fades as the pose lifts).
 *
 * CSS to world: y flips, so translateY, rotateX and rotateZ change sign; rotateY keeps it. Main thread only.
 */
abstract class KitObject3d(
    protected val screen: ScreenRenderer,
    val gameId: String,
    val title: String,
    val format: KitFormat,
    /** dp per mm. */
    val px: Float,
    val tones: Tones,
    /** The medium is built this many times larger (a page that zooms it gets sharp prints); the rig scales it back. */
    val mz: Float,
) : Animated, PrintTarget<PrintKey> {
    protected val core = screen.core
    protected val engine = core.engine
    private val em = EntityManager.get()
    protected val tm = engine.transformManager
    protected val rm = engine.renderableManager
    protected val scene = screen.scene

    val rig = CaseRig(format, px, mz)
    val w = rig.w
    val h = rig.h
    val d = rig.d

    /** What it shows for its look, apart from the motion: tier 2, the fill, the tint, the veil, the rings. */
    protected val appearance = ObjAppearance()

    /**
     * Called once, when the object first needs more than its front (it opens, or turns round): the caller loads the
     * full set of prints ([ObjectPrints.keys] with full = true, and grey = [wantsGrey]).
     */
    var onNeedFull: (() -> Unit)? = null

    /** Whether what only an open or turned object shows is built (d-kit.js tier 2). */
    val full: Boolean get() = appearance.full

    /**
     * Called when the look starts downloading or queued: the caller loads the grey copies ([ObjectPrints.greyKeys]).
     * They are let go of when the download ends, and asked for again by the next one.
     */
    var onNeedGrey: (() -> Unit)? = null

    /** Whether the object wants its prints' grey copies (it downloads or is queued): [ObjectPrints.keys]' grey. */
    val wantsGrey: Boolean get() = appearance.grey

    /** Set by [destroy]: prints that arrive later are not shown (and not held). */
    var destroyed = false
        private set

    private val entities = ArrayList<Int>()
    private val materials = ArrayList<MaterialInstance>()
    private val meshes = ArrayList<GpuMesh>()
    private val rebuilt = HashMap<Int, GpuMesh>()
    private val holds = PrintHolds(core.prints)

    // What is drawn now (layer masks), so a frame only touches what changed.
    private val visible = HashMap<Int, Boolean>()

    /** A scratch matrix for the frame's transforms. */
    protected val m = Mat4()

    protected fun mi(x: MaterialInstance) = x.also { materials += it }
    protected fun upload(x: MeshData) = GpuMesh.upload(engine, x).also { meshes += it }

    protected fun node(parent: Int?, at: Mat4 = Mat4()): Int {
        val e = em.create()
        entities += e
        if (parent == null) tm.create(e) else tm.create(e, tm.getInstance(parent), at.m)
        return e
    }

    /** Makes [e] show [mesh] with [mats] and puts it in the scene. */
    protected fun show(e: Int, mesh: GpuMesh, mats: Map<Int, MaterialInstance>, blended: Boolean = false, shadows: Boolean = !blended) {
        mesh.renderable(engine, e, mats, blended, shadows)
        scene.addEntity(e)
    }

    /**
     * Replaces [e]'s renderable with [mesh] (none when it is empty): a part rebuilt as it changes (a print split at
     * the download fill). It comes back drawn.
     */
    protected fun rebuild(e: Int, mesh: MeshData, mats: Map<Int, MaterialInstance>, blended: Boolean = false, shadows: Boolean = !blended) {
        scene.removeEntity(e)
        if (rm.hasComponent(e)) rm.destroy(e)
        rebuilt.remove(e)?.destroy(engine)
        visible.remove(e)
        if (mesh.vertexCount == 0) return
        val gm = GpuMesh.upload(engine, mesh)
        rebuilt[e] = gm
        show(e, gm, mats, blended, shadows)
    }

    protected fun setVisible(e: Int, on: Boolean) {
        if (e == 0 || !rm.hasComponent(e) || visible[e] == on) return
        visible[e] = on
        rm.setLayerMask(rm.getInstance(e), 0xFF, if (on) 0xFF else 0)
    }

    // ---- where it stands, and its contact shadow ----

    val root = node(null)
    protected val pose = node(root)
    private val shadow = node(root)
    private val shadowMi = mi(core.material(Store3dCore.Finish.UNLIT_FADE, core.contactShadow, floatArrayOf(0f, 0f, 0f, 0.9f)))
    private val shadowDepth = d + max(18f, min(w, h) * 0.5f)

    init {
        // d-kit.js `build()`: 1.34 x the object's width, its depth plus room to spread, lying on the shelf under it.
        val sw = w * 1.34f
        val sd = shadowDepth
        show(shadow, upload(MeshData().apply {
            quad(0, V3(-sw / 2, sd / 2, 0f), V3(sw / 2, sd / 2, 0f), V3(sw / 2, -sd / 2, 0f), V3(-sw / 2, -sd / 2, 0f))
        }), mapOf(0 to shadowMi), blended = true)
    }

    /** Puts the object on its screen's frame clock: the last line of a subclass's init. */
    protected fun register() = screen.add(this)

    /** Where the object stands: its bottom left at stage ([x], [line]) dp (CSS, y down), [z] dp toward the viewer. */
    fun placeAt(x: Float, line: Float, z: Float) {
        // A hair above the plank, so no face of the object crosses the plank's top (dir-d.js `top = -h - 1`).
        tm.setTransform(tm.getInstance(root), Mat4().translate(x + w / 2, -(line - 1f - h / 2), z).m)
        screen.invalidate()
    }

    /** The frame's pose (d-kit.js `--tx`..`--rz`) on the pose entity. */
    protected fun placePose(p: RigPose) {
        tm.setTransform(tm.getInstance(pose), m.identity().translate(p.tx, -p.ty, p.tz).rotateX(-p.rx).rotateY(p.ry).rotateZ(-p.rz).m)
    }

    /** The shadow stays on the shelf, under the object, toward the viewer as it lifts; it turns with the pose. */
    protected fun placeShadow(p: RigPose) {
        tm.setTransform(tm.getInstance(shadow),
            m.identity().translate(0f, -(h / 2 - 0.6f), p.tz + shadowDepth * 0.16f).rotateY(p.ry).rotateX(-90f)
                .scale(p.shadowScale, p.shadowScale, 1f).m)
        shadowMi.setParameter("baseColorFactor", 0f, 0f, 0f, p.shadowOpacity)
    }

    /**
     * d-kit.js `set()`: the object takes [look] now ([instant]: no motion). An open or turned look builds tier 2 the
     * first time ([ensureFull]); [ObjAppearance] has the rules, [restyle] puts them on the object.
     */
    fun set(look: ObjLook, nowNanos: Long = System.nanoTime(), instant: Boolean = false) {
        if (destroyed) return
        val change = appearance.set(look)
        if (change.full) goFull()
        rig.set(look, nowNanos, instant)
        restyle(change.refill)
        if (change.greyOff) dropGrey()
        screen.invalidate()
        screen.requestFrame()
        if (change.greyOn) onNeedGrey?.invoke()
    }

    /** The download ended: the grey copies go back to their plain colour and the pool may evict them. */
    private fun dropGrey() {
        for (k in holds.keys.filter { it.kind.grey }) {
            // Off the material before the reference goes: the pool may destroy the texture at once.
            unmap(k)
            holds.release(k)
        }
    }

    /** Puts [appearance]'s current look on the object; [refill]: the fill line moved (rebuild what it splits). */
    protected abstract fun restyle(refill: Boolean)

    /** Builds what only an open or turned object shows, once, and asks for the full prints ([onNeedFull]). */
    fun ensureFull() {
        if (destroyed || !appearance.takeFull()) return
        goFull()
    }

    private fun goFull() {
        if (destroyed) return
        buildFull()
        onNeedFull?.invoke()
    }

    /** Builds what only an open or turned object shows (d-kit.js tier 2); called once. */
    protected abstract fun buildFull()

    /**
     * Shows a print that is in [Store3dCore.prints] under [key] (one more reference to it, released by [destroy]).
     * Shared prints (a tray's floor, a cartridge's face...) are attached the same way. False when the pool doesn't
     * have it: load it through [ObjectPrints.load], which draws it.
     */
    override fun attach(key: PrintKey): Boolean {
        // A grey copy that arrives after its download ended isn't held: the pool may evict it.
        if (destroyed || (key.kind.grey && !appearance.grey)) return true
        return holds.hold(key) { tex ->
            map(key, tex)
            screen.invalidate()
        }
    }

    /** Puts [tex], the print [key], on its material. */
    protected abstract fun map(key: PrintKey, tex: Texture)

    /** Takes the print [key] (a grey copy: the only prints an object lets go of while it lives) off its material. */
    protected abstract fun unmap(key: PrintKey)

    /** [mi] shows its plain colour [rgba] (linear) again, as before its print arrived. */
    protected fun plainOn(mi: MaterialInstance, rgba: FloatArray) {
        mi.setParameter("baseColorMap", core.white, core.printSampler)
        mi.setParameter("baseColorFactor", rgba[0], rgba[1], rgba[2], rgba[3])
    }

    /** [mi] shows [tex] times [factor] (linear RGBA; white: as it is, its plain colour no longer tinting it). */
    protected fun printOn(mi: MaterialInstance, tex: Texture, factor: FloatArray = Store3dCore.WHITE) {
        mi.setParameter("baseColorMap", tex, core.printSampler)
        mi.setParameter("baseColorFactor", factor[0], factor[1], factor[2], factor[3])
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
        rebuilt.values.forEach { it.destroy(engine) }
        rebuilt.clear()
        holds.releaseAll()
        screen.invalidate()
    }

    companion object {
        /** The plain colour of a grey copy's slot until its print arrives. */
        val GREY_PLAIN = linearRgba(0xFF2A2A2E.toInt())

        /** Makes the object [format] is: a cartridge, or a case with its medium. */
        fun make(screen: ScreenRenderer, gameId: String, title: String, format: KitFormat, px: Float, tones: Tones, mz: Float = 1f): KitObject3d =
            if (format.kind == ObjectKind.CART) com.santiifm.milou.store.stage3d.kit.CartridgeObject3d(screen, gameId, title, format, px, tones)
            else GameObject3d(screen, gameId, title, format, px, tones, mz)
    }
}
