package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frames on demand: none while nothing changes, every vsync while something moves, one more when it stops. */
class FrameClockTest {

    private class FakeScheduler : FrameScheduler {
        var callback: ((Long) -> Unit)? = null
        var now = 0L
        override fun post(callback: (frameTimeNanos: Long) -> Unit) { this.callback = callback }
        override fun cancel() { callback = null }

        /** Runs the next vsync; false when nothing asked for one. */
        fun vsync(): Boolean {
            val cb = callback ?: return false
            callback = null
            now += 16_666_667L
            cb(now)
            return true
        }

        fun drain(max: Int = 100): Int {
            var n = 0
            while (n < max && vsync()) n++
            return n
        }
    }

    private class FakeScreen(var movingFor: Int = 0) : FrameClock.Screen {
        var draws = 0
        var skip = 0
        override fun advance(frameTimeNanos: Long): Boolean = movingFor-- > 0
        override fun draw(frameTimeNanos: Long): Boolean {
            if (skip > 0) { skip--; return false }
            draws++
            return true
        }
    }

    private val scheduler = FakeScheduler()
    private val clock = FrameClock(scheduler)

    @Test
    fun `a new screen is drawn once, then nothing ticks`() {
        val s = FakeScreen()
        clock.add(s)
        assertEquals(1, scheduler.drain())
        assertEquals(1, s.draws)
        assertFalse(clock.pending)
        assertFalse("idle: no frame asked for", scheduler.vsync())
    }

    @Test
    fun `a moving screen is drawn every vsync and once more when it stops`() {
        val s = FakeScreen()
        clock.add(s)
        scheduler.drain()
        s.movingFor = 3
        clock.requestFrame()
        assertEquals(4, scheduler.drain())
        assertEquals("3 moving frames and the final pose", 1 + 4, s.draws)
        assertFalse(clock.pending)
    }

    @Test
    fun `a draw the GPU skipped is tried again next vsync`() {
        val s = FakeScreen()
        clock.add(s)
        s.skip = 2
        assertEquals(3, scheduler.drain())
        assertEquals(1, s.draws)
        assertFalse(clock.pending)
    }

    @Test
    fun `only the screen that changed is drawn`() {
        val top = FakeScreen(); val bottom = FakeScreen()
        clock.add(top); clock.add(bottom)
        scheduler.drain()
        clock.invalidate(bottom)
        scheduler.drain()
        assertEquals(1, top.draws)
        assertEquals(2, bottom.draws)
        assertEquals(3L, clock.draws)
    }

    @Test
    fun `invalidating twice before the vsync asks for one tick`() {
        val s = FakeScreen()
        clock.add(s)
        scheduler.drain()
        clock.invalidate(s); clock.invalidate(s); clock.requestFrame()
        assertTrue(clock.pending)
        assertEquals(1, scheduler.drain())
        assertEquals(2, s.draws)
    }

    @Test
    fun `a removed screen is no longer drawn, and stop cancels the waiting tick`() {
        val s = FakeScreen(movingFor = 100)
        clock.add(s)
        scheduler.vsync()
        clock.remove(s)
        scheduler.drain()
        assertEquals(1, s.draws)
        clock.add(FakeScreen())
        clock.stop()
        assertFalse(clock.pending)
        assertFalse(scheduler.vsync())
    }
}
