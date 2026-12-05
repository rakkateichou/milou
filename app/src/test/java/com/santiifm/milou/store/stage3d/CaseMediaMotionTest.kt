package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an open shows and when (d-kit.css `--vI`, `--vM`: the inside from the open until the close has ended; the
 * medium once the lid has started to swing until the close has put it back), the lifted medium's shadow on the floor
 * (d-kit.js `apply()`), and where each medium lifts to (d-kit.js `target()`), at the mockup's timings.
 */
class CaseMediaMotionTest {
    private val ms = 1_000_000L
    private val t0 = 10_000 * ms

    private fun rig(f: KitFormat, state: ObjState = ObjState.FOCUS, mz: Float = 1f) =
        CaseRig(f, f.fit(150f, 136f), mz).also { it.set(ObjLook(state), t0 - 5000 * ms) }

    private fun pose(r: CaseRig, at: Long) = RigPose().also { r.sample(at, it) }

    @Test
    fun `the inside shows from the open, the medium once the lid swings`() {
        val r = rig(KitFormats.PS2)
        assertFalse(pose(r, t0).interior)
        assertFalse(pose(r, t0).mediumShown)
        r.set(ObjLook(ObjState.OPEN), t0)
        assertTrue(pose(r, t0).interior)
        // dL + 0.2 tL = 110 + 86 ms.
        assertFalse(pose(r, t0 + 195 * ms).mediumShown)
        assertTrue(pose(r, t0 + 197 * ms).mediumShown)
        assertTrue("still moving until the medium shows", r.sample(t0 + 150 * ms, RigPose()))
    }

    @Test
    fun `a close hides the medium once it is back and the inside once the close has ended`() {
        val r = rig(KitFormats.PS2)
        r.set(ObjLook(ObjState.OPEN), t0)
        val c = t0 + 2000 * ms
        r.set(ObjLook(ObjState.FOCUS), c)
        assertEquals(Timing.CLOSE, r.lastTiming)
        // dM + tM + dL = 0 + 260 + 60; all = 500.
        assertTrue(pose(r, c + 319 * ms).mediumShown)
        assertFalse(pose(r, c + 321 * ms).mediumShown)
        assertTrue(pose(r, c + 499 * ms).interior)
        val end = RigPose()
        assertFalse(r.sample(c + 501 * ms, end))
        assertFalse(end.interior)
    }

    @Test
    fun `an open that interrupts a close keeps the medium drawn`() {
        val r = rig(KitFormats.PS2)
        r.set(ObjLook(ObjState.OPEN), t0)
        val c = t0 + 2000 * ms
        r.set(ObjLook(ObjState.FOCUS), c)
        r.set(ObjLook(ObjState.OPEN), c + 100 * ms)
        for (t in 100L..400L step 20) assertTrue("at $t ms", pose(r, c + t * ms).mediumShown)
        // An open after the close has ended starts hidden again.
        r.set(ObjLook(ObjState.FOCUS), c + 3000 * ms)
        r.set(ObjLook(ObjState.OPEN), c + 4000 * ms)
        assertFalse(pose(r, c + 4000 * ms + 50 * ms).mediumShown)
    }

    @Test
    fun `instant changes show and hide at once`() {
        val r = rig(KitFormats.PS2)
        r.set(ObjLook(ObjState.OPEN), t0, instant = true)
        val p = pose(r, t0)
        assertTrue(p.interior)
        r.set(ObjLook(ObjState.FOCUS), t0 + ms, instant = true)
        val q = pose(r, t0 + ms)
        assertFalse(q.interior)
        assertFalse(q.mediumShown)
    }

    @Test
    fun `the lifted medium casts its shadow away from the light, fainter the higher it is`() {
        val r = rig(KitFormats.PS2)
        r.set(ObjLook(ObjState.OPEN), t0)
        val p = pose(r, t0 + 2000 * ms)
        val hgt = p.mz + r.d / 2 - 0.7f
        assertTrue(hgt > r.d * 0.9f)
        assertEquals(p.mx + hgt * 0.3f / 0.55f * 0.45f, p.mshX, 1e-3f)
        assertEquals(p.my + hgt * 0.78f / 0.55f * 0.45f, p.mshY, 1e-3f)
        assertEquals(1f + hgt / 260f, p.mshScale, 1e-4f)
        assertEquals((0.62f - hgt / 320f).coerceIn(0.22f, 0.55f), p.mshOpacity, 1e-4f)
        // Back in the case: no shadow.
        r.set(ObjLook(ObjState.FOCUS), t0 + 3000 * ms)
        assertEquals(0f, pose(r, t0 + 5000 * ms).mshOpacity, 0f)
        // It moves with the medium's timing: nothing before dM.
        val s = rig(KitFormats.PS2)
        s.set(ObjLook(ObjState.OPEN), t0)
        assertEquals(0f, pose(s, t0 + 290 * ms).mshOpacity, 0f)
        assertTrue(pose(s, t0 + 400 * ms).mshOpacity > 0f)
    }

    @Test
    fun `each medium lifts to its own place`() {
        // A CD in a jewel case rises rather than out to the side.
        val j = rig(KitFormats.PS1)
        j.set(ObjLook(ObjState.OPEN), t0)
        val jp = pose(j, t0 + 2000 * ms)
        assertEquals(j.w * 0.07f, jp.mx, 1e-3f)
        assertEquals(-j.h * 0.3f, jp.my, 1e-3f)
        // The UMD turns its window to the viewer while it downloads, its label otherwise.
        val u = rig(KitFormats.PSP)
        u.set(ObjLook(ObjState.OPEN, progress = 0.3f), t0)
        assertEquals(196f, pose(u, t0 + 2000 * ms).mry, 1e-3f)
        u.set(ObjLook(ObjState.OPEN), t0 + 3000 * ms)
        assertEquals(16f, pose(u, t0 + 5000 * ms).mry, 1e-3f)
        // A card comes well forward; zoomed (a page), twice the size and higher.
        val c = rig(KitFormats.NDS)
        c.set(ObjLook(ObjState.OPEN), t0)
        val cp = pose(c, t0 + 2000 * ms)
        assertEquals(c.d / 2 + c.h * 0.55f, cp.mz, 1e-3f)
        assertEquals(1f, cp.msc, 1e-4f)
        val z = rig(KitFormats.VITA, mz = 2f)
        z.set(ObjLook(ObjState.OPEN, zoom = 1f), t0)
        val zp = pose(z, t0 + 2000 * ms)
        assertEquals(z.d / 2 + z.h * 0.4f, zp.mz, 1e-3f)
        assertEquals("built twice as large, shown at 2 x zoom", 1f, zp.msc, 1e-4f)
        assertEquals("its shadow as large as the shown medium", 2f * (1f + (zp.mz + z.d / 2 - 0.7f) / 260f), zp.mshScale, 1e-3f)
    }

    @Test
    fun `the media rest where d-kit puts them`() {
        val px = 1.2f
        val d = KitFormats.PSP.d * px
        assertEquals(-d / 2 + 0.7f + 4.2f / 2 * px, CaseRig(KitFormats.PSP, px).medRest()[2], 1e-4f)
        val n = CaseRig(KitFormats.NDS, px)
        assertEquals(n.w * 0.2f, n.medRest()[0], 1e-4f)
        assertEquals(-n.h * 0.14f, n.medRest()[1], 1e-4f)
        assertEquals(7f * px, CaseRig(KitFormats.DC, px).medRest()[0], 1e-4f)
    }
}
