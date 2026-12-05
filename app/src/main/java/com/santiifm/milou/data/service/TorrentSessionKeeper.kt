package com.santiifm.milou.data.service

import android.util.Log
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AlertListener
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

/**
 * Milou r: what [TorrentSessionKeeper] does with libtorrent's session. [RegistrySession] is the real one; the tests
 * record the calls and the threads they run on.
 */
interface SessionControl {
    /** Makes the native session (sockets, DHT). Blocks while it does. */
    fun start()

    /**
     * Drops every handle (the registry remembers the metadata of the last few) and ends the session. libtorrent4j's
     * `SessionManager.stop()` sleeps 750 ms, joins its alert thread and waits for the native shutdown, so the keeper
     * calls it on its own thread, and only after a long idle. Its alert listeners stay for the next start.
     */
    fun stop()

    /** Every torrent stops talking to peers; handles and their metadata stay. */
    fun pause()
    fun resume()
    fun addListener(listener: AlertListener)

    /**
     * Sets the session's download limit (libtorrent's `download_rate_limit`, shared by every torrent) to
     * [bytesPerSecond], 0 for none. Only a started session takes it, and a stop forgets it.
     */
    fun setDownloadLimit(bytesPerSecond: Int)
}

/** Milou r: the session of [TorrentHandleRegistry], the one the app downloads with. */
class RegistrySession(private val registry: TorrentHandleRegistry) : SessionControl {
    override fun start() = registry.start()
    override fun stop() = registry.stop()
    override fun pause() = registry.session().pause()
    override fun resume() = registry.session().resume()
    override fun addListener(listener: AlertListener) = registry.session().addListener(listener)
    override fun setDownloadLimit(bytesPerSecond: Int) = registry.session().downloadRateLimit(bytesPerSecond)
}

/**
 * Milou r: the libtorrent session's lifetime, for the whole process.
 *
 * DownloadForegroundService used to start the session in `onCreate` and stop it in `onDestroy`, on the main thread,
 * each time the last download ended. The stop froze the main thread for at least 750 ms (see [SessionControl.stop])
 * and dropped every handle, so the next download waited for the torrent's metadata again.
 *
 * Now:
 * - The session starts the first time a torrent needs it ([awake]), on the keeper's thread, never the caller's.
 *   Downloads alone don't start it (an HTTP download doesn't need it).
 * - It stays awake while a fetch holds it or a download is running ([downloadsActive]). [idleDelayMs] after the last
 *   one it is paused: the next download of a queue comes within seconds and finds its torrent there.
 * - [stopDelayMs] after the last one it is stopped, on the keeper's thread: a paused session still keeps its DHT node,
 *   listen sockets and port mappings, and every torrent a catalog scan added (paused, with its metadata), for as long
 *   as the process lives. Each download releases its torrent when it finishes anyway, and the metadata of the last few
 *   is remembered ([TorrentHandleRegistry.stop]), so stopping loses little. The next fetch starts it again.
 * - [listener] (the progress bridge) is added once, before the session first starts; libtorrent4j keeps its
 *   listeners across a stop.
 * - [downloadLimit] (the speed limit setting, in bytes per second) is given to the session each time it starts, and
 *   again when it changes while the session is there. A torrent used to run at full speed whatever the setting
 *   said: libtorrent's session started with no limit, and nothing ever gave it one.
 * - While a torrent's metadata is fetched ([fetching]) the session has no limit: libtorrent counts the metadata against
 *   it like a download, and at 272 KB/s a big torrent's took longer than the fetch may.
 *
 * Every call into the session runs in [scope], whose dispatcher must run one task at a time, so the state below
 * needs no lock.
 */
