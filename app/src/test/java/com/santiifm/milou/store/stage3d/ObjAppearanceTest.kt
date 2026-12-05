package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an object shows for its look apart from the motion (d-kit.js `set()`, `tierNow()`, d-kit.css's download
 * styles): the rules GameObject3d and CartridgeObject3d follow, without Filament.
 */
class ObjAppearanceTest {
    private val plain = floatArrayOf(0.2f, 0.3f, 0.4f, 0.9f)

    @Test
    fun `tier 2 is asked for once, by the first look that opens or turns the object`() {
        val a = ObjAppearance()
        assertFalse(a.set(ObjLook(ObjState.SHELF)).full)
        assertFalse(a.set(ObjLook(ObjState.FOCUS)).full)
        assertFalse("a whole turn shows the front again", a.set(ObjLook(ObjState.FOCUS, turn = 360f)).full)
        assertFalse(a.set(ObjLook(ObjState.FOCUS, turn = -720f)).full)
        assertFalse(a.full)
        assertTrue(a.set(ObjLook(ObjState.FOCUS, turn = 90f)).full)
        assertTrue(a.full)
        // Once: no other look asks again.
        assertFalse(a.set(ObjLook(ObjState.OPEN)).full)
        assertFalse(a.set(ObjLook(ObjState.FOCUS, turn = 180f)).full)
        assertFalse(a.takeFull())

        val open = ObjAppearance()
        assertTrue(open.set(ObjLook(ObjState.OPEN)).full)
        assertTrue(ObjAppearance().set(ObjLook(ObjState.SPINE, turn = 45f)).full)
    }

    @Test
    fun `a turntable asks for tier 2 up front, and a look that needs it then asks for nothing`() {
        val a = ObjAppearance()
        assertTrue(a.takeFull())
        assertFalse(a.takeFull())
        assertFalse(a.set(ObjLook(ObjState.OPEN)).full)
    }

    @Test
    fun `the fill follows the progress, none while queued, and a rebuild only when it moves`() {
        val a = ObjAppearance()
        assertFalse(a.set(ObjLook()).refill)
        assertNull(a.fill)
        assertTrue(a.set(ObjLook(progress = 0.4f)).refill)
        assertEquals(0.4f, a.fill!!, 0f)
        assertFalse("the same progress", a.set(ObjLook(ObjState.FOCUS, progress = 0.4f)).refill)
        assertTrue(a.set(ObjLook(progress = 1.5f)).refill)
        assertEquals(1f, a.fill!!, 0f)
        assertTrue("queued: no fill yet", a.set(ObjLook(progress = 0.4f, queued = true)).refill)
        assertNull(a.fill)
        assertFalse(a.set(ObjLook(queued = true)).refill)
        assertTrue(a.set(ObjLook(progress = 0f)).refill)
        assertEquals(0f, a.fill!!, 0f)
        assertTrue(a.set(ObjLook()).refill)
        assertNull(a.fill)
    }

