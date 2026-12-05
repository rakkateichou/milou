package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The one Engine of the process: kept across a configuration change, freed a loop turn after the last release. */
class SharedInstanceTest {
    private val posted = ArrayList<Runnable>()
    private var created = 0
    private var destroyed = 0
    private val shared = SharedInstance(
        create = { Any().also { created++ } },
        destroy = { destroyed++ },
        post = { posted += it },
        cancel = { posted -= it },
    )

    private fun loop() { val r = posted.toList(); posted.clear(); r.forEach { it.run() } }

    @Test
    fun `an activity recreated for a configuration change keeps the engine`() {
        val a = shared.acquire()
        shared.release() // the old activity's onDestroy
        val b = shared.acquire() // the new one's onCreate, in the same relaunch
        loop()
        assertSame(a, b)
        assertEquals(1, created)
        assertEquals(0, destroyed)
    }

    @Test
    fun `the last release frees it after the current loop turn`() {
        shared.acquire()
        shared.acquire() // a second screen
        shared.release()
        loop()
        assertEquals(0, destroyed)
        shared.release()
        assertEquals("not yet", 0, destroyed)
        loop()
        assertEquals(1, destroyed)
        assertNull(shared.current)
        shared.acquire()
        assertEquals(2, created)
    }

    @Test(expected = IllegalStateException::class)
    fun `a release without an acquire is a bug`() {
        shared.release()
    }
}
