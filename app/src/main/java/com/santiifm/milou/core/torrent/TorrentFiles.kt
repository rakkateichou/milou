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
}
