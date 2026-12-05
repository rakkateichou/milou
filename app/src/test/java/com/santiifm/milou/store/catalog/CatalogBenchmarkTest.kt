package com.santiifm.milou.store.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.di.DatabaseModule
import com.santiifm.milou.store.model.GameKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * Milou r: [GameCatalog]'s timings on a copy of a real catalog, and what every call returns, written to a file so two
 * builds can be compared. Opt-in: it runs only when `MILOU_CATALOG_DB` names a `milou_db` (version 6, such as the
 * dev build's after its first start); everything else skips it. `MILOU_CATALOG_OUT` names the folder it writes
 * `catalog-timings.txt` and `catalog-results.txt` to (the system temp folder otherwise).
 *
 * The copy's store tables are dropped and built again by [StoreGamesBuilder] from its catalog, so the database's own
 * version-6 schema doesn't have to be this build's. Every call is timed with a made-up library of a few hundred
 * entries, like the owner's after some installs, spread over the consoles the owner's has (124 entries today: GBA 67,
 * 3DS 33, PSP 15), then with an empty one. A first round over every call only warms up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogBenchmarkTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase
    private lateinit var catalog: GameCatalog
    private val out = File(System.getenv("MILOU_CATALOG_OUT") ?: System.getProperty("java.io.tmpdir"))

    @Before
    fun setUp(): Unit = runBlocking {
        val source = System.getenv("MILOU_CATALOG_DB")
        assumeTrue("MILOU_CATALOG_DB isn't set", source != null)
        ShadowLog.stream = null
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile!!.mkdirs()
        File(source!!).copyTo(file, overwrite = true)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            listOf("store_games", "store_game_keys", "store_builds").forEach { raw.execSQL("DROP TABLE IF EXISTS $it") }
            raw.execSQL("DELETE FROM library_entries")
            raw.version = 5
        }
        db = DatabaseModule.provideDatabase(context)
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()
        catalog = GameCatalog(db.storeGamesDao())
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    @Test
    fun timings() = runBlocking {
        val timings = StringBuilder()
        val results = StringBuilder()
        // The first round only warms up, and what it wrote is dropped. Right after the build every read was slower here
        // (store_games up to 3 times) until the library was written to; the owner's database has been in use long since.
        for (library in listOf("warm-up", "owner", "empty")) {
            when (library) {
                "owner" -> {
                    timings.clear()
                    results.clear()
                    addLibrary()
                }
                "empty" -> db.openHelper.writableDatabase.execSQL("DELETE FROM library_entries")
            }
            timings.appendLine("== library: $library (${db.libraryDao().entryCount()} entries)")
            results.appendLine("== library: $library")
            fun <T> time(name: String, runs: Int = 21, call: suspend () -> T): T {
                lateinit var result: Any
                val ms = ArrayList<Double>()
                runBlocking {
                    repeat(10) { result = call() as Any }
                    repeat(runs) {
                        val start = System.nanoTime()
                        result = call() as Any
                        ms += (System.nanoTime() - start) / 1e6
                    }
                }
                ms.sort()
                timings.appendLine(String.format("%-36s median %7.2f ms  min %7.2f ms", name, ms[ms.size / 2], ms[0]))
                @Suppress("UNCHECKED_CAST")
                return result as T
            }

            val consoles = time("consoles()") { catalog.consoles() }
            results.appendLine("consoles: ${consoles.joinToString { "${it.id}=${it.gameCount}" }}")
            val featured = listOf(
                GameKey("sony_playstation_portable", "crisis core - final fantasy vii"),
                GameKey("sony_playstation", "final fantasy vii"),
                GameKey("nintendo_super_nintendo_entertainment_system", "super metroid"),
                GameKey("sony_playstation", "missing"),
            )
            val shelves = time("shelves(featured)") { catalog.shelves(featured) }
            time("shelves()") { catalog.shelves() }
            for (shelf in shelves) {
                results.appendLine("shelf ${shelf.kind} ${shelf.title} ${shelf.consoleId}: " +
                    shelf.games.joinToString { "${it.key.consoleId}/${it.key.titleKey}${if (it.owned) "*" else ""}" } +
                    " | " + shelf.files.joinToString { it.path })
            }
            for ((console, offset) in listOf("nintendo_nintendo_ds" to 0, "nintendo_nintendo_ds" to 5035, "sony_playstation" to 600)) {
                val page = time("consolePage($console, $offset)") { catalog.consolePage(console, offset) }
                results.appendLine("page $console@$offset: " + page.joinToString { "${it.key.titleKey}${if (it.owned) "*" else ""}" })
            }
            for (q in TIMED_QUERIES) {
                val found = time("search(\"$q\")") { catalog.search(q) }
                results.appendLine("search \"$q\": " + found.joinToString { "${it.key.consoleId}/${it.key.titleKey}${if (it.owned) "*" else ""}" })
            }
            val ff7 = time("versions(FF7)") { catalog.versions(GameKey("sony_playstation", "final fantasy vii")) }
            results.appendLine("versions FF7: ${ff7.versions.map { it.key to it.inLibrary }} ${ff7.others.size}")
            val owned = time("library()") { catalog.library() }
            results.appendLine("library: " + owned.joinToString { "${it.key.consoleId}/${it.key.titleKey}" })
            val files = time("libraryFiles()") { catalog.libraryFiles() }
            results.appendLine("libraryFiles: " + files.joinToString { it.path })
        }
        File(out, "catalog-timings.txt").writeText(timings.toString())
        if (System.getenv("MILOU_CATALOG_ALL_QUERIES") != null) {
            // Every one- and two-character query, and the first three letters of every word in a title.
            val chars = ('a'..'z') + ('0'..'9')
            val words = SQLiteDatabase.openDatabase(context.getDatabasePath(DB_NAME).path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
                raw.rawQuery("SELECT displayTitle, title FROM store_games", null).use { c ->
                    buildSet {
                        while (c.moveToNext()) for (i in 0..1) {
                            SearchRank.normalize(c.getString(i)).split(' ').filter { it.length >= 3 }.forEach { add(it.take(3)) }
                        }
                    }
                }
            }.sorted()
            val queries = chars.map { "$it" } + chars.flatMap { a -> chars.map { b -> "$a$b" } } + words + EXTRA_QUERIES
            for (q in queries) {
                results.appendLine("search \"$q\": " + catalog.search(q).joinToString { "${it.key.consoleId}/${it.key.titleKey}" })
            }
        }
        File(out, "catalog-results.txt").writeText(results.toString())
    }

    /** A library like the owner's after some installs: every n-th game of a console, by one of its keys. */
    private suspend fun addLibrary() {
        val perConsole = mapOf(
            "nintendo_gameboy_advance" to 160, "nintendo_nintendo_3ds" to 80, "sony_playstation_portable" to 60,
            "sony_playstation" to 40, "nintendo_gamecube" to 20, "nintendo_nintendo_ds" to 40,
        )
        val entries = ArrayList<LibraryEntryEntity>()
        SQLiteDatabase.openDatabase(context.getDatabasePath(DB_NAME).path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            for ((console, count) in perConsole) {
                val keys = raw.rawQuery(
                    "SELECT MIN(nameKey) FROM store_game_keys WHERE consoleId = ? GROUP BY titleKey ORDER BY titleKey",
                    arrayOf(console),
                ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
                val step = (keys.size / count).coerceAtLeast(1)
                keys.filterIndexed { i, _ -> i % step == 0 }.take(count).forEach { key ->
                    entries += LibraryEntryEntity(console, key, "/ROMs/$console/$key.zip", 1_000_000, 0L)
                }
                // Files that aren't catalog games: saves, a homebrew folder.
                entries += LibraryEntryEntity(console, "homebrew", "/ROMs/$console/Homebrew", 0, 0L)
                entries += LibraryEntryEntity(console, "game", "/ROMs/$console/Homebrew/game.bin", 4_096, 0L)
            }
        }
        db.libraryDao().insertEntries(entries)
    }

    private companion object {
        const val DB_NAME = "milou_db"
        val TIMED_QUERIES = listOf(
            "a", "s", "u", "q", "1", "0", "z", "ma", "th", "us", "en", "es", "it", "of", "mario", "zel oca", "pok",
            "final fantasy", "final fantasy vii", "snakes", "christmas rush", "sgb", "legend",
        )
        val EXTRA_QUERIES = listOf(
            "zel oca", "final fantasy", "final fantasy vii", "pokemon: red", "super mario", "mario kart", "the legend",
            "legend of", "sgb", "rev 1", "usa", "japan", "europe", "(beta)", "disc 2", "007", "a b", "x-men", "dr. mario",
            "l'", "d", "tetris", "ff", "ape escape", "crisis core",
        )
    }
}
