package com.santiifm.milou.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "downloadable_files",
    foreignKeys = [
        ForeignKey(
            entity = ConsoleEntity::class,
            parentColumns = ["id"],
            childColumns = ["consoleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("consoleId"), Index(value = ["consoleId", "nameKey"]), Index(value = ["consoleId", "title"])]
)
data class DownloadableFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Milou r: the No-Intro name without its extension (what the search index covers). */
    val name: String,
    val fileName: String,
    val consoleId: String,
    val downloadUrl: String,
    val fileSize: Long = 0L,
    val fileExtension: String = "",
    val torrentFileIndex: Int? = null,
    val torrentMagnet: String? = null,
    // Milou r: what the file name says, parsed once at scrape time (see RomColumns.kt).
    val title: String = "",
    val displayTitle: String = "",
    val nameKey: String = "",
    /** "|USA|Europe|" so a region filter is a LIKE '%|USA|%'. */
    val regions: String = "",
    /** "|En|Fr|". */
    val languages: String = "",
    val flags: Int = 0,
    val disc: Int = 0,
    val regionRank: Int = 0,
    /** GAME, RETROACHIEVEMENTS or MISCELLANEOUS: the kind of source the file came from. */
    val contentType: String = "GAME",
) {
    val isTorrent: Boolean get() = torrentFileIndex != null && torrentMagnet != null
}
