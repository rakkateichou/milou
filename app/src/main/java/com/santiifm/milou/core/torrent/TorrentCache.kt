package com.santiifm.milou.core.torrent

import java.io.File

/** Milou r: tidying libtorrent's download folder in the app cache (`cache/torrent_data`). */
object TorrentCache {
    /**
     * Deletes [dir] and its parents while they are empty, stopping at [root] (kept). A torrent file sits a few
     * folders deep (`Minerva_Myrient/RetroAchievements/RA - Nintendo Game Boy Advance/…`), and deleting only its
     * own folder left the rest of that tree behind after every download.
     */
    fun pruneEmptyDirs(dir: File?, root: File) {
        val stop = root.absoluteFile
        var current = dir?.absoluteFile
        while (current != null && current != stop && current.startsWith(stop)) {
            if (current.list()?.isEmpty() != true || !current.delete()) return
            current = current.parentFile
        }
    }
}
