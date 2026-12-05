package com.santiifm.milou.data.service

import android.util.Log
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.util.Constants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Milou r: where the download queue is saved (`download_queue`), so unfinished downloads come back after a restart. */
interface QueueStore {
    /** Every saved entry, oldest first. */
    suspend fun all(): List<QueueEntity>
    suspend fun put(entry: QueueEntity)
    suspend fun setState(key: DownloadKey, state: String, message: String?)
    suspend fun delete(key: DownloadKey)

    /** The catalog file an entry stands for: the one from its source, else a twin from another source, else none. */
    suspend fun fileFor(entry: QueueEntity): DownloadableFileEntity?
}

/** Milou r: [QueueStore] in the app's database. */
class RoomQueueStore(private val libraryDao: LibraryDao, private val browseDao: BrowseDao) : QueueStore {
    override suspend fun all() = libraryDao.allQueue()
    override suspend fun put(entry: QueueEntity) = libraryDao.putQueue(entry)
    override suspend fun setState(key: DownloadKey, state: String, message: String?) =
        libraryDao.setQueueState(key.consoleId, key.fileName, key.source, state, message)
    override suspend fun delete(key: DownloadKey) = libraryDao.deleteQueue(key.consoleId, key.fileName, key.source)
    override suspend fun fileFor(entry: QueueEntity) = browseDao.queuedFile(entry.consoleId, entry.fileName, entry.source)
}

/**
 * Milou r: the download queue. DownloadService downloads and installs; this decides when each download runs, and keeps
 * its entry in [tracker] (what the screens show) and its saved row ([store]) in step:
 * - A started download is QUEUED, with its place in line, until a permit is free and its start delay has passed;
 *   then it is DOWNLOADING and its work runs. It used to show DOWNLOADING at 0 % the whole time it waited.
 * - At most [setLimit] run at once ([ResizableLimiter]); the setting can change while downloads wait.
 * - Downloads are told apart by [DownloadKey] (console, file name, source), not by file name.
 * - Two downloads of the same file name never run at once: twins install to the same place, and the torrent and HTTP
 *   caches (`torrent_data/<path in the torrent>`, `http_data/<file name>`) can give two consoles' files one path.
 *   The second waits in line; the downloads behind it don't wait for it.
 * - The saved queue is written in the order things happen (one writer), and a restored download keeps its place.
 *
 * [onEnded] runs after each download ends, however it ends (DownloadService stops its foreground service there when
 * nothing is left).
 */
