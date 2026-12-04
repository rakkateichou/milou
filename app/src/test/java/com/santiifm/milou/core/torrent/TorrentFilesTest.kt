package com.santiifm.milou.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentFilesTest {
    @Test
    fun `a finished torrent is not a finished file`() {
        // Right after the metadata: nothing wanted, nothing downloaded. libtorrent says the torrent is finished.
        val progress = LongArray(1200)
        assertFalse(TorrentFiles.isComplete(progress, 999, 9_940))
        assertEquals(0L, TorrentFiles.downloaded(progress, 999))
    }

    @Test
    fun `the file is complete once its own bytes are in`() {
        val progress = LongArray(1200).also { it[999] = 4_096 }
        assertFalse(TorrentFiles.isComplete(progress, 999, 9_940))
        progress[999] = 9_940
        assertTrue(TorrentFiles.isComplete(progress, 999, 9_940))
        // Other files of the torrent don't count.
        assertFalse(TorrentFiles.isComplete(progress, 998, 9_940))
    }

    @Test
    fun `no progress or no size is never complete`() {
        assertFalse(TorrentFiles.isComplete(null, 0, 10))
        assertFalse(TorrentFiles.isComplete(LongArray(3), 5, 10))
        assertFalse("unknown size", TorrentFiles.isComplete(LongArray(3), 1, 0))
        assertEquals(0L, TorrentFiles.downloaded(null, 0))
    }
}
