package com.santiifm.milou.store.stage3d

import kotlin.math.max
import kotlin.math.min

/** Where an object is (d-kit.js `STATES`). */
enum class ObjState { SHELF, SPINE, FOCUS, SPINE_FOCUS, OPEN }

/**
 * What the store asks of an object (d-kit.js `Obj.s`): its [state]; [turn] in degrees on top of the state's own
 * angle (the turntable); [aim] -1..1 (where a focused object stands on screen, it turns toward the middle); the
 * download ([progress] 0..1 or null, [queued]); [spin] forcing the medium's spin on or off (null: it spins while
 * downloading); [dim] (shelves out of focus); [zoom] (a page shows a small medium larger once it is out; 0 = off).
 */
data class ObjLook(
    val state: ObjState = ObjState.SHELF,
    val turn: Float = 0f,
    val aim: Float = 0f,
    val progress: Float? = null,
    val queued: Boolean = false,
    val spin: Boolean? = null,
    val dim: Boolean = false,
    val zoom: Float = 0f,
)

/**
 * One frame of an object's motion, in the mockup's CSS units (dp, degrees, y down), as d-kit.js writes them into
 * its CSS variables: the pose (`--tx`..`--rz`), the lid's hinge angle, the medium (`--mx`..`--msc`), the contact
 * shadow's opacity and spread, the medium's spin angle, the opacity of the focus rings on the front and spine, the
 * medium's shadow on the tray floor (`--msx`..`--mso`, from the floor's centre), and what is drawn at all: the inside
 * of the case (`.d3-int`) and the medium (`.d3-med`).
 */
class RigPose {
    var tx = 0f; var ty = 0f; var tz = 0f; var rx = 0f; var ry = 0f; var rz = 0f
    var lid = 0f
    var mx = 0f; var my = 0f; var mz = 0f; var mrx = 0f; var mry = 0f; var msc = 1f
    var shadowOpacity = 0.9f; var shadowScale = 1f
    var spin = 0f
    var ringFront = 0f; var ringSpine = 0f
    var mediumOut = false
    var mshX = 0f; var mshY = 0f; var mshScale = 1f; var mshOpacity = 0f
    var interior = false
    var mediumShown = false
}

/**
 * The motion of one object of the kit, d-kit.js `Obj.set()` / `target()` / `apply()` without the DOM: every change
 * of [ObjLook] picks the kit's timing (move, turn, open, close, or none when only the print changed), drops the
 * staged delays when it comes while the last change is still running ("a press during a running open/close
 * retargets at once"), and retargets every channel from where it is now. [sample] gives the frame's pose and whether
 * anything still moves. Pure Kotlin: the 3D object ([GameObject3d]) only turns the pose into transforms.
 *
 * [px] is dp per mm; [mz] builds the medium that many times larger (a page that zooms it gets a sharp print), so it
 * is scaled down by [mz] everywhere else.
 */
class CaseRig(val format: KitFormat, val px: Float, val mz: Float = 1f) {
    val w: Float = format.w * px
    val h: Float = format.h * px
    val d: Float = max(2.5f, format.d * px)
    private val cart = format.kind == ObjectKind.CART

    var look = ObjLook()
        private set

    /** Reduced motion (`ANIMATOR_DURATION_SCALE` 0, or a test's screenshot mode): every change is instant, no spin. */
    var reduced = false

    private var applied = false
    private var t0 = 0L
    private var tAll = 0L
    private var lastTargets: FloatArray? = null

    /** The timing the last change used (null: it moved nothing). For tests and the viewer. */
    var lastTiming: Timing? = null
        private set

    private val tx = Tween(0f); private val ty = Tween(0f); private val tz = Tween(0f)
    private val rx = Tween(0f); private val ry = Tween(0f); private val rz = Tween(0f)
    private val lid = Tween(0f)
    private val mx = Tween(0f); private val my = Tween(0f); private val mzT = Tween(0f)
    private val mrx = Tween(0f); private val mry = Tween(0f); private val msc = Tween(1f / mz)
    private val so = Tween(0.9f); private val ss = Tween(1f)
    private val ringF = Tween(0f); private val ringS = Tween(0f)
    private val mshX = Tween(0f); private val mshY = Tween(0f); private val mshS = Tween(1f); private val mshO = Tween(0f)
    private val pose = listOf(tx, ty, tz, rx, ry, rz, so, ss)
    private val medium = listOf(mx, my, mzT, mrx, mry, msc)
    private val all = pose + lid + medium + ringF + ringS + mshX + mshY + mshS + mshO

