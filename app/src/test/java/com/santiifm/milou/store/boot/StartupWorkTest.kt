package com.santiifm.milou.store.boot

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartupWorkTest {
    private val ran = mutableListOf<String>()

    private fun work(vararg steps: StartupWork.Step) = StartupWork(CoroutineScope(Dispatchers.Unconfined), steps.toList())

    private fun step(name: String, fails: Boolean = false) = StartupWork.Step(name) {
        ran += name
        if (fails) throw IllegalStateException("$name failed")
    }

    @Test
    fun `runs once per process, however many activities start it`() {
        val work = work(step("seed"), step("scan"))
        assertFalse(work.hasStarted)

        work.start() // MainActivity's SourcesViewModel
        work.start() // its AppViewModel
        work.start() // a second activity

        assertTrue(work.hasStarted)
        assertEquals(listOf("seed", "scan"), ran)
    }

    @Test
    fun `watchers start next to the steps and never hold them up`() {
        var watching = false
        val watcher = StartupWork.Step("store games after rescans") {
            watching = true
            awaitCancellation()
        }
        val work = StartupWork(CoroutineScope(Dispatchers.Unconfined), listOf(step("seed"), step("scan")), listOf(watcher))

        work.start()
        work.start()

        assertTrue(watching)
        assertEquals(listOf("seed", "scan"), ran)
    }

    @Test
    fun `runs the steps in order, and a step that fails doesn't stop the rest`() {
        work(step("seed", fails = true), step("scan"), step("queue"), step("scrape")).start()

        assertEquals(listOf("seed", "scan", "queue", "scrape"), ran)
    }
}
