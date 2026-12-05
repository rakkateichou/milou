package com.santiifm.milou.store.boot

import com.santiifm.milou.data.state.RescanStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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

    @Test
    fun `the app's steps run consoles before the library scan, and store games before the scrape`() {
        val steps = StartupWork.steps(
            seed = { ran += "seed" },
            scanLibrary = { ran += "scan" },
            restoreQueue = { ran += "queue" },
            buildStoreGames = { ran += "store games" },
            scrapeCatalog = { ran += "scrape" },
        )

        StartupWork(CoroutineScope(Dispatchers.Unconfined), steps).start()

        assertEquals(listOf("seed", "scan", "queue", "store games", "scrape"), ran)
        assertEquals(
            listOf("catalog seed", "library scan", "download queue", "store games", "catalog scrape"),
            steps.map { it.name },
        )
    }

    @Test
    fun `the app's watcher builds the store games after the rescans of the app's rescan state`() {
        val rescan = RescanStateHolder()
        var watched: StateFlow<Long>? = null
        val watchers = StartupWork.watchers(rescan) { lastRescan -> watched = lastRescan }

        StartupWork(CoroutineScope(Dispatchers.Unconfined), emptyList(), watchers).start()

        assertEquals(listOf("store games after rescans"), watchers.map { it.name })
        assertSame(rescan.lastRescanTime, watched)
    }
}
