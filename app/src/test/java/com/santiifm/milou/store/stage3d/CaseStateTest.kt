package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/** A keep case's states and motion (d-kit.js `set()`, `target()`, `TIMES`), without Filament. */
class CaseStateTest {
    private val ms = 1_000_000L
    private val t0 = 10_000 * ms
    private val px = KitFormats.PS2.fit(150f, 136f)

    private fun rig(state: ObjState = ObjState.SHELF) = CaseRig(KitFormats.PS2, px).also { it.set(ObjLook(state), t0 - 5000 * ms) }

    private fun pose(r: CaseRig, at: Long) = RigPose().also { r.sample(at, it) }

    @Test
    fun `open swings the lid to -150 and lifts the disc out to its place`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.OPEN), t0)
        assertEquals(Timing.OPEN, r.lastTiming)
        val p = pose(r, t0 + 2000 * ms)
        assertEquals(-150f, p.lid, 1e-3f)
        assertEquals(r.w * 0.2f, p.mx, 1e-3f)
        assertEquals(-r.h * 0.2f, p.my, 1e-3f)
        assertEquals(r.d / 2 + r.h * 0.12f, p.mz, 1e-3f)
        assertEquals(-6f, p.mrx, 1e-3f)
        assertEquals(16f, p.mry, 1e-3f)
        assertEquals(r.w * 0.42f, p.tx, 1e-3f)
        assertEquals(-16f, p.ry, 1e-3f)
        assertTrue(p.mediumOut)
        assertFalse("at rest", r.sample(t0 + 2000 * ms, p))
    }

    @Test
    fun `the open is staged, the pose first, the lid after 110 ms, the disc after 300 ms`() {
        val r = rig(ObjState.FOCUS)
        val rest = r.medRest()
        r.set(ObjLook(ObjState.OPEN), t0)
        val p = pose(r, t0 + 100 * ms)
        assertEquals(0f, p.lid, 0f)
        assertEquals(rest[0], p.mx, 0f)
        assertNotEquals(-16f, p.ry)
        assertTrue(pose(r, t0 + 200 * ms).lid < 0f)
        assertEquals(rest[0], pose(r, t0 + 290 * ms).mx, 0f)
        assertTrue(pose(r, t0 + 400 * ms).mx > rest[0])
    }

    @Test
    fun `a close half-way through the open retargets at once from where it is`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.OPEN), t0)
        val half = t0 + 350 * ms
        val before = pose(r, half)
        assertTrue("the lid is swinging", before.lid < -5f && before.lid > -145f)
        r.set(ObjLook(ObjState.FOCUS), half)
        assertEquals("no staged delays", Timing.CLOSE.undelayed(), r.lastTiming)
        val after = pose(r, half)
        for ((a, b) in listOf(before.lid to after.lid, before.tx to after.tx, before.ry to after.ry, before.mx to after.mx, before.mz to after.mz)) {
            assertEquals("no jump", a, b, 1e-3f)
        }
        // Without the undelay the pose would hold for 120 ms and the lid for 60: both move within 40 ms.
        val soon = pose(r, half + 40 * ms)
        assertTrue("lid heads back", soon.lid > after.lid + 1f)
        assertTrue("pose heads back", abs(soon.tx) < abs(after.tx) - 0.5f)
        assertTrue("the disc is still out until the close has put it back", pose(r, half + 100 * ms).mediumOut)
        val end = pose(r, half + 2000 * ms)
        assertEquals(0f, end.lid, 1e-3f)
        assertFalse(end.mediumOut)
    }

    @Test
    fun `a close after the open has finished keeps its stages`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.OPEN), t0)
        r.set(ObjLook(ObjState.FOCUS), t0 + 2000 * ms)
        assertEquals(Timing.CLOSE, r.lastTiming)
        val p = pose(r, t0 + 2100 * ms)
        assertEquals("the pose waits 120 ms", r.w * 0.42f, p.tx, 1e-3f)
    }

    @Test
    fun `focus lifts the case toward the viewer, capped, and turns it to the middle`() {
        val r = rig()
        r.set(ObjLook(ObjState.FOCUS, aim = 1f), t0)
        assertEquals(Timing.MOVE, r.lastTiming)
        val p = pose(r, t0 + 1000 * ms)
        assertEquals(min(r.h * 0.26f, 30f), p.tz, 1e-3f)
        assertEquals(-min(r.h * 0.05f, 4f), p.ty, 1e-3f)
        assertEquals(-4f, p.rx, 1e-3f)
        assertEquals(14f - 16f, p.ry, 1e-3f)
        assertEquals(1.14f, p.shadowScale, 1e-3f)
    }

    @Test
    fun `a turn in the same state uses the turn timing, an unchanged look none`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.FOCUS, turn = 90f), t0)
        assertEquals(Timing.TURN, r.lastTiming)
        r.set(ObjLook(ObjState.FOCUS, turn = 90f), t0 + 1000 * ms)
        assertEquals(null, r.lastTiming)
    }

    @Test
    fun `the first look and reduced motion are instant`() {
        val r = CaseRig(KitFormats.PS2, px)
        r.set(ObjLook(ObjState.FOCUS), t0)
        assertEquals(Timing.ZERO, r.lastTiming)
        assertEquals(min(r.h * 0.26f, 30f), pose(r, t0).tz, 1e-3f)
        r.reduced = true
        r.set(ObjLook(ObjState.OPEN), t0 + 10 * ms)
        assertEquals(-150f, pose(r, t0 + 10 * ms).lid, 1e-3f)
        assertFalse(r.sample(t0 + 10 * ms, RigPose()))
    }

    @Test
    fun `the focus ring comes at once and fades out in 170 ms`() {
        val r = rig()
        r.set(ObjLook(ObjState.FOCUS), t0)
        assertEquals(1f, pose(r, t0).ringFront, 0f)
        r.set(ObjLook(ObjState.SHELF), t0 + 1000 * ms)
        val mid = pose(r, t0 + 1085 * ms).ringFront
        assertTrue(mid > 0f && mid < 1f)
        assertEquals(0f, pose(r, t0 + 1000 * ms + CaseRig.RING_FADE_MS * ms + ms).ringFront, 0f)
        r.set(ObjLook(ObjState.SPINE_FOCUS), t0 + 2000 * ms)
        assertEquals(1f, pose(r, t0 + 2000 * ms).ringSpine, 0f)
        assertEquals(0f, pose(r, t0 + 2000 * ms).ringFront, 0f)
    }

    @Test
    fun `the disc spins while downloading and finishes its turn when the download ends`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.OPEN, progress = 0.4f), t0)
        val p = RigPose()
        assertTrue(r.sample(t0 + 3750 * ms, p))
        assertEquals(180f, p.spin, 0.5f) // 1.5 s a turn
        r.set(ObjLook(ObjState.OPEN, progress = null), t0 + 3750 * ms)
        r.sample(t0 + 3750 * ms + 200 * ms, p)
        assertTrue("slows down to a full turn", p.spin > 180f && p.spin < 360f)
        val stop = 260 + 180 * 1.5f // ms
        assertFalse(r.sample(t0 + 3750 * ms + (stop.toLong() + 1) * ms, p))
        assertEquals(0f, p.spin, 0f)
    }

    @Test
    fun `reduced motion never spins the disc, so nothing draws once it is open`() {
        val r = rig(ObjState.FOCUS)
        r.reduced = true
        r.set(ObjLook(ObjState.OPEN, progress = 0.4f), t0)
        val p = RigPose()
        assertFalse(r.sample(t0, p))
        assertTrue("the disc is out", p.mediumOut)
        assertEquals(0f, p.spin, 0f)
        assertFalse(r.sample(t0 + 3000 * ms, p))
        assertEquals(0f, p.spin, 0f)
    }

    @Test
    fun `a queued download doesn't spin the disc, a forced spin does`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.OPEN, progress = 0.4f, queued = true), t0)
        val p = RigPose()
        assertFalse(r.sample(t0 + 3000 * ms, p))
        assertEquals(0f, p.spin, 0f)
        r.set(ObjLook(ObjState.OPEN, progress = 0.4f, queued = true, spin = true), t0 + 3000 * ms)
        assertTrue(r.sample(t0 + 3750 * ms, p))
        assertEquals(180f, p.spin, 0.5f)
    }

    @Test
    fun `a closed case never spins`() {
        val r = rig(ObjState.FOCUS)
        r.set(ObjLook(ObjState.FOCUS, progress = 0.4f), t0)
        val p = RigPose()
        assertFalse(r.sample(t0 + 3000 * ms, p))
        assertEquals(0f, p.spin, 0f)
    }
}
