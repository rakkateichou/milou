package com.santiifm.milou.data.service

import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.model.DownloadStatus.COMPLETED
import com.santiifm.milou.data.model.DownloadStatus.COPYING
import com.santiifm.milou.data.model.DownloadStatus.DOWNLOADING
import com.santiifm.milou.data.model.DownloadStatus.FAILED
import com.santiifm.milou.data.model.DownloadStatus.QUEUED
import com.santiifm.milou.data.model.DownloadStatus.STOPPED
import com.santiifm.milou.data.model.DownloadStatus.UNZIPPING
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.libtorrent4j.Priority.DEFAULT
import org.libtorrent4j.Priority.IGNORE

/**
 * A torrent download between DownloadService, TorrentDownloadService and the progress bridge. The bridge and the
 * torrent service need libtorrent's native library, which this JVM doesn't have: their rules are tested here.
 */
class TorrentRunTest {
    // The bridge: its poll, every second, while the file is tracked.

    @Test
    fun `a late poll doesn't bring a failed or stopped torrent back`() {
        // libtorrent paused the torrent after a file error: the entry is FAILED, the file isn't complete. It showed
        // "Downloading 37 %" again a second later, for good, and Retry did nothing.
        for (ended in listOf(FAILED, STOPPED)) {
            assertNull(ended.name, TorrentRun.polled(ended, complete = false))
            assertNull(ended.name, TorrentRun.polled(ended, complete = true))
            assertFalse(ended.name, TorrentRun.bridgeReports(ended))
        }
    }

    @Test
    fun `a file being installed isn't taken for done, and the install's progress stands`() {
        // A 4 GB .iso copied into ROMs/ps2 showed "In library" for the whole copy, and its bar jumped to full.
        for (installing in listOf(COPYING, UNZIPPING)) {
            assertNull(installing.name, TorrentRun.polled(installing, complete = true))
            assertNull(installing.name, TorrentRun.polled(installing, complete = false))
            assertFalse(installing.name, TorrentRun.bridgeReports(installing))
        }
    }

    @Test
    fun `libtorrent's error fails only a download still at the torrent's stage`() {
        assertEquals(FAILED, TorrentRun.bridgeMove(DOWNLOADING, FAILED))
        assertNull("a finished file waiting for its move", TorrentRun.bridgeMove(COMPLETED, FAILED))
        assertNull("a file being installed", TorrentRun.bridgeMove(COPYING, FAILED))
        assertNull(TorrentRun.bridgeMove(STOPPED, FAILED))
        assertNull("done stays done", TorrentRun.bridgeMove(COMPLETED, COMPLETED))
    }

    @Test
    fun `the poll follows the torrent's own stage`() {
        assertNull("no write when nothing changes", TorrentRun.polled(DOWNLOADING, complete = false))
        assertEquals(COMPLETED, TorrentRun.polled(DOWNLOADING, complete = true))
        assertNull("a done file isn't downloading again", TorrentRun.polled(COMPLETED, complete = false))
        assertNull("an entry taken off the list", TorrentRun.polled(null, complete = true))
        for (shown in listOf(DOWNLOADING, COMPLETED)) assertTrue(shown.name, TorrentRun.bridgeReports(shown))
    }

    @Test
    fun `an old run's file leaves the entry of a newer run waiting in line alone`() {
        // Stop during a library copy, then Retry: the new run waits (QUEUED) for the old job, still copying. Had the
        // old file stayed tracked, its next poll made the queued entry COMPLETED at 100 %, and the old job's end then
        // stopped the foreground service, seeing nothing active, under the queued download.
        assertNull(TorrentRun.polled(QUEUED, complete = true))
        assertNull(TorrentRun.polled(QUEUED, complete = false))
        assertNull(TorrentRun.bridgeMove(QUEUED, COMPLETED))
        assertNull(TorrentRun.bridgeMove(QUEUED, FAILED))
        assertFalse("nor shows its progress", TorrentRun.bridgeReports(QUEUED))
    }