@Singleton
class TorrentSessionKeeper(
    private val session: SessionControl,
    private val listener: AlertListener,
    downloadsActive: Flow<Boolean>,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + CoroutineName("torrent-session") +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "Session keeper: ${e.message}", e) }
    ),
    private val idleDelayMs: Long = IDLE_DELAY_MS,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
    private val stopDelayMs: Long = STOP_DELAY_MS,
    downloadLimit: Flow<Int> = emptyFlow(),
) {
    @Inject constructor(
        registry: TorrentHandleRegistry,
        progressBridge: TorrentProgressBridge,
        progressTracker: DownloadProgressTracker,
        settings: SettingsRepository,
    ) : this(
        RegistrySession(registry), progressBridge, progressTracker.downloads.map(::anyDownloading),
        downloadLimit = settings.limitSpeed.map(SpeedLimit::torrentBytesPerSecond),
    )

    /** The keeper's dispatcher (and name), without its job: [awake] hops onto it. */
    private val serial: CoroutineContext = scope.coroutineContext.minusKey(Job)

    private var holds = 0
    private var downloading = false
    private var listening = false
    private var started = false
    private var paused = false
    private var pauseJob: Job? = null
    private var stopJob: Job? = null
    /** The download limit to give the session, in bytes per second; null until the setting is read. */
    private var limit: Int? = null
    /** The limit the session has now, as the keeper gave it; null for a new session (libtorrent's: none). */
    private var applied: Int? = null
    /** Metadata fetches running ([fetching]). */
    private var fetches = 0

    init {
        scope.launch {
            downloadsActive.distinctUntilChanged().collect { active ->
                downloading = active
                settle()
            }
        }
        scope.launch {
            downloadLimit.distinctUntilChanged().collect { bytesPerSecond ->
                limit = bytesPerSecond
                syncLimit()
            }
        }
    }

    /**
     * Runs [block] with the session started and not paused. The first call starts it, on the keeper's thread; if it
     * can't start, this throws what the start threw and the next call tries again.
     */
    suspend fun <T> awake(block: suspend () -> T): T {
        var held = false
        try {
            withContext(NonCancellable + serial) {
                holds++
                held = true
                if (!started) start()
                settle()
            }
            return block()
        } finally {
            if (held) withContext(NonCancellable + serial) {
                holds--
                settle()
            }
        }
    }

    /**
     * Runs [block], which fetches a torrent's metadata, with the session's download limit lifted until the last fetch
     * running ends; call it inside [awake], as it doesn't start the session. libtorrent counts the metadata against the
     * limit like any download: a big torrent's (the piece hashes of a PlayStation 2 or GameCube set, megabytes) took
     * longer than the fetch's 20 s at 272 KB/s, so on the Thor the first start's scrape failed for three consoles. A
     * download running meanwhile goes unlimited for those seconds too.
     */
    suspend fun <T> fetching(block: suspend () -> T): T {
        var counted = false
        try {
            withContext(NonCancellable + serial) {
                fetches++
                counted = true
                syncLimit()
            }
            return block()
        } finally {
            if (counted) withContext(NonCancellable + serial) {
                fetches--
                syncLimit()
            }
        }
    }

    private fun start() {
        if (!listening) {
            session.addListener(listener)
            listening = true
        }
        session.start()
        started = true
        paused = false
        applied = null // a new session has no limit, also after the keeper's stop
        log("Session started")
        syncLimit()
    }

    /**
     * Gives the session the limit it should have now, if it differs from what it has: none while a metadata fetch runs
     * ([fetching]), the setting's otherwise. A new session always gets the setting's.
     */
    private fun syncLimit() {
        if (!started) return
        val setting = limit ?: return
        val wanted = if (fetches > 0) 0 else setting
        if (wanted == applied) return
        if (succeeded("limit") { session.setDownloadLimit(wanted) }) {
            applied = wanted
            log(when {
                fetches > 0 -> "No download limit while metadata is fetched"
                wanted > 0 -> "Download limit ${wanted / 1024} KB/s"
                else -> "No download limit"
            })
        }
    }

    /**
     * Resumes the session while something needs it, pauses it [idleDelayMs] after nothing does, and stops it
     * [stopDelayMs] after.
     */
    private fun settle() {
        if (!started) return
        if (holds > 0 || downloading) {
            pauseJob?.cancel()
            pauseJob = null
            stopJob?.cancel()
            stopJob = null
            if (paused && succeeded("resume") { session.resume() }) {
                paused = false
                log("Session resumed")
            }
            return
        }
        if (!paused && pauseJob == null) {
            pauseJob = scope.launch {
                delay(idleDelayMs)
                pauseJob = null
                if (succeeded("pause") { session.pause() }) {
                    paused = true
                    log("Session paused: nothing to download")
                }
            }
        }
        if (stopJob == null) {
            stopJob = scope.launch {
                delay(stopDelayMs)
                stopJob = null
                pauseJob?.cancel()
                pauseJob = null
                // Stopped or not, the next fetch starts it afresh (a failed stop has dropped the handles anyway).
                succeeded("stop") { session.stop() }
                started = false
                paused = false
                applied = null
                log("Session stopped: nothing to download for ${stopDelayMs / 60_000} min")
            }
        }
    }

    private inline fun succeeded(what: String, call: () -> Unit): Boolean = try {
        call()
        true
    } catch (e: Exception) {
        log("Session $what failed: ${e.message}")
        false
    }

    companion object {
        private const val TAG = "TorrentSessionKeeper"

        /** Long enough to bridge the gap to a queue's next download, which waits 1 s before it starts. */
        const val IDLE_DELAY_MS = 10_000L

        /** How long the session stays paused before it is stopped (from the moment nothing needed it). */
        const val STOP_DELAY_MS = 10 * 60_000L
    }
}

/**
 * Milou r: whether any download needs the torrent session awake: the ones fetching bytes. Installing (copying,
 * unzipping) reads the finished file from the cache and doesn't.
 */
fun anyDownloading(downloads: List<DownloadItemModel>): Boolean =
    downloads.any { it.status == DownloadStatus.DOWNLOADING }
