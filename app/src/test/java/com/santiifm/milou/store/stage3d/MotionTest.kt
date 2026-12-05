package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mockup's motion: CSS cubic-beziers, transitions that retarget like CSS does, glides with a capped lag. */
class MotionTest {
    private val ms = 1_000_000L

    @Test
    fun `every easing starts at 0, ends at 1 and never goes back`() {
        for (e in listOf(Ease.POSE, Ease.LID, Ease.MEDIUM, Ease.GLIDE, Ease.SWING, Ease.SPIN_STOP, Ease.CSS_EASE, Ease.LINEAR)) {
            assertEquals(0f, e.at(0f), 0f)
            assertEquals(1f, e.at(1f), 0f)
            var last = 0f
            for (i in 1..200) {
                val v = e.at(i / 200f)
                assertTrue("monotonic", v >= last - 1e-4f)
                last = v
            }
        }
    }

    @Test
    fun `the curves are CSS's`() {
        assertEquals(0.8024f, Ease.CSS_EASE.at(0.5f), 2e-3f) // cubic-bezier(.25, .1, .25, 1) at 50%
        assertEquals(0.5f, Ease.LINEAR.at(0.5f), 1e-4f)
        // ease-out-ish pose curve: well past half way at half time.
        assertTrue(Ease.POSE.at(0.5f) > 0.85f)
    }

    @Test
    fun `a new target mid-flight starts from where the value is, without a jump`() {
        val t = Tween(0f)
        t.set(100f, 0, 400)
        val mid = t.value(150 * ms)
        assertTrue(mid > 0f && mid < 100f)
        t.set(-50f, 150 * ms, 400)
        assertEquals(mid, t.value(150 * ms), 1e-4f)
        assertTrue("heads to the new target", t.value(200 * ms) < mid)
        assertEquals(-50f, t.value(550 * ms), 0f)
        assertFalse(t.running(550 * ms))
    }

    @Test
    fun `going back to where the running transition came from is shortened by how far it got`() {
        val t = Tween(0f)
        t.set(100f, 0, 400, easing = Ease.LINEAR)
        t.set(0f, 100 * ms, 400, easing = Ease.LINEAR) // 25% of the way: back in 25% of the time
        assertEquals(25f, t.value(100 * ms), 1e-3f)
        assertTrue(t.running(199 * ms))
        assertFalse(t.running(201 * ms))
        assertEquals(0f, t.value(201 * ms), 0f)
    }

    @Test
    fun `a delay holds the value where it is`() {
        val t = Tween(0f)
        t.set(-150f, 0, 430, 110, Ease.LID)
        assertEquals(0f, t.value(100 * ms), 0f)
        assertTrue(t.running(100 * ms))
        assertTrue(t.value(200 * ms) < 0f)
        assertEquals(540 * ms, t.endNanos())
    }

    @Test
    fun `the same target again changes nothing`() {
        val t = Tween(0f)
        t.set(100f, 0, 400)
        t.set(100f, 300 * ms, 400)
        assertEquals(400 * ms, t.endNanos())
    }

    @Test
    fun `a frame whose vsync came before the change samples its start`() {
        val t = Tween(10f)
        t.set(100f, 1000 * ms, 400)
        assertEquals(10f, t.value(990 * ms), 0f)
        assertTrue(t.running(990 * ms))
    }

    @Test
    fun `a glide never lags behind its target by more than the cap`() {
        val g = Glide(0f)
        var target = 0f
        var now = 0L
        repeat(30) {
            target += 100f // a held D-pad, one item every 16 ms
            g.set(target, now, Glide.TRACK_FAST_MS, lag = 200f)
            assertTrue("lag ${target - g.value(now)}", target - g.value(now) <= 200f + 1e-3f)
            now += 16 * ms
            assertTrue(target - g.value(now) <= 200f + 1e-3f)
        }
        now += Glide.TRACK_FAST_MS * ms
        assertEquals("exactly there", target, g.value(now), 0f)
        assertFalse(g.running(now))
    }

    @Test
    fun `a glide retargeted mid-flight ends exactly on its new target`() {
        // From a value between two targets, from + (to - from) x 1 is often a hair off `to` in floats.
        val g = Glide(0f)
        var now = 0L
        var target = 0f
        for (i in 1..12) {
            target = if (i % 2 == 1) 100f + i * 13.37f else -50.3f - i * 7.1f
            g.set(target, now, Glide.TRACK_MS)
            now += (37 + i * 11) * ms // mid-flight
            val v = g.value(now)
            assertTrue("between: $v", v != target)
        }
        now += Glide.TRACK_MS * ms
        assertEquals("exactly there", target, g.value(now), 0f)
        for (i in 1..12) {
            // Each retarget on its own, sampled at its end.
            val h = Glide(0f)
            h.set(100f, 0L, Glide.TRACK_MS)
            val t = (100f + i * 13.37f) * if (i % 2 == 0) -1f else 1f
            h.set(t, (20 + i * 15) * ms, Glide.TRACK_MS)
            assertEquals("retarget $i", t, h.value((20 + i * 15) * ms + Glide.TRACK_MS * ms), 0f)
        }
    }

    @Test
    fun `the TIMES table, and a press during a running change drops the delays`() {
        assertEquals(700L, Timing.OPEN.all)
        assertEquals(500L, Timing.CLOSE.all)
        assertEquals(420L, Timing.TURN.all)
        val u = Timing.OPEN.undelayed()
        assertEquals(0L, u.dP + u.dL + u.dM)
        assertEquals(480L, u.all)
    }
}
