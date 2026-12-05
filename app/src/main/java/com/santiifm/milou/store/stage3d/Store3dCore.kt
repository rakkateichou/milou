package com.santiifm.milou.store.stage3d

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.filament.Engine
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Retro Store's 3D: the one Filament [Engine] of the process, shared by both screens (the activity's surface on the
 * top display, the Presentation's on the bottom one) and by every object on them. Main thread only: the Engine is
 * not thread-safe, and both windows' surface callbacks and the Choreographer's frames arrive there anyway.
 *
 * [acquire] it in onCreate and [release] it in onDestroy; the last release destroys it a main-loop turn later, so an
 * activity recreated for a configuration change keeps it (see [SharedInstance]).
 *
 * Materials come from gltfio's precompiled ubershader archive (inside libgltfio-jni.so), so the build needs no host
 * material compiler. Their inputs: baseColorFactor (linear RGBA), baseColorMap, metallicFactor, roughnessFactor,
 * clearCoatFactor, clearCoatRoughnessFactor, emissiveFactor, reflectance; vertex colours multiply the base colour.
 * They have no custom shader logic: the kit's effects are geometry, vertex colours and generated textures.
 */
class Store3dCore private constructor(val engine: Engine) {

    private val ubershaders = UbershaderProvider(engine)
    private val uvMap = IntArray(8).also { it[0] = 1 } // glTF UV set 0 -> Filament UV0

    /** Trilinear and anisotropic: spines and backs are seen at grazing angles on the shelves. */
    val printSampler = TextureSampler(
        TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
        TextureSampler.MagFilter.LINEAR,
        TextureSampler.WrapMode.CLAMP_TO_EDGE,
    ).apply { anisotropy = 8f }

    /** Every print on the GPU, both screens together. */
    val prints = TexturePool<PrintKey, Texture>(destroy = { engine.destroyTexture(it) })

