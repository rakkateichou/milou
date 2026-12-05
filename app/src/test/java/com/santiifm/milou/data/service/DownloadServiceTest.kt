package com.santiifm.milou.data.service

import android.Manifest
import android.os.Looper
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import com.santiifm.milou.data.library.FrontendNotifier
import com.santiifm.milou.data.library.LibraryInstaller
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.local.entity.withRomInfo
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * DownloadService itself, built from its real parts over an in-memory database, with library-mode HTTP downloads from
 * a local server into a temporary ROMs folder: what it does around the queue and RangeDownload (the HTTP parts kept,
 * pruned and deleted, the progress of a resumed download, the foreground service, the concurrency setting, the discs
 * of a playlist). Torrents aren't built here: nothing in these tests may start the session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadServiceTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val app = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(app, MilouDatabase::class.java).allowMainThreadQueries().build()
    private val tracker = DownloadProgressTracker()
    private val settings by lazy { FakeSettings(roms) }
    private val roms by lazy { tmp.newFolder("ROMs") }
    private val partsDir get() = File(app.cacheDir, "http_data")
    private val partials by lazy { HttpPartials(partsDir) }
    private val servers = mutableListOf<FileServer>()
    private var service: DownloadService? = null

    private val body = Random(26).nextBytes(100_000)

    @After
    fun tearDown() {
        service?.cancelAllDownloads()
        servers.forEach { it.close() }
        // The runs end once their reads return; then nothing writes to the database any more.
        waitFor("the downloads to end", timeoutMs = 5_000, failing = false) { !tracker.hasActiveDownloads() }
        Thread.sleep(200)
        db.close()
    }

    private fun server(body: ByteArray = this.body) = FileServer(body).also { servers += it }

    private fun service(): DownloadService {
        // Library mode needs the all-files grant (LibraryLocator.hasAllFilesAccess), which Environment checks against
        // the first shared storage volume: there has to be one.
        ShadowEnvironment.addExternalDir(tmp.newFolder("storage").absolutePath)
        shadowOf(app).grantPermissions(Manifest.permission.MANAGE_EXTERNAL_STORAGE)
        val consoleDao = db.consoleDao()
        val fileManager = DownloadFileManager(app, settings, ConsoleRepository(consoleDao))
        val registry = TorrentHandleRegistry(app) { error("no torrent session in these tests") }
        val locator = LibraryLocator(app, settings, consoleDao)
        val scanner = LibraryScanner(locator, consoleDao, db.libraryDao())
        val installer = LibraryInstaller(
            locator, settings, db.libraryDao(), db.browseDao(), consoleDao, scanner, FrontendNotifier(app),
        )
        return DownloadService(
            app, settings, ArchiveExtractorService(), DownloadSpeedController(settings), DownloadHttpClient(), tracker,
            fileManager, TorrentDownloadService(app, registry, TorrentProgressBridge(tracker), fileManager, tracker),
            registry, locator, installer, db.libraryDao(), db.browseDao(),
        ).also { service = it }
    }

    private fun httpFile(fileName: String, url: String, size: Long, console: String = GBA, source: String = "GAME") =
        DownloadableFileEntity(name = "", fileName = fileName, consoleId = console, downloadUrl = url, fileSize = size)
            .withRomInfo(source)

    private fun catalog(vararg files: DownloadableFileEntity) = runBlocking {
        db.manufacturerDao().insertManufacturer(ManufacturerEntity("nintendo", "Nintendo"))
        db.manufacturerDao().insertManufacturer(ManufacturerEntity("sony", "Sony"))
        db.consoleDao().insertConsole(ConsoleEntity(GBA, "Game Boy Advance", "nintendo", "[]"))
        db.consoleDao().insertConsole(ConsoleEntity(PSX, "PlayStation", "sony", "[]"))
        db.downloadableFileDao().insertFiles(files.toList())
    }

    /** The queue saved by the app's last run. */
    private fun saved(file: DownloadableFileEntity, state: String, addedAt: Long) = runBlocking {
        db.libraryDao().putQueue(QueueEntity(file.consoleId, file.fileName, addedAt, state, source = file.contentType))
    }

    /** What an earlier run left of [file]'s download in the cache. */
    private fun part(file: DownloadableFileEntity, bytes: ByteArray): File =
        partials.of(file.downloadUrl, file.leafName).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    private fun shown() = tracker.getDownloads().map { "${it.fileName} ${it.source} ${it.status}" }

    private fun statusOf(file: DownloadableFileEntity) = tracker.getDownloads().single { it.key == DownloadKey.of(file) }.status

    private fun startedServices() = shadowOf(app).allStartedServices.map { it.action }

    private fun waitFor(what: String, timeoutMs: Long = 20_000, failing: Boolean = true, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) {
                if (failing) fail("Timed out waiting for $what; the list shows ${shown()} ${tracker.getDownloads().map { it.message }}") else return
            }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test
    fun `restoring prunes the parts no listed download owns, and removing an entry deletes its part`() {
        val stopped = httpFile("Stopped (USA).gba", "http://127.0.0.1:9/stopped", 100_000)
        val failed = httpFile("Failed (USA).gba", "http://127.0.0.1:9/failed", 100_000)
        catalog(stopped, failed)
        saved(stopped, DownloadQueue.STOPPED, addedAt = 1)
        saved(failed, DownloadQueue.FAILED, addedAt = 2)
        val stoppedPart = part(stopped, body.copyOf(40_000))
        val failedPart = part(failed, body.copyOf(10))
        val orphan = part(httpFile("Gone (USA).gba", "http://127.0.0.1:9/gone", 100_000), body.copyOf(5))
        val leftover = File(partsDir, "Old (USA).gba").apply { writeBytes(body.copyOf(3)) } // an older version's
        val service = service()

        runBlocking { service.restoreQueue() }
        waitFor("the prune") { !orphan.parentFile!!.exists() && !leftover.exists() }
        Thread.sleep(100)

        assertEquals(listOf("Stopped (USA).gba GAME STOPPED", "Failed (USA).gba GAME FAILED"), shown())
        assertEquals("a stopped download's part stays for Retry", 40_000L, stoppedPart.length())
        assertTrue("and a failed one's", failedPart.exists())
        assertEquals("nothing to download: no foreground service", emptyList<String>(), startedServices())

        service.deleteDownload(DownloadKey.of(stopped))
        waitFor("the removed download's part to go") { !stoppedPart.parentFile!!.exists() }
        Thread.sleep(100)
        assertTrue(failedPart.exists())
    }

    @Test
    fun `a queued download continues from its part after a restart, counts the part's bytes, and its part goes once installed`() {
        val server = server()
        val game = httpFile("Game (USA).gba", server.url, body.size.toLong())
        catalog(game)
        saved(game, DownloadQueue.QUEUED, addedAt = 1)
        val part = part(game, body.copyOf(40_000))
        val service = service()

        runBlocking { service.restoreQueue() }
        assertEquals(listOf(DownloadForegroundService.ACTION_START_SERVICE), startedServices())

        waitFor("the install") { statusOf(game) == DownloadStatus.COMPLETED }
        assertEquals(listOf("bytes=40000-"), server.requests.toList())
        assertEquals("the part's bytes count in the progress", body.size.toLong(), tracker.getDownloads().single().downloadedBytes)
        assertArrayEquals(body, File(roms, "gba/Game (USA).gba").readBytes())
        waitFor("the part to go") { !part.parentFile!!.exists() }
        waitFor("the foreground service to stop") {
            startedServices().lastOrNull() == DownloadForegroundService.ACTION_STOP_SERVICE
        }
    }

    @Test
    fun `the concurrent downloads setting limits how many run, also while they wait`() {
        val slow = server().apply { stallAfter = 1_000 }
        val fast = server()
        val first = httpFile("First (USA).gba", slow.url, body.size.toLong())
        val second = httpFile("Second (USA).gba", fast.url, body.size.toLong())
        catalog(first, second)
        settings.concurrentDownloads.value = 1
        val service = service()

        service.startDownload(first)
        assertTrue("the first download never got to its read", slow.stalled.tryAcquire(20, TimeUnit.SECONDS))
        service.startDownload(second)
        Thread.sleep(DownloadQueue.START_DELAY_MS + 1_500)
        assertEquals(DownloadStatus.QUEUED, statusOf(second))
        assertEquals(emptyList<String?>(), fast.requests.toList())

        settings.concurrentDownloads.value = 2
        waitFor("the second download") { statusOf(second) == DownloadStatus.COMPLETED }
        assertEquals(DownloadStatus.DOWNLOADING, statusOf(first))

        slow.proceed.release()
        waitFor("the first download") { statusOf(first) == DownloadStatus.COMPLETED }
    }

    @Test
    fun `a playlist queues each of its discs once, from the playlist's own source`() {
        val playlist = "Game (USA) (Disc 1).chd\nGame (USA) (Disc 2).chd\n".toByteArray()
        val m3uServer = server(playlist)
        val discServer = server().apply { stallAfter = 0 } // the discs wait; only their entries matter here
        val m3u = httpFile("Game (USA).m3u", m3uServer.url, playlist.size.toLong(), console = PSX, source = "RETROACHIEVEMENTS")
        val discs = listOf("GAME", "RETROACHIEVEMENTS").flatMap { source ->
            (1..2).map { httpFile("Game (USA) (Disc $it).chd", discServer.url, 100_000, console = PSX, source = source) }
        }
        catalog(m3u, *discs.toTypedArray())
        val service = service()

        service.startDownload(m3u)
        waitFor("the playlist") { statusOf(m3u) == DownloadStatus.COMPLETED }

        assertEquals(
            listOf(
                "Game (USA).m3u RETROACHIEVEMENTS COMPLETED",
                "Game (USA) (Disc 1).chd RETROACHIEVEMENTS QUEUED",
                "Game (USA) (Disc 2).chd RETROACHIEVEMENTS QUEUED",
            ),
            shown().map { it.replace("DOWNLOADING", "QUEUED") },
        )
    }

    private class FakeSettings(roms: File) : SettingsRepository {
        override val downloadDirectory = MutableStateFlow("")
        override val separateByConsole = MutableStateFlow(true)
        override val limitSpeed = MutableStateFlow(Float.POSITIVE_INFINITY)
        override val autoUnzip = MutableStateFlow(true)
        override val concurrentDownloads = MutableStateFlow(3)
        override val consoleDownloadDirectories = MutableStateFlow(emptyMap<String, String>())

        override suspend fun updateDownloadDirectory(path: String) = emptyPreferences()
        override suspend fun setSeparateByConsole(enabled: Boolean) = emptyPreferences()
        override suspend fun setLimitSpeed(limit: Float) = emptyPreferences()
        override suspend fun setAutoUnzip(enabled: Boolean) = emptyPreferences()
        override suspend fun setConcurrentDownloads(count: Int) = emptyPreferences()
        override suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String) {}

        override val libraryMode = MutableStateFlow(true)
        override val libraryRoot = MutableStateFlow(roms.absolutePath)
        override val keepZip = MutableStateFlow(true)
        override val discLayout = MutableStateFlow("SUBFOLDER")
        override val platformOverrides = MutableStateFlow(emptyMap<String, String>())
        override val browseFilter = MutableStateFlow("")
        override val browseGrid = MutableStateFlow(true)
        override val romsTreeUri = MutableStateFlow("")

        override suspend fun setLibraryMode(enabled: Boolean) {}
        override suspend fun setLibraryRoot(path: String) {}
        override suspend fun setKeepZip(enabled: Boolean) {}
        override suspend fun setDiscLayout(layout: String) {}
        override suspend fun setPlatformOverride(consoleId: String, platformId: String) {}
        override suspend fun setBrowseFilter(encoded: String) {}
        override suspend fun setBrowseGrid(grid: Boolean) {}
        override suspend fun setRomsTreeUri(uri: String) {}
    }

    private companion object {
        const val GBA = "nintendo_gameboy_advance"
        const val PSX = "sony_playstation"
    }
}
