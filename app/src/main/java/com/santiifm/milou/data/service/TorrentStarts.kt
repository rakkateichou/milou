package com.santiifm.milou.data.service

/**
 * Milou r: the downloads starting on each torrent, so the end of a sibling's doesn't remove the torrent under them.
 *
 * Each console's catalog is one torrent, so the downloads of a console's games share its handle. A start gets the
 * handle ([TorrentHandleRegistry.getOrFetch]) and only then tracks its file ([TorrentProgressBridge.trackDownload]). A
 * sibling ending in between (finished, failed, stopped) counted no tracked file of the torrent and removed it, and the
 * start went on with a dead handle: no metadata, or libtorrent's invalid_torrent_handle from its file priorities, and
 * its download failed for nothing. Now a torrent is removed only when no start of it runs and none of its files is
 * tracked, both looked at in one step that a start's claim can't come between. A start that comes after finds the
 * torrent gone and adds it again (from the metadata the registry remembers).
 *
 * Keys are torrents as the registry keys them (the optimized magnet, or the .torrent file's path).
 */
class TorrentStarts {
    private val running = HashMap<String, Int>()

    /** Runs [start], a download's start on the torrent [key] (null: none), with the torrent held for it. */
    suspend fun <T> during(key: String?, start: suspend () -> T): T {
        if (key == null) return start()
        synchronized(running) { running[key] = (running[key] ?: 0) + 1 }
        try {
            return start()
        } finally {
            synchronized(running) {
                val left = (running[key] ?: 1) - 1
                if (left > 0) running[key] = left else running.remove(key)
            }
        }
    }

    /**
     * Runs [release] (the torrent [key]'s removal) unless a start of it runs or [tracked] (its files still tracked)
     * counts any, in one step; returns whether it did.
     */
    fun releaseIfUnused(key: String, tracked: () -> Int, release: () -> Unit): Boolean = synchronized(running) {
        if (running.containsKey(key) || tracked() > 0) return false
        release()
        true
    }
}
