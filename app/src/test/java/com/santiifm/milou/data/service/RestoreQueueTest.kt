package com.santiifm.milou.data.service

import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.model.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The saved queue across a restart, through the real `download_queue` table. It used to come back by file name:
 * `byFileName(console, file) LIMIT 1` took either twin, and every entry was saved again with a new time, written
 * from parallel coroutines.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RestoreQueueTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MilouDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor { it.run() }
        .setTransactionExecutor { it.run() }
        .build()

    @After
    fun close() = db.close()

    private val gbcTetris = catalogFile("Tetris (World)", console = "gameboy_color", id = 1)
    private val gbTetris = catalogFile("Tetris (World)", console = "gameboy", id = 2)
    private val gameTwin = catalogFile("Adventure Island (USA, Europe)", console = "gameboy", source = "GAME", id = 3)
    private val raTwin = catalogFile("Adventure Island (USA, Europe)", console = "gameboy", source = "RETROACHIEVEMENTS", id = 4)
    private val snakes = catalogFile("Snakes (World) (Aftermarket)", console = "gameboy", id = 5)
    private val worms = catalogFile("Worms (World) (Aftermarket)", console = "gameboy", id = 6)

    private suspend fun catalog(vararg files: DownloadableFileEntity) {
        db.manufacturerDao().insertManufacturer(ManufacturerEntity("nintendo", "Nintendo"))
        for (console in listOf("gameboy", "gameboy_color")) {
            db.consoleDao().insertConsole(ConsoleEntity(console, console, "nintendo", "[]"))
        }
        db.downloadableFileDao().insertFiles(files.toList())
    }

    /** One run of the app: its own list and queue over the same database. */
    private inner class Session(scope: TestScope, limit: Int, clock: () -> Long) {
        val tracker = DownloadProgressTracker()
        val scope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + Job())
        val downloads = FakeDownloads { queue }
        val queue: DownloadQueue = DownloadQueue(
            tracker, RoomQueueStore(db.libraryDao(), db.browseDao()), this.scope, limit = limit, clock = clock, log = {},
        )

        /** What the list shows: "console/source/file status". */
        fun shown() = tracker.getDownloads().map { "${it.key} ${it.status}" }
    }

    private suspend fun saved() = db.libraryDao().allQueue().map { "${DownloadKey.of(it)} ${it.state} ${it.addedAt}" }

    @Test
    fun `order, console and source survive a restart`() = runTest {
        catalog(gbcTetris, gbTetris, gameTwin, raTwin, snakes, worms)

        // First run: one at a time. Worms fails; the rest are running or waiting when the app is killed.
        val first = Session(this, limit = 1, clock = { 1_000L })
        for (file in listOf(worms, gbcTetris, gbTetris, raTwin, snakes)) first.queue.start(file, first.downloads.workFor(file))
        runCurrent()
        advanceTimeBy(DownloadQueue.START_DELAY_MS)
        runCurrent()
        first.downloads.failWith(worms, "Not enough space")
        runCurrent()
        advanceTimeBy(DownloadQueue.START_DELAY_MS)
        runCurrent()
        val before = saved()
        assertEquals(
            listOf(
                "gameboy/GAME/Worms (World) (Aftermarket).zip FAILED 1000",
                "gameboy_color/GAME/Tetris (World).zip ACTIVE 1001",
                "gameboy/GAME/Tetris (World).zip QUEUED 1002",
                "gameboy/RETROACHIEVEMENTS/Adventure Island (USA, Europe).zip QUEUED 1003",
                "gameboy/GAME/Snakes (World) (Aftermarket).zip QUEUED 1004",
            ),
            before,
        )
        // Killed: nothing more runs or is written.
        first.scope.cancel()

        // Second run, at an earlier clock: the queue comes back as it was, and new entries still go last.
        val second = Session(this, limit = 1, clock = { 10L })
        second.queue.restore { file -> DownloadQueue.Work { second.downloads.ran += DownloadKey.of(file); awaitCancellation() } }
        runCurrent()
        assertEquals(
            listOf(
                "gameboy/GAME/Worms (World) (Aftermarket).zip FAILED",
                "gameboy_color/GAME/Tetris (World).zip QUEUED",
                "gameboy/GAME/Tetris (World).zip QUEUED",
                "gameboy/RETROACHIEVEMENTS/Adventure Island (USA, Europe).zip QUEUED",
                "gameboy/GAME/Snakes (World) (Aftermarket).zip QUEUED",
            ),
            second.shown(),
        )
        assertEquals("Not enough space", second.tracker.entryOf(worms).message)
        assertEquals((1..4).toList(), listOf(gbcTetris, gbTetris, raTwin, snakes).map { second.tracker.entryOf(it).queuePosition })
        assertEquals(before.map { it.replace(" ACTIVE ", " QUEUED ") }, saved())

        advanceTimeBy(DownloadQueue.START_DELAY_MS)
        runCurrent()
        assertEquals("the first in line goes first", listOf(DownloadKey.of(gbcTetris)), second.downloads.ran)
        assertEquals(DownloadStatus.DOWNLOADING, second.tracker.entryOf(gbcTetris).status)

        second.queue.start(gameTwin, second.downloads.workFor(gameTwin))
        runCurrent()
        assertEquals("gameboy/GAME/Adventure Island (USA, Europe).zip QUEUED 1005", saved().last())
        second.scope.cancel()
    }

    @Test
    fun `an entry whose source left the catalog continues from its twin, and one whose file left is dropped`() = runTest {
        catalog(gameTwin, snakes)
        val first = Session(this, limit = 1, clock = { 1_000L })
        // Saved while the RetroAchievements file and Worms were still in the catalog.
        first.queue.start(raTwin, first.downloads.workFor(raTwin))
        first.queue.start(worms, first.downloads.workFor(worms))
        first.queue.start(snakes, first.downloads.workFor(snakes))
        runCurrent()
        first.scope.cancel()

        val second = Session(this, limit = 1, clock = { 1_000L })
        second.queue.restore { second.downloads.workFor(it) }
        runCurrent()
        assertEquals(
            listOf("gameboy/GAME/Adventure Island (USA, Europe).zip QUEUED", "gameboy/GAME/Snakes (World) (Aftermarket).zip QUEUED"),
            second.shown(),
        )
        assertEquals(
            listOf(
                "gameboy/GAME/Adventure Island (USA, Europe).zip QUEUED 1000",
                "gameboy/GAME/Snakes (World) (Aftermarket).zip QUEUED 1002",
            ),
            saved(),
        )
        second.scope.cancel()
    }

    @Test
    fun `a failed entry whose source left the catalog is listed from its twin, and still is after the next restart`() = runTest {
        catalog(gameTwin) // the RetroAchievements file is gone since the entry was saved
        db.libraryDao().putQueue(
            QueueEntity("gameboy", raTwin.fileName, 1_000, DownloadQueue.FAILED, "Not enough space", source = "RETROACHIEVEMENTS")
        )

        repeat(2) { run ->
            val session = Session(this, limit = 1, clock = { 1_000L })
            session.queue.restore { session.downloads.workFor(it) }
            runCurrent()
            assertEquals("run ${run + 1}", listOf("gameboy/GAME/Adventure Island (USA, Europe).zip FAILED"), session.shown())
            assertEquals("Not enough space", session.tracker.entryOf(gameTwin).message)
            assertEquals(listOf("gameboy/GAME/Adventure Island (USA, Europe).zip FAILED 1000"), saved())
            assertEquals("Not enough space", db.libraryDao().allQueue().single().message)
            session.scope.cancel()
        }
    }
}
