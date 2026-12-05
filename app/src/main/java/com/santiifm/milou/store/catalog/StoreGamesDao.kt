package com.santiifm.milou.store.catalog

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.santiifm.milou.data.local.dao.ConsoleCount
import com.santiifm.milou.store.model.CatalogFile

/** Milou r: the store's games ([StoreGameEntity]): building them per console, and the store's queries over them. */
@Dao
interface StoreGamesDao {
    // Building

    @Query("SELECT id FROM consoles")
    suspend fun consoleIds(): List<String>

    @Query("SELECT consoleId, COUNT(*) AS fileCount, MAX(id) AS maxFileId FROM downloadable_files GROUP BY consoleId")
    suspend fun consoleFiles(): List<ConsoleFiles>

    @Query(
        "SELECT :consoleId AS consoleId, COUNT(*) AS fileCount, IFNULL(MAX(id), 0) AS maxFileId " +
            "FROM downloadable_files WHERE consoleId = :consoleId"
    )
    suspend fun consoleFiles(consoleId: String): ConsoleFiles

    @Query("SELECT * FROM store_builds")
    suspend fun builds(): List<StoreBuildEntity>

    @Query("SELECT $FILE_COLUMNS FROM downloadable_files WHERE consoleId = :consoleId")
    suspend fun catalogFiles(consoleId: String): List<CatalogFile>

    @Query("DELETE FROM store_games WHERE consoleId = :consoleId")
    suspend fun deleteGames(consoleId: String)

    @Query("DELETE FROM store_game_keys WHERE consoleId = :consoleId")
    suspend fun deleteKeys(consoleId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGames(games: List<StoreGameEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertKeys(keys: List<StoreGameKeyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putBuild(build: StoreBuildEntity)

    /** A console's games, keys and build record, all at once. */
    @Transaction
    suspend fun replaceConsole(
        consoleId: String, games: List<StoreGameEntity>, keys: List<StoreGameKeyEntity>, build: StoreBuildEntity,
    ) {
        deleteGames(consoleId)
        deleteKeys(consoleId)
        if (games.isNotEmpty()) insertGames(games)
        if (keys.isNotEmpty()) insertKeys(keys)
        putBuild(build)
    }

    // The store's queries

    @Query("SELECT consoleId, COUNT(*) AS count FROM store_games GROUP BY consoleId")
    suspend fun gameCounts(): List<ConsoleCount>

    /** A console's games by title, A to Z (No-Intro order: "Legend of Zelda, The" under L). */
    @Query("SELECT g.*, $OWNED AS owned FROM store_games g WHERE g.consoleId = :consoleId ORDER BY g.titleKey LIMIT :limit OFFSET :offset")
    suspend fun consolePage(consoleId: String, offset: Int, limit: Int): List<StoreGameRow>

    /** A console's shelf: games out in the preferred regions (USA, World) first, then by title. */
    @Query(CONSOLE_SHELF)
    suspend fun consoleShelf(consoleId: String, limit: Int): List<StoreGameRow>

    @Query(ACHIEVEMENTS_SHELF)
    suspend fun achievementsShelf(consoleId: String, limit: Int): List<StoreGameRow>

    @Query("SELECT g.*, $OWNED AS owned FROM store_games g WHERE g.consoleId = :consoleId AND g.titleKey IN (:titleKeys)")
    suspend fun games(consoleId: String, titleKeys: List<String>): List<StoreGameRow>

    /** Every game the library has a file of, by console and title. */
    @Query(
        "SELECT DISTINCT g.*, 1 AS owned FROM library_entries le " +
            "JOIN store_game_keys k ON k.consoleId = le.consoleId AND k.nameKey = le.nameKey " +
            "JOIN store_games g ON g.consoleId = k.consoleId AND g.titleKey = k.titleKey " +
            "ORDER BY g.consoleId, g.titleKey"
    )
    suspend fun owned(): List<StoreGameRow>

    /** The games whose files match an FTS4 query on the file names ([com.santiifm.milou.core.browse.BrowseQuery.ftsMatch]). */
    @Query(
        "SELECT DISTINCT g.consoleId, g.titleKey, g.title, g.displayTitle FROM downloadable_files df " +
            "JOIN store_game_keys k ON k.consoleId = df.consoleId AND k.nameKey = df.nameKey " +
            "JOIN store_games g ON g.consoleId = k.consoleId AND g.titleKey = k.titleKey " +
            "WHERE df.id IN (SELECT docid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH :match)"
    )
    suspend fun search(match: String): List<SearchCandidate>

    /** Every catalog file of a game. */
    @Query(
        "SELECT $FILE_COLUMNS FROM downloadable_files WHERE consoleId = :consoleId AND nameKey IN " +
            "(SELECT nameKey FROM store_game_keys WHERE consoleId = :consoleId AND titleKey = :titleKey)"
    )
    suspend fun gameFiles(consoleId: String, titleKey: String): List<CatalogFile>

    /** The keys of a game that the library has. */
    @Query(
        "SELECT DISTINCT k.nameKey FROM store_game_keys k " +
            "JOIN library_entries le ON le.consoleId = k.consoleId AND le.nameKey = k.nameKey " +
            "WHERE k.consoleId = :consoleId AND k.titleKey = :titleKey"
    )
    suspend fun libraryKeys(consoleId: String, titleKey: String): List<String>

    /** Every library entry, and whether a store game has it or it is a system file the catalog knows. */
    @Query(
        "SELECT le.consoleId, le.nameKey, le.path, le.size, (" +
            "EXISTS (SELECT 1 FROM store_game_keys k WHERE k.consoleId = le.consoleId AND k.nameKey = le.nameKey) OR " +
            "EXISTS (SELECT 1 FROM downloadable_files df WHERE df.consoleId = le.consoleId AND df.nameKey = le.nameKey " +
            "AND (df.flags & :systemFlags) != 0)) AS matched FROM library_entries le"
    )
    suspend fun libraryEntries(systemFlags: Int): List<LibraryEntryMatch>

    companion object {
        const val FILE_COLUMNS = "id, name, fileName, consoleId, fileSize, fileExtension, title, displayTitle, " +
            "nameKey, regions, languages, flags, disc, regionRank, contentType"

        /**
         * Whether the library has a file of the game `g`: each of the game's keys, looked up in the library. CROSS JOIN
         * keeps that order; with a plain JOIN SQLite went through every library entry of the console for every game,
         * which grows with the library.
         */
        const val OWNED = "EXISTS (SELECT 1 FROM store_game_keys k CROSS JOIN library_entries le " +
            "ON le.consoleId = k.consoleId AND le.nameKey = k.nameKey WHERE k.consoleId = g.consoleId AND k.titleKey = g.titleKey)"

        /**
         * Shelf order: USA (0) and World (1) first, the regions the store defaults to ([StoreGameEntity.regionGroup]),
         * then by title. A shelf reads it from an index and stops at its size; sorting `regionRank > 1` instead meant a
         * temporary sort of every game of the console for every shelf (the device took 64-84 ms for the shelves).
         */
        const val SHELF_ORDER = "g.regionGroup, g.titleKey"

        const val CONSOLE_SHELF =
            "SELECT g.*, $OWNED AS owned FROM store_games g WHERE g.consoleId = :consoleId ORDER BY $SHELF_ORDER LIMIT :limit"

        const val ACHIEVEMENTS_SHELF = "SELECT g.*, $OWNED AS owned FROM store_games g " +
            "WHERE g.consoleId = :consoleId AND g.hasAchievements = 1 ORDER BY $SHELF_ORDER LIMIT :limit"
    }
}
