package com.santiifm.milou.ui.companion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CompanionSwitchTest {
    private class FakeWindow(override val displayId: Int) : CompanionWindow {
        var dismissed = false
        var goneBySystem = false
        override fun dismiss() {
            check(!dismissed) { "dismissed twice" }
            dismissed = true
        }
    }

    private var clock = 0L
    private val opened = mutableListOf<FakeWindow>()
    private var openFails = false
    private val switch = CompanionSwitch(
        open = { id -> if (openFails) null else FakeWindow(id).also { opened += it } },
        now = { clock },
    )

    private fun live() = opened.filter { !it.dismissed && !it.goneBySystem }

    /** The system takes the current window away (its display was removed or changed). */
    private fun systemDismiss() {
        val w = switch.window as FakeWindow
        w.goneBySystem = true
        switch.onSelfDismissed(w)
    }

    @Test
    fun `nothing before start, one window after, none after stop`() {
        switch.target = 4
        switch.update()
        assertTrue(opened.isEmpty())
        switch.start()
        assertEquals(listOf(4), live().map { it.displayId })
        assertSame(opened.single(), switch.window)
        switch.stop()
        assertTrue(live().isEmpty())
        assertNull(switch.window)
    }

    @Test
    fun `follows the target`() {
        switch.target = 4
        switch.start()
        switch.target = null
        switch.update()
        assertTrue(live().isEmpty())
        switch.target = 4
        switch.update()
        assertEquals(listOf(4), live().map { it.displayId })
        switch.target = 5
        switch.update()
        assertEquals(listOf(5), live().map { it.displayId })
        assertEquals(3, opened.size)
    }

    @Test
    fun `the setting and Hide dismiss, and only a started switch shows again`() {
        switch.target = 4
        switch.start()
        switch.enabled = false
        switch.update()
        assertTrue(live().isEmpty())
        switch.enabled = true
        switch.update()
        assertEquals(1, live().size)
        switch.hidden = true
        switch.update()
        assertTrue(live().isEmpty())
        switch.stop()
        switch.hidden = false
        switch.update()
        assertTrue("stopped", live().isEmpty())
        switch.start()
        assertEquals(1, live().size)
    }

    @Test
    fun `the same target keeps the window`() {
        switch.target = 4
        switch.start()
        val first = switch.window
        repeat(3) { switch.update() }
        switch.start()
        assertSame(first, switch.window)
        assertEquals(1, opened.size)
    }

    @Test
    fun `a window the system dismissed comes back, three times within 10 s`() {
        switch.target = 4
        switch.start()
        repeat(3) {
            clock += 1_000
            systemDismiss()
            assertEquals("re-show ${it + 1}", 1, live().size)
        }
        clock += 1_000
        systemDismiss()
        assertNull("the 4th within 10 s gives up", switch.window)

        // A display or setting event tries again.
        switch.update()
        assertEquals(1, live().size)
        // 10 s after the first re-shows, they no longer count.
        clock += 10_001
        repeat(3) {
            systemDismiss()
            assertEquals(1, live().size)
        }
    }

    @Test
    fun `start forgets the re-shows`() {
        switch.target = 4
        switch.start()
        repeat(3) { systemDismiss() }
        switch.stop()
        switch.start()
        repeat(3) {
            systemDismiss()
            assertEquals(1, live().size)
        }
    }

    @Test
    fun `no re-show after stop, and a stale window's dismissal is ignored`() {
        switch.target = 4
        switch.start()
        val w = switch.window!!
        switch.stop()
        switch.onSelfDismissed(w)
        assertTrue(live().isEmpty())

        switch.start()
        val current = switch.window!!
        switch.onSelfDismissed(w) // the old window's dismissal arriving late
        assertSame(current, switch.window)
        assertEquals(1, live().size)
    }

    @Test
    fun `a window that couldn't be shown leaves nothing`() {
        openFails = true
        switch.target = 4
        switch.start()
        assertNull(switch.window)
        openFails = false
        switch.update()
        assertEquals(1, live().size)
    }

    @Test
    fun `random sequences never leave two windows, nor one while stopped`() {
        repeat(2_000) { run ->
            val random = Random(run)
            val windows = mutableListOf<FakeWindow>()
            var t = 0L
            val s = CompanionSwitch(open = { id -> if (random.nextInt(10) == 0) null else FakeWindow(id).also { windows += it } }, now = { t })
            val seen = mutableListOf<CompanionWindow>()
            repeat(60) {
                t += random.nextLong(0, 4_000)
                when (random.nextInt(8)) {
                    0 -> s.start()
                    1 -> s.stop()
                    2 -> { s.enabled = random.nextBoolean(); s.update() }
                    3 -> { s.hidden = random.nextBoolean(); s.update() }
                    4 -> { s.target = listOf(null, 4, 5).random(random); s.update() }
                    5 -> s.window?.let { seen += it; s.onSelfDismissed(it) }
                    6 -> seen.randomOrNull(random)?.let { s.onSelfDismissed(it) } // a stale or current one
                    7 -> s.update()
                }
                val live = windows.filter { !it.dismissed && it !in seen }
                assertTrue("run $run: at most one window", live.size <= 1)
                if (!s.started) assertNull("run $run: none while stopped", s.window)
                if (s.window != null) {
                    assertTrue(s.started && s.enabled && !s.hidden)
                    assertEquals(s.target, s.window!!.displayId)
                }
            }
            s.stop()
            assertTrue("run $run: none after stop", windows.none { !it.dismissed && it !in seen })
        }
    }

    @Test
    fun `Hide lasts until the next start that isn't a recreation`() {
        val hide = CompanionHide(MutableStateFlow(true), CoroutineScope(Dispatchers.Unconfined))
        hide.onForeground()
        assertFalse(hide.hidden.value)
        hide.hide()
        assertTrue(hide.hidden.value)
        hide.onBackground(recreating = true) // rotation
        hide.onForeground()
        assertTrue("kept across a recreation", hide.hidden.value)
        hide.onBackground(recreating = false) // Home
        hide.onForeground()
        assertFalse("back after leaving and coming back", hide.hidden.value)
    }
}
