package com.santiifm.milou.data.service

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.ui.companion.activeCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * The queue DownloadService delegates to. A download used to be DOWNLOADING at 0 % from the moment it was started,
 * while it waited for a permit and its start delay, so nothing could show "up next" and the badge counted it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadQueueTest {
    private val delayMs = DownloadQueue.START_DELAY_MS

    private class Setup(val tracker: DownloadProgressTracker, val store: FakeQueueStore, val downloads: FakeDownloads, val queue: DownloadQueue)

    private fun TestScope.setup(limit: Int = 1, clock: () -> Long = { 1_000L }): Setup {
        val tracker = DownloadProgressTracker()
        val store = FakeQueueStore()
        lateinit var queue: DownloadQueue
        val downloads = FakeDownloads { queue }
        queue = DownloadQueue(tracker, store, backgroundScope, limit = limit, clock = clock, log = {})
        return Setup(tracker, store, downloads, queue)
    }

    /** Past a download's start delay. */
    private fun TestScope.startDelayPasses() {
        advanceTimeBy(delayMs)
        runCurrent()
    }

    @Test
    fun `the second download while the first holds the only permit is QUEUED, first in line`() = runTest {
        val s = setup(limit = 1)
        val first = catalogFile("Snakes (World) (Aftermarket)")
        val second = catalogFile("Worms (World) (Aftermarket)")
        assertTrue(s.queue.start(first, s.downloads.workFor(first)))
        assertTrue(s.queue.start(second, s.downloads.workFor(second)))
        runCurrent()

        // The first has the permit but waits out its start delay: both wait, in the order they came.
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(first).status)
        assertEquals(1, s.tracker.entryOf(first).queuePosition)
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(second).status)
        assertEquals(2, s.tracker.entryOf(second).queuePosition)

        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(first).status)
        assertEquals(0, s.tracker.entryOf(first).queuePosition)
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(second).status)
        assertEquals("up next", 1, s.tracker.entryOf(second).queuePosition)
        assertEquals("the badge counts the running one only", 1, activeCount(s.tracker.getDownloads()))
        assertEquals(listOf(DownloadKey.of(first)), s.downloads.ran)

        s.downloads.finish(first)
        runCurrent()
        assertEquals(DownloadStatus.COMPLETED, s.tracker.entryOf(first).status)
        assertEquals("its own start delay", DownloadStatus.QUEUED, s.tracker.entryOf(second).status)
        assertEquals(0, activeCount(s.tracker.getDownloads()))
        assertTrue("the foreground service stays for the waiting one", s.tracker.hasActiveDownloads())
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(second).status)

        s.downloads.finish(second)
        runCurrent()
        assertEquals(0, activeCount(s.tracker.getDownloads()))
        assertFalse(s.tracker.hasActiveDownloads())
    }

    @Test
    fun `stopping a queued download moves the ones behind it up`() = runTest {
        val s = setup(limit = 1)
        val (a, b, c) = listOf("A", "B", "C").map { catalogFile(it) }
        listOf(a, b, c).forEach { s.queue.start(it, s.downloads.workFor(it)) }
        startDelayPasses()
        assertEquals(listOf(DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.QUEUED), listOf(a, b, c).map { s.tracker.entryOf(it).status })

        s.queue.cancel(DownloadKey.of(b))
        runCurrent()
        assertEquals(DownloadStatus.STOPPED, s.tracker.entryOf(b).status)
        assertEquals(1, s.tracker.entryOf(c).queuePosition)
        assertEquals(DownloadQueue.STOPPED, s.store.rows.getValue(DownloadKey.of(b)).state)

        s.downloads.finish(a)
        runCurrent()
        startDelayPasses()
        assertEquals("b never ran", listOf(DownloadKey.of(a), DownloadKey.of(c)), s.downloads.ran)
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(c).status)
    }

    @Test
    fun `a retry goes to the back of the line, and its entry stays where it is`() = runTest {
        val s = setup(limit = 1)
        val (a, b) = listOf("A", "B").map { catalogFile(it) }
        s.queue.start(a, s.downloads.workFor(a))
        s.queue.start(b, s.downloads.workFor(b))
        startDelayPasses()
        s.downloads.failWith(a, "Not enough space")
        runCurrent()
        assertEquals(DownloadStatus.FAILED, s.tracker.entryOf(a).status)
        assertEquals("Not enough space", s.tracker.entryOf(a).message)

        assertTrue(s.queue.retry(DownloadKey.of(a), s.downloads.workFor(a)))
        runCurrent()
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(a).status)
        assertEquals("b had its turn first", 2, s.tracker.entryOf(a).queuePosition)
        assertEquals(null, s.tracker.entryOf(a).message)
        assertEquals(listOf("A", "B"), s.tracker.getDownloads().map { it.name })
        assertFalse("already queued", s.queue.retry(DownloadKey.of(a), s.downloads.workFor(a)))
    }

    @Test
    fun `the saved queue is written in the order things happen, and every entry has its own place`() = runTest {
        // The clock stands still: entries still get distinct, increasing places.
        val s = setup(limit = 1, clock = { 5_000L })
        val (a, b, c) = listOf("A", "B", "C").map { catalogFile(it) }
        listOf(a, b, c).forEach { s.queue.start(it, s.downloads.workFor(it)) }
        startDelayPasses()
        s.downloads.finish(a)
        runCurrent()

        assertEquals(
            listOf(
                "put ${DownloadKey.of(a)} QUEUED", "put ${DownloadKey.of(b)} QUEUED", "put ${DownloadKey.of(c)} QUEUED",
                "state ${DownloadKey.of(a)} ACTIVE", "delete ${DownloadKey.of(a)}",
            ),
            s.store.writes,
        )
        assertEquals(listOf(5_001L, 5_002L), s.store.rows.values.map { it.addedAt })
        assertEquals(listOf("B", "C"), s.store.rows.values.map { it.fileName.removeSuffix(".zip") })
    }

    @Test
    fun `a download stopped and started again at once stays queued when the stopped run ends`() = runTest {
        val s = setup(limit = 1)
        val a = catalogFile("A")
        s.queue.start(a, s.downloads.workFor(a))
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(a).status)

        // Stop, then Download again before the stopped run has ended.
        s.queue.cancel(DownloadKey.of(a))
        assertTrue(s.queue.start(a, s.downloads.workFor(a)))
        runCurrent()
        assertEquals("the stopped run doesn't stop the new one's entry", DownloadStatus.QUEUED, s.tracker.entryOf(a).status)
        assertEquals(DownloadQueue.QUEUED, s.store.rows.getValue(DownloadKey.of(a)).state)
        assertTrue(DownloadKey.of(a) in s.queue)

        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(a).status)
        assertEquals(listOf(DownloadKey.of(a), DownloadKey.of(a)), s.downloads.ran)
    }

    @Test
    fun `a stopped download's work sees it between blocking reads, and the next run of it doesn't`() {
        // Real threads: the work blocks the way an HTTP read does, without suspending.
        val executor = Executors.newFixedThreadPool(2)
        val scope = CoroutineScope(executor.asCoroutineDispatcher() + SupervisorJob())
        try {
            val queue = DownloadQueue(DownloadProgressTracker(), FakeQueueStore(), scope, startDelayMs = 0, limit = 1, log = {})
            val a = catalogFile("A")
            val reading = CountDownLatch(1)
            val readEnds = CountDownLatch(1)
            val seen = LinkedBlockingQueue<Boolean>()
            queue.start(a, DownloadQueue.Work {
                reading.countDown()
                readEnds.await()
                seen.put(queue.isStopped())
            })
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            queue.cancel(DownloadKey.of(a))
            readEnds.countDown()
            assertEquals("the stopped run sees it", true, seen.poll(5, TimeUnit.SECONDS))

            assertTrue(queue.start(a, DownloadQueue.Work { seen.put(queue.isStopped()) }))
            assertEquals("started again: not stopped", false, seen.poll(5, TimeUnit.SECONDS))
        } finally {
            scope.cancel()
            executor.shutdownNow()
        }
    }

    @Test
    fun `a download already queued or running isn't started twice`() = runTest {
        val s = setup(limit = 1)
        val a = catalogFile("A")
        assertTrue(s.queue.start(a, s.downloads.workFor(a)))
        assertFalse(s.queue.start(a, s.downloads.workFor(a)))
        startDelayPasses()
        assertFalse(s.queue.start(a, s.downloads.workFor(a)))
        assertEquals(1, s.tracker.getDownloads().size)

        s.downloads.finish(a)
        runCurrent()
        assertTrue("finished: download it again", s.queue.start(a, s.downloads.workFor(a)))
        assertEquals("the finished entry is replaced", 1, s.tracker.getDownloads().size)
    }
    /**
     * A first run of [a] that blocks in a read the way a stalled HTTP download does (a Stop doesn't end the read), and
     * once the read returns does [then], as DownloadService's work did for a stopped download.
     */
    private fun TestScope.stalledRun(s: Setup, a: DownloadableFileEntity, then: suspend () -> Unit): CompletableDeferred<Unit> {
        val readReturns = CompletableDeferred<Unit>()
        assertTrue(s.queue.start(a, DownloadQueue.Work {
            withContext(NonCancellable) { readReturns.await() }
            then()
        }))
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(a).status)
        return readReturns
    }

    @Test
    fun `what a stopped run still reports after Retry queued the next run doesn't land on the next run`() = runTest {
        val s = setup(limit = 1)
        val a = catalogFile("A")
        val key = DownloadKey.of(a)
        val readReturns = stalledRun(s, a) {
            // What the read loop did for a stopped download: STOPPED on the entry, then out.
            s.queue.setStatus(key, DownloadStatus.STOPPED)
            throw CancellationException("Stopped")
        }

        s.queue.cancel(key)
        assertEquals("Stop shows at once, while the read still blocks", DownloadStatus.STOPPED, s.tracker.entryOf(a).status)
        var nextRan = 0
        assertTrue(s.queue.retry(key, DownloadQueue.Work { nextRan++; awaitCancellation() }))
        runCurrent()
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(a).status)

        readReturns.complete(Unit)
        runCurrent()
        assertEquals("the stopped run's STOPPED is dropped", DownloadStatus.QUEUED, s.tracker.entryOf(a).status)
        assertEquals(DownloadQueue.QUEUED, s.store.rows.getValue(key).state)
        assertTrue("the foreground service stays", s.tracker.hasActiveDownloads())

        startDelayPasses()
        assertEquals(1, nextRan)
        assertEquals("the next run is shown running", DownloadStatus.DOWNLOADING, s.tracker.entryOf(a).status)
        assertEquals(DownloadQueue.ACTIVE, s.store.rows.getValue(key).state)
    }

    @Test
    fun `a stopped run whose read then fails doesn't fail the next run, nor itself`() = runTest {
        val s = setup(limit = 1)
        val a = catalogFile("A")
        val key = DownloadKey.of(a)
        // What the non-library HTTP path did on a read timeout: FAILED on the entry, then the error.
        val failing: suspend () -> Unit = {
            s.queue.setStatus(key, DownloadStatus.FAILED)
            throw IOException("Read timed out")
        }

        val first = stalledRun(s, a, failing)
        s.queue.cancel(key)
        assertTrue(s.queue.retry(key, DownloadQueue.Work { awaitCancellation() }))
        first.complete(Unit)
        runCurrent()
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(a).status)
        assertEquals(null, s.tracker.entryOf(a).message)
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(a).status)

        // Without a Retry the stopped run's entry stays STOPPED: the timeout came after the Stop.
        s.queue.cancel(key)
        runCurrent()
        val b = catalogFile("B")
        val second = stalledRun(s, b) {
            s.queue.setStatus(DownloadKey.of(b), DownloadStatus.FAILED)
            throw IOException("Read timed out")
        }
        s.queue.cancel(DownloadKey.of(b))
        second.complete(Unit)
        runCurrent()
        assertEquals(DownloadStatus.STOPPED, s.tracker.entryOf(b).status)
        assertEquals(DownloadQueue.STOPPED, s.store.rows.getValue(DownloadKey.of(b)).state)
    }

    @Test
    fun `a waiting download turns DOWNLOADING when its turn comes, whatever another writer made its entry show`() = runTest {
        val s = setup(limit = 1)
        val (a, b) = listOf("A", "B").map { catalogFile(it) }
        s.queue.start(a, s.downloads.workFor(a))
        s.queue.start(b, s.downloads.workFor(b))
        startDelayPasses()
        // The torrent progress bridge writes the list directly; a stale write can leave a waiting entry STOPPED.
        s.tracker.updateDownloadStatus(DownloadKey.of(b), DownloadStatus.STOPPED)

        s.downloads.finish(a)
        runCurrent()
        startDelayPasses()
        assertEquals(listOf(DownloadKey.of(a), DownloadKey.of(b)), s.downloads.ran)
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(b).status)
    }

    @Test
    fun `a download stopped before its job began leaves the line and its place with the limiter`() = runTest {
        val s = setup(limit = 1)
        val (a, b, c) = listOf("A", "B", "C").map { catalogFile(it) }
        s.queue.start(a, s.downloads.workFor(a))
        s.queue.start(b, s.downloads.workFor(b))
        s.queue.cancel(DownloadKey.of(b)) // before its job ever ran
        s.queue.start(c, s.downloads.workFor(c))
        startDelayPasses()
        assertEquals(DownloadStatus.STOPPED, s.tracker.entryOf(b).status)
        assertEquals("up next, not behind b", 1, s.tracker.entryOf(c).queuePosition)

        s.downloads.finish(a)
        runCurrent()
        startDelayPasses()
        assertEquals(listOf(DownloadKey.of(a), DownloadKey.of(c)), s.downloads.ran)
    }

    /**
     * Runs what is sent to it when told, the last sent first: a pool of IO threads that happened to pick the jobs up
     * in another order than they were sent.
     */
    private class LastFirstDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayList<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            synchronized(tasks) { tasks += block }
        }

        fun runAll() {
            while (true) {
                val task = synchronized(tasks) { tasks.removeLastOrNull() } ?: return
                task.run()
            }
        }
    }

    @Test
    fun `downloads get their turn in the order they were started, whichever of their jobs runs first`() {
        val dispatcher = LastFirstDispatcher()
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        try {
            val tracker = DownloadProgressTracker()
            val queue = DownloadQueue(tracker, FakeQueueStore(), scope, startDelayMs = 0, limit = 1, log = {})
            val other = CompletableDeferred<Unit>()
            queue.start(catalogFile("Other Game (USA)"), DownloadQueue.Work { other.await() })
            dispatcher.runAll()

            // A multi-disc game's discs, queued one after the other while another download holds the only permit.
            val discs = (1..3).map { catalogFile("Game (USA) (Disc $it)") }
            val ran = mutableListOf<String>()
            discs.forEach { disc -> queue.start(disc, DownloadQueue.Work { ran += disc.name }) }
            dispatcher.runAll()
            assertEquals(listOf(1, 2, 3), discs.map { tracker.entryOf(it).queuePosition })

            other.complete(Unit)
            dispatcher.runAll()
            assertEquals("shown #1 is served first", discs.map { it.name }, ran)
        } finally {
            scope.cancel()
        }
    }
}
