package com.santiifm.milou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.data.local.entity.QueueEntity

@Dao
interface LibraryDao {
    // Library contents

    @Query("DELETE FROM library_entries WHERE consoleId = :consoleId")
    suspend fun clearConsole(consoleId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<LibraryEntryEntity>)

    @Transaction
    suspend fun replaceConsole(consoleId: String, entries: List<LibraryEntryEntity>) {
        clearConsole(consoleId)
        if (entries.isNotEmpty()) insertEntries(entries)
    }

    @Query("DELETE FROM library_entries WHERE consoleId NOT IN (:consoleIds)")
    suspend fun retainConsoles(consoleIds: List<String>)

    @Query("SELECT * FROM library_entries WHERE consoleId = :consoleId AND nameKey = :nameKey")
    suspend fun entriesFor(consoleId: String, nameKey: String): List<LibraryEntryEntity>

    @Query("SELECT COUNT(*) FROM library_entries")
    suspend fun entryCount(): Int

    // Installs

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putInstall(install: InstallEntity)

    @Query("SELECT * FROM installs WHERE consoleId = :consoleId AND fileName = :fileName")
    suspend fun install(consoleId: String, fileName: String): InstallEntity?

    @Query("DELETE FROM installs WHERE consoleId = :consoleId AND fileName = :fileName")
    suspend fun deleteInstall(consoleId: String, fileName: String)

    // Download queue

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putQueue(entry: QueueEntity)

    @Query(
        "UPDATE download_queue SET state = :state, message = :message " +
            "WHERE consoleId = :consoleId AND fileName = :fileName AND source = :source"
    )
    suspend fun setQueueState(consoleId: String, fileName: String, source: String, state: String, message: String?)

    @Query("DELETE FROM download_queue WHERE consoleId = :consoleId AND fileName = :fileName AND source = :source")
    suspend fun deleteQueue(consoleId: String, fileName: String, source: String)

    @Query("SELECT * FROM download_queue WHERE state IN ('QUEUED', 'ACTIVE') ORDER BY addedAt ASC")
    suspend fun pendingQueue(): List<QueueEntity>

    @Query("SELECT * FROM download_queue ORDER BY addedAt ASC")
    suspend fun allQueue(): List<QueueEntity>

    @Query("DELETE FROM download_queue WHERE state = 'DONE'")
    suspend fun clearFinishedQueue()
}
