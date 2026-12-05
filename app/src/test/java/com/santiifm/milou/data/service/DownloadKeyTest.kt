package com.santiifm.milou.data.service

import com.santiifm.milou.data.model.DownloadStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Downloads used to be keyed by file name alone, so the second of two files with one name (a GB and a GBC game, or a
 * game and its twin from the console's RetroAchievements source) returned at `downloadJobs.containsKey(fileName)`:
 * it never downloaded, and its card showed the other one's progress.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadKeyTest {
    private val gb = catalogFile("Tetris (World)", console = "gameboy")
    private val gbc = catalogFile("Tetris (World)", console = "gameboy_color")
    private val gameTwin = catalogFile("Adventure Island (USA, Europe)", console = "gameboy", source = "GAME")
    private val raTwin = catalogFile("Adventure Island (USA, Europe)", console = "gameboy", source = "RETROACHIEVEMENTS")

    private class Setup(val tracker: DownloadProgressTracker, val downloads: FakeDownloads, val queue: DownloadQueue)

    private fun TestScope.setup(limit: Int = 3): Setup {
        val tracker = DownloadProgressTracker()
        lateinit var queue: DownloadQueue
        val downloads = FakeDownloads { queue }
        queue = DownloadQueue(tracker, FakeQueueStore(), backgroundScope, limit = limit, log = {})
        return Setup(tracker, downloads, queue)
    }

    private fun TestScope.startDelayPasses() {
        advanceTimeBy(DownloadQueue.START_DELAY_MS)
        runCurrent()
    }

    @Test
    fun `the key is the console, the file name and the source`() {
        assertEquals(DownloadKey("gameboy", "Tetris (World).zip", "GAME"), DownloadKey.of(gb))
        assertNotEquals(DownloadKey.of(gb), DownloadKey.of(gbc))
        assertNotEquals(DownloadKey.of(gameTwin), DownloadKey.of(raTwin))
        assertEquals("gameboy/RETROACHIEVEMENTS/Adventure Island (USA, Europe).zip", DownloadKey.of(raTwin).toString())
    }

    @Test
    fun `the same file name on GB and GBC downloads independently`() = runTest {
        val s = setup()
        assertTrue(s.queue.start(gb, s.downloads.workFor(gb)))
        assertTrue("not dropped for the GB one's sake", s.queue.start(gbc, s.downloads.workFor(gbc)))
        startDelayPasses()

        assertEquals(2, s.tracker.getDownloads().size)
        assertEquals("gameboy", s.tracker.entryOf(gb).consoleId)
        assertEquals("gameboy_color", s.tracker.entryOf(gbc).consoleId)
        // Never at once: the two torrents' cache paths can be the same (torrent_data/<path in the torrent>).
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(gb).status)
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(gbc).status)

        s.downloads.finish(gb)
        runCurrent()
        startDelayPasses()
        assertEquals(DownloadStatus.COMPLETED, s.tracker.entryOf(gb).status)
        assertEquals("Installed", s.tracker.entryOf(gb).message)
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(gbc).status)
        assertEquals(null, s.tracker.entryOf(gbc).message)

        s.downloads.finish(gbc)
        runCurrent()
        assertEquals(listOf(DownloadKey.of(gb), DownloadKey.of(gbc)), s.downloads.ran)
        assertEquals(DownloadStatus.COMPLETED, s.tracker.entryOf(gbc).status)
    }

    @Test
    fun `a file waiting for its namesake doesn't hold up the downloads behind it`() = runTest {
        val s = setup(limit = 3)
        val snakes = catalogFile("Snakes (World) (Aftermarket)")
        listOf(gb, gbc, snakes).forEach { s.queue.start(it, s.downloads.workFor(it)) }
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(snakes).status)
        assertEquals(DownloadStatus.QUEUED, s.tracker.entryOf(gbc).status)
        assertEquals(1, s.tracker.entryOf(gbc).queuePosition)
    }

    @Test
    fun `stopping one of two twins leaves the other alone`() = runTest {
        val s = setup()
        s.queue.start(gameTwin, s.downloads.workFor(gameTwin))
        s.queue.start(raTwin, s.downloads.workFor(raTwin))
        startDelayPasses()
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(gameTwin).status)
        assertEquals("twins install to the same place: one at a time", DownloadStatus.QUEUED, s.tracker.entryOf(raTwin).status)

        s.queue.cancel(DownloadKey.of(raTwin))
        runCurrent()
        assertEquals(DownloadStatus.STOPPED, s.tracker.entryOf(raTwin).status)
        assertEquals(DownloadStatus.DOWNLOADING, s.tracker.entryOf(gameTwin).status)
        assertTrue(DownloadKey.of(gameTwin) in s.queue)
    }

    @Test
    fun `a game removed from the library marks its twins' finished entries, not another console's`() = runTest {
        val s = setup(limit = 3)
        listOf(gb, gbc, raTwin).forEach { s.queue.start(it, s.downloads.workFor(it)) }
        startDelayPasses()
        s.downloads.finish(gb)
        s.downloads.finish(raTwin)
        runCurrent()
        startDelayPasses()
        s.downloads.finish(gbc)
        runCurrent()

        s.queue.markRemoved(gameTwin, "Removed from the library")
        s.queue.markRemoved(gb, "Removed from the library")
        assertEquals("the GAME file's twin installed to the same place", "Removed from the library", s.tracker.entryOf(raTwin).message)
        assertEquals("Removed from the library", s.tracker.entryOf(gb).message)
        assertEquals("the GBC game is still installed", "Installed", s.tracker.entryOf(gbc).message)
    }

    @Test
    fun `every disc once, from the chosen source when it has the disc`() {
        val disc1 = catalogFile("Final Fantasy VII (USA) (Disc 1)", console = "playstation")
        val disc1Ra = catalogFile("Final Fantasy VII (USA) (Disc 1)", console = "playstation", source = "RETROACHIEVEMENTS")
        val disc2Ra = catalogFile("Final Fantasy VII (USA) (Disc 2)", console = "playstation", source = "RETROACHIEVEMENTS")
        val disc2 = catalogFile("Final Fantasy VII (USA) (Disc 2)", console = "playstation")
        val disc3Ra = catalogFile("Final Fantasy VII (USA) (Disc 3)", console = "playstation", source = "RETROACHIEVEMENTS")
        val all = listOf(disc1, disc1Ra, disc2Ra, disc2, disc3Ra)

        assertEquals(listOf(disc1Ra, disc2Ra, disc3Ra), DownloadKey.oneSourceEach(all, "RETROACHIEVEMENTS"))
        assertEquals("GAME, else the only one", listOf(disc1, disc2, disc3Ra), DownloadKey.oneSourceEach(all, "GAME"))
        assertEquals(listOf(disc1, disc2, disc3Ra), DownloadKey.oneSourceEach(all, "MISCELLANEOUS"))
    }
}
