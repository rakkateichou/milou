package com.santiifm.milou.data.service

import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.util.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadProgressTracker @Inject constructor() {

    private val _downloads = MutableStateFlow<List<DownloadItemModel>>(emptyList())
    val downloads: StateFlow<List<DownloadItemModel>> = _downloads

    // Milou r: entries are told apart by DownloadKey (console, file name, source), not by file name.
    fun updateDownloadStatus(key: DownloadKey, status: DownloadStatus) {
        _downloads.update { list ->
            list.map {
                if (it.key == key) it.copy(status = status, queuePosition = if (status == DownloadStatus.QUEUED) it.queuePosition else 0)
                else it
            }
        }
    }

    private val lastUpdateTimes = ConcurrentHashMap<DownloadKey, Long>()

    fun updateDownloadProgress(key: DownloadKey, progress: Float, speed: Float, downloadedBytes: Long) {
        val now = System.currentTimeMillis()
        val lastUpdate = lastUpdateTimes[key] ?: 0L

        if (shouldUpdateProgress(progress, lastUpdate, now)) {
            lastUpdateTimes[key] = now
            _downloads.update { list ->
                list.map { item ->
                    if (item.key == key) {
                        item.copy(
                            progress = progress,
                            downloadSpeed = speed,
                            downloadedBytes = downloadedBytes
                        )
                    } else {
                        item
                    }
                }
            }
        }
    }

    /** Milou r: a line under the item (install location, failure reason). */
    fun setMessage(key: DownloadKey, message: String?) {
        _downloads.update { list -> list.map { if (it.key == key) it.copy(message = message) else it } }
    }

    /** Milou r: progress of an install step (extracting, copying), without touching the download speed. */
    fun setStepProgress(key: DownloadKey, progress: Float) {
        val now = System.currentTimeMillis()
        val last = lastUpdateTimes[key] ?: 0L
        if (progress < 1f && now - last < Constants.PROGRESS_UPDATE_INTERVAL_MS) return
        lastUpdateTimes[key] = now
        _downloads.update { list -> list.map { if (it.key == key) it.copy(progress = progress.coerceIn(0f, 1f)) else it } }
    }

    /** Milou r: the places in line of the QUEUED entries (1 starts next). Entries no longer QUEUED are left alone. */
    fun setQueuePositions(positions: Map<DownloadKey, Int>) {
        _downloads.update { list ->
            list.map { item ->
                val position = positions[item.key]
                if (item.status == DownloadStatus.QUEUED && position != null && position != item.queuePosition)
                    item.copy(queuePosition = position)
                else item
            }
        }
    }

    /** Milou r: a queued download's turn came (DownloadQueue calls it for the run that starts, whatever its entry shows). */
    fun startQueued(key: DownloadKey) {
        _downloads.update { list ->
            list.map {
                if (it.key == key) it.copy(status = DownloadStatus.DOWNLOADING, queuePosition = 0)
                else it
            }
        }
    }

    fun addDownload(downloadItem: DownloadItemModel) {
        _downloads.update { it + downloadItem }
    }

    fun removeDownload(key: DownloadKey) {
        _downloads.update { list -> list.filter { it.key != key } }
        lastUpdateTimes.remove(key)
    }

    fun getDownloads(): List<DownloadItemModel> {
        return _downloads.value
    }

    fun resetDownloadForRetry(key: DownloadKey) {
        _downloads.update { list ->
            list.map { item ->
                if (item.key == key) {
                    item.copy(
                        // Milou r: back in line; DownloadQueue starts it when its turn comes.
                        status = DownloadStatus.QUEUED,
                        progress = 0f,
                        downloadSpeed = 0f,
                        downloadedBytes = 0L
                    )
                } else {
                    item
                }
            }
        }
    }

    fun canRetryDownload(key: DownloadKey): Boolean {
        return _downloads.value.any {
            it.key == key &&
            (it.status == DownloadStatus.FAILED || it.status == DownloadStatus.STOPPED)
        }
    }

    /** Milou r: and queued ones, which still have work to do (the foreground service stays for them). */
    fun hasActiveDownloads(): Boolean {
        return _downloads.value.any {
            it.status == DownloadStatus.QUEUED ||
            it.status == DownloadStatus.DOWNLOADING ||
            it.status == DownloadStatus.COPYING ||
            it.status == DownloadStatus.UNZIPPING
        }
    }

    fun shouldUpdateProgress(progress: Float, lastUpdateTime: Long, currentTime: Long): Boolean {
        return progress >= Constants.PROGRESS_COMPLETE ||
               (currentTime - lastUpdateTime) > Constants.PROGRESS_UPDATE_INTERVAL_MS
    }

    /**
     * Milou r: sets [key]'s status to what [next] makes of the status it shows (null leaves it), in one step: a
     * status set between a look at the entry and the write (a Stop, a failure) is never written over. Returns whether
     * it set it.
     */
    fun moveDownloadStatus(key: DownloadKey, next: (DownloadStatus) -> DownloadStatus?): Boolean {
        var moved = false
        _downloads.update { list ->
            moved = false
            list.map {
                val status = if (it.key == key) next(it.status) else null
                if (status == null) it
                else {
                    moved = true
                    val place = if (status == DownloadStatus.QUEUED) it.queuePosition else 0
                    it.copy(status = status, queuePosition = place)
                }
            }
        }
        return moved
    }
}