    // The medium is out of the case while open and until a close has put it back (d-kit.js `is-out`).
    private var outUntil = 0L

    // What is drawn (d-kit.css visibility, delayed by --vI and --vM): the inside of the case from the start of an open
    // until a close has ended; the medium from when the lid has started to swing until a close has put it back.
    private var interiorUntil = 0L
    private var shownFrom = Long.MAX_VALUE

    // The medium's spin (d-kit.js `d3spin`, 1.5 s a turn, only while it is out): running since spinStart, or
    // finishing its turn after the download ended (spinStop).
    private var spinStart = -1L
    private var stopFrom = 0f
    private var stopT0 = 0L
    private var stopDur = 0L

    init {
        val r = medRest()
        mx.snap(r[0]); my.snap(r[1]); mzT.snap(r[2])
    }

    /** d-kit.js `set()` + `apply()`: the object takes [next] from [nowNanos] on ([instant]: no motion). */
    fun set(next: ObjLook, nowNanos: Long, instant: Boolean = false) {
        val prev = if (applied) look.state else null
        val wasShown = applied && isOut(nowNanos) && nowNanos >= shownFrom
        look = next
        val open = next.state == ObjState.OPEN
        val wasOpen = prev == ObjState.OPEN
        val t = targets()
        val moved = lastTargets?.contentEquals(t) != true
        lastTargets = t
        var timing: Timing? = when {
            reduced || instant || prev == null -> Timing.ZERO
            open && !wasOpen -> if (cart) Timing.OPEN_CART else Timing.OPEN
            !open && wasOpen -> Timing.CLOSE
            prev == next.state -> if (moved) Timing.TURN else null
            else -> Timing.MOVE
        }
        if (timing != null && timing != Timing.ZERO && nowNanos - t0 < tAll * MS) timing = timing.undelayed()
        if (timing != null && (prev != next.state || timing == Timing.ZERO)) { t0 = nowNanos; tAll = timing.all }
        lastTiming = timing
        if (timing != null) {
            val tm = timing
            fun p(tw: Tween, v: Float) = if (tm == Timing.ZERO) tw.snap(v) else tw.set(v, nowNanos, tm.tP, tm.dP, Ease.POSE)
            fun l(tw: Tween, v: Float) = if (tm == Timing.ZERO) tw.snap(v) else tw.set(v, nowNanos, tm.tL, tm.dL, Ease.LID)
            fun m(tw: Tween, v: Float) = if (tm == Timing.ZERO) tw.snap(v) else tw.set(v, nowNanos, tm.tM, tm.dM, Ease.MEDIUM)
            p(tx, t[0]); p(ty, t[1]); p(tz, t[2]); p(rx, t[3]); p(ry, t[4]); p(rz, t[5])
            l(lid, t[6])
            m(mx, t[7]); m(my, t[8]); m(mzT, t[9]); m(mrx, t[10]); m(mry, t[11]); m(msc, t[12])
            p(so, t[13]); p(ss, t[14])
            m(mshX, t[15]); m(mshY, t[16]); m(mshS, t[17]); m(mshO, t[18])
            // The medium shows once the lid has started to swing (never through the closed lid) and stays out until
            // the close has put it back; the inside shows while open and until the close has ended.
            if (open) {
                // An open that interrupts a close finds the medium still out: it stays drawn.
                if (!wasOpen && !wasShown) shownFrom = nowNanos + ((tm.dL + 0.2f * tm.tL) * MS).toLong()
                outUntil = Long.MAX_VALUE
                interiorUntil = Long.MAX_VALUE
            } else if (wasOpen) {
                outUntil = if (tm == Timing.ZERO) 0L else nowNanos + (tm.dM + tm.tM + tm.dL) * MS
                interiorUntil = if (tm == Timing.ZERO) 0L else nowNanos + tm.all * MS
            }
        }
        // Focus rings: on the new object at once; the one that loses the focus fades out in 170 ms.
        ring(ringF, prev == ObjState.FOCUS, next.state == ObjState.FOCUS, timing, nowNanos)
        ring(ringS, prev == ObjState.SPINE_FOCUS, next.state == ObjState.SPINE_FOCUS, timing, nowNanos)
        // A download that ends while the medium is out: it finishes its turn and slows down instead of snapping to 0.
        val spinOn = spinWanted()
        if (spinOn && isOut(nowNanos) && spinStart < 0) { spinStart = nowNanos; stopDur = 0 }
        else if (!spinOn && spinStart >= 0) {
            stopFrom = spinAngle(nowNanos)
            stopT0 = nowNanos
            stopDur = ((260 + (360 - stopFrom) * 1.5f).toLong()) * MS
            spinStart = -1
        }
        applied = true
    }

