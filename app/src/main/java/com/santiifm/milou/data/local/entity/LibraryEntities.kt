package com.santiifm.milou.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * A file found in the ROM library (`ROMs/<platform>/...`), filed under every console that installs into that
 * folder. A catalog entry is "in library" when an entry of its console has its [nameKey].
 */
@Entity(
    tableName = "library_entries",
    primaryKeys = ["consoleId", "path"],
    indices = [Index(value = ["consoleId", "nameKey"])]
)
data class LibraryEntryEntity(
    val consoleId: String,
    /** Lower-case file name without extension, as [com.santiifm.milou.core.naming.RomInfo.nameKey]. */
    val nameKey: String,
    /** Absolute path. */
    val path: String,
    val size: Long,
    val modified: Long,
)

/** What Milou r put into the library for a catalog file, so it can be shown and removed again. */
@Entity(tableName = "installs", primaryKeys = ["consoleId", "fileName"])
data class InstallEntity(
    val consoleId: String,
    val fileName: String,
    /** Absolute paths of the files written, one per line. */
    val paths: String,
    val installedAt: Long,
)

/**
 * The download queue, kept across restarts so unfinished downloads resume. Keyed by console, file name and source
 * (see [com.santiifm.milou.data.service.DownloadKey]) rather than by row id, because rescanning a source re-creates
 * its rows.
 */
@Entity(tableName = "download_queue", primaryKeys = ["consoleId", "fileName", "source"])
data class QueueEntity(
    val consoleId: String,
    val fileName: String,
    /** The queue's order: oldest first. */
    val addedAt: Long,
    /** QUEUED, ACTIVE, DONE, FAILED or STOPPED. */
    val state: String,
    val message: String? = null,
    /** The file's contentType (GAME, RETROACHIEVEMENTS, ...): which of its console's sources it comes from. Since v5. */
    val source: String = "GAME",
)
