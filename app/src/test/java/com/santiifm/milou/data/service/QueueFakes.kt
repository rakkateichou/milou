package com.santiifm.milou.data.service

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.model.DownloadItemModel
import kotlinx.coroutines.CompletableDeferred

/** A catalog file as the scrapers make them: one per (console, source), named "<name>.zip". */
internal fun catalogFile(name: String, console: String = "gameboy", source: String = "GAME", id: Long = 0) =
    DownloadableFileEntity(
        id = id,
        name = name,
        fileName = "$name.zip",
        consoleId = console,
        downloadUrl = "magnet:?xt=urn:btih:$console-$source",
        fileSize = 9_700,
        fileExtension = "zip",
        torrentFileIndex = 0,
        torrentMagnet = "magnet:?xt=urn:btih:$console-$source",
        contentType = source,
    )

/** The saved queue in memory; [writes] lists what was written, in order. */
internal class FakeQueueStore(private val catalog: List<DownloadableFileEntity> = emptyList()) : QueueStore {
    val rows = LinkedHashMap<DownloadKey, QueueEntity>()
    val writes = mutableListOf<String>()

    override suspend fun all() = rows.values.sortedBy { it.addedAt }

    override suspend fun put(entry: QueueEntity) {
        rows[DownloadKey.of(entry)] = entry
        writes += "put ${DownloadKey.of(entry)} ${entry.state}"
    }

    override suspend fun setState(key: DownloadKey, state: String, message: String?) {
        rows[key]?.let { rows[key] = it.copy(state = state, message = message) }
        writes += "state $key $state"
    }

    override suspend fun delete(key: DownloadKey) {
        rows.remove(key)
        writes += "delete $key"
    }

    override suspend fun fileFor(entry: QueueEntity) =
        catalog.filter { it.consoleId == entry.consoleId && it.fileName == entry.fileName }
            .sortedByDescending { it.contentType == entry.source }
            .firstOrNull()
}

/** Downloads that run until the test lets each finish, as DownloadService's work reports. */
internal class FakeDownloads(private val queue: () -> DownloadQueue) {
    private val gates = HashMap<DownloadKey, CompletableDeferred<String?>>()
    val ran = mutableListOf<DownloadKey>()

    fun workFor(file: DownloadableFileEntity) = DownloadQueue.Work {
        val key = DownloadKey.of(file)
        ran += key
        val failure = CompletableDeferred<String?>().also { gates[key] = it }.await()
        if (failure == null) queue().succeed(file, "Installed") else queue().fail(file, failure)
    }

    fun finish(file: DownloadableFileEntity) = gates.getValue(DownloadKey.of(file)).complete(null)
    fun failWith(file: DownloadableFileEntity, reason: String) = gates.getValue(DownloadKey.of(file)).complete(reason)
}

internal fun DownloadProgressTracker.entryOf(file: DownloadableFileEntity): DownloadItemModel =
    getDownloads().single { it.key == DownloadKey.of(file) }