    @Test
    fun `a status set between the bridge's look at the entry and its write stands`() {
        val tracker = DownloadProgressTracker()
        tracker.addDownload(item("Tetris (World).zip", DOWNLOADING))
        tracker.addDownload(item("Tetris (World).zip", DOWNLOADING, console = "gameboy_color"))
        val gb = DownloadKey("gameboy", "Tetris (World).zip", "GAME")
        var looks = 0

        val moved = tracker.moveDownloadStatus(gb) { shown ->
            // The file is complete; a Stop comes between this look and the write.
            if (looks++ == 0) tracker.updateDownloadStatus(gb, STOPPED)
            TorrentRun.polled(shown, complete = true)
        }

        assertFalse(moved)
        assertEquals(listOf(STOPPED, DOWNLOADING), tracker.getDownloads().map { it.status })
        assertFalse("the next poll leaves it too", tracker.moveDownloadStatus(gb) { TorrentRun.polled(it, false) })
        assertTrue("only its own entry", tracker.moveDownloadStatus(gb.copy(consoleId = "gameboy_color")) { COMPLETED })
        assertEquals(listOf(STOPPED, COMPLETED), tracker.getDownloads().map { it.status })
    }

    // The run, in DownloadService: the torrent lets go of the file however it ends.

    @Test
    fun `a run that ends without moving the file lets go of it`() = runBlocking {
        // FAILED, STOPPED, or a move that failed ("Internal torrent file not found").
        var letGo = 0
        TorrentRun.lettingGo(letGo = { letGo++ }) { false }
        assertEquals(1, letGo)
    }

    @Test
    fun `a moved file was let go of by the move`() = runBlocking {
        var letGo = 0
        TorrentRun.lettingGo(letGo = { letGo++ }) { true }
        assertEquals(0, letGo)
    }

    @Test
    fun `a run that throws lets go of the file, and its own error stands`() {
        var letGo = 0
        val e = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                TorrentRun.lettingGo(letGo = { letGo++; throw RuntimeException("JNI") }) {
                    throw IllegalStateException("Not enough space")
                }
            }
        }
        assertEquals(1, letGo)
        assertEquals("Not enough space", e.message)
        assertEquals("JNI", e.suppressed.single().message)
    }

    @Test
    fun `a stopped run lets go of the file, though it was cancelled`() = runBlocking {
        // TorrentDownloadService.cancelDownload suspends (it moves to the IO threads) and must still run to its end.
        var letGo = 0
        val waiting = CompletableDeferred<Unit>()
        val run = launch {
            TorrentRun.lettingGo(letGo = { delay(1); letGo++ }) { waiting.complete(Unit); awaitCancellation() }
        }
        waiting.await()
        run.cancelAndJoin()
        assertEquals(1, letGo)
    }

    @Test
    fun `a run stopped just as it ends still lets go of the file`() = runBlocking {
        var letGo = 0
        launch {
            TorrentRun.lettingGo(letGo = { delay(1); letGo++ }) { currentCoroutineContext().job.cancel(); false }
        }.join()
        assertEquals(1, letGo)
    }

    // The file priorities. Each console is one torrent, so two games of a console downloading at once share a handle.

    @Test
    fun `only the files still tracked download`() {
        // Games at index 1 and 3; the one at 1 was stopped (or finished and deleted), 3 goes on.
        assertArrayEquals(arrayOf(IGNORE, DEFAULT, IGNORE, DEFAULT, IGNORE), TorrentRun.priorities(5, setOf(1, 3)))
        assertArrayEquals(arrayOf(IGNORE, IGNORE, IGNORE, DEFAULT, IGNORE), TorrentRun.priorities(5, setOf(3)))
    }

    @Test
    fun `a file index past the torrent's files is left out`() {
        assertArrayEquals(arrayOf(DEFAULT, IGNORE), TorrentRun.priorities(2, setOf(0, 7)))
        assertArrayEquals(arrayOf(IGNORE, IGNORE), TorrentRun.priorities(2, emptySet()))
    }

    private fun item(fileName: String, status: DownloadStatus, console: String = "gameboy") = DownloadItemModel(
        name = fileName, fileName = fileName, downloadSpeed = 0f, progress = 0f, fileSize = 9_700, status = status,
        consoleId = console,
    )
}
