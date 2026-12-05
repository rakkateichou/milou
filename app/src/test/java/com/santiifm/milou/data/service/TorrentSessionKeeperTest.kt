package com.santiifm.milou.data.service

import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.libtorrent4j.AlertListener
import org.libtorrent4j.alerts.Alert
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The torrent session used to be started in DownloadForegroundService.onCreate and stopped in its onDestroy, on the
 * main thread, every time the last download ended (SessionManager.stop() sleeps 750 ms, then waits for the native
 * shutdown), and the stop dropped every handle. [TorrentSessionKeeper] starts it on its own thread, pauses it when
 * nothing needs it, and stops it there after a long idle.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TorrentSessionKeeperTest {

    /** Records what the keeper asks of the session and on which thread. */
    private class FakeSession : SessionControl {
        val calls = CopyOnWriteArrayList<String>()
        val threads = CopyOnWriteArrayList<Thread>()
        var paused = false
        var startFailures = 0
        val pausedOnce = CountDownLatch(1)
        /** The download limits given, each with whether the session was running to take it. */
        val limits = CopyOnWriteArrayList<String>()
        private var running = false

        private fun record(call: String) {
            calls += call
            threads += Thread.currentThread()
        }

        override fun start() {
            record("start")
            if (startFailures > 0) {
                startFailures--
                throw IllegalStateException("no network")
            }
            running = true
        }

        override fun stop() {
            record("stop")
            running = false
        }

        override fun pause() {
            record("pause")
            paused = true
            pausedOnce.countDown()
        }

        override fun resume() {
            record("resume")
            paused = false
        }

        override fun addListener(listener: AlertListener) = record("listen")

        override fun setDownloadLimit(bytesPerSecond: Int) {
            limits += if (running) "$bytesPerSecond" else "$bytesPerSecond, not running"
        }
    }

    private val progressBridge = object : AlertListener {
        override fun types(): IntArray? = null
        override fun alert(alert: Alert<*>) = Unit
    }

    private val idle = TorrentSessionKeeper.IDLE_DELAY_MS
    private val longIdle = TorrentSessionKeeper.STOP_DELAY_MS

    private fun TestScope.keeperOf(
        session: FakeSession,
        downloads: Flow<Boolean> = MutableStateFlow(false),
        limit: Flow<Int> = MutableStateFlow(0),
    ) = TorrentSessionKeeper(session, progressBridge, downloads, backgroundScope, log = {}, downloadLimit = limit)

    @Test
    fun `the session is started and paused on the keeper's thread, never the caller's`() {
        // The thread itself, not its name: with assertions on (Gradle's tests), kotlinx.coroutines names a thread
        // "keeper @coroutine#5" while a coroutine runs on it, and the pause can still be running when this test looks.
        var keeperThread: Thread? = null
        val executor = Executors.newSingleThreadExecutor { Thread(it, "keeper").also { t -> keeperThread = t } }
        val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
        try {
            val session = FakeSession()
            val keeper = TorrentSessionKeeper(session, progressBridge, MutableStateFlow(false), scope, 1, log = {})
            val caller = Thread.currentThread()
            var fetchedOn: Thread? = null

            runBlocking { keeper.awake { fetchedOn = Thread.currentThread() } }

            assertTrue("paused once idle", session.pausedOnce.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("listen", "start", "pause"), session.calls)
            assertTrue("no session call on the caller's thread", session.threads.none { it === caller })
            assertTrue("every session call on the keeper's thread", session.threads.all { it === keeperThread })
            // A metadata fetch can wait 20 s: it runs where it was called, not on the keeper's one thread.
            assertSame(caller, fetchedOn)
        } finally {
            scope.cancel()
            executor.shutdownNow()
        }
    }

    @Test
    fun `when nothing needs the session it is paused, and stopped only after a long idle`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session)

        keeper.awake { }
        advanceTimeBy(idle - 1)
        runCurrent()
        assertEquals(listOf("listen", "start"), session.calls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals("paused, so the next download of a queue finds its torrent", listOf("listen", "start", "pause"), session.calls)

        advanceTimeBy(longIdle - idle - 1)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause"), session.calls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals("no DHT node, sockets and paused torrents for the rest of the process", listOf("listen", "start", "pause", "stop"), session.calls)

        advanceTimeBy(60 * 60_000L) // an hour more with nothing to do
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "stop"), session.calls)
    }

    @Test
    fun `after the stop the next fetch starts the session again, with the listener it has`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session)
        keeper.awake { }
        advanceTimeBy(longIdle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "stop"), session.calls)

        keeper.awake { }

        assertEquals("started afresh, not resumed", listOf("listen", "start", "pause", "stop", "start"), session.calls)
        advanceTimeBy(idle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "stop", "start", "pause"), session.calls)
    }

    @Test
    fun `a download within the long idle keeps the session from being stopped`() = runTest {
        val downloads = MutableStateFlow(false)
        val session = FakeSession()
        val keeper = keeperOf(session, downloads)
        keeper.awake { }
        advanceTimeBy(longIdle - 1)
        runCurrent()

        downloads.value = true // the next download, its torrent's handle still there
        advanceTimeBy(10 * longIdle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "resume"), session.calls)

        downloads.value = false
        advanceTimeBy(longIdle)
        runCurrent()
        assertEquals("the long idle counts from the end of that download", listOf("listen", "start", "pause", "resume", "pause", "stop"), session.calls)
    }

    @Test
    fun `the next fetch resumes the paused session first, without starting it or adding the listener again`() =
        runTest {
            val session = FakeSession()
            val keeper = keeperOf(session)
            keeper.awake { }
            advanceTimeBy(idle)
            runCurrent()
            assertTrue(session.paused)

            val pausedWhileFetching = keeper.awake { session.paused }

            assertFalse("the metadata can't come in on a paused session", pausedWhileFetching)
            assertEquals(listOf("listen", "start", "pause", "resume"), session.calls)
        }

    @Test
    fun `a running download keeps the session awake, and it pauses once the downloads end`() = runTest {
        val downloads = MutableStateFlow(false)
        val session = FakeSession()
        val keeper = keeperOf(session, downloads)

        keeper.awake { } // the download's fetch starts the session
        downloads.value = true
        advanceTimeBy(10 * idle)
        runCurrent()
        assertEquals(listOf("listen", "start"), session.calls)

        downloads.value = false
        advanceTimeBy(idle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause"), session.calls)

        downloads.value = true // the next download, its handle already there
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "resume"), session.calls)
    }

    @Test
    fun `downloads alone don't start the session`() = runTest {
        val session = FakeSession()
        keeperOf(session, MutableStateFlow(true)) // an HTTP download

        advanceTimeBy(10 * idle)
        runCurrent()

        assertEquals(emptyList<String>(), session.calls)
    }

    @Test
    fun `a fetch within the idle delay puts the pause off`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session)

        keeper.awake { }
        advanceTimeBy(idle / 2)
        runCurrent()
        keeper.awake { }
        advanceTimeBy(idle - 1)
        runCurrent()
        assertEquals(listOf("listen", "start"), session.calls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause"), session.calls)
    }

    @Test
    fun `a session that can't start fails the fetch, and the next fetch starts it`() = runTest {
        val session = FakeSession().apply { startFailures = 1 }
        val keeper = keeperOf(session)

        val error = runCatching { keeper.awake { fail("ran without a session") } }.exceptionOrNull()
        assertEquals("no network", error?.message)

        keeper.awake { }
        advanceTimeBy(idle)
        runCurrent()
        assertEquals("tried again, then paused", listOf("listen", "start", "start", "pause"), session.calls)
    }

    @Test
    fun `a fetch that is cancelled lets go of the session`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session)

        val fetch = launch { keeper.awake { awaitCancellation() } }
        advanceTimeBy(10 * idle)
        runCurrent()
        assertEquals("held while the fetch runs", listOf("listen", "start"), session.calls)

        fetch.cancel()
        advanceTimeBy(idle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause"), session.calls)
    }

    @Test
    fun `the session starts with the speed limit, and takes a new one while it runs or is paused`() = runTest {
        val limit = MutableStateFlow(SpeedLimit.torrentBytesPerSecond(272f)) // the Thor check's 272 KB/s
        val session = FakeSession()
        val keeper = keeperOf(session, limit = limit)
        runCurrent()
        assertEquals("no session yet: nothing to give it to", emptyList<String>(), session.limits)

        keeper.awake { }
        assertEquals("given as it starts, before the fetch adds a torrent", listOf("278528"), session.limits)

        limit.value = SpeedLimit.torrentBytesPerSecond(100f)
        runCurrent()
        assertEquals(listOf("278528", "102400"), session.limits)

        advanceTimeBy(idle)
        runCurrent()
        assertTrue(session.paused)
        limit.value = SpeedLimit.torrentBytesPerSecond(Float.POSITIVE_INFINITY) // the slider back at "unrestricted"
        runCurrent()
        assertEquals(listOf("278528", "102400", "0"), session.limits)
    }

    @Test
    fun `a session started again after the stop gets the limit set meanwhile`() = runTest {
        val limit = MutableStateFlow(SpeedLimit.torrentBytesPerSecond(272f))
        val session = FakeSession()
        val keeper = keeperOf(session, limit = limit)
        runCurrent() // the setting is read
        keeper.awake { }
        advanceTimeBy(longIdle)
        runCurrent()
        assertEquals(listOf("listen", "start", "pause", "stop"), session.calls)

        limit.value = SpeedLimit.torrentBytesPerSecond(500f)
        runCurrent()
        assertEquals("a stopped session isn't given one", listOf("278528"), session.limits)

        keeper.awake { }
        assertEquals("the new session starts unlimited in libtorrent; the keeper limits it", listOf("278528", "512000"), session.limits)
    }

    @Test
    fun `a session that can't start is given no limit, and the next start gets it`() = runTest {
        val session = FakeSession().apply { startFailures = 1 }
        val keeper = keeperOf(session, limit = MutableStateFlow(1024))
        runCurrent() // the setting is read

        runCatching { keeper.awake { } }
        assertEquals(emptyList<String>(), session.limits)

        keeper.awake { }
        assertEquals(listOf("1024"), session.limits)
    }

    @Test
    fun `a metadata fetch runs without the speed limit, which comes back when it ends`() = runTest {
        // On the Thor at 272 KB/s, the first start's scrape timed out (20 s) on the GameCube, PlayStation 2 and PSP
        // torrents, whose metadata is megabytes: libtorrent counts it against the session's limit.
        val session = FakeSession()
        val keeper = keeperOf(session, limit = MutableStateFlow(SpeedLimit.torrentBytesPerSecond(272f)))
        runCurrent() // the setting is read
        var during: List<String>? = null

        keeper.awake { keeper.fetching { during = session.limits.toList() } }

        assertEquals("lifted while the fetch runs", listOf("278528", "0"), during)
        assertEquals("the setting's again once it ends", listOf("278528", "0", "278528"), session.limits)
    }

    @Test
    fun `the limit stays lifted until the last of several fetches ends`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session, limit = MutableStateFlow(SpeedLimit.torrentBytesPerSecond(272f)))
        runCurrent()
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        launch { keeper.awake { keeper.fetching { first.await() } } }
        launch { keeper.awake { keeper.fetching { second.await() } } }
        runCurrent()
        assertEquals(listOf("278528", "0"), session.limits)

        first.complete(Unit)
        runCurrent()
        assertEquals("the other fetch still runs", listOf("278528", "0"), session.limits)

        second.complete(Unit)
        runCurrent()
        assertEquals(listOf("278528", "0", "278528"), session.limits)
    }

    @Test
    fun `a new limit set during a fetch is given when the fetch ends`() = runTest {
        val limit = MutableStateFlow(SpeedLimit.torrentBytesPerSecond(272f))
        val session = FakeSession()
        val keeper = keeperOf(session, limit = limit)
        runCurrent()
        val fetched = CompletableDeferred<Unit>()
        launch { keeper.awake { keeper.fetching { fetched.await() } } }
        runCurrent()

        limit.value = SpeedLimit.torrentBytesPerSecond(100f)
        runCurrent()
        assertEquals("not while the fetch runs", listOf("278528", "0"), session.limits)

        fetched.complete(Unit)
        runCurrent()
        assertEquals(listOf("278528", "0", "102400"), session.limits)
    }

    @Test
    fun `with no limit set a fetch changes nothing`() = runTest {
        val session = FakeSession()
        val keeper = keeperOf(session, limit = MutableStateFlow(0))
        runCurrent()

        keeper.awake { keeper.fetching { } }

        assertEquals("only the start's", listOf("0"), session.limits)
    }

    @Test
    fun `only downloads fetching bytes keep the session awake`() {
        fun item(status: DownloadStatus) =
            DownloadItemModel("Snakes", "Snakes (World) (Aftermarket).zip", 0f, 0f, 9_900, status = status)

        assertTrue(anyDownloading(listOf(item(DownloadStatus.COMPLETED), item(DownloadStatus.DOWNLOADING))))
        DownloadStatus.entries.filter { it != DownloadStatus.DOWNLOADING }.forEach {
            assertFalse(it.name, anyDownloading(listOf(item(it))))
        }
        assertFalse(anyDownloading(emptyList()))
    }

}