class DownloadQueue(
    private val tracker: DownloadProgressTracker,
    private val store: QueueStore,
    private val scope: CoroutineScope,
    private val startDelayMs: Long = START_DELAY_MS,
    limit: Int = Constants.DEFAULT_CONCURRENT_DOWNLOADS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
    private val onEnded: () -> Unit = {},
) {
    /** A download's work: fetch the file and install it. Reports through [succeed] and [fail], or throws. */
    fun interface Work {
        suspend fun run()
    }

    /** One run of one download, from being queued to ending. */
    private class Ticket(val key: DownloadKey) {
        lateinit var job: Job
    }

    private val limiter = ResizableLimiter(limit)
    private val files = ConcurrentHashMap<DownloadKey, DownloadableFileEntity>()
    private val running = ConcurrentHashMap<DownloadKey, Ticket>()

    /** The tickets waiting, first come first; their place in line. Also the lock for starting and retrying. */
    private val line = ArrayList<Ticket>()
    private var lastAddedAt = 0L

    private val writes = Channel<suspend QueueStore.() -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (write in writes) {
                try {
                    store.write()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Could not save the queue: ${e.message}")
                }
            }
        }
    }

    fun setLimit(limit: Int) = limiter.setLimit(limit)

    /** Whether [key] is queued or running. */
    operator fun contains(key: DownloadKey) = running.containsKey(key)

    /** The catalog file of a download in the list. */
    fun file(key: DownloadKey): DownloadableFileEntity? = files[key]

    /**
     * For a download's work, between blocking reads: whether this download was stopped. Only the run that was stopped
     * sees it, not one started again since. (DownloadService used to look the download up by name after Stop had
     * taken it off the running ones, so it never saw it: a stopped HTTP download read on to the end of the file,
     * holding its permit, so the downloads waiting behind it waited for that too.)
     */
    suspend fun isStopped(): Boolean = !currentCoroutineContext().isActive

    /**
     * Queues [file] and runs [work] when its turn comes. A finished, failed or stopped entry for it is replaced.
     * Returns false, doing nothing, while it is already queued or running. [addedAt] keeps a restored entry's place.
     */
    fun start(file: DownloadableFileEntity, work: Work, addedAt: Long? = null): Boolean {
        val key = DownloadKey.of(file)
        synchronized(line) {
            if (running.containsKey(key)) return false
            tracker.removeDownload(key)
            tracker.addDownload(itemOf(file))
            files[key] = file
            save(file, addedAt)
            launch(key, "Download", work)
        }
        return true
    }

    /** Runs a failed or stopped download again, in its place in the list. */
    fun retry(key: DownloadKey, work: Work): Boolean {
        synchronized(line) {
            if (running.containsKey(key) || !tracker.canRetryDownload(key)) return false
            val file = files[key] ?: return false
            tracker.resetDownloadForRetry(key)
            tracker.setMessage(key, null)
            save(file, addedAt = null)
            launch(key, "Retry", work)
        }
        return true
    }

    /** Stops a queued or running download; its entry stays, STOPPED. Returns its file, if it is in the list. */
    fun cancel(key: DownloadKey): DownloadableFileEntity? {
        running.remove(key)?.job?.cancel()
        val file = files[key] ?: return null
        persist { setState(key, STOPPED, null) }
        return file
    }

    /** Stops a download if it runs and takes it off the list and out of the saved queue. Returns its file. */
    fun remove(key: DownloadKey): DownloadableFileEntity? {
        running.remove(key)?.job?.cancel()
        val file = files.remove(key)
        if (file != null) persist { delete(key) }
        tracker.removeDownload(key)
        return file
    }

    fun cancelAll() {
        running.keys.toList().forEach { running.remove(it)?.job?.cancel() }
    }

    /** The download installed: its entry says [message], and it leaves the saved queue. */
    fun succeed(file: DownloadableFileEntity, message: String?) {
        val key = DownloadKey.of(file)
        tracker.setMessage(key, message)
        tracker.updateDownloadStatus(key, DownloadStatus.COMPLETED)
        persist { delete(key) }
    }

    fun fail(file: DownloadableFileEntity, message: String?) {
        val key = DownloadKey.of(file)
        tracker.updateDownloadStatus(key, DownloadStatus.FAILED)
        tracker.setMessage(key, message)
        persist { setState(key, FAILED, message) }
    }

    /** Saves the state of a download whose entry already shows it (a torrent fails through its progress bridge). */
    fun saveState(file: DownloadableFileEntity, state: String, message: String?) {
        val key = DownloadKey.of(file)
        persist { setState(key, state, message) }
    }

    /**
     * [file] left the library: its finished entry says [message] instead of where it was installed, and so do its
     * twins' from the console's other sources, which installed to the same place. Another console's file of the same
     * name is still installed.
     */
    fun markRemoved(file: DownloadableFileEntity, message: String) {
        tracker.getDownloads()
            .filter { it.consoleId == file.consoleId && it.fileName == file.fileName && it.status == DownloadStatus.COMPLETED }
            .forEach { tracker.setMessage(it.key, message) }
    }

    /**
     * Brings the saved queue back after a restart, in its order: unfinished downloads are queued again, failed and
     * stopped ones are listed. An entry whose file left the catalog is dropped; one whose source did continues from
     * its twin, if there is one.
     */
    suspend fun restore(workFor: (DownloadableFileEntity) -> Work) {
        for (entry in store.all()) {
            val saved = DownloadKey.of(entry)
            val file = if (entry.state == DONE) null else store.fileFor(entry)
            if (file == null) {
                persist { delete(saved) }
                continue
            }
            val key = DownloadKey.of(file)
            if (key != saved) persist { delete(saved) }
            if (files.containsKey(key)) continue
            synchronized(line) { lastAddedAt = maxOf(lastAddedAt, entry.addedAt) }
            when (entry.state) {
                QUEUED, ACTIVE -> start(file, workFor(file), addedAt = entry.addedAt)
                else -> {
                    files[key] = file
                    tracker.addDownload(
                        itemOf(file).copy(
                            status = if (entry.state == FAILED) DownloadStatus.FAILED else DownloadStatus.STOPPED,
                            message = entry.message,
                        )
                    )
                    if (key != saved) persist { put(entry.copy(source = key.source)) }
                }
            }
        }
    }

    private fun launch(key: DownloadKey, what: String, work: Work) {
        val ticket = Ticket(key)
        ticket.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                limiter.withPermit(group = key.fileName) {
                    // A short wait before the network, as before, for the foreground service and the screens.
                    delay(startDelayMs)
                    leaveLine(ticket, started = true)
                    persist { setState(key, ACTIVE, null) }
                    work.run()
                }
            } catch (e: CancellationException) {
                // A retry may already have replaced this run; its entry isn't this run's to stop.
                if (running[key].let { it == null || it === ticket }) {
                    tracker.updateDownloadStatus(key, DownloadStatus.STOPPED)
                    persist { setState(key, STOPPED, null) }
                }
                throw e
            } catch (e: Exception) {
                log("$what failed for ${key.fileName}: ${e.message}")
                files[key]?.let { fail(it, e.message) }
            } finally {
                leaveLine(ticket, started = false)
                running.remove(key, ticket)
                onEnded()
            }
        }
        running[key] = ticket
        synchronized(line) {
            line += ticket
            tracker.updateDownloadStatus(key, DownloadStatus.QUEUED)
            publishPlaces()
        }
        ticket.job.start()
    }

    /** [started]: its turn came, so its entry goes from QUEUED to DOWNLOADING. */
    private fun leaveLine(ticket: Ticket, started: Boolean) = synchronized(line) {
        if (!line.remove(ticket)) return@synchronized
        if (started) tracker.startQueued(ticket.key)
        publishPlaces()
    }

    private fun publishPlaces() {
        tracker.setQueuePositions(line.withIndex().associate { (i, ticket) -> ticket.key to i + 1 })
    }

    /** A new or re-queued saved entry; [addedAt] (a restored entry's) keeps its place, a new one goes last. */
    private fun save(file: DownloadableFileEntity, addedAt: Long?) {
        val at = addedAt ?: synchronized(line) { maxOf(clock(), lastAddedAt + 1).also { lastAddedAt = it } }
        val entry = QueueEntity(file.consoleId, file.fileName, at, QUEUED, null, source = file.contentType)
        persist { put(entry) }
    }

    private fun persist(write: suspend QueueStore.() -> Unit) {
        writes.trySend(write)
    }

    private fun itemOf(file: DownloadableFileEntity) = DownloadItemModel(
        name = file.name,
        fileName = file.fileName,
        downloadSpeed = 0f,
        progress = 0f,
        fileSize = file.fileSize,
        status = DownloadStatus.QUEUED,
        consoleId = file.consoleId,
        source = file.contentType,
    )

    companion object {
        private const val TAG = "DownloadQueue"

        /** How long a download waits, holding its permit, before it starts. */
        const val START_DELAY_MS = 1000L

        // The states of a saved entry (download_queue.state).
        const val QUEUED = "QUEUED"
        const val ACTIVE = "ACTIVE"
        const val DONE = "DONE"
        const val FAILED = "FAILED"
        const val STOPPED = "STOPPED"
    }
}
