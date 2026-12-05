package com.santiifm.milou.data.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The downloads starting on a torrent, and the end of a sibling's download on it. TorrentDownloadService and the
 * registry need libtorrent's native library: [TorrentStarts] is what they ask before removing a torrent.
 */
class TorrentStartsTest {
    private val starts = TorrentStarts()
    private var released = 0
    private var tracked = 0

    private fun release(key: String = PSX) = starts.releaseIfUnused(key, tracked = { tracked }) { released++ }

    @Test
    fun `a sibling's end doesn't remove the torrent under a download still starting on it`() = runBlocking {
        // B has the torrent's handle and is about to track its file when A, the last file tracked, fails.
        val tracking = CompletableDeferred<Unit>()
        val handed = CompletableDeferred<Unit>()
        val b = async { starts.during(PSX) { handed.complete(Unit); tracking.await(); tracked++ } }
        handed.await()

        assertFalse(release())
        assertEquals(0, released)

        tracking.complete(Unit)
        b.await()
        assertFalse("B's file is tracked now", release())
        tracked--
        assertTrue("B's end, the last of the torrent's", release())
        assertEquals(1, released)
    }

    @Test
    fun `the torrent stays until the last of two starts is done`() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val a = async { starts.during(PSX) { first.await() } }
        val b = async { starts.during(PSX) { second.await() } }
        first.complete(Unit)
        a.await()
        assertFalse(release())
        second.complete(Unit)
        b.await()
        assertTrue(release())
    }

    @Test
    fun `a start that fails gives the torrent back`() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { starts.during(PSX) { throw IllegalArgumentException("No torrentFileIndex") } }
        }
        assertTrue(release())
    }

    @Test
    fun `only the torrent being started is held`() = runBlocking {
        val going = CompletableDeferred<Unit>()
        val handed = CompletableDeferred<Unit>()
        val gba = async { starts.during(GBA) { handed.complete(Unit); going.await() } }
        handed.await()
        assertTrue(release(PSX))
        assertFalse(release(GBA))
        going.complete(Unit)
        gba.await()
    }

    @Test
    fun `a tracked file keeps the torrent, and a start with no torrent holds none`() = runBlocking {
        tracked = 1
        assertFalse(release())
        tracked = 0
        assertEquals("no magnet", 7, starts.during(null) { 7 })
        assertTrue(release())
        assertEquals(1, released)
    }

    private companion object {
        const val PSX = "magnet:?xt=urn:btih:psx"
        const val GBA = "magnet:?xt=urn:btih:gba"
    }
}