    /** 1 x 1 white: what a print's slot shows (times the slot's colour) until the print arrives. */
    val white: Texture = Texture.Builder().width(1).height(1).levels(1)
        .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.RGBA8).build(engine).also {
            val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).put(byteArrayOf(-1, -1, -1, -1))
            px.flip()
            it.setImage(engine, 0, Texture.PixelBufferDescriptor(px, Texture.Format.RGBA, Texture.Type.UBYTE))
        }

    private var shadowTexture: Texture? = null

    /** The soft contact shadow every object lies on (one texture for all). */
    val contactShadow: Texture
        get() = shadowTexture ?: PrintShop.upload(this, PrintShop.contactShadow(), recycle = true).also { shadowTexture = it }

    /** Material variants the archive didn't have, which fell back to a simpler one (the viewer lists them). */
    val missingVariants = LinkedHashSet<String>()

    /** The surface finishes of the kit's objects: how metallic and how rough (Filament's PBR inputs). */
    enum class Finish(val metallic: Float, val roughness: Float) {
        /** Paper labels and prints. */
        MATTE_PRINT(0f, 0.62f),
        /** A print under a clear plastic sleeve (keep case covers and spines): clear coat over the paper. */
        GLOSSY_SLEEVE(0f, 0.45f),
        /** Shell plastic. */
        PLASTIC(0f, 0.38f),
        /**
         * A disc's data side: its print is the coloured sheen (d-kit.css `.d3-ddat`), so only part metal and smooth:
         * all metal would show the dark room it reflects instead of the sheen, with the soft box's highlight on top.
         */
        DISC_DATA(0.35f, 0.24f),
        /** Unlit and blended: contact shadows, focus rings, veils. */
        UNLIT_FADE(0f, 1f),
    }

    /**
     * A material instance of a [finish], textured with [texture] or plain [rgba] (linear). Instances are cheap (a
     * uniform block); textures are shared between instances and screens. The caller destroys the instance.
     */
    fun material(finish: Finish, texture: Texture?, rgba: FloatArray = WHITE): MaterialInstance {
        val key = key(finish, texture != null, clearCoat = finish == Finish.GLOSSY_SLEEVE)
        val mi = ubershaders.createMaterialInstance(key, uvMap, finish.name, null)
            ?: run {
                // Not in the archive: the same finish without its clear coat, and say so.
                missingVariants += "${finish.name}${if (texture != null) "+texture" else ""}"
                Log.w(TAG, "No ubershader for $finish (texture: ${texture != null}); using one without clear coat")
                ubershaders.createMaterialInstance(key(finish, texture != null, clearCoat = false), uvMap, finish.name, null)
            }
            ?: error("No ubershader for $finish")
        mi.setParameter("baseColorFactor", rgba[0], rgba[1], rgba[2], rgba[3])
        if (texture != null) mi.setParameter("baseColorMap", texture, printSampler)
        if (finish != Finish.UNLIT_FADE) {
            mi.setParameter("metallicFactor", finish.metallic)
            mi.setParameter("roughnessFactor", finish.roughness)
            mi.setParameter("reflectance", 0.5f)
            if (finish == Finish.GLOSSY_SLEEVE) {
                mi.setParameter("clearCoatFactor", 1f) // the clear plastic sleeve over the print
                mi.setParameter("clearCoatRoughnessFactor", 0.08f)
            }
        }
        return mi
    }

    private fun key(finish: Finish, textured: Boolean, clearCoat: Boolean) = MaterialProvider.MaterialKey().apply {
        hasBaseColorTexture = textured
        baseColorUV = 0
        hasVertexColors = true
        hasClearCoat = clearCoat
        if (finish == Finish.UNLIT_FADE) { unlit = true; alphaMode = ALPHA_BLEND }
    }

    private fun destroy() {
        prints.clear()
        engine.destroyTexture(white)
        shadowTexture?.let { engine.destroyTexture(it) }
        ubershaders.destroyMaterials()
        ubershaders.destroy()
        engine.destroy()
    }

    companion object {
        private const val TAG = "Store3d"
        private const val ALPHA_BLEND = 2 // glTF BLEND, FADE in the ubershader archive
        val WHITE = floatArrayOf(1f, 1f, 1f, 1f)

        private val main by lazy { Handler(Looper.getMainLooper()) }

        private val shared = SharedInstance(
            create = {
                Gltfio.init() // loads libgltfio-jni, which loads libfilament-jni
                val engine = Engine.Builder().backend(Engine.Backend.OPENGL)
                    .apply { EngineFeatures.applyTo { name, on -> feature(name, on) } }
                    .build()
                // A core that fails half-way (its materials, the white texture) doesn't keep the Engine alive.
                try {
                    Store3dCore(engine)
                } catch (e: Throwable) {
                    engine.destroy()
                    throw e
                }
            },
            destroy = { it.destroy() },
            post = { main.post(it) },
            cancel = { main.removeCallbacks(it) },
        )

        /** The engine, made on first use. Main thread only; pair with [release]. */
        fun acquire(): Store3dCore = shared.acquire()

        fun release() = shared.release()

        /** Mipmapped prints: sampled by shaders, uploaded by the CPU, mipmaps generated on the GPU. */
        val PRINT_USAGE = Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE
    }

    /**
     * Filament feature flags the Engine is built with: constant flags, which only Engine.Builder can set. Filament
     * ignores a name it doesn't know without a word, and no JVM test can load it: that the Engine gets them is checked
     * on the Thor, by the fence fds of the kit viewer's screens (5 to 7 over 10 stop/start cycles, not 14).
     */
    object EngineFeatures {
        val ON: List<String> = listOf(
            // Nothing reads Renderer.FrameInfo's gpuFrameComplete. To report it each Renderer kept a GPU fence for
            // each of its last 16 frames (a sync_file fd each on the Thor: a screen kept open crept up to 16 more)
            // and queued a job per frame that waits on it.
            "engine.frame_info.disable_gpu_complete_metric",
        )

        /** Gives a builder's [feature] setter every flag, turned on: Store3dCore's Engine.Builder.feature. */
        fun applyTo(feature: (name: String, on: Boolean) -> Unit) = ON.forEach { feature(it, true) }
    }
}
