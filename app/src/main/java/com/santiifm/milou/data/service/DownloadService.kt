package com.santiifm.milou.data.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.santiifm.milou.core.install.InstallPlanner
import com.santiifm.milou.core.torrent.TorrentCache
import com.santiifm.milou.data.library.InstallOutcome
import com.santiifm.milou.data.library.LibraryInstaller
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.util.FileSizeFormat
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.SettingsRepository
import com.santiifm.milou.util.ArchiveUtils
import com.santiifm.milou.util.ArchiveExtractionUtils
import com.santiifm.milou.util.Constants
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DownloadService"

@Singleton
class DownloadService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val archiveExtractorService: ArchiveExtractorService,
    private val downloadSpeedController: DownloadSpeedController,
    private val downloadHttpClient: DownloadHttpClient,
    private val downloadProgressTracker: DownloadProgressTracker,
    private val downloadFileManager: DownloadFileManager,
    private val torrentDownloadService: TorrentDownloadService,
    private val torrentHandleRegistry: TorrentHandleRegistry,
    // Milou r: the ROM library and the persistent queue.
    private val libraryLocator: LibraryLocator,
    private val libraryInstaller: LibraryInstaller,
    private val libraryDao: LibraryDao,
    private val browseDao: BrowseDao
) {
    val downloads: StateFlow<List<DownloadItemModel>> = downloadProgressTracker.downloads

    private var foregroundServiceStarted = false
    // Milou r: keyed by DownloadKey (console, file name, source): file names repeat across consoles and sources.
    private val extractedFilesMap = ConcurrentHashMap<DownloadKey, List<String>>()

    // Single supervised scope for all internal coroutines — tied to this singleton's lifetime
    // so jobs are not orphaned if the service is destroyed.
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Milou r: the queue (order, QUEUED state, concurrency, the saved queue) is DownloadQueue's; this downloads.
    private val queue = DownloadQueue(
        downloadProgressTracker, RoomQueueStore(libraryDao, browseDao), serviceScope,
        onEnded = { checkServiceLifecycle() },
    )

    // Milou r: library-mode HTTP downloads continue where they stopped and are checked before they install.
    private val httpPartials by lazy { HttpPartials(File(context.cacheDir, "http_data")) }
    private val rangeDownload = RangeDownload(downloadHttpClient::createConnection)

    // Milou r: the speed limit setting as it is now (null until read). A running HTTP download keeps to a change at
    // once, as the torrents do; each used to keep the limit it started with to its end.
    private val speedLimitNow = settingsRepository.limitSpeed.map<Float, Float?> { it }
        .stateIn(serviceScope, SharingStarted.Eagerly, null)

    init {
        serviceScope.launch {
            settingsRepository.concurrentDownloads.collect { max -> queue.setLimit(max) }
        }
    }

    fun startDownload(file: DownloadableFileEntity) {
        // Milou r: one entry per download; starting it again replaces a finished/failed entry instead of adding one.
        if (!queue.start(file, workFor(file))) return
        startForegroundService()
    }

    /** Milou r: what a download does once its turn comes. */
    private fun workFor(file: DownloadableFileEntity) = DownloadQueue.Work {
        checkCacheSpace(file)
        when {
            file.isTorrent -> performTorrentDownload(file)
            // Into the cache, resumed and checked, then into the library. Upstream's path into a folder restarts.
            libraryLocator.libraryModeActive() -> performHttpDownloadToLibrary(file)
            else -> performHttpDownload(file)
        }
    }

    /** Milou r: restores the queue saved before the app was closed: resumes unfinished downloads, lists failed ones. */
    suspend fun restoreQueue() {
        queue.restore(::workFor)
        // The cache files of HTTP downloads no longer in the list, and older versions' leftovers, go.
        serviceScope.launch { httpPartials.prune(::listedHttpUrls) }
        if (downloadProgressTracker.hasActiveDownloads()) startForegroundService()
    }

    private fun listedHttpUrls() = downloadProgressTracker.getDownloads()
        .mapNotNull { queue.file(it.key) }
        .filterNot { it.isTorrent }
        .map { it.downloadUrl }

    private suspend fun fail(file: DownloadableFileEntity, message: String?) = queue.fail(file, message)

    private suspend fun succeed(file: DownloadableFileEntity, message: String?) = queue.succeed(file, message)

    /** Milou r: fail early, with a reason, rather than half way through a 4 GB download. */
    private fun checkCacheSpace(file: DownloadableFileEntity) {
        val archive = InstallPlanner.isArchive(file.leafName)
        val have = if (file.isTorrent) 0L else httpPartials.of(file.downloadUrl, file.leafName).length()
        val needed = HttpPartials.spaceNeeded(file.fileSize, archive, have)
        val free = context.cacheDir.usableSpace
        if (file.fileSize > 0 && needed > free) {
            throw IllegalStateException("Not enough space: needs about ${FileSizeFormat.format(needed)}, ${FileSizeFormat.format(free)} free")
        }
    }

    /** Milou r: installs a finished download into the ROM library. */
    private suspend fun installIntoLibrary(file: DownloadableFileEntity, source: File) {
        val key = DownloadKey.of(file)
        updateStatus(file, if (InstallPlanner.isArchive(file.leafName)) DownloadStatus.UNZIPPING else DownloadStatus.COPYING)
        downloadProgressTracker.setStepProgress(key, 0f)
        when (val outcome = libraryInstaller.install(file, source) { downloadProgressTracker.setStepProgress(key, it) }) {
            is InstallOutcome.Installed -> succeed(file, "Installed: ${outcome.summary}")
            is InstallOutcome.QueueDiscs -> {
                succeed(file, outcome.summary)
                // Each disc once, from the playlist's own source when it has the disc.
                DownloadKey.oneSourceEach(outcome.discs, file.contentType).forEach { startDownload(it) }
            }
            is InstallOutcome.Failed -> fail(file, outcome.reason)
        }
    }

    fun cancelDownload(key: DownloadKey) {
        val entity = queue.cancel(key) ?: return
        serviceScope.launch {
            // Milou r: at once, though the stopped run lets go of the file itself (TorrentRun.lettingGo): a run stopped
            // during a library copy goes on until the copy ends, and its file must not stay tracked meanwhile.
            if (entity.isTorrent) torrentDownloadService.cancelDownload(entity)
            // Milou r: after a torrent too. The queue drops it if Retry has started the download again meanwhile.
            updateStatus(entity, DownloadStatus.STOPPED)
        }
    }

    fun retryDownload(key: DownloadKey) {
        // The existing list entry is reset in place: calling startDownload would add a duplicate.
        val entity = queue.file(key) ?: return
        if (!queue.retry(key, workFor(entity))) return
        startForegroundService()
    }

    fun deleteDownload(key: DownloadKey, deleteFile: Boolean = false) {
        val entity = queue.remove(key)
        val extracted = extractedFilesMap.remove(key) ?: emptyList()
        serviceScope.launch {
            if (entity?.isTorrent == true) torrentDownloadService.cancelDownload(entity)
            // Milou r: an unfinished HTTP download's cache file goes with its entry.
            if (entity?.isTorrent == false) httpPartials.delete(entity.downloadUrl)
            if (deleteFile && entity != null) {
                // Milou r: library installs are removed by what was recorded at install time.
                if (!libraryInstaller.uninstall(entity)) downloadFileManager.deleteFileByName(entity, true, extracted)
            }
        }
    }

    /** Milou r: the game was removed from the library, so its finished download no longer says "Installed". */
    fun markRemoved(file: DownloadableFileEntity) = queue.markRemoved(file, "Removed from the library")

    fun cancelAllDownloads() = queue.cancelAll()

    fun getDownloads(): List<DownloadItemModel> = downloadProgressTracker.getDownloads()

    private suspend fun performTorrentDownload(file: DownloadableFileEntity) {
        Log.d(TAG, "Starting torrent download for ${file.fileName}")
        // Milou r: however the run ends, the torrent lets go of the file, unless the move or the start already did:
        // then the file's info is gone (TorrentRun, TorrentDownloadService.startDownload).
        TorrentRun.lettingGo(letGo = { torrentDownloadService.cancelDownload(file) }) {
            runTorrent(file)
            torrentDownloadService.getFileInfo(DownloadKey.of(file)) == null
        }
    }

    /** Milou r: upstream's torrent run. */
    private suspend fun runTorrent(file: DownloadableFileEntity) {
        torrentDownloadService.startDownload(file, requireSafDir = !libraryLocator.libraryModeActive())

        // Collect just this file's status as a distinct flow instead of polling the full
        // downloads list on every tick — O(1) vs O(n) and no busy-wait sleep.
        val key = DownloadKey.of(file)
        val finalStatus = downloadProgressTracker.downloads
            .map { list -> list.find { it.key == key }?.status }
            .distinctUntilChanged()
            .first { it == DownloadStatus.COMPLETED || it == DownloadStatus.FAILED || it == DownloadStatus.STOPPED }

        when (finalStatus) {
            DownloadStatus.FAILED  -> { Log.e(TAG, "Torrent FAILED: ${file.fileName}"); queue.saveState(file, DownloadQueue.FAILED, null); return }
            DownloadStatus.STOPPED -> { Log.i(TAG, "Torrent STOPPED: ${file.fileName}"); return }
            else -> moveTorrentFile(file)
        }
    }

    private suspend fun moveTorrentFile(file: DownloadableFileEntity) {
        try {
            val libraryMode = libraryLocator.libraryModeActive()
            val downloadDirUri = if (libraryMode) android.net.Uri.EMPTY else downloadFileManager.getDownloadDirectoryUri(file)
            if (!libraryMode && downloadDirUri == android.net.Uri.EMPTY)
                throw Exception("Download directory not configured or no longer accessible.")

            // Use the info cached at download-start time so this works even if the handle was
            // invalidated (e.g. session stopped during app shutdown before the copy finishes).
            val fileInfo = torrentDownloadService.getFileInfo(DownloadKey.of(file))
                ?: throw Exception("Could not get torrent file info for ${file.fileName}")
            val relativePath = fileInfo.relativePath
            val expectedSize = fileInfo.expectedSize
            val fileExtension = relativePath.substringAfterLast(".", "")

            val internalFile = File(context.cacheDir, "torrent_data/$relativePath")
            Log.d(TAG, "Internal torrent file: ${internalFile.absolutePath}, exists: ${internalFile.exists()}")

            if (!internalFile.exists())
                throw Exception("Internal torrent file not found at ${internalFile.absolutePath}")

            // libtorrent marks a file complete (via fileProgress) after hash-verification,
            // but its disk thread flushes writes asynchronously. Poll until the OS-visible
            // file size matches the torrent metadata size before we copy.
            // Also bail early if the session has been stopped (e.g. app shutdown) — the file
            // will never grow any further and the job should fail fast rather than wait 15s.
            var waitedMs = 0
            while (internalFile.length() < expectedSize && waitedMs < 15_000 && torrentHandleRegistry.isRunning) {
                Log.d(TAG, "Waiting for disk flush for ${file.fileName}: ${internalFile.length()}/$expectedSize bytes")
                delay(500)
                waitedMs += 500
            }
            if (internalFile.length() < expectedSize) {
                Log.w(TAG, "Disk flush incomplete for ${file.fileName}: ${internalFile.length()}/$expectedSize bytes written")
            }

            if (libraryMode) {
                installIntoLibrary(file, internalFile)
                internalFile.delete()
                TorrentCache.pruneEmptyDirs(internalFile.parentFile, File(context.cacheDir, "torrent_data"))
                // An install a Stop came too late for has its entry COMPLETED: no cancellation may turn it STOPPED.
                withContext(NonCancellable) { torrentDownloadService.finishDownload(file) }
                checkServiceLifecycle()
                return
            }

            val subPath = downloadFileManager.getSubPath(file)

            if (ArchiveUtils.isExtractable(fileExtension) && settingsRepository.autoUnzip.first()) {
                // Extract directly from cache — skips writing the compressed archive to SAF entirely.
                // Flow: cacheDir/torrent_data/ → extraction_temp/ → SAF destination
                Log.d(TAG, "Extracting torrent archive directly from cache: ${internalFile.name}")
                updateStatus(file, DownloadStatus.UNZIPPING)
                val extracted = archiveExtractorService.extractArchiveFile(
                    context, internalFile, downloadDirUri, subPath
                )
                if (extracted.isNotEmpty()) {
                    extractedFilesMap[DownloadKey.of(file)] = extracted
                } else {
                    Log.w(TAG, "Extraction produced no files for ${file.fileName}")
                }
            } else {
                // Non-archive or auto-unzip disabled: copy directly from cache to SAF
                val documentFile = downloadFileManager.createDocumentFile(file, downloadDirUri.toString(), subPath)
                    ?: throw Exception("Failed to create destination file in storage.")
                Log.d(TAG, "Copying torrent file to SAF: ${documentFile.uri}")
                updateStatus(file, DownloadStatus.COPYING)
                context.contentResolver.openOutputStream(documentFile.uri)?.use { out ->
                    BufferedOutputStream(out, Constants.EXTRACTION_BUFFER_SIZE).use { buffOut ->
                        internalFile.inputStream().use { it.copyTo(buffOut, Constants.EXTRACTION_BUFFER_SIZE) }
                    }
                } ?: throw Exception("Could not open output stream for ${documentFile.uri}")
            }

            // Clean up cache
            internalFile.delete()
            TorrentCache.pruneEmptyDirs(internalFile.parentFile, File(context.cacheDir, "torrent_data"))

            // Release handle only when no sibling files still downloading from same torrent
            torrentDownloadService.finishDownload(file)

            Log.i(TAG, "Torrent processed successfully: ${file.fileName}")
            succeed(file, null)
            checkServiceLifecycle()

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // Milou r: stopped (waiting for the disk, or before the install wrote anything), not failed
        } catch (e: Exception) {
            Log.e(TAG, "Error processing torrent file for ${file.fileName}: ${e.message}", e)
            fail(file, e.message)
        }
    }

    private suspend fun performHttpDownload(file: DownloadableFileEntity) {
        repeat(3) { attempt ->
            try {
                if (attempt > 0) delay(2000L * attempt)
                performHttpDownloadAttempt(file)
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Attempt ${attempt + 1} failed for ${file.fileName}: ${e.message}")
                if (attempt == 2) throw e
            }
        }
    }

    /**
     * Milou r: in library mode HTTP downloads go to the cache first, then into the library. The cache file continues
     * where an earlier attempt, a Stop or a restart left it, and must be the catalog's file before it is installed
     * ([RangeDownload]); it is deleted once installed (or the install failed), and kept for Retry otherwise, also
     * when a Stop came before the install wrote anything.
     */
    private suspend fun performHttpDownloadToLibrary(file: DownloadableFileEntity) {
        var speedLimit = settingsRepository.limitSpeed.first()
        val speedLimitJob = downloadSpeedController.createSpeedLimiter { speedLimit = it }
        val part = try {
            val expected = RangeDownload.Expected(file.fileSize) // the catalog has no hashes yet
            rangeDownload.fetch(file.downloadUrl, httpPartials.of(file.downloadUrl, file.leafName), expected) { input, output, offset, total ->
                streamWithProgress(input, output, file, speedLimit, total, offset)
            }
        } finally {
            speedLimitJob.cancel()
        }
        if (queue.isStopped()) return
        installIntoLibrary(file, part)
        httpPartials.delete(file.downloadUrl)
    }

    private suspend fun performHttpDownloadAttempt(file: DownloadableFileEntity) {
        val downloadDirUri = downloadFileManager.getDownloadDirectoryUri(file)
        if (downloadDirUri == android.net.Uri.EMPTY)
            throw Exception("Download directory not configured or no longer accessible.")

        var speedLimit = settingsRepository.limitSpeed.first()
        val speedLimitJob = downloadSpeedController.createSpeedLimiter { speedLimit = it }

        var inputStream: InputStream? = null
        var outputStream: OutputStream? = null
        var documentFile: DocumentFile? = null

        try {
            val connection = downloadHttpClient.createConnection(file.downloadUrl)
            val contentLength = connection.contentLengthLong
            inputStream = connection.inputStream

            val subPath = downloadFileManager.getSubPath(file)
            documentFile = downloadFileManager.createDocumentFile(file, downloadDirUri.toString(), subPath)
                ?: throw Exception("Failed to create file in storage.")
            outputStream = downloadFileManager.getOutputStream(documentFile)
                ?: throw Exception("Failed to open output stream for ${documentFile.uri}")

            streamWithProgress(inputStream, outputStream, file, speedLimit, contentLength)
            handlePostDownload(file, documentFile, subPath)

        } catch (e: kotlinx.coroutines.CancellationException) {
            documentFile?.let { downloadFileManager.deleteFile(it) }
            updateStatus(file, DownloadStatus.STOPPED)
            throw e
        } catch (e: Exception) {
            documentFile?.let { downloadFileManager.deleteFile(it) }
            updateStatus(file, DownloadStatus.FAILED)
            throw e
        } finally {
            speedLimitJob.cancel()
            inputStream?.close()
            outputStream?.close()
        }
    }

    private suspend fun streamWithProgress(
        input: InputStream,
        output: OutputStream,
        file: DownloadableFileEntity,
        initialSpeedLimit: Float,
        contentLength: Long,
        offset: Long = 0L // Milou r: the bytes a resumed download already had
    ) {
        val buffer = ByteArray(Constants.BUFFER_SIZE)
        var downloaded = 0L
        var bytesSinceCheck = 0L
        val startTime = System.currentTimeMillis()
        var lastUpdateTime = startTime
        var lastDownloaded = 0L
        var lastSpeedCheckTime = startTime

        // Milou r: a stopped download ends in an exception (the queue marks it STOPPED), not a normal return, or the
        // half file would be taken for the whole one.
        copyUntilStopped(input, output, buffer, isStopped = { queue.isStopped() }) { bytesRead ->
            downloaded += bytesRead
            bytesSinceCheck += bytesRead

            val now = System.currentTimeMillis()
            val timeSinceCheck = (now - lastSpeedCheckTime) / 1000f
            if (timeSinceCheck >= Constants.SPEED_CHECK_INTERVAL_MS / 1000f) {
                val spd = downloadSpeedController.calculateSpeed(bytesSinceCheck, timeSinceCheck)
                // Milou r: the setting is in KB/s, the speed in MB/s; and the setting as it is now.
                downloadSpeedController.applySpeedThrottling(spd, SpeedLimit.httpMbPerSecond(speedLimitNow.value ?: initialSpeedLimit), bytesSinceCheck, timeSinceCheck)
                lastSpeedCheckTime = now
                bytesSinceCheck = 0L
            }

            val progress = if (contentLength > 0)
                ArchiveExtractionUtils.calculateProgress(offset + downloaded, contentLength) else 0f

            if (downloadProgressTracker.shouldUpdateProgress(progress, lastUpdateTime, now)) {
                val elapsed = (now - lastUpdateTime) / 1000f
                val speedMBs = downloadSpeedController.calculateSpeed(downloaded - lastDownloaded, elapsed)
                    .takeIf { it > 0 }
                    ?: downloadSpeedController.calculateSpeed(downloaded, (now - startTime) / 1000f)
                downloadProgressTracker.updateDownloadProgress(DownloadKey.of(file), progress, speedMBs, offset + downloaded)
                lastUpdateTime = now
                lastDownloaded = downloaded
            }
        }
    }

    private suspend fun handlePostDownload(
        file: DownloadableFileEntity,
        documentFile: DocumentFile,
        subPath: String
    ) {
        if (!ArchiveUtils.isExtractable(file.fileExtension) || !settingsRepository.autoUnzip.first()) {
            succeed(file, null)
            checkServiceLifecycle()
            return
        }

        updateStatus(file, DownloadStatus.UNZIPPING)
        try {
            val extracted = archiveExtractorService.extractArchive(
                context, documentFile.uri, downloadFileManager.getDownloadDirectoryUri(file), subPath)
            if (extracted.isNotEmpty()) {
                downloadFileManager.deleteFile(documentFile)
                extractedFilesMap[DownloadKey.of(file)] = extracted
            } else {
                Log.w(TAG, "Extraction produced no files for ${file.fileName}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Extraction failed for ${file.fileName}: ${e.message}")
        }
        succeed(file, null)
        checkServiceLifecycle()
    }

    // Milou r: through the queue, which drops what a stopped run reports once the download has been started again.
    private suspend fun updateStatus(file: DownloadableFileEntity, status: DownloadStatus) =
        queue.setStatus(DownloadKey.of(file), status)

    private fun startForegroundService() {
        context.startForegroundService(Intent(context, DownloadForegroundService::class.java).apply {
            action = DownloadForegroundService.ACTION_START_SERVICE
        })
        foregroundServiceStarted = true
    }

    private fun checkServiceLifecycle() {
        if (foregroundServiceStarted && !downloadProgressTracker.hasActiveDownloads()) {
            context.startService(Intent(context, DownloadForegroundService::class.java).apply {
                action = DownloadForegroundService.ACTION_STOP_SERVICE
            })
            foregroundServiceStarted = false
        }
    }
}
