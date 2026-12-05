package com.santiifm.milou.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.di.DatabaseModule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The migration chain, from the two v4 databases that exist: the one Room creates from the exported schema
 * (`app/schemas/.../4.json`) and the owner's real one on the Thor (`milou_db-4-thor.sql`, which went through
 * 2→3→4). Both are filled with rows, run through every migration in [ForkMigrations.ALL] to the current version,
 * validated against that version's exported schema, and opened the way the app opens them ([DatabaseModule]).
 *
 * A migration PR bumps the version, adds its migration to [ForkMigrations.ALL] and commits the new schema; these
 * tests then check the new migration on both databases, and that the rows survive it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationHarnessTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MilouDatabase::class.java,
        emptyList(),
        FullPathNameFactory(FrameworkSQLiteOpenHelperFactory()),
    )

    @Test
    fun `the exported v4 schema is the Thor's v4 schema`() {
        val exported = context.assets.open("$SCHEMAS/4.json").bufferedReader().use { JsonParser.parseReader(it) }
            .asJsonObject.getAsJsonObject("database").get("identityHash").asString
        val thor = Regex("""INSERT INTO room_master_table .*'(\w+)'""").find(thorSchema())!!.groupValues[1]
        assertEquals(
            "4.json no longer matches the databases out there: an entity changed without a new version and migration",
            thor, exported,
        )
    }

    @Test
    fun `a v4 database made from the exported schema migrates and opens with its rows`() {
        helper.createDatabase(DB_NAME, 4).use { db -> fixtureRows().forEach { (sql, args) -> db.execSQL(sql, args) } }
        helper.runMigrationsAndValidate(DB_NAME, currentVersion(), true, *ForkMigrations.ALL).close()

        assertRowsKept()
    }

    @Test
    fun `the Thor's v4 database migrates and opens with its rows`() {
        createThorDatabase(version = 4)
        helper.runMigrationsAndValidate(DB_NAME, currentVersion(), true, *ForkMigrations.ALL).close()

        assertRowsKept()
    }

    @Test
    fun `a database still at v3 goes through the app's 3 to 4 migration`() {
        // Version 3 has the same tables as 4; MIGRATION_3_4 marks SNES enhancement chips as BIOS. After migrating,
        // Room checks every table against the entities, so this also checks the Thor's tables column by column.
        createThorDatabase(version = 3) { db ->
            db.execSQL("INSERT INTO consoles (id, name, manufacturerId, urls) VALUES ('$SNES', 'SNES', 'nintendo', '[]')")
            db.execSQL(
                "INSERT INTO downloadable_files (id, name, fileName, consoleId, downloadUrl, fileSize, fileExtension) " +
                    "VALUES (2, 'DSP1 (Japan, USA) (Enhancement Chip)', 'DSP1 (Japan, USA) (Enhancement Chip).zip', " +
                    "'$SNES', 'magnet:?xt=urn:btih:1', 4000, 'zip')"
            )
        }

        val db = DatabaseModule.provideDatabase(context)
        try {
            val chip = runBlocking { db.browseDao().byId(2) }
            assertNotNull(chip)
            assertTrue("flags ${chip!!.flags}", chip.flags and RomFlags.BIOS != 0)
        } finally {
            db.close()
        }
    }

    @Test
    fun `v5 keys the queue by source, from the catalog file each saved entry stands for`() {
        createThorDatabase(version = 4) { db ->
            fun file(id: Int, name: String, type: String) = db.execSQL(
                "INSERT INTO downloadable_files (id, name, fileName, consoleId, downloadUrl, fileSize, fileExtension, " +
                    "contentType) VALUES (?, ?, ?, ?, ?, 0, 'zip', ?)",
                arrayOf<Any?>(id, name, "$name.zip", CONSOLE, "magnet:?xt=urn:btih:$type", type),
            )
            fun queued(name: String, addedAt: Long, state: String, message: String?) = db.execSQL(
                "INSERT INTO download_queue (consoleId, fileName, addedAt, state, message) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any?>(CONSOLE, "$name.zip", addedAt, state, message),
            )
            file(10, "Twin", "RETROACHIEVEMENTS")
            file(11, "Twin", "GAME")
            file(12, "Achievements Only", "RETROACHIEVEMENTS")
            queued("Twin", 2, "ACTIVE", null)
            queued("Achievements Only", 3, "FAILED", "Not enough space")
            queued("Gone", 4, "STOPPED", null)
        }

        val db = DatabaseModule.provideDatabase(context)
        try {
            runBlocking {
                assertEquals(
                    listOf(
                        "Twin.zip GAME ACTIVE null",
                        "Achievements Only.zip RETROACHIEVEMENTS FAILED Not enough space",
                        "Gone.zip GAME STOPPED null",
                        "Snakes (World) (Aftermarket).zip GAME QUEUED null",
                    ),
                    db.libraryDao().allQueue().map { "${it.fileName} ${it.source} ${it.state} ${it.message}" },
                )
                // The twin from the other source is an entry of its own now.
                db.libraryDao().putQueue(QueueEntity(CONSOLE, "Twin.zip", 5, "QUEUED", null, source = "RETROACHIEVEMENTS"))
                assertEquals(listOf("GAME", "RETROACHIEVEMENTS"), db.libraryDao().allQueue().filter { it.fileName == "Twin.zip" }.map { it.source })
            }
        } finally {
            db.close()
        }
    }

    /** Reads every fixture row back through the DAOs of the database the app builds. */
    private fun assertRowsKept() {
        val db = DatabaseModule.provideDatabase(context)
        try {
            runBlocking {
                assertEquals("Game Boy Advance", db.consoleDao().getConsoleById(CONSOLE)?.name)
                val game = db.browseDao().byFileName(CONSOLE, FILE)
                assertEquals("Snakes", game?.title)
                assertEquals("|World|", game?.regions)
                assertEquals(listOf(PATH), db.libraryDao().entriesFor(CONSOLE, NAME_KEY).map { it.path })
                assertEquals(PATH, db.libraryDao().install(CONSOLE, FILE)?.paths)
                assertEquals(listOf(FILE), db.libraryDao().pendingQueue().map { it.fileName })
                assertEquals("v5: the queued file's source", listOf("GAME"), db.libraryDao().pendingQueue().map { it.source })
            }
            db.openHelper.readableDatabase
                .query("SELECT rowid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH 'snakes'")
                .use { assertEquals("search index", 1, it.count) }
        } finally {
            db.close()
        }
    }

    /** The owner's schema at [version], with the fixture rows, where the app keeps its database. */
    private fun createThorDatabase(version: Int, extra: (SQLiteDatabase) -> Unit = {}) {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            thorSchema().lineSequence()
                .filter { it.isNotBlank() && !it.startsWith("--") }
                .forEach { db.execSQL(it.trim().removeSuffix(";")) }
            db.version = version
            fixtureRows().forEach { (sql, args) -> db.execSQL(sql, args) }
            extra(db)
        }
    }

    private fun thorSchema(): String =
        javaClass.getResourceAsStream("milou_db-4-thor.sql")!!.bufferedReader().use { it.readText() }

    /** The version the app's database is at now, from Room. */
    private fun currentVersion(): Int {
        val db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        return try { db.openHelper.readableDatabase.version } finally { db.close() }
    }

    /** A catalog entry with a tag, its library file and install, and a queued download: one row per v4 table. */
    private fun fixtureRows(): List<Pair<String, Array<Any?>>> = listOf(
        "INSERT INTO manufacturers (id, name) VALUES (?, ?)" to arrayOf("nintendo", "Nintendo"),
        "INSERT INTO consoles (id, name, manufacturerId, urls) VALUES (?, ?, ?, ?)" to
            arrayOf(CONSOLE, "Game Boy Advance", "nintendo", "[]"),
        "INSERT INTO downloadable_files (id, name, fileName, consoleId, downloadUrl, fileSize, fileExtension, " +
            "torrentFileIndex, torrentMagnet, title, displayTitle, nameKey, regions, languages, flags, disc, " +
            "regionRank, contentType) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" to arrayOf(
            1, "Snakes (World) (Aftermarket)", FILE, CONSOLE, "magnet:?xt=urn:btih:0", 9_700, "zip", 4,
            "magnet:?xt=urn:btih:0", "Snakes", "Snakes", NAME_KEY, "|World|", "", 0, 0, 0, "GAME",
        ),
        "INSERT INTO downloadable_file_tags (fileId, tag) VALUES (?, ?)" to arrayOf(1, "Aftermarket"),
        "INSERT INTO library_entries (consoleId, nameKey, path, size, modified) VALUES (?, ?, ?, ?, ?)" to
            arrayOf(CONSOLE, NAME_KEY, PATH, 9_700, 1_764_950_000_000),
        "INSERT INTO installs (consoleId, fileName, paths, installedAt) VALUES (?, ?, ?, ?)" to
            arrayOf(CONSOLE, FILE, PATH, 1_764_950_000_000),
        "INSERT INTO download_queue (consoleId, fileName, addedAt, state, message) VALUES (?, ?, ?, ?, ?)" to
            arrayOf(CONSOLE, FILE, 1_764_940_000_000, "QUEUED", null),
    )

    /**
     * Reports an open helper's database by its full path. MigrationTestHelper opens the database by its full path, and
     * `SupportSQLiteDriver` (androidx.sqlite 2.6.2) accepts that only when the part after the last '/' is the helper's
     * name, which never holds for a Windows path. On Linux (CI) both pass.
     */
    private class FullPathNameFactory(private val factory: SupportSQLiteOpenHelper.Factory) :
        SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val helper = factory.create(configuration)
            val path = configuration.name?.let { configuration.context.getDatabasePath(it).absolutePath }
            return object : SupportSQLiteOpenHelper by helper {
                override val databaseName: String? get() = path
            }
        }
    }

    private companion object {
        /** The name DatabaseModule opens. */
        const val DB_NAME = "milou_db"
        val SCHEMAS: String = MilouDatabase::class.java.name
        const val CONSOLE = "gameboy_advance"
        const val SNES = "super_nintendo_entertainment_system"
        const val FILE = "Snakes (World) (Aftermarket).zip"
        const val NAME_KEY = "snakes (world) (aftermarket)"
        const val PATH = "/storage/emulated/0/ROMs/gba/Snakes (World) (Aftermarket).zip"
    }
}
