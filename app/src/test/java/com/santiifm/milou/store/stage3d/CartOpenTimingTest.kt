package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cartridge opens by lifting toward the viewer and turning (d-kit.js `target()` for a cart: tz .3 H, ty -.1 H, rx
 * -7, ry 344; the shadow at .35, spread 1.3) in 640 ms (TIMES.openCart: no lid, no medium), and closes with the
 * case's close. Every cartridge format the same way.
 */
class CartOpenTimingTest {
    private val ms = 1_000_000L
    private val t0 = 10_000 * ms

    private fun rig(f: KitFormat) = CaseRig(f, f.fit(150f, 136f)).also { it.set(ObjLook(ObjState.FOCUS), t0 - 5000 * ms) }

    private fun pose(r: CaseRig, at: Long) = RigPose().also { r.sample(at, it) }

    @Test
    fun `a cartridge opens in 640 ms, lifted and turned`() {
        for (f in KitFormats.CARTS) {
            val r = rig(f)
            r.set(ObjLook(ObjState.OPEN), t0)
            assertEquals(f.key, Timing.OPEN_CART, r.lastTiming)
            assertEquals(640L, Timing.OPEN_CART.all)
            assertTrue("${f.key} still moving at 600 ms", r.sample(t0 + 600 * ms, RigPose()))
            val mid = pose(r, t0 + 320 * ms)
            assertTrue("${f.key} half-way lifted", mid.tz > 0f && mid.tz < r.h * 0.3f)
            val end = RigPose()
            assertFalse("${f.key} still at 641 ms", r.sample(t0 + 641 * ms, end))
            assertEquals(r.h * 0.3f, end.tz, 1e-3f)
            assertEquals(-r.h * 0.1f, end.ty, 1e-3f) // CSS units: -.1 H is up
            assertEquals(0f, end.tx, 0f)
            assertEquals(-7f, end.rx, 1e-4f)
            assertEquals(344f, end.ry, 1e-4f)
            assertEquals(0.35f, end.shadowOpacity, 1e-4f)
            assertEquals(1.3f, end.shadowScale, 1e-4f)
            // No lid swings (a cartridge has no inside or medium to show: CartridgeObject3d draws neither).
            assertEquals(0f, end.lid, 0f)
            assertEquals(0f, pose(r, t0 + 320 * ms).lid, 0f)
        }
    }

    @Test
    fun `a case opens in 700 ms, so the cartridge's timing is its own`() {
        val r = rig(KitFormats.PS2)
        r.set(ObjLook(ObjState.OPEN), t0)
        assertEquals(Timing.OPEN, r.lastTiming)
        assertEquals(700L, Timing.OPEN.all)
    }

    @Test
    fun `a cartridge closes with the case's close, and a close interrupted by an open lifts at once`() {
        val r = rig(KitFormats.SNES)
        r.set(ObjLook(ObjState.OPEN), t0)
        val c = t0 + 2000 * ms
        r.set(ObjLook(ObjState.FOCUS), c)
        assertEquals(Timing.CLOSE, r.lastTiming)
        r.set(ObjLook(ObjState.OPEN), c + 100 * ms)
        assertEquals(Timing.OPEN_CART.undelayed(), r.lastTiming)
        assertFalse(r.sample(c + 100 * ms + 641 * ms, RigPose()))
    }
}
