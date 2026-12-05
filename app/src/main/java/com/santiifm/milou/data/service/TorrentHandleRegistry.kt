package com.santiifm.milou.data.service

import android.content.Context
import android.util.Log
import com.santiifm.milou.core.torrent.TorrentMetadataMemory
import com.santiifm.milou.util.FileParsingUtils
import com.santiifm.milou.util.TorrentConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class TorrentHandleRegistry @Inject constructor(
    @ApplicationContext private val context: Context,
    // Milou r: starts the session (off the main thread) and holds it awake while a fetch runs.
    private val sessionKeeper: Provider<TorrentSessionKeeper>
) {

    // Milou r: made on first use, on the keeper's thread. Making it loads libtorrent's native library, and the
    // registry itself is made on the main thread (the screens' view models get it through DownloadService).
    private val session by lazy { SessionManager() }
    private val metadataMemory = TorrentMetadataMemory<TorrentInfo>()
    private val handles = ConcurrentHashMap<String, TorrentHandle>()
    private val fetchMutexes = ConcurrentHashMap<String, Mutex>()

    var handleCount: Int = 0
        private set

    fun start() {
        if (!session.isRunning) {
            session.start()
            TorrentConstants.DHT_BOOTSTRAP_NODES.forEach { (host, port) ->
                try { session.swig().add_dht_node(org.libtorrent4j.swig.string_int_pair(host, port)) }
                catch (e: Exception) { Log.w(TAG, "DHT node $host:$port failed: ${e.message}") }
            }
            Log.i(TAG, "libtorrent4j session started")
        }
    }

    fun stop() {
        if (session.isRunning) {
            // Milou r: the session keeper stops it after a long idle; the next download from one of these starts at once.
            handles.forEach { (uri, handle) -> rememberMetadata(uri, handle) }
            handles.values.forEach { if (it.isValid) it.pause() }
            handles.clear()
            fetchMutexes.clear()
            handleCount = 0
            session.stop()
            Log.i(TAG, "libtorrent4j session stopped")
        }
    }

    val isRunning: Boolean get() = session.isRunning

    // Milou r: the keeper starts the session if this is its first use, and keeps it awake while this runs. A torrent
    // that isn't here yet is fetched with the speed limit lifted (TorrentSessionKeeper.fetching).
    suspend fun getOrFetch(uri: String): TorrentHandle = sessionKeeper.get().let { keeper ->
        keeper.awake { if (getCachedHandle(uri) != null) getOrFetchAwake(uri) else keeper.fetching { getOrFetchAwake(uri) } }
    }

    private suspend fun getOrFetchAwake(uri: String): TorrentHandle = withContext(Dispatchers.IO) {
        val optimizedUri = if (uri.startsWith("magnet:")) FileParsingUtils.optimizeMagnetUri(uri) else uri
        handles[optimizedUri]?.takeIf { it.isValid }?.let { return@withContext it }
        val mutex = fetchMutexes.getOrPut(optimizedUri) { Mutex() }
        mutex.withLock {
            handles[optimizedUri]?.takeIf { it.isValid }?.let { return@withLock it }
            val handle = fetchMetadata(optimizedUri)
            handles[optimizedUri] = handle
            handleCount = handles.size
            Log.i(TAG, "Metadata cached (${handles.size} total handles)")
            handle
        }
    }

    fun getCachedHandle(magnet: String): TorrentHandle? {
        val optimizedMagnet = if (magnet.startsWith("magnet:")) FileParsingUtils.optimizeMagnetUri(magnet) else magnet
        return handles[optimizedMagnet]?.takeIf { it.isValid }
    }

    fun getCachedInfo(magnet: String): TorrentInfo? {
        val optimizedMagnet = if (magnet.startsWith("magnet:")) FileParsingUtils.optimizeMagnetUri(magnet) else magnet
        return handles[optimizedMagnet]?.takeIf { it.isValid }?.torrentFile()
    }

    fun releaseHandle(magnet: String) {
        val optimizedMagnet = if (magnet.startsWith("magnet:")) FileParsingUtils.optimizeMagnetUri(magnet) else magnet
        handles.remove(optimizedMagnet)?.let { handle ->
            if (handle.isValid) {
                rememberMetadata(optimizedMagnet, handle)
                try {
                    // Milou r: also drop the torrent's part file (.<infohash>.parts): it holds the pieces shared
                    // with neighbouring files, a few MB per download, and nothing else ever deletes it.
                    session.remove(handle, org.libtorrent4j.SessionHandle.DELETE_PARTFILE)
                } catch (e: Exception) {
                    Log.e(TAG, "Error removing torrent: ${e.message}")
                }
            }
        }
        fetchMutexes.remove(optimizedMagnet)
        handleCount = handles.size
        Log.i(TAG, "Released handle for $optimizedMagnet (${handles.size} remaining)")
    }

    fun session(): SessionManager = session

    /** Milou r: a copy of a magnet torrent's metadata (the handle's own goes with the torrent), for the next download. */
    private fun rememberMetadata(optimizedMagnet: String, handle: TorrentHandle) {
        if (!optimizedMagnet.startsWith("magnet:") || !handle.isValid) return
        try {
            val info = handle.torrentFile()?.swig()
            if (info != null) {
                metadataMemory.remember(optimizedMagnet, TorrentInfo(org.libtorrent4j.swig.torrent_info(info)))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not keep the metadata: ${e.message}")
        }
    }

    private suspend fun fetchMetadata(uri: String): TorrentHandle =
        withContext(Dispatchers.IO) {
            val params = if (uri.startsWith("magnet:")) {
                org.libtorrent4j.AddTorrentParams.parseMagnetUri(uri).also { p ->
                    // Milou r: with the metadata of an earlier download, the torrent is added complete.
                    val remembered = metadataMemory.recall(uri)
                    if (remembered != null) p.torrentInfo = remembered
                    Log.d(TAG, if (remembered != null) "Adding $uri with its remembered metadata"
                        else "Fetching metadata for $uri")
                }
            } else {
                Log.d(TAG, "Fetching metadata for $uri")
                val torrentFile = File(uri)
                val ti = org.libtorrent4j.TorrentInfo(torrentFile)
                val p = org.libtorrent4j.AddTorrentParams()
                p.torrentInfo = ti
                p
            }

            // Use cache directory for libtorrent metadata and downloads
            val torrentDataDir = File(context.cacheDir, "torrent_data").apply { mkdirs() }
            
            val swigParams = params.swig()
            swigParams.save_path = torrentDataDir.absolutePath
            // Milou r: upload mode until a download sets its file priorities (TorrentDownloadService.startDownload).
            // Otherwise libtorrent starts on every file the moment the metadata arrives, before waitForMetadata
            // can set them to IGNORE, and leaves pieces of other games in the cache. The metadata itself still
            // comes in (it isn't a piece download).
            swigParams.flags = swigParams.flags.or_(org.libtorrent4j.TorrentFlags.UPLOAD_MODE)

            val ec = org.libtorrent4j.swig.error_code()
            val swigHandle = try {
                session.swig().add_torrent(swigParams, ec)
            } catch (e: Exception) {
                null
            }
            
            val handle = if (swigHandle != null && swigHandle.is_valid) {
                TorrentHandle(swigHandle)
            } else {
                val infoHash = swigParams.info_hashes.v1
                val existingSwig = session.swig().find_torrent(infoHash)
                if (existingSwig != null && existingSwig.is_valid) {
                    TorrentHandle(existingSwig)
                } else {
                    val errorMsg = if (ec.value() != 0) ec.message() else "unknown error"
                    throw Exception("Failed to add torrent: $errorMsg [$uri]")
                }
            }

            // Immediately pause to prevent background downloading
            try {
                handle.pause()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to pause handle: ${e.message}")
            }

            handle.resume() // Resume just to fetch metadata
            waitForMetadata(handle, uri)
        }

    private suspend fun waitForMetadata(handle: TorrentHandle, uri: String): TorrentHandle {
        val result = withTimeoutOrNull(TorrentConstants.METADATA_FETCH_TIMEOUT_MS) {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    if (handle.isValid && handle.torrentFile() != null) {
                        // Once we have metadata, stop everything
                        handle.pause()
                        val info = handle.torrentFile()
                        if (info != null) {
                            val priorities = Array(info.numFiles()) { org.libtorrent4j.Priority.IGNORE }
                            handle.prioritizeFiles(priorities)
                        }
                        return@withTimeoutOrNull handle
                    }
                } catch (e: Exception) {
                    return@withTimeoutOrNull null
                }
                delay(TorrentConstants.METADATA_POLL_INTERVAL_MS)
            }
            null
        }

        if (result == null) {
            try {
                if (handle.isValid) session.swig().remove_torrent(handle.swig())
            } catch (_: Exception) {}
            throw TorrentMetadataTimeoutException(
                "Metadata fetch timed out after ${TorrentConstants.METADATA_FETCH_TIMEOUT_MS / 1000}s for: $uri"
            )
        }
        handle.pause()
        return handle
    }

    companion object { private const val TAG = "TorrentHandleRegistry" }
}

class TorrentMetadataTimeoutException(message: String) : Exception(message)
