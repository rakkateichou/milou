package com.santiifm.milou.store.boot

import android.content.Context
import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.FileTagEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.service.DefaultSourcesLoader
import com.santiifm.milou.data.state.RescanStateHolder
import com.santiifm.milou.store.boot.ScrapeLedger.State
import com.santiifm.milou.store.catalog.CatalogFixtures.entity
import com.santiifm.milou.store.catalog.StoreGamesBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [CatalogBootstrap] on an in-memory database with a fake scraper. The old first run (SourcesViewModel's
 * loadDefaultSources) did nothing on a database that had any console, and cleared and REPLACE-inserted the consoles
 * when it had none.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogBootstrapTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase
    private val rescan = RescanStateHolder()
    private val scraped = mutableListOf<String>()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `an existing database keeps its consoles and files and gets the new console`() = runBlocking {
        // An install from before: both consoles scraped, one renamed in Sources; the bootstrap has never run.
        db.manufacturerDao().insertManufacturers(listOf(ManufacturerEntity("nintendo", "Nintendo")))
        db.consoleDao().insertConsoles(listOf(GB.copy(name = "My Game Boy"), GBC))
        addFiles(GB.id, 3)
        addFiles(GBC.id, 2)
        val before = allFiles()

        var progressShown = false
        runBootstrap(bootstrap(fork = VITA_LIST, scraper = recorder { progressShown = rescan.isRescanning.value }))

        assertEquals("only the new console is scraped", listOf(VITA.id), scraped)
        assertEquals("the catalog files of the other two are untouched", before, allFiles() - allFiles(VITA.id).toSet())
        assertEquals("My Game Boy", db.consoleDao().getConsoleById(GB.id)?.name)
        assertEquals(VITA, db.consoleDao().getConsoleById(VITA.id))
        assertEquals("Sony", db.manufacturerDao().getManufacturerById("sony")?.name)
        assertEquals(2, allFiles(VITA.id).size)
        assertTrue("the scrape shows the rescan progress", progressShown)
        assertFalse(rescan.isRescanning.value)

        runBootstrap(bootstrap(fork = VITA_LIST))
        assertEquals("the next start scrapes nothing", listOf(VITA.id), scraped)
    }

    @Test
    fun `an existing console without files is taken as unfinished and scraped`() = runBlocking {
        db.manufacturerDao().insertManufacturers(listOf(ManufacturerEntity("nintendo", "Nintendo")))
        db.consoleDao().insertConsoles(listOf(GB, GBC))
        addFiles(GB.id, 3)

        runBootstrap(bootstrap())

        assertEquals(listOf(GBC.id), scraped)
    }

    @Test
    fun `an interrupted first run resumes only the console it didn't finish`() = runBlocking {
        // A new install: Game Boy is scraped, then the app dies while Game Boy Color is half done.
        val dying = ConsoleScraper { console, _ ->
            scraped += console.id
            addFiles(console.id, if (console.id == GBC.id) 1 else 3)
            if (console.id == GBC.id) throw IllegalStateException("the app died")
        }
        try {
            runBootstrap(bootstrap(scraper = dying))
            fail("the scrape should have stopped")
        } catch (_: IllegalStateException) {
        }
        val gameBoy = allFiles(GB.id)
        assertEquals(listOf(GB.id, GBC.id), scraped)

        scraped.clear()
        runBootstrap(bootstrap())

        assertEquals("the next start scrapes only Game Boy Color", listOf(GBC.id), scraped)
        assertEquals("what the cut-short scrape left is replaced, not doubled", 2, allFiles(GBC.id).size)
        assertEquals(gameBoy, allFiles(GB.id))
    }

    @Test
    fun `an IGNORE insert keeps a console's catalog, where REPLACE would have deleted it`() = runBlocking {
        db.consoleDao().insertConsoles(listOf(GB))
        addFiles(GB.id, 3)
        db.downloadableFileDao().insertTags(listOf(FileTagEntity(allFiles(GB.id).first(), "Aftermarket")))

        db.consoleDao().insertConsolesIgnore(listOf(GB.copy(name = "Game Boy (bundled)")))
        assertEquals(3, allFiles(GB.id).size)
        assertEquals("Gameboy", db.consoleDao().getConsoleById(GB.id)?.name)

        // Why never REPLACE: it deletes the console row first, and ON DELETE CASCADE takes every catalog file with it.
        db.consoleDao().insertConsoles(listOf(GB.copy(name = "Game Boy (bundled)")))
        assertEquals(0, allFiles(GB.id).size)
    }

    @Test
    fun `a console the owner deleted stays deleted`() = runBlocking {
        runBootstrap(bootstrap())
        db.consoleDao().deleteConsoleById(GBC.id)
        scraped.clear()

        runBootstrap(bootstrap(fork = VITA_LIST))

        assertNull(db.consoleDao().getConsoleById(GBC.id))
        assertEquals(listOf(VITA.id), scraped)
    }

    @Test
    fun `a scrape that failed without files is tried again at the next start`() = runBlocking {
        // Game Boy's only source fails; Game Boy Color gets its games but its RetroAchievements source fails.
        val failing = ConsoleScraper { console, onError ->
            scraped += console.id
            if (console.id == GBC.id) addFiles(console.id, 2)
            onError("Failed to scrape ${console.name}: no peers")
        }
        runBootstrap(bootstrap(scraper = failing))
        assertEquals("Failed to scrape Gameboy Color: no peers", rescan.errorMessage.value)

        scraped.clear()
        runBootstrap(bootstrap())

        assertEquals(listOf(GB.id), scraped)
        assertEquals(2, allFiles(GB.id).size)
        assertEquals("a partial catalog stays as it is (Sources can refresh it)", 2, allFiles(GBC.id).size)
    }

    @Test
    fun `a console still failing at the next start is tried again without showing the error again`() = runBlocking {
        val offline = ConsoleScraper { console, onError ->
            scraped += console.id
            onError("Failed to scrape ${console.name}: Unable to resolve host")
        }
        runBootstrap(bootstrap(scraper = offline))
        assertEquals("Failed to scrape Gameboy Color: Unable to resolve host", rescan.errorMessage.value)
        rescan.setErrorMessage(null) // the owner closes the dialog

        scraped.clear()
        runBootstrap(bootstrap(scraper = offline))

        assertEquals("both are tried again", listOf(GB.id, GBC.id), scraped)
        assertNull("but the dialog doesn't come back at every start", rescan.errorMessage.value)

        scraped.clear()
        runBootstrap(bootstrap())
        assertEquals(listOf(GB.id, GBC.id), scraped)
        assertEquals(2, allFiles(GB.id).size)
        scraped.clear()
        runBootstrap(bootstrap())
        assertEquals("finished once it worked", emptyList<String>(), scraped)
    }

    @Test
    fun `a console Sources filled after its scrape failed keeps its catalog when the next scrape fails`() = runBlocking {
        // The first start's scrape of Game Boy fails without a file (no network); the owner then refreshes it in
        // Sources, which knows nothing of the ledger.
        val offlineGameBoy = ConsoleScraper { console, onError ->
            scraped += console.id
            if (console.id == GB.id) onError("Failed to scrape ${console.name}: Unable to resolve host") else addFiles(console.id, 2)
        }
        runBootstrap(bootstrap(scraper = offlineGameBoy))
        assertEquals(0, allFiles(GB.id).size)
        addFiles(GB.id, 3) // Sources > refresh Game Boy
        val refreshed = allFiles(GB.id)

        // The next start is offline again.
        scraped.clear()
        runBootstrap(bootstrap(scraper = offlineGameBoy))

        assertEquals("nothing is scraped", emptyList<String>(), scraped)
        assertEquals("the refreshed catalog is still there", refreshed, allFiles(GB.id))
        assertEquals(State.FINISHED, ScrapeLedger(prefs()).state(GB.id))
    }

    @Test
    fun `a rescan running at start skips the scrape, and the consoles it fills are left as they are`() = runBlocking {
        // A new install: the owner presses Rescan Sources before the first scrape starts.
        val bootstrap = bootstrap()
        bootstrap.seed()
        rescan.setRescanning(true)

        bootstrap.scrapeUnfinished()

        assertEquals("nothing is scraped while the rescan runs", emptyList<String>(), scraped)
        assertEquals(State.UNFINISHED, ScrapeLedger(prefs()).state(GB.id))
        assertEquals(State.UNFINISHED, ScrapeLedger(prefs()).state(GBC.id))
        assertTrue(rescan.isRescanning.value)

        addFiles(GB.id, 3) // the rescan fills both consoles and ends
        addFiles(GBC.id, 4)
        rescan.setRescanning(false)
        val filled = allFiles()

        // The next start is offline: had the consoles been cleared to be scraped again, their catalogs would be gone.
        runBootstrap(bootstrap(scraper = ConsoleScraper { console, onError -> scraped += console.id; onError("offline") }))

        assertEquals(emptyList<String>(), scraped)
        assertEquals(filled, allFiles())
    }

    @Test
    fun `a scrape cancelled while a source swallows the cancellation is not finished`() = runBlocking {
        // DatabaseScrapingService catches every Exception of a source, CancellationException included, and reports it
        // as a failed source: the scrape then returns as if Game Boy Color were done, with half its files.
        lateinit var work: Job
        val cancelled = ConsoleScraper { console, onError ->
            scraped += console.id
            addFiles(console.id, if (console.id == GBC.id) 1 else 2)
            if (console.id == GBC.id) {
                work.cancel() // the start-up work is cancelled while this source is read
                try {
                    delay(60_000)
                } catch (e: Exception) {
                    onError("Failed to scrape ${console.name}: ${e.message}")
                }
            }
        }
        val bootstrap = bootstrap(scraper = cancelled)
        bootstrap.seed()
        work = launch { bootstrap.scrapeUnfinished() }
        work.join()

        assertTrue(work.isCancelled)
        assertEquals(listOf(GB.id, GBC.id), scraped)
        assertEquals(State.FINISHED, ScrapeLedger(prefs()).state(GB.id))
        assertEquals(State.SCRAPING, ScrapeLedger(prefs()).state(GBC.id))
        assertFalse(rescan.isRescanning.value)

        scraped.clear()
        runBootstrap(bootstrap())

        assertEquals("the next start scrapes Game Boy Color again", listOf(GBC.id), scraped)
        assertEquals("cleared first: its files aren't doubled", 2, allFiles(GBC.id).size)
    }

    @Test
    fun `a manufacturer renamed in Sources keeps its name when a new console of it arrives`() = runBlocking {
        db.manufacturerDao().insertManufacturers(listOf(ManufacturerEntity("nintendo", "My Nintendo")))
        db.consoleDao().insertConsoles(listOf(GB, GBC))
        addFiles(GB.id, 3)
        addFiles(GBC.id, 2)

        bootstrap(fork = VIRTUAL_BOY_LIST).seed()

        assertNotNull(db.consoleDao().getConsoleById("nintendo_virtual_boy"))
        assertEquals("My Nintendo", db.manufacturerDao().getManufacturerById("nintendo")?.name)
    }

    @Test
    fun `an empty database starts over, whatever the ledger says`() = runBlocking {
        // The ledger restored from a backup without the database, or the owner deleted every console in Sources.
        ScrapeLedger(prefs()).record(mapOf(GB.id to State.FINISHED, GBC.id to State.FINISHED))

        runBootstrap(bootstrap())

        assertEquals(listOf(GB.id, GBC.id), scraped)
        assertEquals("Nintendo", db.manufacturerDao().getManufacturerById("nintendo")?.name)
    }

    @Test
    fun `a new install gets the consoles the old first run made, from the app's own lists`() = runBlocking {
        val old = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        try {
            DefaultSourcesLoader(old.manufacturerDao(), old.consoleDao()).loadDefaultSourcesToDatabase(context)
            val production = CatalogBootstrap(
                db.consoleDao(), db.manufacturerDao(), db.browseDao(), db.downloadableFileDao(), recorder(), rescan,
                ScrapeLedger(prefs()), { BundledConsoles.read(context.assets) },
            )

            runBootstrap(production)

            val consoles = old.consoleDao().getAllConsoles().first()
            assertTrue(consoles.isNotEmpty()) // how many is upstream's choice: its list changes
            assertEquals(consoles, db.consoleDao().getAllConsoles().first())
            assertEquals(old.manufacturerDao().getAllManufacturers().first(), db.manufacturerDao().getAllManufacturers().first())
            assertEquals(consoles.map { it.id }, scraped)
        } finally {
            old.close()
        }
    }

    @Test
    fun `each console's store games are built as soon as its scrape is done`() = runBlocking {
        val gamesWhenScraped = LinkedHashMap<String, List<String>>()
        val scraper = ConsoleScraper { console, _ ->
            gamesWhenScraped[console.id] = storeGames()
            db.downloadableFileDao().insertAll(
                listOf(entity(console.id, "Tetris (World).zip", 40_000), entity(console.id, "Tetris (Japan).zip", 40_000))
            )
        }
        val builder = StoreGamesBuilder(db.storeGamesDao())

        runBootstrap(bootstrap(scraper = scraper, afterScrape = { builder.rebuild(it) }))

        assertEquals(
            "Game Boy's games were in before Game Boy Color's scrape started",
            mapOf(GB.id to emptyList(), GBC.id to listOf("${GB.id}/tetris")),
            gamesWhenScraped,
        )
        assertEquals(listOf("${GB.id}/tetris", "${GBC.id}/tetris"), storeGames())
    }

    private fun storeGames(): List<String> =
        db.openHelper.readableDatabase.query("SELECT consoleId, titleKey FROM store_games ORDER BY consoleId, titleKey")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) + "/" + c.getString(1)) } }

    private suspend fun runBootstrap(bootstrap: CatalogBootstrap) {
        bootstrap.seed()
        bootstrap.scrapeUnfinished()
    }

    private fun bootstrap(
        fork: String = "{}",
        scraper: ConsoleScraper = recorder(),
        afterScrape: suspend (String) -> Unit = {},
    ) = CatalogBootstrap(
        db.consoleDao(), db.manufacturerDao(), db.browseDao(), db.downloadableFileDao(), scraper, rescan,
        ScrapeLedger(prefs()),
        { BundledConsoles.merge(BundledConsoles.parse(NINTENDO_LIST), BundledConsoles.parse(fork)) },
        afterScrape,
    )

    /** Scrapes two files into every console it is given. */
    private fun recorder(during: () -> Unit = {}) = ConsoleScraper { console, _ ->
        during()
        scraped += console.id
        addFiles(console.id, 2)
    }

    private fun prefs() = context.getSharedPreferences(ScrapeLedger.FILE, Context.MODE_PRIVATE)

    private suspend fun addFiles(consoleId: String, count: Int) {
        val start = allFiles(consoleId).size
        db.downloadableFileDao().insertAll((start until start + count).map { i ->
            DownloadableFileEntity(
                name = "Game $i (USA)", fileName = "Game $i (USA).zip", consoleId = consoleId,
                downloadUrl = "magnet:?xt=urn:btih:$consoleId", fileSize = 1_000L + i,
            )
        })
    }

    private fun allFiles(consoleId: String? = null): List<Long> =
        db.openHelper.readableDatabase.query(
            if (consoleId == null) "SELECT id FROM downloadable_files ORDER BY id"
            else "SELECT id FROM downloadable_files WHERE consoleId = '$consoleId' ORDER BY id"
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    private companion object {
        const val NINTENDO_LIST = """{"nintendo": {
            "gameboy": {"urls": [{"url": "magnet:?xt=urn:btih:gb", "contentType": "GAME"}]},
            "gameboy_color": {"urls": [{"url": "magnet:?xt=urn:btih:gbc", "contentType": "GAME"},
                                       {"url": "magnet:?xt=urn:btih:gbc-ra", "contentType": "RETROACHIEVEMENTS"}]}
        }}"""
        const val VITA_LIST = """{"sony": {"playstation_vita": {"urls": [{"url": "https://example.invalid/PSV_GAMES.tsv"}]}}}"""
        const val VIRTUAL_BOY_LIST = """{"nintendo": {"virtual_boy": {"urls": [{"url": "magnet:?xt=urn:btih:vb"}]}}}"""

        val GB = ConsoleEntity(
            "nintendo_gameboy", "Gameboy", "nintendo", """[{"url":"magnet:?xt=urn:btih:gb","contentType":"GAME"}]""",
        )
        val GBC = ConsoleEntity(
            "nintendo_gameboy_color", "Gameboy Color", "nintendo",
            """[{"url":"magnet:?xt=urn:btih:gbc","contentType":"GAME"},""" +
                """{"url":"magnet:?xt=urn:btih:gbc-ra","contentType":"RETROACHIEVEMENTS"}]""",
        )
        val VITA = ConsoleEntity(
            "sony_playstation_vita", "Playstation Vita", "sony",
            """[{"url":"https:\/\/example.invalid\/PSV_GAMES.tsv","contentType":"GAME"}]""",
        )
    }
}
