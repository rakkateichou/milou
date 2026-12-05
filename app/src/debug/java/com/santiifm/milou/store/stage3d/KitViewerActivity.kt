package com.santiifm.milou.store.stage3d

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.santiifm.milou.core.covers.LibretroThumbnails
import com.santiifm.milou.store.meta.CoverColorCache
import com.santiifm.milou.store.meta.CoverColors
import com.santiifm.milou.store.stage3d.kit.BackFacts
import com.santiifm.milou.ui.companion.companionDisplayId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Milou r, debug builds only: the 3D kit on the device, before the store uses it (plan #13, #14).
 *
 * The top screen is the mockup's PSP shelf (shots/gallery/2-psp-shelf-umd-cases.png: same stage, same line, same
 * places, for a 1:1 overlay) and under it a plank with one of every case format (PS1, PS2, GameCube, Dreamcast, Sega
 * CD, DS, 3DS, PS Vita, generic), sized to fit the plank. The bottom screen (a Presentation on
 * the companion display, or a panel on the right when there is none) has the turntable on a TextureView, on the same
 * Engine, and the controls: state, turn, download, spin, the interrupted open and close, reduced motion, and the
 * frame counters (nothing may count up while nothing moves).
 *
 * Controller: D-pad left/right selects, A focuses and opens, B closes and unfocuses, X spine, Y steps the download,
 * up/down nudges it, L1/R1 turn the turntable, Select queues, Start cycles the spin. Drag the turntable to turn it.
 */
class KitViewerActivity : ComponentActivity() {

    private lateinit var core: Store3dCore
    private lateinit var clock: FrameClock
    private lateinit var top: ScreenRenderer
    private lateinit var topSet: StageSet
    private val shelf = ArrayList<GameObject3d>()
    private val applied = HashMap<Int, ObjLook>()
    private lateinit var model: KitViewerModel
    private lateinit var state: KitViewerState
    private var bottom: Bottom? = null
    private lateinit var root: FrameLayout
    private val handler = Handler(Looper.getMainLooper())
    private val arts = HashMap<String, Deferred<Bitmap?>>()
    private val snaps = HashMap<String, Deferred<Bitmap?>>()
    private val colors by lazy { CoverColorCache(File(filesDir, CoverColorCache.FILE)) }
    private val drag = TurnDrag()
    private var syncing = false
    private var released = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        root = FrameLayout(this)
        val surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        core = Store3dCore.acquire()
        clock = FrameClock(ChoreographerScheduler())
        top = ScreenRenderer(core, clock, surface)
        topSet = StageSet(top).light()
            .back(-20f, 0f, H, W + 40f)
            .plank(-20f, LINE_TOP, W + 40f)
            .plank(-20f, LINE_BOTTOM, W + 40f)

