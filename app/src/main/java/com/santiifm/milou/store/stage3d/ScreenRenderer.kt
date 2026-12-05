package com.santiifm.milou.store.stage3d

import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.EntityManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.ToneMapper
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.DisplayHelper
import com.google.android.filament.android.UiHelper

/** Something on a screen that moves: advanced once per frame by the [FrameClock]. */
fun interface Animated {
    /** Writes this frame's transforms; true while anything still moves. */
    fun advance(frameTimeNanos: Long): Boolean
}

/**
 * One screen's 3D layer: its surface ([SurfaceView] for the full-screen top, opaque, behind the Compose chrome;
 * [TextureView] for the bottom screen's turntable, a normal view that composites over the panel, translucent), and
 * its SwapChain, Renderer (one per window, as Filament advises), View, Scene and camera, on the shared
 * [Store3dCore]. The [FrameClock] draws it only when something on it changed.
 *
 * The camera reproduces the mockup's CSS stage ([CssStage]) over the whole surface: 1 world unit = 1 dp at z = 0,
 * whatever the surface's size in pixels.
 */
class ScreenRenderer(
    val core: Store3dCore,
    private val clock: FrameClock,
    private val target: android.view.View,
    private var perspective: Float = 1000f,
    private var originX: Float = 0.5f,
    private var originY: Float = 0.3f,
    translucent: Boolean = false,
) : FrameClock.Screen {

    private val engine = core.engine
    val scene = engine.createScene()
    val view: View = engine.createView()
    private val cameraEntity = EntityManager.get().create()
    val camera: Camera = engine.createCamera(cameraEntity)
    private val renderer: Renderer = engine.createRenderer()
    private val colorGrading = ColorGrading.Builder().toneMapper(ToneMapper.Filmic()).build(engine)
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private val displayHelper = DisplayHelper(target.context)
    // Not engine.createSwapChain(surface): Filament 1.75.1 would keep the surface's window, and a fence fd with it.
    private val swapChains = WindowSwapChain<Surface, SwapChain>(
        acquire = NativeWindows::acquire,
        create = { engine.createSwapChainFromNativeSurface(NativeWindows.nativeSurface(it), uiHelper.swapChainFlags) },
        destroy = engine::destroySwapChain,
        flush = engine::flushAndWait, // the surface goes away when the callback returns
        release = NativeWindows::release,
        releaseSurface = Surface::release,
    )
    private val animated = ArrayList<Animated>()
    private var destroyed = false

    /** The stage this screen shows (its size follows the surface, in dp). */
    var stage = CssStage(1f, 1f, perspective, originX, originY)
        private set

    /** Frames this screen has drawn. */
    var frames = 0L
        private set

    init {
        view.scene = scene
        view.camera = camera
        // 4x MSAA rather than TAA: TAA needs several frames to settle, which on-demand frames never give it.
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 }
        view.antiAliasing = View.AntiAliasing.NONE
        view.colorGrading = colorGrading
        view.setShadowingEnabled(true)
        if (translucent) {
            uiHelper.isOpaque = false
            view.blendMode = View.BlendMode.TRANSLUCENT
        }
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = if (translucent) doubleArrayOf(0.0, 0.0, 0.0, 0.0) else doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        }
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                // A TextureView's Surface is UiHelper's, which destroy() detaches before the view goes: released there.
                swapChains.attach(surface, releaseAtClose = target is TextureView)
                target.display?.let { displayHelper.attach(renderer, it) }
                clock.invalidate(this@ScreenRenderer)
            }

            override fun onDetachedFromSurface() {
                displayHelper.detach()
                swapChains.detach()
            }

            override fun onResized(width: Int, height: Int) {
                view.viewport = Viewport(0, 0, width, height)
                val density = target.resources.displayMetrics.density
                stage = CssStage(width / density, height / density, perspective, originX, originY)
                applyCamera()
                clock.invalidate(this@ScreenRenderer)
            }
        }
        when (target) {
            is SurfaceView -> uiHelper.attachTo(target)
            is TextureView -> uiHelper.attachTo(target)
            else -> error("ScreenRenderer needs a SurfaceView or a TextureView, not ${target.javaClass.name}")
        }
        clock.add(this)
    }

    /** Changes the CSS perspective of this screen's stage. */
    fun setPerspective(perspective: Float, originX: Float, originY: Float) {
        this.perspective = perspective; this.originX = originX; this.originY = originY
        stage = stage.copy(perspective = perspective, originX = originX, originY = originY)
        applyCamera()
        invalidate()
    }

    private fun applyCamera() {
        val f = stage.frustum()
        camera.setProjection(Camera.Projection.PERSPECTIVE, f[0], f[1], f[2], f[3], f[4], f[5])
        val e = stage.eye(); val c = stage.center(); val u = stage.up()
        camera.lookAt(e.x.toDouble(), e.y.toDouble(), e.z.toDouble(), c.x.toDouble(), c.y.toDouble(), c.z.toDouble(),
            u.x.toDouble(), u.y.toDouble(), u.z.toDouble())
        // Sunny-16 exposure for the key light's ~100 klx.
        camera.setExposure(16f, 1f / 125f, 100f)
    }

    fun add(a: Animated) { animated += a; clock.requestFrame() }

    fun remove(a: Animated) { animated -= a }

    /** Something on this screen changed: draw it in the next frame. */
    fun invalidate() = clock.invalidate(this)

    /** Animations started: keep frames coming while they run. */
    fun requestFrame() = clock.requestFrame()

    override fun advance(frameTimeNanos: Long): Boolean {
        var moving = false
        for (a in animated) if (a.advance(frameTimeNanos)) moving = true
        return moving
    }

    override fun draw(frameTimeNanos: Long): Boolean {
        val sc = swapChains.current ?: return true
        if (!uiHelper.isReadyToRender) return true
        // beginFrame() is false while the GPU is behind: skipped, and the clock tries again next vsync.
        if (!renderer.beginFrame(sc, frameTimeNanos)) return false
        renderer.render(view)
        renderer.endFrame()
        frames++
        return true
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        clock.remove(this)
        animated.clear()
        uiHelper.detach()
        displayHelper.detach()
        swapChains.close()
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyColorGrading(colorGrading)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
    }
}
