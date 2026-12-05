package com.santiifm.milou.store.stage3d

import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.santiifm.milou.store.stage3d.kit.RoomLight
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The set the objects stand in: the light of the room, and the furniture (planks, the back of a bay, the bottom
 * screen's platter). Built from the same meshes and materials as the objects.
 */
class StageSet(private val screen: ScreenRenderer) {
    private val core = screen.core
    private val engine = core.engine
    private val em = EntityManager.get()
    private val tm = engine.transformManager
    private val rm = engine.renderableManager
    private val scene = screen.scene
    private val entities = ArrayList<Int>()
    private val lights = ArrayList<Int>()
    private val materials = ArrayList<MaterialInstance>()
    private val meshes = ArrayList<GpuMesh>()
    private var ibl: IndirectLight? = null
    private var reflections: Texture? = null

    /**
     * d-kit.js `LIGHT`: one warm key light from above, a little in front and to the left (CSS (-0.3, -0.78, 0.55)
     * toward the light; it travels (0.3, -0.78, -0.55) in the world), casting shadows, and a soft ambient from
     * second-order spherical harmonics (warm from above, dark below), and what glossy faces reflect: [RoomLight]'s
     * soft box, prefiltered into a small cubemap here (no environment files to ship).
     */
    fun light(): StageSet {
        val sun = em.create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1.0f, 0.86f, 0.70f)
            .intensity(70_000f)
            .direction(0.3f, -0.78f, -0.55f)
            .castShadows(true)
            .build(engine, sun)
        scene.addEntity(sun)
        lights += sun
        val sh = floatArrayOf(
            0.20f, 0.17f, 0.14f, // L00
            0.10f, 0.08f, 0.06f, // L1-1 (y): from above
            0.00f, 0.00f, 0.00f, // L10
            0.00f, 0.00f, 0.00f, // L11
            0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
        )
        val refl = roomReflections().also { reflections = it }
        ibl = IndirectLight.Builder().irradiance(3, sh).reflections(refl).intensity(30_000f).build(engine)
            .also { scene.indirectLight = it }
        return this
    }

    /** [RoomLight.faces] as a prefiltered cubemap (every roughness gets its own blur in the mip chain). */
    private fun roomReflections(): Texture {
        val size = RoomLight.SIZE
        val levels = Integer.numberOfTrailingZeros(size) + 1
        val tex = Texture.Builder().width(size).height(size).levels(levels)
            .sampler(Texture.Sampler.SAMPLER_CUBEMAP).format(Texture.InternalFormat.R11F_G11F_B10F).build(engine)
        val faces = RoomLight.faces(size)
        val buf = ByteBuffer.allocateDirect(faces.size * 4).order(ByteOrder.nativeOrder())
        buf.asFloatBuffer().put(faces)
        val faceBytes = size * size * 3 * 4
        val offsets = IntArray(6) { it * faceBytes }
        tex.generatePrefilterMipmap(engine, Texture.PixelBufferDescriptor(buf, Texture.Format.RGB, Texture.Type.FLOAT), offsets,
            Texture.PrefilterOptions())
        return tex
    }

    /**
     * d-kit.js `plank()`: a lacquered walnut shelf from stage x [x] to [x] + [width], its top at the stage line
     * [line] (CSS y), [depth] deep around z = 0, with a [lip] dp front edge; the top catches the light toward the
     * front, the lip has a bright arris.
     */
    fun plank(x: Float, line: Float, width: Float, depth: Float = 64f, lip: Float = 14f): StageSet {
        val top0 = linearRgba(0xFF5A3C27.toInt()); val top1 = linearRgba(0xFF24170F.toInt())
        val lip0 = linearRgba(0xFF6A4A31.toInt()); val lip1 = linearRgba(0xFF180F0A.toInt())
        val dark = linearRgba(0xFF120B07.toInt())
        val hw = width / 2; val hd = depth / 2
        val mesh = MeshData().apply {
            // Top: back edge first (the quad's top edge), shading toward the lit front.
            quad(0, V3(-hw, 0f, -hd), V3(hw, 0f, -hd), V3(hw, 0f, hd), V3(-hw, 0f, hd), color = top1, bottom = top0)
            quad(0, V3(-hw, 0f, hd), V3(hw, 0f, hd), V3(hw, -lip, hd), V3(-hw, -lip, hd), color = lip0, bottom = lip1)
            quad(0, V3(-hw, -lip, hd), V3(hw, -lip, hd), V3(hw, -lip, -hd), V3(-hw, -lip, -hd), color = dark)
        }
        add(mesh, core.material(Store3dCore.Finish.PLASTIC, null), Mat4().translate(x + hw, -line, 0f), shadows = true)
        return this
    }

    /** dir-d.css `.d-back`: the back of a bay, dark wood, a little light from the strip above; [top] and [bottom] CSS y. */
    fun back(x: Float, top: Float, bottom: Float, width: Float, z: Float = -32f): StageSet {
        val mesh = MeshData().apply {
            quad(0, V3(0f, 0f, 0f), V3(width, 0f, 0f), V3(width, -(bottom - top), 0f), V3(0f, -(bottom - top), 0f),
                color = linearRgba(0xFF1A120C.toInt()), bottom = linearRgba(0xFF090604.toInt()))
        }
        add(mesh, core.material(Store3dCore.Finish.MATTE_PRINT, null), Mat4().translate(x, -top, z), shadows = false)
        return this
    }

    /**
     * dir-d.css `.d-tt-plat`: the bottom screen's dark platter, a disc of [radius] lying flat with its top at stage
     * ([cx], [line]); the turntable's object stands on it.
     */
    fun platter(cx: Float, line: Float, radius: Float = 90f, thickness: Float = 5f): StageSet {
        val mesh = MeshData().apply { disc(radius, 0.01f, thickness, 96, intArrayOf(0, 1, 2)) }
        val mi = core.material(Store3dCore.Finish.PLASTIC, null, linearRgba(0xFF221E1B.toInt()))
        val e = add(mesh, mi, Mat4().translate(cx, -line - thickness / 2, 0f).rotateX(-90f), shadows = true)
        rm.setReceiveShadows(rm.getInstance(e), true)
        return this
    }

    private fun add(mesh: MeshData, mi: MaterialInstance, at: Mat4, shadows: Boolean): Int {
        val e = em.create()
        materials += mi
        val gm = GpuMesh.upload(engine, mesh).also { meshes += it }
        gm.renderable(engine, e, (0 until MeshData.MAX_GROUPS).associateWith { mi }, blended = false, shadows = false)
        rm.setReceiveShadows(rm.getInstance(e), shadows)
        tm.create(e, 0, at.m)
        scene.addEntity(e)
        entities += e
        screen.invalidate()
        return e
    }

    fun destroy() {
        for (e in entities + lights) {
            scene.removeEntity(e)
            if (rm.hasComponent(e)) rm.destroy(e)
            if (tm.hasComponent(e)) tm.destroy(e)
            engine.lightManager.destroy(e)
            em.destroy(e)
        }
        entities.clear(); lights.clear()
        ibl?.let { scene.indirectLight = null; engine.destroyIndirectLight(it) }
        ibl = null
        reflections?.let { engine.destroyTexture(it) }
        reflections = null
        materials.forEach { engine.destroyMaterialInstance(it) }
        materials.clear()
        meshes.forEach { it.destroy(engine) }
        meshes.clear()
    }
}
