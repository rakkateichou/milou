package com.santiifm.milou.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.santiifm.milou.data.local.entity.DownloadableFileEntity

/** A browse result: the catalog row and whether the library already has it. */
data class BrowseRow(
    @Embedded val file: DownloadableFileEntity,
    val inLibrary: Boolean,
)

data class ConsoleCount(val consoleId: String, val count: Int)

/** Milou r's browse queries; the SQL comes from [com.santiifm.milou.core.browse.BrowseQuery]. */
@Dao
interface BrowseDao {
    @RawQuery
    suspend fun page(query: SupportSQLiteQuery): List<BrowseRow>

    @RawQuery
    suspend fun count(query: SupportSQLiteQuery): Int

    @RawQuery
    suspend fun consoleCounts(query: SupportSQLiteQuery): List<ConsoleCount>

    @Query("SELECT regions FROM downloadable_files GROUP BY regions")
    suspend fun regionSets(): List<String>

    @Query("SELECT languages FROM downloadable_files GROUP BY languages")
    suspend fun languageSets(): List<String>

    @Query("SELECT * FROM downloadable_files WHERE id = :id")
    suspend fun byId(id: Long): DownloadableFileEntity?

    @Query("SELECT * FROM downloadable_files WHERE consoleId = :consoleId AND fileName = :fileName LIMIT 1")
    suspend fun byFileName(consoleId: String, fileName: String): DownloadableFileEntity?

    /** Every version of a game: same console, same title (regions, revisions, discs, translations...). */
    @Query(
        """SELECT * FROM downloadable_files WHERE consoleId = :consoleId AND title = :title COLLATE NOCASE
           ORDER BY disc ASC, regionRank ASC, fileName COLLATE NOCASE ASC LIMIT 200"""
    )
    suspend fun versions(consoleId: String, title: String): List<DownloadableFileEntity>

    @Query("SELECT * FROM downloadable_files WHERE consoleId = :consoleId AND nameKey IN (:nameKeys)")
    suspend fun byNameKeys(consoleId: String, nameKeys: List<String>): List<DownloadableFileEntity>

    @Query("SELECT COUNT(*) FROM downloadable_files")
    suspend fun total(): Int
}
