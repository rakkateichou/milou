package com.santiifm.milou.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.santiifm.milou.di.DatabaseModule
import com.santiifm.milou.store.catalog.GameCatalog
import com.santiifm.milou.store.catalog.StoreGamesBuilder
import com.santiifm.milou.store.model.GameKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Version 6, the store's games ([ForkMigrations.MIGRATION_5_6]), through the whole chain from the owner's real v4
 * database (`milou_db-4-thor.sql`) and from the exported v4 schema (4→5 keys the download queue by source,
 * [DownloadQueueKey]): the catalog and everything else stays as it was, the store tables are created empty, and the
 * first start after the migration builds them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Migration5To6Test {
    private val context: Context = RuntimeEnvironment.getApplication()

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MilouDatabase::class.java,
        emptyList(),
        FullPathNames(FrameworkSQLiteOpenHelperFactory()),
    )

    @Test
    fun `the Thor's v4 database keeps its rows and gets empty store tables`() {
        createThorV4()
        val before = dumpV4Tables()

        helper.runMigrationsAndValidate(DB_NAME, 6, true, *CHAIN).use { db ->
            assertEquals("the v4 rows, untouched", before, dumpV4Tables(db))
            assertQueuedFromGame(db)
            assertStoreTablesEmpty(db)
            db.query("SELECT rowid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH 'fantasy'")
                .use { assertEquals("search index", 5, it.count) }
        }
    }

    @Test
    fun `a v4 database made from the exported schema migrates the same`() {
        val before = helper.createDatabase(DB_NAME, 4).use { db ->
            rows().forEach { (sql, args) -> db.execSQL(sql, args) }
            dumpV4Tables(db)
        }

        helper.runMigrationsAndValidate(DB_NAME, 6, true, *CHAIN).use { db ->
            assertEquals(before, dumpV4Tables(db))
            assertQueuedFromGame(db)
            assertStoreTablesEmpty(db)
        }
    }

    @Test
    fun `the first start after the migration builds the store's games`() = runBlocking {
        createThorV4()
        val db = DatabaseModule.provideDatabase(context)
        try {
            assertEquals(listOf(PSX), StoreGamesBuilder(db.storeGamesDao()).rebuildStale())

            val ff7 = GameCatalog(db.storeGamesDao(), db.consoleDao()).game(GameKey(PSX, "final fantasy vii"))!!
            assertEquals(1_381_268_178L, ff7.defaultSize)
            assertEquals(1, ff7.versionCount)
            assertTrue("the RetroAchievements set has the same version", ff7.hasAchievements)
            assertTrue("its game folder is in the library", ff7.owned)
        } finally {
            db.close()
        }
    }

    /** The owner's v4 schema with [rows], where the app keeps its database. */
    private fun createThorV4() {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            javaClass.getResourceAsStream("milou_db-4-thor.sql")!!.bufferedReader().use { it.readText() }
                .lineSequence()
                .filter { it.isNotBlank() && !it.startsWith("--") }
                .forEach { db.execSQL(it.trim().removeSuffix(";")) }
            db.version = 4
            rows().forEach { (sql, args) -> db.execSQL(sql, args) }
        }
    }

    private fun dumpV4Tables(): List<String> =
        SQLiteDatabase.openDatabase(context.getDatabasePath(DB_NAME).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            V4_TABLES.flatMap { table ->
                db.rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { c -> rowsOf(table, c) }
            }
        }

    private fun dumpV4Tables(db: SupportSQLiteDatabase): List<String> =
        V4_TABLES.flatMap { table -> db.query("SELECT * FROM $table ORDER BY rowid").use { c -> rowsOf(table, c) } }

    /** A table's rows, in the columns it had in v4 (v5 added the queue's `source`). */
    private fun rowsOf(table: String, c: android.database.Cursor): List<String> = buildList {
        while (c.moveToNext()) {
            add(table + (0 until c.columnCount).filterNot { table == "download_queue" && c.getColumnName(it) == "source" }
                .sortedBy { c.getColumnName(it) }
                .joinToString(prefix = ": ") { "${c.getColumnName(it)}=${c.getString(it)}" })
        }
    }

    /** The queued disc is a GAME file: v5 gave its queue entry that source. */
    private fun assertQueuedFromGame(db: SupportSQLiteDatabase) {
        db.query("SELECT fileName, source FROM download_queue").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Final Fantasy VII (USA) (Disc 2).7z GAME", "${c.getString(0)} ${c.getString(1)}")
        }
    }

    private fun assertStoreTablesEmpty(db: SupportSQLiteDatabase) {
        for (table in listOf("store_games", "store_game_keys", "store_builds")) {
            db.query("SELECT COUNT(*) FROM $table").use { c ->
                c.moveToFirst()
                assertEquals(table, 0, c.getInt(0))
            }
        }
    }

    /** Final Fantasy VII as the owner's catalog has it (GAME discs, the RetroAchievements twin), in the library. */
    private fun rows(): List<Pair<String, Array<Any?>>> {
        val files = listOf(
            Triple("Final Fantasy VII (USA) (Disc 1)", "7z", 483_813_448L),
            Triple("Final Fantasy VII (USA) (Disc 2)", "7z", 476_722_896L),
            Triple("Final Fantasy VII (USA) (Disc 3)", "7z", 420_731_834L),
            Triple("Final Fantasy VII (USA) (Disc 1)", "chd", 485_446_968L),
            Triple("Final Fantasy VII (USA)", "m3u", 112L),
        )
        return listOf(
            "INSERT INTO manufacturers (id, name) VALUES (?, ?)" to arrayOf<Any?>("sony", "Sony"),
            "INSERT INTO consoles (id, name, manufacturerId, urls) VALUES (?, ?, ?, ?)" to
                arrayOf<Any?>(PSX, "Playstation", "sony", "[]"),
        ) + files.mapIndexed { i, (name, ext, size) ->
            val ra = ext != "7z"
            val disc = Regex("""Disc (\d)""").find(name)?.groupValues?.get(1)?.toInt() ?: 0
            "INSERT INTO downloadable_files (id, name, fileName, consoleId, downloadUrl, fileSize, fileExtension, " +
                "torrentFileIndex, torrentMagnet, title, displayTitle, nameKey, regions, languages, flags, disc, " +
                "regionRank, contentType) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" to arrayOf<Any?>(
                i + 1, name, "$name.$ext", PSX, "magnet:?xt=urn:btih:$ext", size, ext, i, "magnet:?xt=urn:btih:$ext",
                "Final Fantasy VII", "Final Fantasy VII", name.lowercase(), "|USA|", "|En|", 0, disc, 0,
                if (ra) "RETROACHIEVEMENTS" else "GAME",
            )
        } + listOf(
            "INSERT INTO downloadable_file_tags (fileId, tag) VALUES (?, ?)" to arrayOf<Any?>(4, "Retroachievements"),
            "INSERT INTO library_entries (consoleId, nameKey, path, size, modified) VALUES (?, ?, ?, ?, ?)" to
                arrayOf<Any?>(PSX, "final fantasy vii (usa)", "/storage/emulated/0/ROMs/psx/Final Fantasy VII (USA)", 0, 1L),
            "INSERT INTO installs (consoleId, fileName, paths, installedAt) VALUES (?, ?, ?, ?)" to
                arrayOf<Any?>(PSX, "Final Fantasy VII (USA) (Disc 1).7z", "/storage/emulated/0/ROMs/psx/Final Fantasy VII (USA)", 2L),
            "INSERT INTO download_queue (consoleId, fileName, addedAt, state, message) VALUES (?, ?, ?, ?, ?)" to
                arrayOf<Any?>(PSX, "Final Fantasy VII (USA) (Disc 2).7z", 3L, "QUEUED", null),
        )
    }

    /**
     * Reports an open helper's database by its full path, as MigrationTestHelper opens it (see MigrationHarnessTest:
     * androidx.sqlite only accepts that when the part after the last '/' is the name, never so on Windows).
     */
    private class FullPathNames(private val factory: SupportSQLiteOpenHelper.Factory) : SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = factory.create(configuration)
            val path = configuration.name?.let { configuration.context.getDatabasePath(it).absolutePath }
            return object : SupportSQLiteOpenHelper by helper {
                override val databaseName: String? get() = path
            }
        }
    }

    private companion object {
        const val DB_NAME = "milou_db"
        /** From v4, the owner's version, to v6. */
        val CHAIN = arrayOf(DownloadQueueKey.MIGRATION_4_5, ForkMigrations.MIGRATION_5_6)
        const val PSX = "sony_playstation"
        val V4_TABLES = listOf(
            "manufacturers", "consoles", "downloadable_files", "downloadable_file_tags", "library_entries", "installs",
            "download_queue",
        )
    }
}
