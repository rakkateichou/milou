package com.santiifm.milou.data.service

import com.santiifm.milou.data.local.dao.LibraryDao

/**
 * Milou r: which download caches go when the app starts, under `cacheDir`.
 * - `extraction_temp` always: nothing continues an extraction.
 * - `torrent_data` unless the saved queue has a queued or running download (libtorrent continues from its pieces).
 * - `http_data` never: a stopped or failed HTTP download keeps its part for Retry, also across a restart
 *   ([RangeDownload]), and those aren't "pending" in the saved queue. DownloadService.restoreQueue deletes the parts
 *   no listed download owns ([HttpPartials.prune]). It used to go with `torrent_data`, so a 4 GB PKG stopped at
 *   3.5 GB started again from 0 after the app was closed.
 */
object StaleCache {
    suspend fun dirs(libraryDao: LibraryDao): List<String> {
        val pending = try { libraryDao.pendingQueue().isNotEmpty() } catch (e: Exception) { false }
        return if (pending) listOf("extraction_temp") else listOf("extraction_temp", "torrent_data")
    }
}
