package com.santiifm.milou.data.service

import android.content.Context
import android.util.Log
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.util.FileParsingUtils
import com.santiifm.milou.util.StorageHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.libtorrent4j.Priority
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts a selective torrent file download:
 * 1. Gets the handle from [TorrentHandleRegistry] (instant cache hit after indexing).
 * 2. Sets every file to IGNORE except [DownloadableFileEntity.torrentFileIndex].
 * 3. Resumes the torrent and hands off to [TorrentProgressBridge] for updates.
 */
@Singleton
class TorrentDownloadService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: TorrentHandleRegistry,
    private val progressBridge: TorrentProgressBridge,
    private val downloadFileManager: DownloadFileManager,
    private val progressTracker: DownloadProgressTracker
) {
    data class TorrentFileInfo(val relativePath: String, val expectedSize: Long)

    // Caches file path/size at download-start time so moveTorrentFile can proceed even if the
    // handle is later invalidated (e.g. session stopped during app shutdown before copy finishes).
    // Milou r: keyed by DownloadKey: two consoles can have a file of the same name.
    private val fileInfoCache = ConcurrentHashMap<DownloadKey, TorrentFileInfo>()

    fun getFileInfo(key: DownloadKey): TorrentFileInfo? = fileInfoCache[key]

    /**
     * Milou r: the torrent isn't removed under a start that hasn't tracked its file yet ([TorrentStarts]). A start
     * that ends without tracking it (no metadata, a file index past the torrent's, no download folder) lets go of the
     * torrent it fetched, so a run's file is let go of once its info is gone ([getFileInfo]): moved, stopped, or never
     * tracked.
     */
    suspend fun startDownload(file: DownloadableFileEntity, requireSafDir: Boolean = true) {
        starts.during(file.torrentMagnet?.let(FileParsingUtils::optimizeMagnetUri)) { startTracking(file, requireSafDir) }
        if (fileInfoCache[DownloadKey.of(file)] == null) cancelDownload(file)
    }

    private suspend fun startTracking(file: DownloadableFileEntity, requireSafDir: Boolean) = withContext(Dispatchers.IO) {
        val magnet = file.torrentMagnet
            ?: throw IllegalArgumentException("No torrentMagnet on ${file.fileName}")
        val fileIndex = file.torrentFileIndex
            ?: throw IllegalArgumentException("No torrentFileIndex on ${file.fileName}")
        val key = DownloadKey.of(file)

        val handle = try {
            registry.getOrFetch(magnet)
        } catch (e: TorrentMetadataTimeoutException) {
            Log.e(TAG, "Metadata timeout: ${e.message}")
            progressTracker.updateDownloadStatus(key, DownloadStatus.FAILED)
            return@withContext
        }

        val torrentInfo = handle.torrentFile() ?: run {
            Log.e(TAG, "No TorrentInfo for ${file.fileName}")
            progressTracker.updateDownloadStatus(key, DownloadStatus.FAILED)
            return@withContext
        }

        if (fileIndex >= torrentInfo.numFiles()) {
            Log.e(TAG, "fileIndex $fileIndex out of range")
            progressTracker.updateDownloadStatus(key, DownloadStatus.FAILED)
            return@withContext
        }

        // Milou r: installs into the ROM library don't need the SAF download folder.
        if (requireSafDir) {
            val downloadDirUri = downloadFileManager.getDownloadDirectoryUri(file)
            val subPath = downloadFileManager.getSubPath(file)

            val finalDir = StorageHelper.createDirectory(context, downloadDirUri.toString(), subPath)
            if (finalDir == null) {
                Log.e(TAG, "Could not create/access download directory")
                progressTracker.updateDownloadStatus(key, DownloadStatus.FAILED)
                return@withContext
            }
        }

        // Cache file path/size before tracking so moveTorrentFile can find the file
        // even if the handle is gone at move time.
        val relativePath = torrentInfo.files().filePath(fileIndex)
        val expectedSize = torrentInfo.files().fileSize(fileIndex)
        fileInfoCache[key] = TorrentFileInfo(relativePath, expectedSize)

        // Track first so getTrackedFileIndicesForHandle includes this file when building priorities.
        progressBridge.trackDownload(key, fileIndex, handle)

        // Build merged priorities: IGNORE all files, then DEFAULT for every file currently tracked
        // from this torrent (including the one we just added). This prevents concurrent startDownload
        // calls from clobbering each other's priority and leaving sibling files un-downloaded.
        prioritizeTracked(handle, torrentInfo.numFiles()) // Milou r: also when cancel or finish keep the handle
        // Milou r: the handle was added in upload mode (TorrentHandleRegistry); the priorities are set now.
        handle.unsetFlags(TorrentFlags.UPLOAD_MODE)

        // Only move storage if the torrent isn't already downloading to our cache directory.
        // Calling moveStorage() is asynchronous — redundant calls on the same handle fire
        // unnecessary STORAGE_MOVED_ALERT events and can briefly pause in-flight downloads.
        val torrentDataDir = File(context.cacheDir, "torrent_data").apply { mkdirs() }
        val currentSavePath = try { handle.status().swig().save_path } catch (_: Exception) { null }
        if (currentSavePath != torrentDataDir.absolutePath) {
            handle.moveStorage(torrentDataDir.absolutePath)
        }

        handle.resume()

        Log.i(TAG, "Torrent resumed for ${file.fileName} — TorrentProgressBridge takes over")
    }

    suspend fun finishDownload(file: DownloadableFileEntity) = withContext(Dispatchers.IO) {
        val magnet = file.torrentMagnet ?: return@withContext
        val fileIndex = file.torrentFileIndex ?: return@withContext

        val key = DownloadKey.of(file)
        fileInfoCache.remove(key)
        val handle = registry.getCachedHandle(magnet)
        progressBridge.untrackDownload(key, fileIndex)

        val stillTracked = if (handle != null) progressBridge.countTrackedForHandle(handle) else 0
        if (stillTracked == 0) {
            releaseUnlessStarting(magnet) // Milou r
            Log.i(TAG, "Handle released after successful move for ${file.fileName}")
        } else {
            Log.i(TAG, "Handle kept alive after move for ${file.fileName} ($stillTracked files still active)")
            handle?.let(::prioritizeKept) // Milou r
        }
    }

    suspend fun cancelDownload(file: DownloadableFileEntity) = withContext(Dispatchers.IO) {
        val magnet = file.torrentMagnet ?: return@withContext
        val fileIndex = file.torrentFileIndex ?: return@withContext

        val key = DownloadKey.of(file)
        fileInfoCache.remove(key)
        val handle = registry.getCachedHandle(magnet)
        progressBridge.untrackDownload(key, fileIndex)

        val remainingForThisTorrent = if (handle != null) progressBridge.countTrackedForHandle(handle) else 0
        if (remainingForThisTorrent == 0) {
            releaseUnlessStarting(magnet) // Milou r
            Log.i(TAG, "Stopped and purged torrent download for ${file.fileName}")
        } else {
            Log.i(TAG, "Stopped tracking ${file.fileName}, handle kept alive ($remainingForThisTorrent files still active)")
            handle?.let(::prioritizeKept) // Milou r
        }

        // Milou r: DownloadService marks it STOPPED, unless the download was started again meanwhile.
    }

    companion object { private const val TAG = "TorrentDownloadService" }

    // Milou r: the downloads starting on each torrent; a sibling's end doesn't remove the torrent under them.
    private val starts = TorrentStarts()

    // Milou r: removes the torrent unless a download of it is starting or one of its files is tracked, looked at in one
    // step with the removal (TorrentStarts): a start can come between the caller's count and here.
    private fun releaseUnlessStarting(magnet: String) {
        val released = starts.releaseIfUnused(
            FileParsingUtils.optimizeMagnetUri(magnet),
            tracked = { registry.getCachedHandle(magnet)?.let(progressBridge::countTrackedForHandle) ?: 0 },
        ) { registry.releaseHandle(magnet) }
        if (!released) Log.i(TAG, "Torrent kept for a download that is starting or downloading: $magnet")
    }

    // Milou r: every file of the torrent IGNORE but the ones its downloads track (TorrentRun.priorities). One at a time:
    // a start and a stop on the same torrent each set them from the files they saw tracked, and the later write could
    // leave the file that had just started at IGNORE.
    private val priorityLock = Any()

    private fun prioritizeTracked(handle: TorrentHandle, numFiles: Int) = synchronized(priorityLock) {
        handle.prioritizeFiles(TorrentRun.priorities(numFiles, progressBridge.getTrackedFileIndicesForHandle(handle)))
    }

    // Milou r: a handle kept for a sibling's download. Its files kept their priorities, so a stopped file went on
    // downloading beside the sibling (only startDownload set them), and a finished, deleted one came back on a recheck.
    private fun prioritizeKept(handle: TorrentHandle) {
        try {
            val numFiles = handle.torrentFile()?.numFiles() ?: return
            prioritizeTracked(handle, numFiles)
        } catch (e: Exception) {
            Log.w(TAG, "Could not set the file priorities of a kept torrent: ${e.message}")
        }
    }
}
