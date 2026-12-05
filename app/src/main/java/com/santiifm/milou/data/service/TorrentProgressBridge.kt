package com.santiifm.milou.data.service

import android.util.Log
import com.santiifm.milou.core.torrent.FileSpan
import com.santiifm.milou.core.torrent.PartialPiece
import com.santiifm.milou.core.torrent.TorrentFiles
import com.santiifm.milou.data.model.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.libtorrent4j.AlertListener
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.FileErrorAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges libtorrent4j alert callbacks into [DownloadProgressTracker] updates.
 * Registered as an alert listener on the session in [TorrentSessionKeeper].
 */
@Singleton
class TorrentProgressBridge @Inject constructor(
    private val progressTracker: DownloadProgressTracker
) : AlertListener {

    private data class TrackedFile(
        val fileIndex: Int,
        val handle: TorrentHandle,
        /** Cached at track time — fileSize never changes, no need to re-call JNI every tick. */
        val expectedSize: Long,
        /** Milou r: where the file lies in the torrent's pieces, read at track time too (TorrentFiles.shown). */
        val span: FileSpan? = null,
    ) {
        /** Milou r: the bytes last shown (TorrentFiles.shown). Only the poll writes it. */
        @Volatile var shownBytes = 0L
    }

    // Single map replaces the old separate `tracked` (fileName→index) and `handles` (fileName→handle).
    // Milou r: keyed by DownloadKey: two consoles can have a file of the same name.
    private val tracked = mutableMapOf<DownloadKey, TrackedFile>()
    // Polling runs on IO — avoids JNI calls on the main thread.
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var pollingJob: Job? = null

    fun trackDownload(key: DownloadKey, fileIndex: Int, handle: TorrentHandle) {
        // Read expectedSize outside the lock to avoid holding the monitor during a JNI call.
        val info = handle.torrentFile()
        val expectedSize = info?.files()?.fileSize(fileIndex) ?: 0L
        val span = info?.let { // Milou r
            FileSpan(it.files().fileOffset(fileIndex), expectedSize, it.pieceLength(), it.totalSize())
        }
        synchronized(this) {
            tracked[key] = TrackedFile(fileIndex, handle, expectedSize, span)
            startPolling()
        }
        Log.d(TAG, "Tracking $key at index $fileIndex")
    }

    fun untrackDownload(key: DownloadKey, fileIndex: Int) {
        synchronized(this) {
            tracked.remove(key)
            if (tracked.isEmpty()) stopPolling()
        }
    }

    private fun startPolling() {
        if (pollingJob != null) return
        pollingJob = scope.launch {
            while (true) {
                updateProgress()
                delay(1000L)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun updateProgress() {
        // Snapshot under lock so we never hold the monitor during JNI calls. libtorrent alert
        // callbacks (onTorrentFinished etc.) also acquire this lock, so holding it while calling
        // native methods risks a deadlock.
        val snapshot: Map<DownloadKey, TrackedFile>
        synchronized(this) { snapshot = tracked.toMap() }

        snapshot.forEach { (key, info) ->
            val handle = info.handle
            if (!handle.isValid) return@forEach

            val status = try { handle.status() } catch (e: Exception) { return@forEach }
            val total = info.expectedSize
            if (total <= 0) return@forEach

            // Milou r: this file's own progress only. The torrent's progress counts wanted pieces, and with
            // nothing wanted yet it reads as done.
            val fileProgressBytes = try { handle.fileProgress() } catch (e: Exception) { null }
            // Milou r: until the torrent has a whole piece, libtorrent says 0 for every file; the pieces coming in say
            // more. The download queue is read only then, and holds the pieces being downloaded, not the files.
            val downloaded = TorrentFiles.shown(
                info.shownBytes, fileProgressBytes, info.fileIndex, status.numPieces(), info.span,
            ) {
                try {
                    handle.downloadQueue.map { PartialPiece(it.pieceIndex(), it.finished() + it.writing()) }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            info.shownBytes = downloaded
            val progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val speedMBs = status.downloadPayloadRate() / (1024f * 1024f)

            val isFinished = TorrentFiles.isComplete(fileProgressBytes, info.fileIndex, total)

            val currentItem = progressTracker.downloads.value.find { it.key == key }
            val currentStatus = currentItem?.status

            // Milou r: the torrent's own stage only (TorrentRun), never over a stopped, failed, copying or unzipping
            // entry: the status in one step with what the entry shows then, as a Stop can come between.
            progressTracker.moveDownloadStatus(key) { TorrentRun.polled(it, isFinished) }
            if (TorrentRun.bridgeReports(currentStatus)) {
                progressTracker.updateDownloadProgress(key, progress, speedMBs, downloaded)
            }
        }
    }

    fun countTrackedForHandle(handle: TorrentHandle): Int {
        synchronized(this) {
            return tracked.values.count { it.handle.infoHash() == handle.infoHash() }
        }
    }

    fun getTrackedFileIndicesForHandle(handle: TorrentHandle): Set<Int> {
        synchronized(this) {
            return tracked.values
                .filter { it.handle.infoHash() == handle.infoHash() }
                .map { it.fileIndex }
                .toSet()
        }
    }

    override fun types(): IntArray = intArrayOf(
        AlertType.TORRENT_FINISHED.swig(),
        AlertType.FILE_ERROR.swig(),
        AlertType.TORRENT_ERROR.swig()
    )

    override fun alert(alert: Alert<*>) {
        when (alert.type()) {
            AlertType.TORRENT_FINISHED -> onTorrentFinished(alert as TorrentFinishedAlert)
            AlertType.FILE_ERROR       -> onFileError(alert as FileErrorAlert)
            AlertType.TORRENT_ERROR    -> onTorrentError(alert as TorrentErrorAlert)
            else -> Unit
        }
    }

    private fun onTorrentFinished(alert: TorrentFinishedAlert) {
        val handle = alert.handle() ?: return
        val snapshot: Map<DownloadKey, TrackedFile>
        synchronized(this) { snapshot = tracked.toMap() }
        // Milou r: libtorrent also posts this when the torrent had nothing wanted (all files ignored right after
        // the metadata came in). That alert can arrive just after a file is tracked, so only files whose own
        // bytes are all in count as done; the others finish through the progress polling.
        val fileProgress = try { handle.fileProgress() } catch (e: Exception) { null }
        snapshot.entries
            .filter { (_, info) -> info.handle.infoHash() == handle.infoHash() }
            .filter { (fn, info) ->
                TorrentFiles.isComplete(fileProgress, info.fileIndex, info.expectedSize).also { done ->
                    if (!done) Log.d(TAG, "Torrent finished alert, but $fn isn't downloaded yet")
                }
            }
            .forEach { (fn, _) ->
                // Milou r: only over the torrent's own stage (TorrentRun).
                if (progressTracker.moveDownloadStatus(fn) { TorrentRun.bridgeMove(it, DownloadStatus.COMPLETED) }) {
                    Log.i(TAG, "Torrent finished: $fn — Now moving")
                }
            }
    }

    private fun onFileError(alert: FileErrorAlert) {
        val handle = alert.handle() ?: return
        Log.e(TAG, "File error: ${alert.message()}")
        val snapshot: Map<DownloadKey, TrackedFile>
        synchronized(this) { snapshot = tracked.toMap() }
        snapshot.entries
            .filter { (_, info) -> info.handle.infoHash() == handle.infoHash() }
            .forEach { (fn, _) -> failIfDownloading(fn) } // Milou r
    }

    private fun onTorrentError(alert: TorrentErrorAlert) {
        val handle = alert.handle() ?: return
        Log.e(TAG, "Torrent error: ${alert.message()}")
        val snapshot: Map<DownloadKey, TrackedFile>
        synchronized(this) { snapshot = tracked.toMap() }
        snapshot.entries
            .filter { (_, info) -> info.handle.infoHash() == handle.infoHash() }
            .forEach { (fn, _) -> failIfDownloading(fn) } // Milou r
    }

    companion object { private const val TAG = "TorrentProgressBridge" }

    // Milou r: libtorrent's error fails the downloads still at the torrent's stage, not a finished file being moved or
    // installed (its run ends on its own), nor a stopped one.
    private fun failIfDownloading(key: DownloadKey) {
        progressTracker.moveDownloadStatus(key) { TorrentRun.bridgeMove(it, DownloadStatus.FAILED) }
    }
}
