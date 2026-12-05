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
import android.util.Log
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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Milou r, debug builds only: the 3D kit on the device, before the store uses it (plan #13, #14, #15).
 *
 * Two sets of games ([KitSet], L2 / R2 or the set button switches; the viewer is rebuilt). The cases: the top screen is
 * the mockup's PSP shelf (shots/gallery/2-psp-shelf-umd-cases.png: same stage, same line, same places, for a 1:1
 * overlay) and under it a plank with one of every case format (PS1, PS2, GameCube, Dreamcast, Sega CD, DS, 3DS, PS
 * Vita, generic), sized to fit the plank. The cartridges: the mockup's SNES shelf on top (as in
 * shots/gallery/3-snes-shelf-cartridges.png, its places and sizes; libretro's box art, not the mockup's scans), and
 * under it one of every other cartridge (NES, N64, Mega Drive, GBA, Game Boy, Game Boy Color, Master System) at the
 * mixed shelf's sizes (d-kit.js `{mix}`), so the small ones stand next to the big ones as on the store's mixed
 * shelves. The bottom screen (a Presentation on
 * the companion display, or a panel on the right when there is none) has the turntable on a TextureView, on the same
 * Engine, and the controls: state, turn, download, spin, the interrupted open and close, reduced motion, and the
 * frame counters (nothing may count up while nothing moves).
 *
 * Controller: D-pad left/right selects, A focuses and opens, B closes and unfocuses, X spine, Y steps the download,
 * up/down nudges it, L1/R1 turn the turntable, Select queues, Start cycles the spin, L2/R2 (or C) switch the set.
 * Drag the turntable to turn it.
 */
class KitViewerActivity : ComponentActivity() {

    private lateinit var core: Store3dCore
    private lateinit var clock: FrameClock
    private lateinit var top: ScreenRenderer
    private lateinit var topSet: StageSet
    private val shelf = ArrayList<KitObject3d>()
    private lateinit var set: KitSet
    private lateinit var items: List<KitItem>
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

        set = intent.getStringExtra(EXTRA_SET)?.let { n -> KitSet.entries.firstOrNull { it.name == n } } ?: KitSet.CASES
        items = itemsOf(set)

        // The shelf, laid out like dir-d.js track(): left to right from PX with a 16 dp gap, near the plank's front.
        // The second row has every other format: it shrinks until it fits the plank.
        val centres = FloatArray(items.size)
        val rows = IntArray(items.size)
        val x = floatArrayOf(PX, PX)
        val pxs = pxOf(items, set)
        items.forEachIndexed { i, item ->
            val format = KitFormats.of(item.format)
            val o = KitObject3d.make(top, item.id, item.title, format, pxs[i], tonesOf(item))
            // Opened or turned round: the back, the inside and the medium's prints too; downloading: the grey copies.
            o.onNeedFull = { loadPrints(o, item, ObjectPrints.keys(item.id, format, 0, full = true, grey = o.wantsGrey)) }
            o.onNeedGrey = { loadPrints(o, item, ObjectPrints.greyKeys(item.id, format, 0, full = o.full)) }
            o.placeAt(x[item.row], if (item.row == 0) LINE_TOP else LINE_BOTTOM, DEPTH / 2 - o.d / 2 - 6f)
            centres[i] = x[item.row] + o.w / 2
            rows[i] = item.row
            x[item.row] += o.w + GAP
            shelf += o
            loadPrints(o, item, ObjectPrints.keys(item.id, format, 0))
        }
        model = KitViewerModel(rows, centres)
        val reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        state = if (set == KitSet.CARTS) model.initial(selected = 2, progress = mapOf(7 to 0.62f), reduced = reduced, set = set)
        else model.initial(selected = 5, progress = mapOf(2 to 0.62f), reduced = reduced, set = set)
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
        if (state.set != set) {
            // The other set: the viewer is rebuilt with it.
            intent.putExtra(EXTRA_SET, state.set.name)
            recreate()
            return
        }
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
        shotOf(item) { thumbnail(item, "Named_Snaps") }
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