        // The shelf, laid out like dir-d.js track(): left to right from PX with a 16 dp gap, near the plank's front.
        // The second row has every case format: its fit box shrinks until the row fits the plank.
        val centres = FloatArray(ITEMS.size)
        val rows = IntArray(ITEMS.size)
        val x = floatArrayOf(PX, PX)
        val k = floatArrayOf(1f, rowScale(ITEMS.filter { it.row == 1 }.map { KitFormats.of(it.format) }, ROW_W, GAP))
        ITEMS.forEachIndexed { i, item ->
            val format = KitFormats.of(item.format)
            val px = format.fit(OBJ_W * k[item.row], OBJ_H * k[item.row])
            val o = GameObject3d(top, item.id, item.title, format, px, tonesOf(item))
            // Opened or turned round: the back, the inside and the medium's prints too.
            o.onNeedFull = { loadPrints(o, item, tier = 0, full = true) }
            o.placeAt(x[item.row], if (item.row == 0) LINE_TOP else LINE_BOTTOM, DEPTH / 2 - o.d / 2 - 6f)
            centres[i] = x[item.row] + o.w / 2
            rows[i] = item.row
            x[item.row] += o.w + GAP
            shelf += o
            loadPrints(o, item, tier = 0)
        }
        model = KitViewerModel(rows, centres)
        val reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        state = model.initial(selected = 5, progress = mapOf(2 to 0.62f), reduced = reduced)
        render(instant = true)
    }

    override fun onStart() {
        super.onStart()
        openBottom()
        handler.post(stats)
    }

    override fun onStop() {
        handler.removeCallbacks(stats)
        closeBottom()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        closeBottom()
        shelf.forEach { it.destroy() }
        shelf.clear()
        topSet.destroy()
        top.destroy()
        clock.stop()
        if (!released) { released = true; Store3dCore.release() }
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = KitViewerModel.keyAction(event.keyCode) ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) dispatch(action)
        return true
    }

    private fun dispatch(action: KitAction) {
        state = model.reduce(state, action)
        render()
    }

    /** Sets every object whose look changed (and the turntable). */
    private fun render(instant: Boolean = false) {
        val now = System.nanoTime()
        shelf.forEachIndexed { i, o ->
            o.rig.reduced = state.reduced
            val look = model.lookOf(state, i)
            if (instant || applied[i] != look) {
                o.set(look, now, instant)
                applied[i] = look
            }
        }
        bottom?.sync(now, instant)
        syncControls()
    }

    // ---- prints ----

    private fun artOf(item: KitItem): Deferred<Bitmap?> = arts.getOrPut(item.id) { thumbnail(item, "Named_Boxarts") }

    /** The in-game screenshot for the back, when libretro has one. */
    private fun snapOf(item: KitItem): Deferred<Bitmap?> = snaps.getOrPut(item.id) {
        if (item.snap) thumbnail(item, "Named_Snaps") else CompletableDeferred(null)
    }

    private fun thumbnail(item: KitItem, kind: String): Deferred<Bitmap?> = lifecycleScope.async {
        val name = item.art ?: return@async null
        val system = item.system ?: return@async null
        try {
            PrintShop.loadArt(this@KitViewerActivity, LibretroThumbnails.githubUrl(system, LibretroThumbnails.thumbnailName(name), kind))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The cover's colours, once they are known (read from the art the first time it loads, kept in a file). */
    private fun colorKey(item: KitItem) = item.art?.let { "${item.system}/$it" }

    private fun tonesOf(item: KitItem, c: CoverColors? = colorKey(item)?.let { colors[it] }): Tones =
        Tones.of(item.id, item.title, c?.vivid, c?.average)

    private fun loadPrints(obj: GameObject3d, item: KitItem, tier: Int, full: Boolean = false) {
        val keys = ObjectPrints.keys(item.id, obj.format, tier, full)
        val missing = keys.filter { it !in core.prints }
        if (missing.isEmpty()) {
            keys.forEach(obj::attach)
            return
        }
        lifecycleScope.launch {
            val art = artOf(item).await()
            val shot = if (missing.any { it.kind == PrintKind.BACK }) snapOf(item).await() else null
            val drawn = withContext(Dispatchers.Default) {
                // The prints in the cover's own colours (the object's materials get them from the next launch on).
                val key = colorKey(item)
                val c = if (art != null && key != null) colors.getOrPut(key) { CoverColors.of(art) } else null
                val tones = if (c != null) tonesOf(item, c) else obj.tones
                ObjectPrints.draw(missing, art, item.title, obj.format, tones, obj.w, obj.h, obj.d, obj.px,
                    obj.mz, item.facts ?: BackFacts(item.title), shot)
            }
            if (obj.destroyed) drawn.values.forEach { it.recycle() }
            else ObjectPrints.show(core, obj, keys, drawn)
        }
    }

    // ---- the bottom screen ----

    private fun openBottom() {
        if (bottom != null) return
        val displays = getSystemService(DisplayManager::class.java)
        val id = displays?.companionDisplayId(ContextCompat.getDisplayOrDefault(this).displayId)
        val display = id?.let { displays.getDisplay(it) }
        bottom = if (display != null) {
            val p = BottomPresentation(display)
            try {
                p.show()
                p.bottom
            } catch (e: WindowManager.InvalidDisplayException) {
                p.abandon()
                null
            }
        } else null
        if (bottom == null) {
            // No second screen (an emulator): the panel on the right of the top screen.
            val b = Bottom(this) { root.removeView(it) }
            root.addView(b.view, FrameLayout.LayoutParams(dp(B_W), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
            bottom = b
        }
        render()
    }

    private fun closeBottom() {
        bottom?.close()
        bottom = null
    }

    private inner class BottomPresentation(display: Display) :
        Presentation(this@KitViewerActivity, display, android.R.style.Theme_DeviceDefault_NoActionBar) {
        var bottom: Bottom? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val b = Bottom(context) { dismiss() }
            setContentView(b.view)
            window?.apply {
                setWindowAnimations(0)
                // Never the focus: the controller stays with the activity on the top screen.
                addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            setCancelable(false)
            // Dismissed by the system (the display went away): its renderer goes with it.
            setOnDismissListener { if (this@KitViewerActivity.bottom === b) closeBottom() else b.close() }
            bottom = b
        }

        /** After a show() that threw: no window, but onCreate made the renderer and onStart a display listener. */
        fun abandon() {
            bottom?.close()
            onStop()
        }
    }

    /**
     * The turntable (dir-d.css `.d-tt`: 212 x 234 dp at 12, 8; perspective 700 at 50% 24%; the object on the
     * platter at 106, 197) and the controls beside it.
     */
    private inner class Bottom(ctx: Context, private val remove: (View) -> Unit) {
        val view: FrameLayout = FrameLayout(ctx).apply { setBackgroundColor(Color.rgb(16, 16, 18)) }
        private val tv = TextureView(ctx)
        private val screen: ScreenRenderer
        private val set: StageSet
        private var tt: GameObject3d? = null
        private var ttFor = -1
        private var ttApplied: ObjLook? = null
        val controls = Controls(ctx)

        init {
            view.addView(tv, FrameLayout.LayoutParams(dp(212f), dp(234f)).apply { leftMargin = dp(12f); topMargin = dp(8f) })
            view.addView(ScrollView(ctx).apply { addView(controls.view) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(TT_COLUMN) })
            screen = ScreenRenderer(core, clock, tv, perspective = 700f, originX = 0.5f, originY = 0.24f, translucent = true)
            set = StageSet(screen).light().platter(106f, 197f)
            tv.setOnTouchListener(::onTouch)
        }

        fun sync(now: Long, instant: Boolean) {
            if (ttFor != state.selected) {
                tt?.destroy()
                val item = ITEMS[state.selected]
                val format = KitFormats.of(item.format)
                val px = format.fit(148f, 160f)
                val o = GameObject3d(screen, item.id, item.title, format, px, tonesOf(item))
                o.placeAt(106f - o.w / 2, 197f + 1f, 0f)
                tt = o; ttFor = state.selected; ttApplied = null
                loadPrints(o, item, tier = 1)
                // The turntable shows every side: the full prints now, not on the first turn.
                o.onNeedFull = { loadPrints(o, item, tier = 1, full = true) }
                o.ensureFull()
            }
            val o = tt ?: return
            o.rig.reduced = state.reduced
            val look = model.ttLook(state)
            val first = ttApplied == null
            if (look != ttApplied) {
                o.set(look, now, instant || first)
                ttApplied = look
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        private fun onTouch(v: View, e: MotionEvent): Boolean {
            val d = resources.displayMetrics.density
            val o = tt ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> drag.down(e.x / d, e.y / d, e.eventTime, state.ttTurn)
                MotionEvent.ACTION_MOVE -> drag.move(e.x / d, e.y / d, e.eventTime)?.let { t ->
                    state = model.reduce(state, KitAction.SetTtTurn(t))
                    val look = model.ttLook(state)
                    o.set(look, System.nanoTime(), instant = true)
                    ttApplied = look
                    syncControls()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag.up(state.ttTurn)?.let { t -> dispatch(KitAction.SetTtTurn(t)) }
            }
            return true
        }

        private var closed = false

        fun close() {
            if (closed) return
            closed = true
            tt?.destroy()
            tt = null
            set.destroy()
            screen.destroy()
            remove(view)
        }
    }

    // ---- controls ----

    private inner class Controls(private val ctx: Context) {
        val view = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6f), dp(6f), dp(6f), dp(6f)) }
        private val title = text(15f, Color.WHITE)
        private val turnLabel = text(12f)
        private val turn = SeekBar(ctx).apply { max = 360 }
        private val dl = CheckBox(ctx).apply { text = "download"; textSize = 12f }
        private val progress = SeekBar(ctx).apply { max = 100 }
        private val queued = CheckBox(ctx).apply { text = "queued"; textSize = 12f }
        private val spin = button("spin: auto") { dispatch(KitAction.CycleSpin) }
        private val reduced = CheckBox(ctx).apply { text = "reduced motion"; textSize = 12f }
        val stats = text(11f).apply { typeface = android.graphics.Typeface.MONOSPACE }

        init {
            view.addView(title)
            view.addView(row(button("◀") { dispatch(KitAction.Move(-1)) }, button("▶") { dispatch(KitAction.Move(1)) },
                button("A") { dispatch(KitAction.Activate) }, button("B") { dispatch(KitAction.Back) }, button("X spine") { dispatch(KitAction.Spine) }))
            view.addView(row(*ObjState.entries.map { s -> button(s.name.lowercase().replace('_', ' ')) { dispatch(KitAction.SetState(s)) } }.toTypedArray()))
            view.addView(turnLabel)
            view.addView(turn)
            view.addView(row(dl, queued, spin))
            view.addView(progress)
            view.addView(row(button("open, close half-way") { interrupt(open = true) }, button("close, open half-way") { interrupt(open = false) }))
            view.addView(row(button("⟲ 90") { dispatch(KitAction.TurnTable(-90f)) }, button("⟳ 90") { dispatch(KitAction.TurnTable(90f)) }, reduced))
            view.addView(stats)
            turn.setOnSeekBarChangeListener(seek { dispatch(KitAction.SetTurn(it - 180f)) })
            progress.setOnSeekBarChangeListener(seek { dispatch(KitAction.SetProgress(it / 100f)) })
            dl.setOnCheckedChangeListener { _, on -> if (!syncing) dispatch(KitAction.SetProgress(if (on) progress.progress / 100f else null)) }
            queued.setOnCheckedChangeListener { _, _ -> if (!syncing) dispatch(KitAction.ToggleQueued) }
            reduced.setOnCheckedChangeListener { _, _ -> if (!syncing) dispatch(KitAction.ToggleReduced) }
        }

        fun sync() {
            val s = state
            val l = s.looks[s.selected]
            val item = ITEMS[s.selected]
            val o = shelf[s.selected]
            title.text = "${item.title}  ·  ${item.format}  ·  ${l.state.name.lowercase()}  ·  ${o.rig.lastTiming?.let(::timingName) ?: "-"}"
            turnLabel.text = "turn ${l.turn.roundToInt()}°  ·  turntable ${s.ttTurn.roundToInt()}°"
            turn.progress = (l.turn + 180f).roundToInt().coerceIn(0, 360)
            dl.isChecked = l.progress != null
            progress.progress = ((l.progress ?: 0f) * 100).roundToInt()
            queued.isChecked = l.queued
            spin.text = "spin: ${when (l.spin) { null -> "auto"; true -> "on"; false -> "off" }}"
            reduced.isChecked = s.reduced
        }

        private fun text(sp: Float, color: Int = Color.LTGRAY) = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        }

        private fun button(label: String, onClick: () -> Unit) = Button(ctx).apply {
            text = label; isAllCaps = false; textSize = 12f; minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            isFocusable = false
            setOnClickListener { onClick() }
        }

        private fun row(vararg views: View) = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            views.forEach { v -> (v as? CheckBox)?.isFocusable = false; addView(v) }
        }

        private fun seek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) { if (fromUser && !syncing) onChange(value) }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        }
    }

    private fun timingName(t: Timing) = when (t) {
        Timing.MOVE -> "move"; Timing.TURN -> "turn"; Timing.OPEN -> "open"; Timing.OPEN_CART -> "open cart"
        Timing.CLOSE -> "close"; Timing.ZERO -> "instant"
        else -> "undelayed"
    }

    private fun syncControls() {
        val c = bottom?.controls ?: return
        syncing = true
        try { c.sync() } finally { syncing = false }
    }

    /**
     * three-d §7 item 4: an open interrupted half-way by a close ([open]), or a close interrupted half-way by an open
     * (opened first, then closed).
     */
    private fun interrupt(open: Boolean) {
        handler.removeCallbacks(halfWay)
        val wasOpen = state.looks[state.selected].state == ObjState.OPEN
        if (open) {
            if (wasOpen) dispatch(KitAction.SetState(ObjState.FOCUS))
            handler.postDelayed({
                dispatch(KitAction.SetState(ObjState.OPEN))
                halfWayTo = ObjState.FOCUS
                handler.postDelayed(halfWay, Timing.OPEN.all / 2)
            }, if (wasOpen) Timing.CLOSE.all + 100 else 0)
        } else {
            if (!wasOpen) dispatch(KitAction.SetState(ObjState.OPEN))
            handler.postDelayed({
                dispatch(KitAction.SetState(ObjState.FOCUS))
                halfWayTo = ObjState.OPEN
                handler.postDelayed(halfWay, Timing.CLOSE.all / 2)
            }, if (wasOpen) 0 else Timing.OPEN.all + 100)
        }
    }

    private var halfWayTo = ObjState.FOCUS
    private val halfWay = Runnable { dispatch(KitAction.SetState(halfWayTo)) }

    // ---- stats ----

    private var lastStats = ""
    private val stats = object : Runnable {
        override fun run() {
            val c = bottom?.controls
            if (c != null) {
                val pool = core.prints
                val s = "ticks ${clock.ticks}  draws ${clock.draws}  waiting ${clock.pending}\n" +
                    "top ${top.frames}  pool ${"%.1f".format(pool.usedBytes / 1048576f)} MB, ${pool.size} prints\n" +
                    "missing variants: ${core.missingVariants.ifEmpty { listOf("none") }.joinToString()}"
                // Only when it changed: an idle viewer redraws nothing, not even this.
                if (s != lastStats) { lastStats = s; c.stats.text = s }
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).roundToInt()

    companion object {
        // dir-d.js: the top screen, the shelf bay, objects fit in 150 x 136 on a plank 64 deep with a 14 dp lip.
        private const val W = 833f
        private const val H = 468f
        private const val PX = 36f
        private const val OBJ_W = 150f
        private const val OBJ_H = 136f
        private const val GAP = 16f
        private const val DEPTH = 64f

        /** The second row's room on the plank: from PX to the screen's edge. */
        private const val ROW_W = W - PX

        // The first shelf's line where the store's camera puts it (SHELF0 + LINE - camY = 286 + 166 - 224), the
        // next one a bay (226) under it.
        private const val LINE_TOP = 228f
        private const val LINE_BOTTOM = 454f

        private const val B_W = 538f
        private const val TT_COLUMN = 232f

        private const val PSP = "Sony - PlayStation Portable"
        private const val PS1 = "Sony - PlayStation"
        private const val PS2 = "Sony - PlayStation 2"
        private const val GC = "Nintendo - GameCube"
        private const val DC = "Sega - Dreamcast"
        private const val SCD = "Sega - Mega-CD - Sega CD"
        private const val NDS = "Nintendo - Nintendo DS"
        private const val N3DS = "Nintendo - Nintendo 3DS"
        private const val VITA = "Sony - PlayStation Vita"

        /** A made-up blurb, so the back's description block shows on the device (the store prints only real ones). */
        private const val SAMPLE_BLURB = "Sample text from the kit viewer, standing in for the store's description of " +
            "the game: the back prints it under the screenshot when the data has one longer than forty characters."

        /**
         * The fit box scale (at most 1) at which [formats] side by side, [gap] apart, fit in [room] dp: the widths at
         * the shelf's fit box scale with it.
         */
        fun rowScale(formats: List<KitFormat>, room: Float, gap: Float): Float {
            val widths = formats.sumOf { (it.w * it.fit(OBJ_W, OBJ_H)).toDouble() }.toFloat()
            if (widths <= 0f) return 1f
            return ((room - gap * (formats.size - 1)) / widths).coerceIn(0.1f, 1f)
        }

        /**
         * The mockup's PSP shelf (Lumines has no box art there: a placeholder, downloading) and one game of every case
         * format, its back's facts from the mockup's data.json where it has them (missing ones stay missing). Thumbnail
         * names are libretro's (unchecked: one that isn't found shows the placeholder, a missing screenshot a
         * type-only back).
         */
        val ITEMS = listOf(
            KitItem("psp-0", "LocoRoco", "PSP", 0, PSP, "LocoRoco (USA)"),
            KitItem("psp-1", "Patapon", "PSP", 0, PSP, "Patapon (USA)"),
            KitItem("psp-2", "Lumines: Puzzle Fusion", "PSP", 0, PSP, null),
            KitItem("psp-3", "Daxter", "PSP", 0, PSP, "Daxter (USA)"),
            KitItem("psp-4", "Wipeout Pure", "PSP", 0, PSP, "WipEout Pure (USA)"),
            KitItem("psp-5", "Crisis Core: Final Fantasy VII", "PSP", 0, PSP, "Crisis Core - Final Fantasy VII (USA)"),
            KitItem("psp-6", "God of War: Chains of Olympus", "PSP", 0, PSP, "God of War - Chains of Olympus (USA)"),
            KitItem("psp-7", "Persona 3 Portable", "PSP", 0, PSP, "Shin Megami Tensei - Persona 3 Portable (USA)"),
            KitItem("psp-8", "Metal Gear Solid: Peace Walker", "PSP", 0, PSP, "Metal Gear Solid - Peace Walker (USA)"),
            KitItem("ps1-19", "Final Fantasy VII", "PS1", 1, PS1, "Final Fantasy VII (USA) (Disc 1)",
                BackFacts("Final Fantasy VII", "Role-playing (RPG)", 1997, "Square", "Sony Computer Entertainment / Square",
                    listOf("En"), SAMPLE_BLURB, "USA", 483_813_448L), snap = true),
            KitItem("ps2-32", "Shadow of the Colossus", "PS2", 1, PS2, "Shadow of the Colossus (USA)",
                BackFacts("Shadow of the Colossus", "Action", 2005, "Sony Computer Entertainment Japan", "Sony Computer Entertainment",
                    listOf("En"), null, "USA", 736_779_319L), snap = true),
            KitItem("gc-71", "Metroid Prime", "GC", 1, GC, "Metroid Prime (USA)",
                BackFacts("Metroid Prime", languages = listOf("En"), region = "USA", sizeBytes = 1_159_093_902L), snap = true),
            KitItem("dc-111", "Jet Grind Radio", "DC", 1, DC, "Jet Grind Radio (USA)",
                BackFacts("Jet Grind Radio", languages = listOf("En"), region = "USA", sizeBytes = 803_649_992L), snap = true),
            KitItem("scd-1", "Sonic CD", "SCD", 1, SCD, "Sonic CD (USA)"),
            KitItem("nds-97", "Chrono Trigger", "NDS", 1, NDS, "Chrono Trigger (USA) (En,Fr)",
                BackFacts("Chrono Trigger", "Role-playing (RPG)", 2008, "Square Enix", null, listOf("En", "Fr"), null, "USA", 63_383_269L),
                snap = true),
            KitItem("3ds-103", "Fire Emblem - Awakening", "3DS", 1, N3DS, "Fire Emblem - Awakening (USA)",
                BackFacts("Fire Emblem - Awakening", languages = listOf("En"), region = "USA", sizeBytes = 1_040_236_951L)),
            KitItem("vita-1", "Gravity Rush", "VITA", 1, VITA, "Gravity Rush (USA)"),
            KitItem("x-1", "Homebrew Disc", "X", 1, null, null),
        )
    }
}
