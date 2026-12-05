package com.santiifm.milou.store.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabaseLockedException
import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.state.RescanStateHolder
import com.santiifm.milou.store.catalog.CatalogFixtures.FF7
import com.santiifm.milou.store.catalog.CatalogFixtures.FF7_USA_SIZE
import com.santiifm.milou.store.catalog.CatalogFixtures.GAME
import com.santiifm.milou.store.catalog.CatalogFixtures.GB
import com.santiifm.milou.store.catalog.CatalogFixtures.MISC
import com.santiifm.milou.store.catalog.CatalogFixtures.PSX
import com.santiifm.milou.store.catalog.CatalogFixtures.RA
import com.santiifm.milou.store.catalog.CatalogFixtures.ROMPACKS
import com.santiifm.milou.store.catalog.CatalogFixtures.entity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [StoreGamesBuilder] on an in-memory database with catalog rows as the scrapers write them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StoreGamesBuilderTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase
    private lateinit var builder: StoreGamesBuilder

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        builder = StoreGamesBuilder(db.storeGamesDao())
        db.consoleDao().insertConsoles(
            listOf(console(PSX, "Playstation"), console(GB, "Gameboy"), console(ROMPACKS, "Proper Romsets"))
        )
        insert(FF7.map { (name, size, source) -> entity(PSX, name, size, source) })
        insert(
            listOf(
                entity(PSX, "Final Fantasy VIII (USA) (Disc 1).7z", 495_599_478),
                entity(PSX, "Final Fantasy VIII (USA) (Disc 2).7z", 421_639_925),
                entity(GB, "Adventure Island (USA, Europe).zip", 76_172, GAME),
                entity(GB, "Adventure Island (USA, Europe).zip", 76_172, RA),
                entity(GB, "Wario Land (USA).zip", 300_000),
                entity(GB, "Wario Land (USA) (Demo).zip", 100_000),
                entity(GB, "Wario Land (Europe) (Beta).zip", 200_000),
                entity(GB, "[BIOS] Nintendo Game Boy Boot ROM (World) (Rev 1).zip", 256),
                entity(ROMPACKS, "Proper Romsets Pack (Nintendo).zip", 5_000_000, MISC),
            )
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `one row per game, with the default version and every disc summed`() = runBlocking {
        assertEquals(listOf(GB, PSX, ROMPACKS).sorted(), builder.rebuildStale().sorted())

        val ff7 = game(PSX, "final fantasy vii")!!
        assertEquals("Final Fantasy VII", ff7.title)
        assertEquals("Final Fantasy VII", ff7.displayTitle)
        assertEquals("|USA|", ff7.defaultRegions)
        assertEquals(FF7_USA_SIZE, ff7.defaultSize)
        assertEquals(fileId(PSX, "Final Fantasy VII (USA) (Disc 1).7z"), ff7.defaultFileId)
        assertEquals(1, ff7.versionCount)
        assertEquals(FF7.size, ff7.fileCount)
        assertEquals(7, ff7.otherCount)
        assertTrue(ff7.hasAchievements)
        assertFalse(game(PSX, "final fantasy viii")!!.hasAchievements)

        val island = game(GB, "adventure island")!!
        assertEquals(1, island.versionCount)
        assertEquals(2, island.fileCount)
        assertTrue(island.hasAchievements)
        assertEquals(2, game(GB, "wario land")!!.otherCount)

        assertEquals("a BIOS is no game", listOf("adventure island", "wario land"), titleKeys(GB))
        assertEquals("a rom pack is no game", emptyList<String>(), titleKeys(ROMPACKS))

        // Every file's name, and every version's name without its discs (a game folder or playlist is named so).
        val keys = keys(PSX, "final fantasy vii")
        assertTrue("final fantasy vii (usa)" in keys)
        assertTrue("final fantasy vii (usa) (disc 2)" in keys)
        assertTrue("final fantasy vii (t) (disc 1)" in keys)
        assertTrue("final fantasy vii (usa) (spirit bug fix)" in keys)
    }

    @Test
    fun `only consoles whose catalog changed are built again`() = runBlocking {
        builder.rebuildStale()
        assertEquals("nothing changed", emptyList<String>(), builder.rebuildStale())

        insert(listOf(entity(GB, "Tetris (World) (Rev 1).zip", 50_000)))
        assertEquals(listOf(GB), builder.rebuildStale())
        assertEquals(listOf("adventure island", "tetris", "wario land"), titleKeys(GB))

        // A refresh in Sources: the console's files are deleted and scraped again, all within one rescan, and the
        // source has as many files as before (one game gone, one new): new ids, same count.
        val before = db.downloadableFileDao().getFilesCount()
        db.downloadableFileDao().deleteFilesByConsoleId(GB)
        insert(listOf(entity(GB, "Alleyway (World).zip", 20_000)))
        insert(listOf(entity(GB, "Wario Land (USA).zip", 300_000)))
        insert(listOf(entity(GB, "Adventure Island (USA, Europe).zip", 76_172)))
        insert(listOf(entity(GB, "Wario Land (USA) (Demo).zip", 100_000)))
        insert(listOf(entity(GB, "Wario Land (Europe) (Beta).zip", 200_000)))
        insert(listOf(entity(GB, "[BIOS] Nintendo Game Boy Boot ROM (World) (Rev 1).zip", 256)))
        insert(listOf(entity(GB, "Adventure Island (USA, Europe).zip", 76_172, RA)))
        assertEquals(before, db.downloadableFileDao().getFilesCount())
        assertEquals(listOf(GB), builder.rebuildStale())
        assertEquals(listOf("adventure island", "alleyway", "wario land"), titleKeys(GB))

        // A console emptied in Sources has no games.
        db.downloadableFileDao().deleteFilesByConsoleId(GB)
        assertEquals(listOf(GB), builder.rebuildStale())
        assertEquals(emptyList<String>(), titleKeys(GB))
    }

    @Test
    fun `each build counts its console's games for the console list, which leaves out consoles without any`() = runBlocking {
        fun listed() = runBlocking { db.storeGamesDao().consolesWithGames().map { Triple(it.id, it.name, it.gameCount) } }
        builder.rebuildStale()
        assertEquals("a rom pack is no game", listOf(Triple(GB, "Gameboy", 2), Triple(PSX, "Playstation", 2)), listed())

        insert(listOf(entity(GB, "Tetris (World) (Rev 1).zip", 50_000)))
        builder.rebuildStale()
        assertEquals(listOf(Triple(GB, "Gameboy", 3), Triple(PSX, "Playstation", 2)), listed())

        db.downloadableFileDao().deleteFilesByConsoleId(GB)
        builder.rebuildStale()
        assertEquals(listOf(Triple(PSX, "Playstation", 2)), listed())
    }

    @Test
    fun `new grouping rules build every console again`() = runBlocking {
        builder.rebuildStale()
        db.openHelper.writableDatabase.execSQL("UPDATE store_builds SET rules = ${StoreGamesBuilder.RULES - 1}")

        assertEquals(listOf(GB, PSX, ROMPACKS).sorted(), builder.rebuildStale().sorted())
    }

    @Test
    fun `a deleted console takes its games with it`() = runBlocking {
        builder.rebuildStale()
        db.consoleDao().deleteConsoleById(GB)

        assertEquals(emptyList<String>(), titleKeys(GB))
        assertEquals(0, count("SELECT COUNT(*) FROM store_game_keys WHERE consoleId = '$GB'"))
        assertEquals(0, count("SELECT COUNT(*) FROM store_builds WHERE consoleId = '$GB'"))
        assertEquals(emptyList<String>(), builder.rebuildStale())
    }

    @Test
    fun `one console can be built on its own`() = runBlocking {
        assertTrue(builder.rebuild(GB))

        assertEquals(listOf("adventure island", "wario land"), titleKeys(GB))
        assertEquals(emptyList<String>(), titleKeys(PSX))
        assertEquals(listOf(PSX, ROMPACKS).sorted(), builder.rebuildStale().sorted())
    }

    @Test
    fun `a game has achievements only when a version it offers has them`() = runBlocking {
        // Aerostar's only RetroAchievements file is a French patch: no twin of the GAME version the store offers.
        insert(
            listOf(
                entity(GB, "Aerostar (USA, Europe).zip", 131_072, GAME),
                entity(GB, "Aerostar (USA, Europe) (Fr).zip", 131_072, RA),
            )
        )
        builder.rebuildStale()

        val aerostar = game(GB, "aerostar")!!
        assertEquals(1, aerostar.versionCount)
        assertEquals(1, aerostar.otherCount)
        assertFalse(aerostar.hasAchievements)
        assertEquals(
            "the achievements shelf has Adventure Island, not Aerostar",
            listOf("adventure island"),
            db.storeGamesDao().achievementShelves(20).filter { it.consoleId == GB }.map { it.titleKey },
        )
    }

    @Test
    fun `a rescan that ends builds what it changed`() = runBlocking {
        builder.rebuildStale()
        val rescan = RescanStateHolder()
        val builds = Channel<Pair<Long, List<String>>>(Channel.UNLIMITED)
        // Changed before the watcher starts: a watcher that built at once, without a rescan ending, would build it.
        insert(listOf(entity(GB, "Tetris (World) (Rev 1).zip", 50_000)))
        // Undispatched: the watcher has taken the current value before launch returns.
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            builder.watchRescans(rescan.lastRescanTime) { ended, built -> builds.trySend(ended to built) }
        }
        try {
            assertNull(game(GB, "tetris"))

            val ended = endRescan(rescan)

            assertEquals("the first build is the one after the rescan ended", ended to listOf(GB), withTimeout(HANG) { builds.receive() })
            assertEquals("Tetris", game(GB, "tetris")?.displayTitle)
        } finally {
            watcher.cancel()
        }
    }

    @Test
    fun `a build that fails after a rescan doesn't stop the builds after the next ones`() = runBlocking {
        builder.rebuildStale()
        val dao = FailingOnce(db.storeGamesDao())
        val watching = StoreGamesBuilder(dao)
        val rescan = RescanStateHolder()
        val builds = Channel<Pair<Long, List<String>>>(Channel.UNLIMITED)
        val stopped = CompletableDeferred<Throwable>()
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            // As StartupWork runs it: whatever ends the watcher is caught, and nothing starts it again.
            try {
                watching.watchRescans(rescan.lastRescanTime) { ended, built -> builds.trySend(ended to built) }
            } catch (e: Throwable) {
                stopped.complete(e)
            }
        }
        try {
            dao.failNext = true
            val first = endRescan(rescan)
            withTimeout(HANG) { dao.failed.await() } // the database was locked

            insert(listOf(entity(GB, "Tetris (World) (Rev 1).zip", 50_000)))
            val second = endRescan(rescan, after = first)

            val next = withTimeout(HANG) {
                select<Pair<Long, List<String>>?> {
                    builds.onReceive { it }
                    stopped.onAwait { fail("the watcher stopped: $it"); null }
                }
            }
            assertEquals(second to listOf(GB), next)
            assertEquals("Tetris", game(GB, "tetris")?.displayTitle)
        } finally {
            watcher.cancel()
        }
    }

    /** A rescan that starts and ends, as RescanStateHolder records it; its end time differs from [after]'s. */
    private fun endRescan(rescan: RescanStateHolder, after: Long = rescan.lastRescanTime.value): Long {
        while (System.currentTimeMillis() <= after) Thread.sleep(1)
        rescan.setRescanning(true)
        rescan.setRescanning(false)
        return rescan.lastRescanTime.value
    }

    /** The database, failing the next build's first query when told to, as a locked or full database would. */
    private class FailingOnce(private val real: StoreGamesDao) : StoreGamesDao by real {
        @Volatile var failNext = false
        val failed = CompletableDeferred<Unit>()

        override suspend fun consoleFiles(): List<ConsoleFiles> {
            if (failNext) {
                failNext = false
                failed.complete(Unit)
                throw SQLiteDatabaseLockedException("database is locked")
            }
            return real.consoleFiles()
        }
    }

    private suspend fun insert(files: List<com.santiifm.milou.data.local.entity.DownloadableFileEntity>) =
        db.downloadableFileDao().insertAll(files)

    private fun console(id: String, name: String) = ConsoleEntity(id, name, id.substringBefore('_'), "[]")

    private fun game(consoleId: String, titleKey: String): StoreGameEntity? = runBlocking {
        db.storeGamesDao().games(listOf(consoleId), listOf(titleKey)).firstOrNull()?.game
    }

    private fun titleKeys(consoleId: String): List<String> = runBlocking {
        db.storeGamesDao().consolePage(consoleId, 0, 100).map { it.game.titleKey }
    }

    private fun keys(consoleId: String, titleKey: String): Set<String> =
        db.openHelper.readableDatabase
            .query("SELECT nameKey FROM store_game_keys WHERE consoleId = ? AND titleKey = ?", arrayOf(consoleId, titleKey))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    private fun fileId(consoleId: String, fileName: String): Long =
        db.openHelper.readableDatabase
            .query("SELECT id FROM downloadable_files WHERE consoleId = ? AND fileName = ? AND contentType = 'GAME'", arrayOf(consoleId, fileName))
            .use { c -> c.moveToFirst(); c.getLong(0) }

    private fun count(sql: String): Int =
        db.openHelper.readableDatabase.query(sql).use { c -> c.moveToFirst(); c.getInt(0) }

    private companion object {
        /** Only so a broken watcher fails the test instead of hanging it; nothing waits for time to pass. */
        const val HANG = 30_000L
    }
}
