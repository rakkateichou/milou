package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sizes: the formats on the mockup's shelves, the prints' crops, type and texture sizes. */
class PrintLayoutTest {

    @Test
    fun `cases fit the shelf's 150 x 136 box as in the mockup`() {
        val psp = KitFormats.PSP.fit(150f, 136f)
        assertEquals(79.33f, KitFormats.PSP.dims(psp).w, 0.01f) // the PSP shelf shot's cases
        assertEquals(136f, KitFormats.PSP.dims(psp).h, 1e-4f)
        val ps2 = KitFormats.PS2.dims(KitFormats.PS2.fit(150f, 136f))
        assertEquals(96.63f, ps2.w, 0.01f)
        assertEquals(10.02f, ps2.d, 0.01f)
        assertEquals("depth at least 2.5 dp", 2.5f, KitFormats.PS2.dims(0.1f).d, 0f)
        assertEquals(KitFormats.GENERIC, KitFormats.of("nope"))
        assertEquals(KitFormats.GC, KitFormats.of("GC"))
    }

    @Test
    fun `art is cropped like CSS background-size cover`() {
        // A tall scan into a square: scaled to the width, centred vertically.
        val l = PrintLayout.cover(100f, 200f, 50f, 50f)
        assertEquals(0.5f, l[2], 1e-6f)
        assertEquals(0f, l[0], 1e-6f)
        assertEquals(-25f, l[1], 1e-6f)
        // Zoomed and placed at 64% down (the PS2 disc label crop).
        val z = PrintLayout.cover(100f, 100f, 50f, 50f, 1.16f, 0.5f, 0.64f)
        assertEquals(0.58f, z[2], 1e-6f)
        assertEquals((50f - 58f) * 0.5f, z[0], 1e-4f)
        assertEquals((50f - 58f) * 0.64f, z[1], 1e-4f)
    }

    @Test
    fun `spine type follows d-kit, within 2 to 30 dp`() {
        assertEquals(5f, PrintLayout.spineFont(10f), 1e-6f)
        assertEquals(6f, PrintLayout.spineFont(10f, big = true), 1e-6f)
        assertEquals(6.2f, PrintLayout.spineFont(10f, jewel = true), 1e-6f)
        assertEquals(2f, PrintLayout.spineFont(1f), 0f)
        assertEquals(30f, PrintLayout.spineFont(100f, big = true), 0f)
    }

    @Test
    fun `texture sizes follow the tier and stay within limits, keeping the aspect`() {
        val shelf = PrintLayout.textureSize(79.33f, 136f, 0)
        assertEquals(302, shelf[0]); assertEquals(517, shelf[1])
        val big = PrintLayout.textureSize(124.7f, 160f, 1)
        assertTrue(big[0] > shelf[0] && big[1] > shelf[1])
        val huge = PrintLayout.textureSize(400f, 200f, 1)
        assertEquals(1024, huge[0])
        assertTrue("half as tall (rounded up)", huge[1] in 512..513)
        val spine = PrintLayout.textureSize(2.5f, 136f, 0)
        assertEquals(16, spine[0])
    }

    @Test
    fun `discs have their hub and hole`() {
        assertEquals(21f, PrintLayout.hubMm(120f), 0f)
        assertEquals(17f, PrintLayout.hubMm(80f), 0f)
        assertEquals(7.5f, PrintLayout.HOLE_MM, 0f)
    }
}
