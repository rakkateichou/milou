package com.santiifm.milou.store.catalog

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.santiifm.milou.store.model.CatalogFile
import com.santiifm.milou.store.model.GameKey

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

    /** A console's games, keys and build record, all at once; the record counts the games. */
    @Transaction
    suspend fun replaceConsole(
        consoleId: String, games: List<StoreGameEntity>, keys: List<StoreGameKeyEntity>, build: StoreBuildEntity,
    ) {
        deleteGames(consoleId)
        deleteKeys(consoleId)
        if (games.isNotEmpty()) insertGames(games)
        if (keys.isNotEmpty()) insertKeys(keys)
        putBuild(build.copy(gameCount = games.size))
    }

    // The store's queries

    /**
     * The consoles that have store games, by name, and how many: counted when each was built, as counting the rows
     * meant reading all 28,000 of them for every Store tab.
     */
    @Query(CONSOLES_WITH_GAMES)
    suspend fun consolesWithGames(): List<ConsoleGames>

    /** A console's games by title, A to Z (No-Intro order: "Legend of Zelda, The" under L). */
    @Query("SELECT g.*, $OWNED AS owned FROM store_games g WHERE g.consoleId = :consoleId ORDER BY g.titleKey LIMIT :limit OFFSET :offset")
    suspend fun consolePage(consoleId: String, offset: Int, limit: Int): List<StoreGameRow>

    /** Every console's shelf, up to [limit] games each: by console, then in shelf order ([CONSOLE_SHELVES]). */
    @Query(CONSOLE_SHELVES)
    suspend fun consoleShelves(limit: Int): List<StoreGameRow>

    /** Every console's achievements shelf, up to [limit] games each: by console, then in shelf order. */
    @Query(ACHIEVEMENT_SHELVES)
    suspend fun achievementShelves(limit: Int): List<GameKey>

    /**
     * The games of any of [consoleIds] whose title is any of [titleKeys]: every pair is looked up in the primary key,
     * so asking for a few games of several consoles is one query. The caller keeps the pairs it wants.
     */
    @Query(GAMES)
    suspend fun games(consoleIds: List<String>, titleKeys: List<String>): List<StoreGameRow>

    /** The first [limit] games (-1: all) the library has a file of, by console and title ([OWNED_GAMES]). */
    @Query(OWNED_GAMES)
    suspend fun owned(limit: Int): List<StoreGameRow>

    /** The games whose files match an FTS4 query on the file names ([com.santiifm.milou.core.browse.BrowseQuery.ftsMatch]). */
    @Query(
        "SELECT DISTINCT g.consoleId, g.titleKey, g.title, g.displayTitle FROM downloadable_files df " +
            "JOIN store_game_keys k ON k.consoleId = df.consoleId AND k.nameKey = df.nameKey " +
            "JOIN store_games g ON g.consoleId = k.consoleId AND g.titleKey = k.titleKey " +
            "WHERE df.id IN (SELECT docid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH :match)"
    )
    suspend fun search(match: String): List<SearchCandidate>

    /**
     * Up to [limit] games whose name, display or No-Intro as search compares them, starts with a query: the names from
     * [low] (the query) up to [high] (the query with its last character one up), read from the names' indexes. In
     * search order: by sort key, then by console in [consoleOrder] (",id,id,"), then by title key.
     */
    @Query(PREFIX_MATCHES)
    suspend fun prefixMatches(low: String, high: String, consoleOrder: String, limit: Int): List<PrefixMatch>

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
    @Query(LIBRARY_ENTRIES)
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

        /**
         * Every console's shelf in one query: for each console, its first `:limit` games in shelf order, read from the
         * shelf index (the subquery stops there), then put in console and shelf order (a sort of those few hundred
         * rows). On the device a query costs about as much again as its rows, and there are 16 consoles.
         */
        const val CONSOLE_SHELVES = "SELECT g.*, $OWNED AS owned FROM store_builds b CROSS JOIN store_games g ON g.rowid IN " +
            "(SELECT s.rowid FROM store_games s WHERE s.consoleId = b.consoleId ORDER BY s.regionGroup, s.titleKey LIMIT :limit) " +
            "ORDER BY g.consoleId, $SHELF_ORDER"

        /** [CONSOLE_SHELVES] for the games with achievements, by key only: the store shows a few of them. */
        const val ACHIEVEMENT_SHELVES = "SELECT g.consoleId, g.titleKey FROM store_builds b CROSS JOIN store_games g ON g.rowid IN " +
            "(SELECT s.rowid FROM store_games s WHERE s.consoleId = b.consoleId AND s.hasAchievements = 1 " +
            "ORDER BY s.regionGroup, s.titleKey LIMIT :limit) ORDER BY g.consoleId, $SHELF_ORDER"

        const val CONSOLES_WITH_GAMES = "SELECT c.id, c.name, b.gameCount FROM store_builds b " +
            "JOIN consoles c ON c.id = b.consoleId WHERE b.gameCount > 0 ORDER BY c.name"

        /**
         * The library's games: the games of its entries, found from the entries, each by its key (CROSS JOIN keeps that
         * order: going through every game's keys in title order instead can look at most of the catalog's keys before
         * the library's), the first `:limit` of them by console and title, then read whole. The shelf shows 20.
         */
        const val OWNED_GAMES = "SELECT g.*, 1 AS owned FROM (SELECT DISTINCT k.consoleId, k.titleKey FROM library_entries le " +
            "CROSS JOIN store_game_keys k ON k.consoleId = le.consoleId AND k.nameKey = le.nameKey " +
            "ORDER BY k.consoleId, k.titleKey LIMIT :limit) o " +
            "CROSS JOIN store_games g ON g.consoleId = o.consoleId AND g.titleKey = o.titleKey ORDER BY g.consoleId, g.titleKey"

        /**
         * Every library entry, matched when a store game has it, or else when it is a system file the catalog knows.
         * CASE looks for the system file only when no game has the entry: SQLite works out both sides of an OR, and
         * that side reads catalog rows (a 400-entry library took 3.9 ms on the desktop instead of 0.5).
         */
        const val LIBRARY_ENTRIES = "SELECT le.consoleId, le.nameKey, le.path, le.size, CASE WHEN " +
            "EXISTS (SELECT 1 FROM store_game_keys k WHERE k.consoleId = le.consoleId AND k.nameKey = le.nameKey) THEN 1 ELSE " +
            "EXISTS (SELECT 1 FROM downloadable_files df WHERE df.consoleId = le.consoleId AND df.nameKey = le.nameKey " +
            "AND (df.flags & :systemFlags) != 0) END AS matched FROM library_entries le"

        /**
         * [prefixMatches]: the first `:limit` matches are picked from the names' indexes and sorted by their keys alone,
         * and only those are read whole, with their default file's name ([GameCatalog.search] checks the file matches).
         */
        const val PREFIX_MATCHES = "SELECT g.*, $OWNED AS owned, df.name AS defaultName FROM store_games g " +
            "LEFT JOIN downloadable_files df ON df.id = g.defaultFileId WHERE g.rowid IN (SELECT s.rowid FROM store_games s " +
            "WHERE (s.searchDisplay >= :low AND s.searchDisplay < :high) OR (s.searchTitle >= :low AND s.searchTitle < :high) " +
            "ORDER BY s.sortKey, instr(:consoleOrder, ',' || s.consoleId || ','), s.titleKey LIMIT :limit)"

        const val GAMES = "SELECT g.*, $OWNED AS owned FROM store_games g WHERE g.consoleId IN (:consoleIds) AND g.titleKey IN (:titleKeys)"
    }
}
