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
    fun `a cartridge closes with the case's close, keeping its stages once the open has ended`() {
        val r = rig(KitFormats.SNES)
        r.set(ObjLook(ObjState.OPEN), t0)
        r.set(ObjLook(ObjState.FOCUS), t0 + 2000 * ms)
        assertEquals(Timing.CLOSE, r.lastTiming)
        // The pose waits for the close's 120 ms delay.
        assertEquals(r.h * 0.3f, pose(r, t0 + 2100 * ms).tz, 1e-3f)
    }

    @Test
    fun `a close that interrupts the open, and an open that interrupts that close, move at once from where they are`() {
        val r = rig(KitFormats.SNES)
        r.set(ObjLook(ObjState.OPEN), t0)
        val half = t0 + 120 * ms
        val before = pose(r, half)
        assertTrue("half-way lifted", before.tz > 1f && before.tz < r.h * 0.3f - 1f)
        r.set(ObjLook(ObjState.FOCUS), half)
        assertEquals("no staged delays", Timing.CLOSE.undelayed(), r.lastTiming)
        val after = pose(r, half)
        assertNoJump(before, after)
        // Without the undelay the pose would hold for the close's 120 ms: it heads back within 40.
        assertTrue("heads back down", pose(r, half + 40 * ms).tz < after.tz - 0.5f)

        val back = half + 100 * ms
        val b0 = pose(r, back)
        r.set(ObjLook(ObjState.OPEN), back)
        // The cartridge's open has no stages to drop.
        assertEquals(Timing.OPEN_CART, r.lastTiming)
        val b1 = pose(r, back)
        assertNoJump(b0, b1)
        assertTrue("lifts again at once", pose(r, back + 40 * ms).tz > b1.tz + 0.5f)
        val end = RigPose()
        assertFalse(r.sample(back + 641 * ms, end))
        assertEquals(r.h * 0.3f, end.tz, 1e-3f)
    }

    @Test
    fun `a cartridge that opens while downloading never spins, so its frames stop`() {
        for (f in KitFormats.CARTS) {
            val r = rig(f)
            r.set(ObjLook(ObjState.OPEN, progress = 0.4f), t0)
            val p = RigPose()
            assertFalse("${f.key} still drawing after the open", r.sample(t0 + 641 * ms, p))
            assertEquals(0f, p.spin, 0f)
            assertFalse(r.sample(t0 + 5000 * ms, p))
            assertEquals(0f, p.spin, 0f)
        }
    }

    private fun assertNoJump(a: RigPose, b: RigPose) {
        for ((x, y) in listOf(a.tz to b.tz, a.ty to b.ty, a.rx to b.rx, a.ry to b.ry, a.shadowOpacity to b.shadowOpacity)) {
            assertEquals("no jump", x, y, 1e-3f)
        }
    }
}
