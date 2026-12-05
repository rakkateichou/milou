package com.santiifm.milou.store.boot

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.sqlite.db.SimpleSQLiteQuery
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.local.dao.DownloadableFileDao
import com.santiifm.milou.data.local.dao.ManufacturerDao
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.model.Console
import com.santiifm.milou.data.model.Manufacturer
import com.santiifm.milou.data.service.DatabaseScrapingService
import com.santiifm.milou.data.state.RescanStateHolder
import com.santiifm.milou.store.boot.ScrapeLedger.State
import com.santiifm.milou.store.catalog.StoreGamesBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Fills a console's catalog from its sources. [onError] gets a message for each source that failed. */
fun interface ConsoleScraper {
    suspend fun scrape(console: ConsoleEntity, onError: (String) -> Unit)
}

/**
 * Milou r: brings the bundled consoles ([BundledConsoles]) into the database and their catalogs up to date, on every
 * start of the app, for a new database and an existing one alike. Before, the catalog was only made when the database
 * had no consoles at all, so a console added to the bundled lists never reached an existing install, and a first scrape
 * cut short was never finished.
 *
 * - [seed] adds the bundled consoles the database has never had, with IGNORE inserts. Never REPLACE: replacing a
 *   console deletes its row first, and the catalog's foreign key (ON DELETE CASCADE) deletes every catalog file of it.
 * - [scrapeUnfinished] scrapes the consoles whose scrape hasn't finished, on IO, showing the rescan progress, and
 *   builds each console's store games ([StoreGamesBuilder]) once its scrape is done.
 *
 * Which consoles it has added and how far their scrape got is kept in a small preferences file of its own (the
 * [ScrapeLedger]), so a console the owner deleted in Sources stays deleted. A bundled console it hasn't seen before
 * that is already in the database is taken as it is: finished if it has catalog files (an existing install doesn't
 * re-scrape anything), unfinished if it has none.
 *
 * Only a console whose own scrape here was cut short ([ScrapeLedger.State.SCRAPING]) is cleared before it is scraped
 * again. One that is unfinished because nothing has filled it yet (a new console, or a scrape that failed without a
 * file) is scraped only while it still has no files: once a rescan or refresh in Sources has filled it, its catalog is
 * the owner's and it counts as finished. Clearing it again would lose that catalog whenever the next scrape failed
 * (a start without network).
 */
