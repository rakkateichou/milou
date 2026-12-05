package com.santiifm.milou.data.service

import android.Manifest
import android.os.Looper
import androidx.room.Room
import com.santiifm.milou.data.library.FrontendNotifier
import com.santiifm.milou.data.library.LibraryInstaller
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.local.entity.withRomInfo
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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

    /** The service; its installer can have its own [installerDao] and [installerSettings] (the Stop tests'). */
    private fun service(
        installerDao: LibraryDao = db.libraryDao(),
        installerSettings: SettingsRepository = settings,
    ): DownloadService {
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
            locator, installerSettings, installerDao, db.browseDao(), consoleDao, scanner, FrontendNotifier(app),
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
    fun `an HTTP download keeps to the speed limit, which Settings gives in KB per second`() {
        val body = Random(27).nextBytes(300_000)
        val server = server(body).apply { stallAfter = 250_000 }
        val game = httpFile("Slow (USA).gba", server.url, body.size.toLong())
        catalog(game)
        settings.limitSpeed.value = 100f // "100 KB/s"
        val service = service()

        service.startDownload(game)
        assertTrue("the download never got to its read", server.stalled.tryAcquire(20, TimeUnit.SECONDS))
        // The first 250,000 bytes come at once; the download reads them and waits for more. The throttle looks at
        // the speed every 100 ms of reading, so with the rest it sees 250,000 bytes in a little over 150 ms.
        Thread.sleep(150)
        val released = System.nanoTime()
        server.proceed.release()
        waitFor("the install", timeoutMs = 30_000) { statusOf(game) == DownloadStatus.COMPLETED }
        val seconds = (System.nanoTime() - released) / 1e9

        // At 100 KB/s, 250,000 bytes take 2.4 s: the throttle holds the download about 2.2 s more. The setting taken
        // for MB/s, it only held back downloads faster than 100 MB/s, and this one ended at once.
        assertTrue("took ${"%.2f".format(seconds)} s after the stall", seconds >= 1.0)
        assertArrayEquals(body, File(roms, "gba/Slow (USA).gba").readBytes())
    }

    @Test
    fun `a speed limit set during an HTTP download slows the rest of it`() {
        val body = Random(28).nextBytes(300_000)
        val server = server(body).apply { stallAfter = 250_000 }
        val game = httpFile("Limited (USA).gba", server.url, body.size.toLong())
        catalog(game)
        val service = service() // no limit when it starts

        service.startDownload(game)
        assertTrue("the download never got to its read", server.stalled.tryAcquire(20, TimeUnit.SECONDS))
        settings.limitSpeed.value = 100f // "100 KB/s", set while the download waits for the rest
        Thread.sleep(150)
        val released = System.nanoTime()
        server.proceed.release()
        waitFor("the install", timeoutMs = 30_000) { statusOf(game) == DownloadStatus.COMPLETED }
        val seconds = (System.nanoTime() - released) / 1e9

        // As in the test above, at 100 KB/s the throttle holds the download about 2.2 s more. With the limit it started
        // with (none), it ended at once.
        assertTrue("took ${"%.2f".format(seconds)} s after the stall", seconds >= 1.0)
        assertArrayEquals(body, File(roms, "gba/Limited (USA).gba").readBytes())
    }

    @Test
    fun `a Stop during the library copy, which it can't stop, leaves the game installed and recorded`() {
        val server = server()
        val game = httpFile("Copied (USA).gba", server.url, body.size.toLong())
        catalog(game)
        lateinit var service: DownloadService
        // The copy blocks, so a Stop during it is first seen where the install records the files it wrote.
        val stopping = object : LibraryDao by db.libraryDao() {
            override suspend fun putInstall(install: InstallEntity) {
                service.cancelDownload(DownloadKey.of(game))
                Thread.sleep(300) // the STOPPED that DownloadService sends after the Stop lands, as during a long copy
                db.libraryDao().putInstall(install)
            }
        }
        service = service(installerDao = stopping)

        service.startDownload(game)
        waitFor("the run to end") { startedServices().lastOrNull() == DownloadForegroundService.ACTION_STOP_SERVICE }

        // The install's record was cancelled, and what the install returned dropped: the download showed STOPPED (a
        // torrent's FAILED, "...was cancelled") with the game in the library and no install row, so Remove couldn't
        // take it out again.
        assertEquals(DownloadStatus.COMPLETED, statusOf(game))
        assertEquals("Installed: gba/Copied (USA).gba", tracker.getDownloads().single().message)
        assertArrayEquals(body, File(roms, "gba/Copied (USA).gba").readBytes())
        assertTrue("recorded", runBlocking { db.libraryDao().install(GBA, "Copied (USA).gba") } != null)
        waitFor("the part to go") { !partials.of(game.downloadUrl, game.leafName).parentFile!!.exists() }
    }

    @Test
    fun `a Stop as the install begins stops the download, and its part stays for Retry`() {
        val server = server()
        val game = httpFile("Early (USA).gba", server.url, body.size.toLong())
        catalog(game)
        lateinit var service: DownloadService
        // The install reads its settings before it writes anything: the Stop comes there.
        val stopping = object : SettingsRepository by settings {
            override val keepZip: Flow<Boolean> = flow {
                service.cancelDownload(DownloadKey.of(game))
                emit(true)
            }
        }
        service = service(installerSettings = stopping)

        service.startDownload(game)
        waitFor("the run to end") { startedServices().lastOrNull() == DownloadForegroundService.ACTION_STOP_SERVICE }
        Thread.sleep(100)

        // Its part was deleted with the Stop, so Retry downloaded the whole file again.
        assertEquals(DownloadStatus.STOPPED, statusOf(game))
        assertEquals(body.size.toLong(), partials.of(game.downloadUrl, game.leafName).length())
        assertFalse(File(roms, "gba/Early (USA).gba").exists())
        assertTrue("not recorded", runBlocking { db.libraryDao().install(GBA, "Early (USA).gba") } == null)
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

    private companion object {
        const val GBA = "nintendo_gameboy_advance"
        const val PSX = "sony_playstation"
    }
}
