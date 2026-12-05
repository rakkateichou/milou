package com.santiifm.milou.data.service

import com.santiifm.milou.data.model.DownloadStatus
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.libtorrent4j.Priority

/**
 * Milou r: a torrent download between [DownloadService], [TorrentDownloadService] and [TorrentProgressBridge].
 *
 * The bridge tracks the file from the run's start until the torrent lets go of it, and polls libtorrent for it every
 * second. It reports the torrent's own stage only: it moves an entry that is DOWNLOADING to COMPLETED (the file's bytes
 * are all in) or FAILED (libtorrent's error), and leaves one the run or the queue took further alone. Its poll used to
 * write over anything: a failed or stopped torrent showed DOWNLOADING again a second later, and a file being copied or
 * unzipped into the library showed COMPLETED, so the foreground service could stop under the copy.
 *
 * A QUEUED entry is never the stage of the run whose file is tracked: the queue moves a run's entry to DOWNLOADING
 * before its work starts, and the work tracks the file. A tracked file under a QUEUED entry is an old run's, not yet let
 * go of, and the entry a newer run's (Retry, Download again) waiting for its turn: the old file must not make it
 * COMPLETED, or the foreground service, seeing nothing active, stops under the queued download.
 */
object TorrentRun {
    /** What the bridge's [status] makes of an entry that shows [current]: [status], or null to leave it alone. */
    fun bridgeMove(current: DownloadStatus?, status: DownloadStatus): DownloadStatus? =
        status.takeIf { it != current && current == DownloadStatus.DOWNLOADING }

    /** The status the bridge's poll gives an entry that shows [current], its file [complete] or not; null: none. */
    fun polled(current: DownloadStatus?, complete: Boolean): DownloadStatus? =
        bridgeMove(current, if (complete) DownloadStatus.COMPLETED else DownloadStatus.DOWNLOADING)

    /**
     * Whether the poll writes the file's progress and speed over an entry that shows [current]: DOWNLOADING or
     * COMPLETED. Not over an install's own progress (COPYING, UNZIPPING), a stopped or failed download's, nor a newer
     * run's waiting in line (QUEUED).
     */
    fun bridgeReports(current: DownloadStatus?): Boolean =
        current == DownloadStatus.DOWNLOADING || current == DownloadStatus.COMPLETED

    /**
     * The file priorities of a torrent of [numFiles] files whose downloads track the files [tracked]: those DEFAULT,
     * every other IGNORE (also a stopped or finished one, so it doesn't go on downloading beside its sibling).
     */
    fun priorities(numFiles: Int, tracked: Set<Int>): Array<Priority> =
        Array(numFiles) { if (it in tracked) Priority.DEFAULT else Priority.IGNORE }

    /**
     * Runs a torrent download: [run] starts it, waits for its end and moves the file, and says whether the file was
     * let go of already: by the move (finishDownload), by a start that never tracked it, or by a Stop (DownloadService
     * tells by the file's info being gone, so upstream's run and move stay as they were). However else the run ends
     * (FAILED, STOPPED, a failed move, an exception from the start or the move, Stop), [letGo] runs, also when the run
     * was cancelled. A run that ended FAILED used to stay tracked: the bridge's next poll showed it downloading for
     * good, Retry did nothing, and the torrent session and the foreground service never went idle. An error from
     * [letGo] doesn't hide one from [run].
     *
     * A new run of the same download can't be tracked before [letGo] is done: the queue runs downloads of one file name
     * one at a time, and the next one only starts once this run's job has completed.
     */
    suspend fun lettingGo(letGo: suspend () -> Unit, run: suspend () -> Boolean) {
        val letGoOf = try {
            run()
        } catch (e: Throwable) {
            withContext(NonCancellable) { runCatching { letGo() }.exceptionOrNull()?.let(e::addSuppressed) }
            throw e
        }
        if (!letGoOf) withContext(NonCancellable) { letGo() }
    }
}
