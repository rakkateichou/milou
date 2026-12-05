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
    fun `a console's shelves are read in shelf order from an index, not sorted`() {
        for ((sql, index) in listOf(
            StoreGamesDao.CONSOLE_SHELF to "SEARCH g USING INDEX index_store_games_consoleId_regionGroup_titleKey (consoleId=?)",
            StoreGamesDao.ACHIEVEMENTS_SHELF to
                "SEARCH g USING INDEX index_store_games_consoleId_hasAchievements_regionGroup_titleKey (consoleId=? AND hasAchievements=?)",
        )) {
            val plan = plan(sql, GB, 20)
            assertTrue("$sql: $plan", index in plan)
            assertTrue("$sql: $plan", plan.none { it.startsWith("USE TEMP B-TREE") })
        }
    }

    /** The plan's lines, as SQLite 3.36+ words them ("SEARCH t", not "SEARCH TABLE t"). */
    private fun plan(sql: String, vararg args: Any?): List<String> =
        db.openHelper.readableDatabase.query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN $sql", args)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(3).replace(Regex("^(SEARCH|SCAN) TABLE "), "$1 ")) }
        }
}