    private fun ring(tw: Tween, was: Boolean, now: Boolean, timing: Timing?, nowNanos: Long) {
        when {
            now -> tw.snap(1f)
            was && timing != null && timing != Timing.ZERO -> tw.set(0f, nowNanos, RING_FADE_MS, 0, Ease.CSS_EASE)
            was -> tw.snap(0f)
        }
    }

    private fun spinWanted(): Boolean =
        !cart && !reduced && (look.spin ?: (look.progress != null && !look.queued))

    private fun isOut(nowNanos: Long) = look.state == ObjState.OPEN || nowNanos < outUntil

    private fun interiorAt(nowNanos: Long) = look.state == ObjState.OPEN || nowNanos < interiorUntil

    private fun spinAngle(nowNanos: Long): Float =
        if (spinStart < 0) 0f else ((maxOf(nowNanos, spinStart) - spinStart) / SPIN_TURN_NANOS * 360f) % 360f

    /** The pose at [nowNanos] into [out]; true while anything still moves. */
    fun sample(nowNanos: Long, out: RigPose): Boolean {
        out.tx = tx.value(nowNanos); out.ty = ty.value(nowNanos); out.tz = tz.value(nowNanos)
        out.rx = rx.value(nowNanos); out.ry = ry.value(nowNanos); out.rz = rz.value(nowNanos)
        out.lid = lid.value(nowNanos)
        out.mx = mx.value(nowNanos); out.my = my.value(nowNanos); out.mz = mzT.value(nowNanos)
        out.mrx = mrx.value(nowNanos); out.mry = mry.value(nowNanos); out.msc = msc.value(nowNanos)
        out.shadowOpacity = so.value(nowNanos) * (if (look.dim) 0.8f else 1f)
        out.shadowScale = ss.value(nowNanos)
        out.ringFront = ringF.value(nowNanos); out.ringSpine = ringS.value(nowNanos)
        out.mshX = mshX.value(nowNanos); out.mshY = mshY.value(nowNanos)
        out.mshScale = mshS.value(nowNanos); out.mshOpacity = mshO.value(nowNanos)
        val outNow = isOut(nowNanos)
        out.mediumOut = outNow
        out.mediumShown = outNow && nowNanos >= shownFrom
        out.interior = interiorAt(nowNanos)
        var spinning = false
        if (!outNow) {
            spinStart = -1; stopDur = 0; out.spin = 0f
        } else if (spinStart >= 0) {
            out.spin = spinAngle(nowNanos); spinning = true
        } else if (stopDur > 0) {
            val k = (maxOf(nowNanos, stopT0) - stopT0).toFloat() / stopDur
            if (k >= 1f) { stopDur = 0; out.spin = 0f }
            else { out.spin = stopFrom + (360f - stopFrom) * Ease.SPIN_STOP.at(k); spinning = true }
        } else out.spin = 0f
        return spinning || all.any { it.running(nowNanos) } || (outUntil != Long.MAX_VALUE && nowNanos < outUntil) ||
            (interiorUntil != Long.MAX_VALUE && nowNanos < interiorUntil) || (outNow && nowNanos < shownFrom)
    }