    /** Loads [keys] onto [obj]: what the pool has now, the rest once the box art is in and they are drawn. */
    private fun loadPrints(obj: KitObject3d, item: KitItem, keys: List<PrintKey>) {
        ObjectPrints.load(core, obj, keys) { missing, show ->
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
                else show(drawn).forEach { Log.w(TAG, "${item.id}: no print for ${it.kind} (tier ${it.tier})") }
            }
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
        private var tt: KitObject3d? = null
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
                val item = items[state.selected]
                val format = KitFormats.of(item.format)
                val px = format.fit(148f, 160f)
                val o = KitObject3d.make(screen, item.id, item.title, format, px, tonesOf(item))
                o.placeAt(106f - o.w / 2, 197f + 1f, 0f)
                tt = o; ttFor = state.selected; ttApplied = null
                // The turntable shows every side: the full prints now (one load), not on the first turn.
                o.onNeedFull = { loadPrints(o, item, ObjectPrints.keys(item.id, format, 1, full = true, grey = o.wantsGrey)) }
                o.onNeedGrey = { loadPrints(o, item, ObjectPrints.greyKeys(item.id, format, 1, full = o.full)) }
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
            view.addView(row(button("cases / cartridges (L2, R2)") { dispatch(KitAction.SwitchSet) }))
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
            val item = items[s.selected]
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
        // A cartridge lifts in 640 ms, a case opens in 700.
        val openAll = if (KitFormats.of(items[state.selected].format).kind == ObjectKind.CART) Timing.OPEN_CART.all else Timing.OPEN.all
        if (open) {
            if (wasOpen) dispatch(KitAction.SetState(ObjState.FOCUS))
            handler.postDelayed({
                dispatch(KitAction.SetState(ObjState.OPEN))
                halfWayTo = ObjState.FOCUS
                handler.postDelayed(halfWay, openAll / 2)
            }, if (wasOpen) Timing.CLOSE.all + 100 else 0)
        } else {
            if (!wasOpen) dispatch(KitAction.SetState(ObjState.OPEN))
            handler.postDelayed({
                dispatch(KitAction.SetState(ObjState.FOCUS))
                halfWayTo = ObjState.OPEN
                handler.postDelayed(halfWay, Timing.CLOSE.all / 2)
            }, if (wasOpen) 0 else openAll + 100)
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
        private const val TAG = "KitViewer"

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

        /** The intent extra naming the [KitSet] to show (its name; the cases when missing). */
        const val EXTRA_SET = "set"

        /**
         * The scale (at most 1) at which objects [widths] dp wide side by side, [gap] apart, fit in [room] dp: their
         * sizes scale with it.
         */
        fun rowScale(widths: List<Float>, room: Float, gap: Float): Float {
            val total = widths.sum()
            if (total <= 0f) return 1f
            return ((room - gap * (widths.size - 1)) / total).coerceIn(0.1f, 1f)
        }

        fun itemsOf(set: KitSet): List<KitItem> = when (set) {
            KitSet.CASES -> ITEMS
            KitSet.CARTS -> CART_ITEMS
        }

        /**
         * dp per mm of each of [items]: the top shelf's objects fit the shelf's box (dir-d.js `con` shelves); the
         * second plank's the box (the cases) or the mixed shelf's size (the cartridges: dir-d.js `mix`, a PS2 case
         * the box's height), scaled down by [rowScale] until the row fits the plank.
         */
        fun pxOf(items: List<KitItem>, set: KitSet): FloatArray {
            fun base(f: KitFormat, row: Int) =
                if (row == 1 && set == KitSet.CARTS) min(f.mix(OBJ_H), f.fit(OBJ_W, OBJ_H)) else f.fit(OBJ_W, OBJ_H)
            val second = items.filter { it.row == 1 }.map { KitFormats.of(it.format) }
            val k = rowScale(second.map { it.w * base(it, 1) }, ROW_W, GAP)
            return FloatArray(items.size) { i ->
                val item = items[i]
                val f = KitFormats.of(item.format)
                if (item.row == 0) base(f, 0) else base(f, 1) * k
            }
        }

        /**
         * The mockup's PSP shelf (Lumines has no box art there: a placeholder, downloading) and one game of every case
         * format, its back's facts from the mockup's data.json where it has them (missing ones stay missing). Thumbnail
         * names are libretro's (the PSP shelf's checked against the repository's listing; one that isn't found shows the
         * placeholder, a missing screenshot a type-only back).
         */
        val ITEMS = listOf(
            KitItem("psp-0", "LocoRoco", "PSP", 0, PSP, "LocoRoco (USA) (En,Ja,Fr,De,Es,It,Nl,Pt,Sv,No,Da,Fi,Zh,Ko,Ru)"),
            KitItem("psp-1", "Patapon", "PSP", 0, PSP, "Patapon (USA)"),
            KitItem("psp-2", "Lumines: Puzzle Fusion", "PSP", 0, PSP, null),
            KitItem("psp-3", "Daxter", "PSP", 0, PSP, "Daxter (USA)"),
            KitItem("psp-4", "Wipeout Pure", "PSP", 0, PSP, "WipEout Pure (USA) (En,Fr,Es) (v1.04)"),
            KitItem("psp-5", "Crisis Core: Final Fantasy VII", "PSP", 0, PSP, "Crisis Core - Final Fantasy VII (USA)"),
            KitItem("psp-6", "God of War: Chains of Olympus", "PSP", 0, PSP, "God of War - Chains of Olympus (USA)"),
            KitItem("psp-7", "Persona 3 Portable", "PSP", 0, PSP, "Shin Megami Tensei - Persona 3 Portable (USA)"),
            KitItem("psp-8", "Metal Gear Solid: Peace Walker", "PSP", 0, PSP, "Metal Gear Solid - Peace Walker (USA) (En,Fr,Es) (v1.01)"),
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

        private const val SNES = "Nintendo - Super Nintendo Entertainment System"
        private const val NES = "Nintendo - Nintendo Entertainment System"
        private const val N64 = "Nintendo - Nintendo 64"
        private const val MD = "Sega - Mega Drive - Genesis"
        private const val GBA = "Nintendo - Game Boy Advance"
        private const val GB = "Nintendo - Game Boy"
        private const val GBC = "Nintendo - Game Boy Color"
        private const val SMS = "Sega - Master System - Mark III"

        private fun region(title: String, region: String) = BackFacts(title, region = region)

        /**
         * The mockup's SNES shelf (its first five, in its order) and one cartridge of every other format; the Game
         * Boy, Game Boy Color and Master System ones are not in the mockup. Regions from the mockup's data.json (the
         * sticker prints them; the Master System one has none, so one sticker shows without); thumbnail names
         * libretro's, unchecked (a miss shows the label's placeholder). The Mega Drive one is downloading.
         */
        val CART_ITEMS = listOf(
            KitItem("snes-44", "Super Mario World", "SNES", 0, SNES, "Super Mario World (USA)", region("Super Mario World", "USA")),
            KitItem("snes-45", "Super Metroid", "SNES", 0, SNES, "Super Metroid (Japan, USA) (En,Ja)", region("Super Metroid", "Japan, USA")),
            KitItem("snes-46", "The Legend of Zelda - A Link to the Past", "SNES", 0, SNES, "Legend of Zelda, The - A Link to the Past (USA)",
                region("The Legend of Zelda - A Link to the Past", "USA")),
            KitItem("snes-47", "Chrono Trigger", "SNES", 0, SNES, "Chrono Trigger (USA)", region("Chrono Trigger", "USA")),
            KitItem("snes-48", "EarthBound", "SNES", 0, SNES, "EarthBound (USA)", region("EarthBound", "USA")),
            KitItem("nes-117", "Super Mario Bros. 3", "NES", 1, NES, "Super Mario Bros. 3 (USA)", region("Super Mario Bros. 3", "USA")),
            KitItem("n64-82", "Super Mario 64", "N64", 1, N64, "Super Mario 64 (USA)", region("Super Mario 64", "USA")),
            KitItem("md-105", "Sonic The Hedgehog 2", "MD", 1, MD, "Sonic The Hedgehog 2 (World)", region("Sonic The Hedgehog 2", "World")),
            KitItem("gba-58", "Pokemon - Emerald Version", "GBA", 1, GBA, "Pokemon - Emerald Version (USA, Europe)",
                region("Pokemon - Emerald Version", "USA, Europe")),
            KitItem("gb-1", "Tetris", "GB", 1, GB, "Tetris (World) (Rev 1)", region("Tetris", "World")),
            KitItem("gbc-1", "Pokemon - Crystal Version", "GBC", 1, GBC, "Pokemon - Crystal Version (USA, Europe) (Rev 1)",
                region("Pokemon - Crystal Version", "USA, Europe")),
            KitItem("sms-1", "Alex Kidd in Miracle World", "SMS", 1, SMS, "Alex Kidd in Miracle World (USA, Europe)"),
        )
    }
}