@Singleton
class CatalogBootstrap internal constructor(
    private val consoleDao: ConsoleDao,
    private val manufacturerDao: ManufacturerDao,
    private val browseDao: BrowseDao,
    private val fileDao: DownloadableFileDao,
    private val scraper: ConsoleScraper,
    private val rescan: RescanStateHolder,
    private val ledger: ScrapeLedger,
    private val bundled: () -> BundledCatalog,
    /** Runs after each console's scrape: builds its store games. */
    private val afterScrape: suspend (consoleId: String) -> Unit = {},
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        consoleDao: ConsoleDao,
        manufacturerDao: ManufacturerDao,
        browseDao: BrowseDao,
        fileDao: DownloadableFileDao,
        scraping: DatabaseScrapingService,
        rescan: RescanStateHolder,
        storeGames: StoreGamesBuilder,
    ) : this(
        consoleDao, manufacturerDao, browseDao, fileDao,
        ConsoleScraper { console, onError -> scraping.scrapeManufacturer(console.asManufacturer(), onError) },
        rescan,
        ScrapeLedger(context.getSharedPreferences(ScrapeLedger.FILE, Context.MODE_PRIVATE)),
        { BundledConsoles.read(context.assets) },
        { consoleId -> storeGames.rebuild(consoleId) },
    )

    private val mutex = Mutex()

    /** Adds the bundled consoles (and their manufacturers) that the database has never had. Quick: no network. */
    suspend fun seed() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val lists = bundled()
            val inDatabase = consoleDao.getAllConsoles().first().mapTo(HashSet()) { it.id }
            // A new database, or one emptied by hand (the old first run reloaded the lists then too). Also when the
            // ledger came back from a backup without the database.
            if (inDatabase.isEmpty()) ledger.clear()

            val withFiles = consolesWithFiles()
            val adopted = HashMap<String, Boolean>()
            val added = ArrayList<ConsoleEntity>()
            for (console in lists.consoles) {
                if (ledger.knows(console.id)) continue // added before: as it is, or deleted by the owner
                if (console.id in inDatabase) adopted[console.id] = console.id in withFiles else added += console
            }
            if (added.isNotEmpty()) {
                // Manufacturers have no foreign keys and only missing ones are inserted, so upstream's REPLACE insert
                // can't change an existing one (renamed in Sources).
                val haveManufacturers = manufacturerDao.getAllManufacturers().first().mapTo(HashSet()) { it.id }
                val needed = added.mapTo(HashSet()) { it.manufacturerId }
                manufacturerDao.insertManufacturers(
                    lists.manufacturers.filter { it.id in needed && it.id !in haveManufacturers }
                )
                consoleDao.insertConsolesIgnore(added)
            }
            // Only after the insert: a ledger entry means the console was in the database. If the app dies in between,
            // the next start finds the new console in the database without files and takes it as unfinished.
            ledger.record(
                adopted.mapValues { (_, done) -> if (done) State.FINISHED else State.UNFINISHED } +
                    added.associate { it.id to State.UNFINISHED }
            )
            if (added.isNotEmpty() || adopted.isNotEmpty()) {
                Log.i(TAG, "Added ${added.map { it.id }}, took ${adopted.keys} (finished: ${adopted.filterValues { it }.keys})")
            }
        }
    }

    /**
     * Scrapes every console whose scrape hasn't finished, one at a time.
     *
     * - A console whose scrape here was cut short (the app died, or the work was cancelled) is cleared first, so its
     *   files aren't added twice.
     * - An unfinished console that has files by now was filled by a rescan or refresh in Sources: it is finished and
     *   left as it is.
     * - A scrape that fails leaves the console unfinished, for the next start, only when it got no files at all;
     *   otherwise it is finished and the owner can refresh it in Sources. The error is shown the first time only, not
     *   at every start the source is still failing (the app started without network).
     */
    suspend fun scrapeUnfinished() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (rescan.isRescanning.value) return@withLock // a rescan is running; whatever is left waits for the next start
            val consoles = consoleDao.getAllConsoles().first()
            val withFiles = consolesWithFiles()
            val refreshed = consoles.filter { ledger.state(it.id)?.unfilled == true && it.id in withFiles }
            if (refreshed.isNotEmpty()) {
                ledger.record(refreshed.associate { it.id to State.FINISHED })
                Log.i(TAG, "Filled since in Sources, finished: ${refreshed.map { it.id }}")
            }
            val unfinished = consoles.filter { console ->
                when (ledger.state(console.id)) {
                    State.SCRAPING -> true
                    State.UNFINISHED, State.FAILED -> console.id !in withFiles
                    State.FINISHED, null -> false
                }
            }
            if (unfinished.isEmpty()) return@withLock
            rescan.setRescanning(true)
            try {
                rescan.setProgressMessage("Starting initial scrape of ${unfinished.size} consoles...")
                unfinished.forEachIndexed { i, console ->
                    rescan.setProgressMessage("Processing console ${i + 1}/${unfinished.size}: ${console.name}")
                    val failedBefore = ledger.state(console.id) == State.FAILED
                    // Before the files go: if the app dies from here on, the next start clears and scrapes it again.
                    ledger.set(console.id, State.SCRAPING)
                    fileDao.deleteFilesByConsoleId(console.id)
                    var failed = false
                    scraper.scrape(console) { message ->
                        failed = true
                        if (!failedBefore) rescan.setErrorMessage(message)
                    }
                    currentCoroutineContext().ensureActive() // cancelled mid-scrape: still SCRAPING, not finished
                    val files = fileCount(console.id)
                    ledger.set(console.id, if (!failed || files > 0) State.FINISHED else State.FAILED)
                    afterScrape(console.id) // its store games, as soon as its catalog is in
                    Log.i(TAG, "Scraped ${console.id}: $files files${if (failed) ", with errors" else ""}")
                }
            } finally {
                rescan.setRescanning(false)
                rescan.clearProgressMessage()
                rescan.clearTorrentFetchProgress()
            }
        }
    }

    private suspend fun consolesWithFiles(): Set<String> =
        browseDao.consoleCounts(SimpleSQLiteQuery("SELECT consoleId, COUNT(*) AS count FROM downloadable_files GROUP BY consoleId"))
            .filter { it.count > 0 }.mapTo(HashSet()) { it.consoleId }

    private suspend fun fileCount(consoleId: String): Int =
        browseDao.count(SimpleSQLiteQuery("SELECT COUNT(*) FROM downloadable_files WHERE consoleId = ?", arrayOf(consoleId)))

    private companion object {
        const val TAG = "CatalogBootstrap"
    }
}

/**
 * Milou r: the bundled consoles [CatalogBootstrap] has put in the database (or found there), each with how far its
 * scrape got ([State]). Written with commit(): the bootstrap runs on IO, and an entry has to be on disk before the work
 * that relies on it goes on.
 */
class ScrapeLedger(private val prefs: SharedPreferences) {
    enum class State(val stored: String) {
        /** Not scraped yet: added, or found in the database without files. */
        UNFINISHED("unfinished"),

        /** The bootstrap's scrape of it has started (and cleared its files) and not ended: cut short if it is still so. */
        SCRAPING("scraping"),

        /** Its scrape failed without a single file, and the error was shown. */
        FAILED("failed"),

        FINISHED("finished");

        /** Nothing has filled it, as far as the bootstrap knows. */
        val unfilled: Boolean get() = this == UNFINISHED || this == FAILED
    }

    fun knows(consoleId: String): Boolean = prefs.contains(consoleId)

    fun state(consoleId: String): State? = prefs.getString(consoleId, null)?.let { s -> State.entries.find { it.stored == s } }

    fun record(consoles: Map<String, State>) {
        if (consoles.isEmpty()) return
        prefs.edit(commit = true) { consoles.forEach { (id, state) -> putString(id, state.stored) } }
    }

    fun set(consoleId: String, state: State) = record(mapOf(consoleId to state))

    fun clear() = prefs.edit(commit = true) { clear() }

    companion object {
        const val FILE = "milou_r_catalog"
    }
}

private fun ConsoleEntity.asManufacturer() =
    Manufacturer(manufacturerId, manufacturerId, listOf(Console(id, name, BundledConsoles.urlEntries(urls))))
