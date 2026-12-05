package com.santiifm.milou.data.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DownloadService made a new Semaphore on every change of the "concurrent downloads" setting; the jobs already waiting
 * kept the old one. [ResizableLimiter] is one limiter whose limit changes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ResizableLimiterTest {

    /** Jobs that hold a permit until told to finish, and what was seen when each got in. */
    private class Holders(private val limiter: ResizableLimiter) {
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        val inside = mutableListOf<String>()
        val entered = mutableListOf<String>()
        /** How many were inside (itself included) each time one got in, after [mark]. */
        val seenAfterMark = mutableListOf<Int>()
        private var marked = false
        val jobs = HashMap<String, Job>()

        fun TestScope.hold(name: String, group: Any? = null) {
            val gate = CompletableDeferred<Unit>().also { gates[name] = it }
            jobs[name] = backgroundScope.launch {
                limiter.withPermit(group) {
                    inside += name
                    entered += name
                    if (marked) seenAfterMark += inside.size
                    try {
                        gate.await()
                    } finally {
                        inside -= name
                    }
                }
            }
        }

        fun mark() {
            marked = true
        }

        fun finish(name: String) = gates.getValue(name).complete(Unit)
    }

    @Test
    fun `after 3 to 1 while jobs wait, never more than one runs`() = runTest {
        val limiter = ResizableLimiter(3)
        val h = Holders(limiter)
        with(h) { listOf("a", "b", "c", "d", "e", "f").forEach { hold(it) } }
        runCurrent()
        assertEquals(listOf("a", "b", "c"), h.inside)

        limiter.setLimit(1)
        h.mark()
        h.finish("a")
        runCurrent()
        h.finish("b")
        runCurrent()
        assertEquals("c still runs, so nobody new gets in", listOf("c"), h.inside)
        h.finish("c")
        runCurrent()
        assertEquals(listOf("d"), h.inside)
        h.finish("d")
        runCurrent()
        h.finish("e")
        runCurrent()

        assertEquals("first come, first served", listOf("a", "b", "c", "d", "e", "f"), h.entered)
        assertTrue("one at a time after the change: ${h.seenAfterMark}", h.seenAfterMark.all { it <= 1 })
        assertEquals(1, limiter.holders)
    }

    @Test
    fun `a larger limit lets the waiting ones in at once`() = runTest {
        val limiter = ResizableLimiter(1)
        val h = Holders(limiter)
        with(h) { listOf("a", "b", "c").forEach { hold(it) } }
        runCurrent()
        assertEquals(listOf("a"), h.inside)

        limiter.setLimit(3)
        runCurrent()
        assertEquals(listOf("a", "b", "c"), h.inside)
        assertEquals(3, limiter.holders)
    }

    @Test
    fun `a waiter whose group is busy waits, and doesn't hold up the ones behind it`() = runTest {
        val limiter = ResizableLimiter(3)
        val h = Holders(limiter)
        with(h) {
            hold("gb Tetris", group = "Tetris.zip")
            hold("gbc Tetris", group = "Tetris.zip")
            hold("Snakes", group = "Snakes.zip")
        }
        runCurrent()
        assertEquals(listOf("gb Tetris", "Snakes"), h.inside)

        h.finish("gb Tetris")
        runCurrent()
        assertEquals(listOf("Snakes", "gbc Tetris"), h.inside)
    }

    @Test
    fun `a cancelled waiter leaves its place, and a cancelled holder its permit`() = runTest {
        val limiter = ResizableLimiter(1)
        val h = Holders(limiter)
        with(h) { listOf("a", "b", "c").forEach { hold(it) } }
        runCurrent()

        h.jobs.getValue("b").cancel()
        runCurrent()
        h.jobs.getValue("a").cancel()
        runCurrent()
        assertEquals(listOf("c"), h.inside)
        assertEquals(1, limiter.holders)

        h.finish("c")
        runCurrent()
        assertEquals(0, limiter.holders)
        assertEquals(listOf("a", "c"), h.entered)
    }

    @Test
    fun `a waiter let in and cancelled before it noticed gives its permit back`() = runTest {
        val limiter = ResizableLimiter(1)
        val h = Holders(limiter)
        with(h) { listOf("a", "b").forEach { hold(it) } }
        runCurrent()
        assertEquals(listOf("a"), h.inside)

        limiter.setLimit(2) // lets b in there and then; b's job hasn't run since
        h.jobs.getValue("b").cancel() // a Stop just as a slot frees
        runCurrent()
        assertEquals(listOf("a"), h.inside)
        assertEquals("b's permit came back", 1, limiter.holders)

        with(h) { hold("c") }
        runCurrent()
        assertEquals(listOf("a", "c"), h.inside)
    }
}
