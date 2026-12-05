package com.santiifm.milou.data.service

import android.util.Log
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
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
     * Drops every handle and ends the session. libtorrent4j's `SessionManager.stop()` sleeps 750 ms, joins its alert
     * thread and waits for the native shutdown. The keeper never calls it: it pauses instead.
     */
    fun stop()

    /** Every torrent stops talking to peers; handles and their metadata stay. */
    fun pause()
    fun resume()
    fun addListener(listener: AlertListener)
}

/** Milou r: the session of [TorrentHandleRegistry], the one the app downloads with. */
class RegistrySession(private val registry: TorrentHandleRegistry) : SessionControl {
    override fun start() = registry.start()
    override fun stop() = registry.stop()
    override fun pause() = registry.session().pause()
    override fun resume() = registry.session().resume()
    override fun addListener(listener: AlertListener) = registry.session().addListener(listener)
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
 *   one it is paused, never stopped, so the handles it has stay.
 * - [listener] (the progress bridge) is added once, before the session first starts.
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
) {
    @Inject constructor(
        registry: TorrentHandleRegistry,
        progressBridge: TorrentProgressBridge,
        progressTracker: DownloadProgressTracker,
    ) : this(RegistrySession(registry), progressBridge, progressTracker.downloads.map(::anyDownloading))

    /** The keeper's dispatcher (and name), without its job: [awake] hops onto it. */
    private val serial: CoroutineContext = scope.coroutineContext.minusKey(Job)

    private var holds = 0
    private var downloading = false
    private var listening = false
    private var started = false
    private var paused = false
    private var pauseJob: Job? = null

    init {
        scope.launch {
            downloadsActive.distinctUntilChanged().collect { active ->
                downloading = active
                settle()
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

    private fun start() {
        if (!listening) {
            session.addListener(listener)
            listening = true
        }
        session.start()
        started = true
        paused = false
        log("Session started")
    }

    /** Resumes the session while something needs it, and pauses it [idleDelayMs] after nothing does. */
    private fun settle() {
        if (!started) return
        if (holds > 0 || downloading) {
            pauseJob?.cancel()
            pauseJob = null
            if (paused && succeeded("resume") { session.resume() }) {
                paused = false
                log("Session resumed")
            }
        } else if (!paused && pauseJob == null) {
            pauseJob = scope.launch {
                delay(idleDelayMs)
                pauseJob = null
                if (succeeded("pause") { session.pause() }) {
                    paused = true
                    log("Session paused: nothing to download")
                }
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
    }
}

/**
 * Milou r: whether any download needs the torrent session awake: the ones fetching bytes. Installing (copying,
 * unzipping) reads the finished file from the cache and doesn't.
 */
fun anyDownloading(downloads: List<DownloadItemModel>): Boolean =
    downloads.any { it.status == DownloadStatus.DOWNLOADING }