    @Test
    fun `the main print is plain until it is on, then white, muted while queued on a shelf`() {
        val a = ObjAppearance()
        a.set(ObjLook())
        assertArrayEquals("plain, opaque", floatArrayOf(0.2f, 0.3f, 0.4f, 1f), a.tint(plain), 0f)
        a.printed = true
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f), a.tint(plain), 0f)
        a.set(ObjLook(queued = true))
        assertArrayEquals(floatArrayOf(0.8f, 0.8f, 0.8f, 1f), a.tint(plain), 0f)
        a.set(ObjLook(ObjState.SPINE, queued = true))
        assertArrayEquals(floatArrayOf(0.8f, 0.8f, 0.8f, 1f), a.tint(plain), 0f)
        // Under the cursor or open: full colour (d-kit.css `.is-q.is-focus`, `.is-q.is-open`).
        a.set(ObjLook(ObjState.FOCUS, queued = true))
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f), a.tint(plain), 0f)
        a.set(ObjLook(ObjState.OPEN, queued = true))
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f), a.tint(plain), 0f)
    }

    @Test
    fun `a print that arrives after a queued look shows muted`() {
        // The store makes an object already queued; its cover comes in later and nothing sets the look again.
        val a = ObjAppearance()
        a.set(ObjLook(queued = true))
        assertArrayEquals(floatArrayOf(0.2f, 0.3f, 0.4f, 1f), a.tint(plain), 0f)
        a.printed = true
        assertArrayEquals(floatArrayOf(0.8f, 0.8f, 0.8f, 1f), a.tint(plain), 0f)
    }

    @Test
    fun `the veil covers the part still to download from the top, all of it and lighter while queued`() {
        val a = ObjAppearance()
        a.set(ObjLook())
        assertNull("no download", a.veil(100f))
        a.set(ObjLook(progress = 0.25f))
        assertEquals(ObjAppearance.Veil(75f, 0.7f), a.veil(100f))
        a.set(ObjLook(queued = true))
        assertEquals(ObjAppearance.Veil(100f, 0.32f), a.veil(100f))
        a.set(ObjLook(progress = 0.6f, queued = true))
        assertEquals(ObjAppearance.Veil(100f, 0.32f), a.veil(100f))
        a.set(ObjLook(progress = 1f))
        assertNull("done", a.veil(100f))
        a.set(ObjLook(progress = 0.995f))
        assertNull("less than a hundredth of a dp", a.veil(1f))
        assertEquals(ObjAppearance.Veil(0.5f, 0.7f).alpha, a.veil(100f)!!.alpha, 0f)
        a.set(ObjLook(progress = -1f))
        assertEquals(ObjAppearance.Veil(100f, 0.7f), a.veil(100f))
    }

    @Test
    fun `the progress rings show while downloading or queued, with the medium out`() {
        val a = ObjAppearance()
        a.set(ObjLook(ObjState.OPEN))
        assertFalse(a.ringsOn(mediumShown = true))
        a.set(ObjLook(ObjState.OPEN, progress = 0.3f))
        assertTrue(a.ringsOn(mediumShown = true))
        assertFalse("not through the closed lid", a.ringsOn(mediumShown = false))
        assertEquals(0.3f, a.ringPart, 0f)
        a.set(ObjLook(ObjState.OPEN, progress = 0.3f, queued = true))
        assertTrue("queued: an empty ring", a.ringsOn(mediumShown = true))
        assertEquals(0f, a.ringPart, 0f)
        a.set(ObjLook(ObjState.OPEN, queued = true))
        assertTrue(a.ringsOn(mediumShown = true))
    }

    @Test
    fun `the grey copies are asked for when a download starts and let go of when it ends`() {
        val a = ObjAppearance()
        fun step(look: ObjLook) = a.set(look).let { it.greyOn to it.greyOff }
        assertEquals(false to false, step(ObjLook()))
        assertFalse(a.grey)
        assertEquals("queued: ready for the download", true to false, step(ObjLook(queued = true)))
        assertTrue(a.grey)
        assertEquals("still wanted, not asked again", false to false, step(ObjLook(progress = 0.1f)))
        assertEquals(false to false, step(ObjLook(ObjState.OPEN, progress = 0.5f)))
        assertEquals("done", false to true, step(ObjLook(ObjState.OPEN)))
        assertFalse(a.grey)
        assertEquals(false to false, step(ObjLook()))
        assertEquals("the next download", true to false, step(ObjLook(progress = 0f)))
        assertEquals("cancelled", false to true, step(ObjLook()))
    }

    @Test
    fun `the medium's shadow shows once its print is on, with the inside, while it isn't see-through`() {
        assertTrue(ObjAppearance.mediumShadowOn(printed = true, interior = true, opacity = 0.4f))
        assertFalse(ObjAppearance.mediumShadowOn(printed = false, interior = true, opacity = 0.4f))
        assertFalse(ObjAppearance.mediumShadowOn(printed = true, interior = false, opacity = 0.4f))
        assertFalse(ObjAppearance.mediumShadowOn(printed = true, interior = true, opacity = 0.001f))
        assertTrue(ObjAppearance.mediumShadowOn(printed = true, interior = true, opacity = 0.0011f))
    }
}