    /**
     * d-kit.js `target()`: the pose (tx ty tz rx ry rz), the lid, the medium (x y z rx ry scale), the shadow (opacity,
     * spread) and the medium's shadow on the floor (x, y from the floor's centre, scale, opacity; d-kit.js `apply()`)
     * for the current look.
     */
    private fun targets(): FloatArray {
        val s = look
        var ptx = 0f; var pty = 0f; var ptz = 0f; var prx = 0f; var pry = 0f; val prz = 0f
        var lidA = 0f; var sO = 0.9f; var sS = 1f
        when (s.state) {
            ObjState.SPINE -> pry = 90f
            ObjState.SPINE_FOCUS -> { pry = 90f; ptz = max(w, h) * 0.12f; pty = -h * 0.02f; sO = 0.7f; sS = 1.06f }
            // The lift is capped for tall objects, so a focused case never reaches the shelf's title above it.
            ObjState.FOCUS -> {
                ptz = min(h * 0.26f, 30f); pty = -min(h * 0.05f, 4f); prx = -4f
                pry = 14f - s.aim.coerceIn(-1f, 1f) * 16f; sO = 0.6f; sS = 1.14f
            }
            ObjState.OPEN -> {
                if (cart) { ptz = h * 0.3f; pty = -h * 0.1f; prx = -7f; pry = 360f - 16f }
                else { ptx = w * 0.42f; ptz = h * 0.16f; pty = -h * 0.02f; prx = -3f; pry = -16f; lidA = -150f }
                sO = 0.35f; sS = 1.3f
            }
            ObjState.SHELF -> Unit
        }
        pry += s.turn
        var m = floatArrayOf(0f, 0f, 0f, 0f, 0f)
        if (!cart) {
            val r = medRest()
            m = floatArrayOf(r[0], r[1], r[2], 0f, 0f)
            if (s.state == ObjState.OPEN) {
                val dl = s.progress != null
                m = when (format.medium) {
                    // A CD in a jewel case nearly fills its width: it rises rather than out to the side.
                    MediumKind.DISC -> if (format.kind == ObjectKind.JEWEL) floatArrayOf(w * 0.07f, -h * 0.3f, d / 2 + h * 0.12f, -6f, 16f)
                    else floatArrayOf(w * 0.2f, -h * 0.2f, d / 2 + h * 0.12f, -6f, 16f)
                    MediumKind.UMD -> floatArrayOf(w * 0.12f, -h * 0.22f, d / 2 + h * 0.16f, -6f, if (dl) 196f else 16f)
                    MediumKind.CARD -> if (s.zoom > 0f) floatArrayOf(w * 0.2f, -h * 0.34f, d / 2 + h * 0.4f, -10f, 20f)
                    else floatArrayOf(w * 0.02f, -h * 0.1f, d / 2 + h * 0.55f, -12f, 24f)
                    MediumKind.NONE -> m
                }
            }
        }
        var sc = 1f / mz
        if (!cart && s.state == ObjState.OPEN && s.zoom > 0f) {
            val k = when (format.medium) { MediumKind.CARD -> 2f; MediumKind.UMD -> 1.3f; else -> 1f }
            sc = k * s.zoom / mz
        }
        // The lifted medium's shadow on the tray floor: away from the light, softer and fainter the higher it is.
        val msh = if (cart || format.medium == MediumKind.NONE) floatArrayOf(0f, 0f, 1f, 0f) else {
            val hgt = max(0f, m[2] + d / 2 - 0.7f)
            val up = s.state == ObjState.OPEN && hgt > d * 0.9f
            floatArrayOf(
                m[0] + hgt * LIGHT_X * MSH_K,
                m[1] + hgt * LIGHT_Y * MSH_K,
                mz * sc * (1 + hgt / 260f),
                if (up) (0.62f - hgt / 320f).coerceIn(0.22f, 0.55f) else 0f,
            )
        }
        return floatArrayOf(ptx, pty, ptz, prx, pry, prz, lidA, m[0], m[1], m[2], m[3], m[4], sc, sO, sS,
            msh[0], msh[1], msh[2], msh[3])
    }

    /** d-kit.js `medRest()`: where the medium sits in the closed case (dp from the case centre, CSS axes). */
    fun medRest(): FloatArray = when (format.medium) {
        MediumKind.DISC -> floatArrayOf((if (format.kind == ObjectKind.JEWEL) 7f else 2.5f) * px, 0f, -d / 2 + 1.9f)
        MediumKind.UMD -> floatArrayOf(3f * px, 0f, -d / 2 + 0.7f + max(1.2f, 2.1f * px))
        MediumKind.CARD -> floatArrayOf(w * 0.2f, -h * 0.14f, -d / 2 + 0.7f + max(1f, 1.9f * px))
        MediumKind.NONE -> floatArrayOf(0f, 0f, 0f)
    }

    companion object {
        private const val MS = 1_000_000L
        const val RING_FADE_MS = 170L
        const val SPIN_TURN_NANOS = 1.5e9f

        // d-kit.js LIGHT = normalize(-0.3, -0.78, 0.55): a shadow falls -L.x / L.z right and -L.y / L.z down per dp of
        // height, times .45.
        const val LIGHT_X = 0.3f / 0.55f
        const val LIGHT_Y = 0.78f / 0.55f
        const val MSH_K = 0.45f
    }
}
