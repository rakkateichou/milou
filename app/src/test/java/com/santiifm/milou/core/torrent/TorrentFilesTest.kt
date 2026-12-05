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

    // The Thor check's Lone Wolf DS I (Es), file 324 of the 832 in the NDS RetroAchievements torrent (38 GB), at the
    // offset the catalog's sizes of files 0-323 give. With 16 MiB pieces it lies in the last 4,866,847 bytes of piece
    // 867 and the first 8,942,377 of piece 868, and no piece lies inside it.
    private val mib16 = 16 * 1024 * 1024
    private val loneWolf = FileSpan(offset = 14_557_756_641, size = 13_809_224, pieceLength = mib16, totalSize = 40_749_495_155)
    private val noPieces = LongArray(832) // what libtorrent's file_progress gives until the torrent has a whole piece

    private fun neverRead(): List<PartialPiece> = throw AssertionError("the download queue was read")

    @Test
    fun `before the torrent's first whole piece, the file shows what the pieces coming in hold of it`() {
        fun shown(vararg pieces: PartialPiece) = TorrentFiles.shown(0, noPieces, 324, piecesHad = 0, loneWolf) { pieces.toList() }

        assertEquals(0L, shown())
        assertEquals("no block in yet", 0L, shown(PartialPiece(867, 0), PartialPiece(868, 0)))
        // Half of piece 867 in (512 of its 1,024 blocks) and a quarter of 868.
        assertEquals(4_866_847L / 2 + 8_942_377L / 4, shown(PartialPiece(867, 512), PartialPiece(868, 256)))
        assertEquals("all blocks in, the pieces not checked yet", 13_809_224L, shown(PartialPiece(867, 1024), PartialPiece(868, 1024)))
        assertEquals(
            "pieces of other files don't count",
            8_942_377L / 4,
            shown(PartialPiece(866, 1024), PartialPiece(868, 256), PartialPiece(900, 1024)),
        )
    }

    @Test
    fun `once the torrent has a whole piece, libtorrent's own count is shown and the download queue isn't read`() {
        val progress = LongArray(832).also { it[324] = 8_942_377 } // piece 868 checked
        assertEquals(8_942_377L, TorrentFiles.shown(0, progress, 324, piecesHad = 1, loneWolf, ::neverRead))
        // A sibling's piece is whole: libtorrent counts this file's blocks itself, 0 included.
        assertEquals(0L, TorrentFiles.shown(0, noPieces, 324, piecesHad = 3, loneWolf, ::neverRead))
        // No span (no metadata when it was tracked): only libtorrent's count.
        assertEquals(0L, TorrentFiles.shown(0, noPieces, 324, piecesHad = 0, span = null, ::neverRead))
    }

    @Test
    fun `the progress never goes back when libtorrent's count takes over from the estimate`() {
        // Piece 867 three quarters in, 868 complete but not checked: the estimate. Then 868 passes its check, and
        // libtorrent counts 868's part and 867's blocks in the file's part only: 867 fills from its start, from the
        // part of the file before (Lone Wolf DS I (En)).
        val before = TorrentFiles.shown(0, noPieces, 324, piecesHad = 0, loneWolf) {
            listOf(PartialPiece(867, 768), PartialPiece(868, 1024))
        }
        assertEquals(4_866_847L * 3 / 4 + 8_942_377, before)
        val counted = LongArray(832).also { it[324] = 8_942_377 + 500_000 }

        assertEquals(before, TorrentFiles.shown(before, counted, 324, piecesHad = 1, loneWolf, ::neverRead))
        counted[324] = 13_000_000
        assertEquals(13_000_000L, TorrentFiles.shown(before, counted, 324, piecesHad = 1, loneWolf, ::neverRead))
    }

    @Test
    fun `a file in one piece, and the torrent's last piece, which is shorter`() {
        // A 300 KB file inside a 4 MiB piece: its share of the piece's progress.
        val small = FileSpan(offset = 5L * 4_194_304 + 1_000_000, size = 300_000, pieceLength = 4_194_304, totalSize = 100_000_000)
        assertEquals(150_000L, TorrentFiles.estimate(small, listOf(PartialPiece(5, 128))))
        // The torrent's last piece is 100,000,000 - 23 * 4 MiB = 3,531,008 bytes, 216 blocks (the last one short).
        val last = FileSpan(offset = 99_000_000, size = 1_000_000, pieceLength = 4_194_304, totalSize = 100_000_000)
        assertEquals(1_000_000L, TorrentFiles.estimate(last, listOf(PartialPiece(23, 216))))
        assertEquals(1_000_000L * 108 * 16_384 / 3_531_008, TorrentFiles.estimate(last, listOf(PartialPiece(23, 108))))
    }
}
