package com.santiifm.milou.data.service

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.model.DownloadItemModel

/**
 * Milou r: which download an entry is. The file name alone, as downloads used to be keyed, isn't enough:
 * - 1,551 file names repeat across consoles (a GB and a GBC game can have the same name);
 * - 5,074 (console, file name) pairs are twins from a console's two sources, its games and its RetroAchievements
 *   sets ("Adventure Island (USA, Europe).zip" in both).
 *
 * [source] is the file's contentType (GAME, RETROACHIEVEMENTS, MISCELLANEOUS), not an identity of the source: the key
 * assumes at most one source of each type per console. The bundled catalog keeps to that, so the type tells its
 * sources apart; unlike a row id or a magnet link it stays the same when a source is rescanned or its torrent is
 * replaced, so a saved queue still finds its file.
 *
 * A source added on the Sources screen (Add URL, with a type the user picks) can break the assumption: two GAME sources
 * of one console with a file of the same name are one download to the queue, and a restore takes the row
 * BrowseDao.queuedFile finds first (the lowest id), which may be the other source's. The store plan drops that screen
 * with the old UI. Until then, nothing that outlives a download (install ownership, say) should be keyed on this.
 */
data class DownloadKey(val consoleId: String, val fileName: String, val source: String) {

    /** "gameboy/GAME/Tetris (World).zip": a Compose list key, and what the logs print. */
    override fun toString() = "$consoleId/$source/$fileName"

    companion object {
        fun of(file: DownloadableFileEntity) = DownloadKey(file.consoleId, file.fileName, file.contentType)
        fun of(entry: QueueEntity) = DownloadKey(entry.consoleId, entry.fileName, entry.source)

        /**
         * One file of each set of twins (same console and file name from different sources): the one from
         * [preferredSource], else the GAME one, else the first. For "every disc of a game", which would otherwise
         * download each disc once per source.
         */
        fun oneSourceEach(files: List<DownloadableFileEntity>, preferredSource: String): List<DownloadableFileEntity> =
            files.groupBy { it.consoleId to it.fileName }.values.map { twins ->
                twins.firstOrNull { it.contentType == preferredSource }
                    ?: twins.firstOrNull { it.contentType == GAME }
                    ?: twins.first()
            }

        private const val GAME = "GAME"
    }
}

/** Milou r: the download this list entry stands for. */
val DownloadItemModel.key: DownloadKey get() = DownloadKey(consoleId, fileName, source)
