package com.santiifm.milou.store.catalog

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.store.catalog.CatalogFixtures.GB
import com.santiifm.milou.store.catalog.CatalogFixtures.entity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * How SQLite runs the store's queries ([StoreGamesDao]), so a change can't make them slow again unnoticed. The device
 * measured them on the full catalog (28,463 games): a temporary sort of a console's every game per shelf, and every
 * library entry of a console looked at for every game.
 *
 * The database has a few rows only: the plans don't depend on them. Room never runs ANALYZE, so SQLite plans from the
 * schema alone, here as on the device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogQueryPlanTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        db.consoleDao().insertConsoles(listOf(ConsoleEntity(GB, "Gameboy", "nintendo", "[]")))
        db.downloadableFileDao().insertAll(
            listOf(entity(GB, "Alleyway (World).zip", 20_000), entity(GB, "Wario Land (USA).zip", 300_000))
        )
        db.libraryDao().insertEntries(listOf(LibraryEntryEntity(GB, "wario land (usa)", "/ROMs/gb/Wario Land (USA).zip", 300_000, 0L)))
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `whether the library has a game is looked up from the game's own keys`() {
        val plan = plan("SELECT ${StoreGamesDao.OWNED} FROM store_games g WHERE g.consoleId = ? AND g.titleKey = ?", GB, "wario land")

        val keys = plan.indexOfFirst { it == "SEARCH k USING INDEX index_store_game_keys_consoleId_titleKey (consoleId=? AND titleKey=?)" }
        val library = plan.indexOfFirst {
            it == "SEARCH le USING COVERING INDEX index_library_entries_consoleId_nameKey (consoleId=? AND nameKey=?)"
        }
        assertTrue("the game's keys first, then each one in the library: $plan", keys >= 0 && library > keys)
    }

    @Test
    fun `every console's shelves are read in shelf order from an index, in one query each`() {
        for ((sql, index) in listOf(
            StoreGamesDao.CONSOLE_SHELVES to "index_store_games_consoleId_regionGroup_titleKey (consoleId=?)",
            StoreGamesDao.ACHIEVEMENT_SHELVES to
                "index_store_games_consoleId_hasAchievements_regionGroup_titleKey (consoleId=? AND hasAchievements=?)",
        )) {
            val plan = planTree(sql, 20)
            val details = plan.map { it.detail }
            assertTrue("$sql: $details", details.any { it.matches(Regex("SEARCH s USING (COVERING )?INDEX ${Regex.escape(index)}")) })
            assertTrue("store_games is never read whole: $details", details.none { it.startsWith("SCAN g") || it.startsWith("SCAN s") })
            // A console's games come from the index in shelf order: only the shelves' few rows are sorted, at the end.
            assertTrue("no sort per console: $details", plan.none { it.detail.startsWith("USE TEMP B-TREE") && it.inSubquery })
        }
    }

    @Test
    fun `the consoles' game counts are read from their builds, not counted`() {
        val plan = plan(StoreGamesDao.CONSOLES_WITH_GAMES)
        assertTrue("$plan", plan.none { it.contains("store_games") || it.contains("store_game_keys") })
    }

    @Test
    fun `the library's games are found from its entries, each by its key`() {
        val plan = plan(StoreGamesDao.OWNED_GAMES, 20)

        val library = plan.indexOfFirst { it.startsWith("SCAN le") }
        val keys = plan.indexOf("SEARCH k USING INDEX sqlite_autoindex_store_game_keys_1 (consoleId=? AND nameKey=?)")
        val games = plan.indexOf("SEARCH g USING INDEX sqlite_autoindex_store_games_1 (consoleId=? AND titleKey=?)")
        assertTrue("the entries, then each one's key, then the games: $plan", library >= 0 && keys > library && games > keys)
        assertTrue("$plan", plan.none { it.startsWith("SCAN k") || it.startsWith("SCAN g") })
    }

    @Test
    fun `a library entry a game has isn't looked for among the system files`() {
        val program = db.openHelper.readableDatabase.query(SimpleSQLiteQuery("EXPLAIN ${StoreGamesDao.LIBRARY_ENTRIES}", arrayOf(64))).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(1)) }
        }
        // SQLite works out both sides of an OR before it ORs them; a CASE goes on to its ELSE only when it has to.
        assertTrue("$program", "Or" !in program)
    }

    @Test
    fun `the names that start with a query are read from the names' indexes`() {
        val plan = plan(StoreGamesDao.PREFIX_MATCHES, "a", "b", ",$GB,", 100)

        for (name in listOf("searchDisplay", "searchTitle")) {
            val range = "SEARCH s USING (COVERING )?INDEX index_store_games_$name \\($name>\\? AND $name<\\?\\)"
            assertTrue("$plan", plan.any { it.matches(Regex(range)) })
        }
        assertTrue("$plan", plan.none { it.startsWith("SCAN s") || it.startsWith("SCAN g") || it.startsWith("SCAN df") })
    }

    @Test
    fun `a list of games of several consoles is looked up by key`() {
        val sql = StoreGamesDao.GAMES.replace(":consoleIds", "?, ?").replace(":titleKeys", "?, ?, ?")
        val plan = plan(sql, GB, "sony_playstation", "wario land", "alleyway", "final fantasy vii")
        assertTrue("$plan", "SEARCH g USING INDEX sqlite_autoindex_store_games_1 (consoleId=? AND titleKey=?)" in plan)
        assertTrue("$plan", plan.none { it.startsWith("SCAN g") })
    }

    /** The plan's lines, as SQLite 3.36+ words them ("SEARCH t", not "SEARCH TABLE t"). */
    private fun plan(sql: String, vararg args: Any?): List<String> = planTree(sql, *args).map { it.detail }

    private class Step(val detail: String, val inSubquery: Boolean)

    /** The plan's lines, each with whether it is part of a subquery's plan. */
    private fun planTree(sql: String, vararg args: Any?): List<Step> {
        val rows = db.openHelper.readableDatabase.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN $sql", args)).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getInt(0), c.getInt(1), c.getString(3).replace(Regex("^(SEARCH|SCAN) TABLE "), "$1 "))) }
        }
        val byId = rows.associateBy { it.first }
        return rows.map { (_, parent, detail) ->
            var p = byId[parent]
            var inSubquery = false
            while (p != null) {
                if (p.third.contains("SUBQUERY")) inSubquery = true
                p = byId[p.second]
            }
            Step(detail, inSubquery)
        }
    }
}
