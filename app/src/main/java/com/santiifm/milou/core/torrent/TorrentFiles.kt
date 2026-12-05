package com.santiifm.milou.core.torrent

/**
 * Milou r: whether one file of a torrent is there, from libtorrent's per-file progress (`fileProgress()`).
 *
 * Never from the torrent as a whole: Milou wants one file out of thousands, and right after the metadata arrives
 * it wants none, so libtorrent calls the torrent "finished" (and says so in a TORRENT_FINISHED alert) before a
 * byte of the file is downloaded. Taking that for the file's end installed an empty file ("Could not open the
 * archive").
 */
object TorrentFiles {
    /** Bytes of file [index] downloaded and checked so far; 0 while libtorrent has no per-file progress. */
    fun downloaded(fileProgress: LongArray?, index: Int): Long = fileProgress?.getOrNull(index) ?: 0L

    fun isComplete(fileProgress: LongArray?, index: Int, expectedSize: Long): Boolean =
        expectedSize > 0 && downloaded(fileProgress, index) >= expectedSize

    /** libtorrent's block: pieces are downloaded 16 KiB at a time. */
    const val BLOCK_SIZE = 16 * 1024

    /**
     * How much of file [index] to show as downloaded: libtorrent's per-file progress, or, while the torrent has no
     * whole piece yet ([piecesHad] 0), an estimate from the pieces being downloaded ([downloading], read only then);
     * never less than [previous], what was shown before.
     *
     * libtorrent's `file_progress` reports 0 for every file until the torrent has a whole, checked piece
     * (`if (num_have() == 0 ...)` in torrent::file_progress); only then does it count the blocks of the pieces still
     * coming in. A file smaller than a piece, or one lying across two pieces it shares with its neighbours (a big
     * torrent's pieces are often 16 MiB or more), gets its first whole piece at the end, so its download showed "0 B"
     * until it was done (a 13.8 MB NDS game, from a 38 GB torrent).
     *
     * The estimate spreads a piece's blocks evenly over it, while libtorrent fills a piece from its start: when the
     * first piece is whole, its count can be a little behind the estimate, and the progress holds until it catches up.
     */
    fun shown(
        previous: Long,
        fileProgress: LongArray?,
        index: Int,
        piecesHad: Int,
        span: FileSpan?,
        downloading: () -> List<PartialPiece>,
    ): Long {
        val exact = downloaded(fileProgress, index)
        val now = if (exact > 0 || piecesHad > 0 || span == null) exact else estimate(span, downloading())
        return maxOf(previous, now)
    }

    /**
     * The bytes of the file at [span] in the pieces being downloaded ([downloading]): each piece's blocks in, shared
     * out over the piece by how much of it is the file's. A piece is only whole once all of it is in, the neighbours'
     * bytes too, so this is how far the download of what the file needs has got, in the file's bytes.
     */
    fun estimate(span: FileSpan, downloading: List<PartialPiece>): Long {
        val fileEnd = span.offset + span.size
        var bytes = 0.0
        for (piece in downloading) {
            val start = piece.index.toLong() * span.pieceLength
            val end = minOf(start + span.pieceLength, span.totalSize)
            val overlap = minOf(end, fileEnd) - maxOf(start, span.offset)
            if (overlap <= 0 || end <= start) continue
            val pieceBytes = end - start
            val inBytes = minOf(piece.blocksIn.toLong() * BLOCK_SIZE, pieceBytes).coerceAtLeast(0)
            bytes += inBytes.toDouble() * overlap / pieceBytes
        }
        return bytes.toLong().coerceIn(0, span.size)
    }
}

/** Where a file lies in its torrent: [offset] and [size] in the torrent's bytes, and the torrent's pieces. */
data class FileSpan(val offset: Long, val size: Long, val pieceLength: Int, val totalSize: Long)

/** A piece libtorrent is downloading: its [index], and how many of its blocks are in (finished or being written). */
data class PartialPiece(val index: Int, val blocksIn: Int)
