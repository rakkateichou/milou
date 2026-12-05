package com.santiifm.milou.ui.screens.browse

import android.Manifest
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.santiifm.milou.data.library.FrontendNotifier
import com.santiifm.milou.data.library.LibraryInstaller
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.local.entity.withRomInfo
import com.santiifm.milou.data.repository.BrowseRepository
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.service.ArchiveExtractorService
import com.santiifm.milou.data.service.DownloadFileManager
import com.santiifm.milou.data.service.DownloadHttpClient
import com.santiifm.milou.data.service.DownloadProgressTracker
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.data.service.DownloadSpeedController
import com.santiifm.milou.data.service.FakeSettings
import com.santiifm.milou.data.service.TorrentDownloadService
import com.santiifm.milou.data.service.TorrentHandleRegistry
import com.santiifm.milou.data.service.TorrentProgressBridge
import com.santiifm.milou.data.state.RescanStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.util.concurrent.Executors

/**
 * Browse during a scrape: on a new install, the first start adds the consoles and then scrapes them one by one for a
 * few minutes. Browse said "The catalog is empty" all through it, and showed nothing until the last console was done.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BrowseViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(app, MilouDatabase::class.java).allowMainThreadQueries().build()
    private val settings by lazy { FakeSettings(tmp.newFolder("ROMs")) }
    private val rescan = RescanStateHolder()
    // The view model's own thread, with real time (the filters are debounced).
    private lateinit var main: ExecutorCoroutineDispatcher
    private var viewModel: BrowseViewModel? = null

    @Before
    fun setUp() {
        main = Executors.newSingleThreadExecutor { Thread(it, "browse-main") }.asCoroutineDispatcher()
        Dispatchers.setMain(main)
        runBlocking {
            db.manufacturerDao().insertManufacturer(ManufacturerEntity("nintendo", "Nintendo"))
            db.manufacturerDao().insertManufacturer(ManufacturerEntity("sony", "Sony"))
            // What the first start's seed puts in before its scrape: the consoles, no files.
            db.consoleDao().insertConsole(ConsoleEntity(GBA, "Game Boy Advance", "nintendo", "[]"))
            db.consoleDao().insertConsole(ConsoleEntity(PSX, "PlayStation", "sony", "[]"))
        }
    }

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel() // its collectors, before the database closes
        Dispatchers.resetMain()
        main.close()
        db.close()
    }

    private fun viewModel(): BrowseViewModel {
        // LibraryLocator.hasAllFilesAccess asks Environment about the first shared storage volume: there has to be one.
        ShadowEnvironment.addExternalDir(tmp.newFolder("storage").absolutePath)
        shadowOf(app).grantPermissions(Manifest.permission.MANAGE_EXTERNAL_STORAGE)
        val consoleDao = db.consoleDao()
        val tracker = DownloadProgressTracker()
        val fileManager = DownloadFileManager(app, settings, ConsoleRepository(consoleDao))
        val registry = TorrentHandleRegistry(app) { error("no torrent session in these tests") }
        val locator = LibraryLocator(app, settings, consoleDao)
        val scanner = LibraryScanner(locator, consoleDao, db.libraryDao())
        val installer = LibraryInstaller(
            locator, settings, db.libraryDao(), db.browseDao(), consoleDao, scanner, FrontendNotifier(app),
        )
        val downloads = DownloadService(
            app, settings, ArchiveExtractorService(), DownloadSpeedController(settings), DownloadHttpClient(), tracker,
            fileManager, TorrentDownloadService(app, registry, TorrentProgressBridge(tracker), fileManager, tracker),
            registry, locator, installer, db.libraryDao(), db.browseDao(),
        )
        return BrowseViewModel(
            BrowseRepository(db.browseDao(), db.libraryDao()), ConsoleRepository(consoleDao), settings, downloads,
            scanner, locator, rescan,
        ).also { viewModel = it }
    }

    private fun games(console: String, vararg names: String) = runBlocking {
        db.downloadableFileDao().insertFiles(names.map {
            DownloadableFileEntity(name = "", fileName = it, consoleId = console, downloadUrl = "http://127.0.0.1:9/$it", fileSize = 1_000)
                .withRomInfo("GAME")
        })
    }

    private fun BrowseViewModel.loaded() = state.value.rowsSpec != null && !state.value.loading

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) {
            if (System.currentTimeMillis() > end) fail("Timed out waiting for $what; Browse shows ${viewModel?.state?.value}")
            Thread.sleep(20)
        }
    }

    @Test
    fun `while a scrape fills the empty catalog, Browse doesn't say it is empty`() {
        rescan.setRescanning(true)
        rescan.setProgressMessage("Processing console 1/2: Game Boy Advance")
        val browse = viewModel()

        waitFor("the first load") { browse.loaded() }
        assertTrue("shown as being built", browse.state.value.building)
        assertFalse("not \"The catalog is empty. Add or rescan sources\"", browse.state.value.catalogEmpty)

        rescan.setRescanning(false) // the scrape failed: nothing came in
        waitFor("the load after the scrape") { !browse.state.value.building }
        waitFor("the load after the scrape") { browse.loaded() }
        assertTrue("now it is empty", browse.state.value.catalogEmpty)
    }

    @Test
    fun `during a scrape, the games of the consoles done so far show before it ends`() {
        rescan.setRescanning(true)
        rescan.setProgressMessage("Processing console 1/2: Game Boy Advance")
        val browse = viewModel()
        waitFor("the first load") { browse.loaded() && browse.state.value.building }

        games(GBA, "Advance Wars (USA).gba", "Golden Sun (USA).gba")
        rescan.setProgressMessage("Processing console 2/2: PlayStation")

        waitFor("the Game Boy Advance games") { browse.state.value.total == 2 && browse.loaded() }
        assertFalse(browse.state.value.building)
        assertFalse(browse.state.value.catalogEmpty)
        assertEquals(listOf("Advance Wars (USA).gba", "Golden Sun (USA).gba"), browse.state.value.rows.map { it.file.fileName }.sorted())

        games(PSX, "Vagrant Story (USA).chd")
        rescan.setRescanning(false)
        waitFor("every game once the scrape is done") { browse.state.value.total == 3 }
    }

    @Test
    fun `an empty catalog is empty, or being built while a scrape runs`() {
        val state = BrowseUiState()
        assertEquals(true to false, state.withCatalog(0, 0, scraping = false).let { it.catalogEmpty to it.building })
        assertEquals(false to true, state.withCatalog(0, 0, scraping = true).let { it.catalogEmpty to it.building })
        // Filters that match nothing in a catalog that has games: the empty grid, neither.
        assertEquals(false to false, state.withCatalog(0, 60_740, scraping = true).let { it.catalogEmpty to it.building })
        assertEquals(false to false, state.withCatalog(0, 60_740, scraping = false).let { it.catalogEmpty to it.building })
        assertEquals(false to false, state.withCatalog(120, 120, scraping = true).let { it.catalogEmpty to it.building })
    }

    private companion object {
        const val GBA = "nintendo_gameboy_advance"
        const val PSX = "sony_playstation"
    }
}
