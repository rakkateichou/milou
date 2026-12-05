package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Outlines and the download fill's split of the cover (grey above the line, colour below). */
class OutlineTest {
    private val w = 96.6f
    private val h = 136f
    private val r = 3.6f
    private val outline = Outline.roundedRect(w, h, r, seg = 7)

    @Test
    fun `a rounded rectangle is clockwise on screen with the area of its rounded corners`() {
        val area = Outline.area(outline)
        assertTrue(area > 0f)
        val exact = w * h - (4 - Math.PI.toFloat()) * r * r
        assertEquals(exact, area, 0.5f)
        val b = Outline.bounds(outline)
        assertEquals(0f, b[0], 1e-4f); assertEquals(0f, b[1], 1e-4f)
        assertEquals(w, b[2], 1e-4f); assertEquals(h, b[3], 1e-4f)
    }

    @Test
    fun `the fill line rises with the progress`() {
        assertEquals(h, ProgressFill.lineY(h, 0f), 0f)
        assertEquals(h * 0.38f, ProgressFill.lineY(h, 0.62f), 1e-3f)
        assertEquals(0f, ProgressFill.lineY(h, 1.5f), 0f)
    }

    @Test
    fun `the split cuts the cover at the line, both parts clockwise, nothing lost`() {
        for (p in listOf(0.1f, 0.37f, 0.62f, 0.99f)) {
            val (grey, colour) = ProgressFill.split(outline, h, p)
            val y = ProgressFill.lineY(h, p)
            assertEquals(Outline.area(outline), Outline.area(grey) + Outline.area(colour), 0.05f)
            assertTrue(Outline.area(grey) > 0f && Outline.area(colour) > 0f)
            assertEquals(y, Outline.bounds(grey)[3], 1e-3f)
            assertEquals(y, Outline.bounds(colour)[1], 1e-3f)
            assertEquals("the colour part is p of the height", w * h * p, Outline.area(colour), w * h * 0.01f)
        }
    }

    @Test
    fun `no download left is all colour, none done is all grey`() {
        val (g1, c1) = ProgressFill.split(outline, h, 1f)
        assertTrue(g1.isEmpty())
        assertEquals(Outline.area(outline), Outline.area(c1), 1e-2f)
        val (g0, c0) = ProgressFill.split(outline, h, 0f)
        assertTrue(c0.isEmpty())
        assertEquals(Outline.area(outline), Outline.area(g0), 1e-2f)
    }
}
