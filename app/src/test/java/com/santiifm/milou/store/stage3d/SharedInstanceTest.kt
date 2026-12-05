package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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

    @Test
    fun `a create that throws leaves no holder, so a later acquire and release still free it`() {
        var fail = true
        val s = SharedInstance(
            create = { if (fail) { fail = false; throw IllegalStateException("no EGL") }; Any().also { created++ } },
            destroy = { destroyed++ },
            post = { posted += it },
            cancel = { posted -= it },
        )
        assertThrows(IllegalStateException::class.java) { s.acquire() }
        assertEquals(0, s.holderCount)
        assertNull(s.current)
        // The store falls back to 2D, tries again later and gets it.
        s.acquire()
        s.release()
        loop()
        assertEquals(1, created)
        assertEquals("freed after the last release", 1, destroyed)
        assertEquals(0, s.holderCount)
    }
}
