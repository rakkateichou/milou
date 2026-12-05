package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The turntable's drag (d-kit.js `drag()`): 0.75 degrees per dp, settling on a quarter turn, a little momentum. */
class TurnDragTest {
    private val drag = TurnDrag()

    @Test
    fun `a touch that never moves 6 dp sideways is a tap`() {
        assertTrue(drag.down(100f, 50f, 0, 0f))
        assertNull(drag.move(104f, 52f, 50))
        assertNull(drag.up(0f))
        assertFalse(drag.moved)
    }

    @Test
    fun `dragging turns 0,75 degrees per dp from where it was`() {
        drag.down(100f, 50f, 0, 90f)
        assertEquals(90f + 30f, drag.move(140f, 50f, 5000)!!, 1e-4f)
        assertEquals(90f - 15f, drag.move(80f, 50f, 10000)!!, 1e-4f)
        assertTrue(drag.moved)
    }

    @Test
    fun `a slow release settles on the nearest quarter turn`() {
        drag.down(0f, 0f, 0, 0f)
        val t = drag.move(40f, 0f, 10_000)!! // 30 degrees, slowly
        assertEquals(0f, drag.up(t)!!, 0f)
        drag.down(0f, 0f, 20_000, 0f)
        val t2 = drag.move(80f, 0f, 30_000)!! // 60 degrees
        assertEquals(90f, drag.up(t2)!!, 0f)
    }

    @Test
    fun `a quick release carries on, at most 120 degrees`() {
        drag.down(0f, 0f, 0, 0f)
        val t = drag.move(40f, 0f, 100)!! // 30 degrees in 100 ms: 0.16 dp/ms, +21.6 degrees
        assertEquals(90f, drag.up(t)!!, 0f)
        drag.down(0f, 0f, 1000, 0f)
        val t2 = drag.move(100f, 0f, 1008)!! // a flick: 75 degrees, momentum capped at 120
        assertEquals(180f, drag.up(t2)!!, 0f)
        drag.down(0f, 0f, 2000, 0f)
        val t3 = drag.move(-100f, 0f, 2008)!!
        assertEquals(-180f, drag.up(t3)!!, 0f)
    }

    @Test
    fun `a vertical slide is no turn, and a second finger is ignored`() {
        drag.down(0f, 0f, 0, 0f)
        assertNull(drag.move(2f, 20f, 50))
        assertTrue(drag.slid)
        assertFalse(drag.down(10f, 10f, 60, 0f))
        assertNull(drag.up(0f))
    }
}
