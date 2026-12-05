package com.santiifm.milou.store.catalog

import android.content.Context
import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.store.catalog.CatalogFixtures.FF7
import com.santiifm.milou.store.catalog.CatalogFixtures.FF7_USA_SIZE
import com.santiifm.milou.store.catalog.CatalogFixtures.GB
import com.santiifm.milou.store.catalog.CatalogFixtures.GBA
import com.santiifm.milou.store.catalog.CatalogFixtures.N3DS
import com.santiifm.milou.store.catalog.CatalogFixtures.PSP
import com.santiifm.milou.store.catalog.CatalogFixtures.PSX
import com.santiifm.milou.store.catalog.CatalogFixtures.RA
import com.santiifm.milou.store.catalog.CatalogFixtures.entity
import com.santiifm.milou.store.model.GameKey
import com.santiifm.milou.store.model.LibraryFile
import com.santiifm.milou.store.model.ShelfKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [GameCatalog] over games [StoreGamesBuilder] built from catalog rows, with a ROM library like the Thor's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GameCatalogTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase
    private lateinit var catalog: GameCatalog

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        catalog = GameCatalog(db.storeGamesDao())
        db.consoleDao().insertConsoles(listOf(console(PSX, "Playstation"), console(GB, "Gameboy"), console(GBA, "Gameboy Advance")))
        db.downloadableFileDao().insertAll(
            FF7.map { (name, size, source) -> entity(PSX, name, size, source) } + listOf(
                entity(PSX, "Final Fantasy VIII (USA) (Disc 1).7z", 495_599_478),
                entity(PSX, "Ape Escape (USA).7z", 300_000_000),
                entity(PSX, "Ape Escape (USA).chd", 290_000_000, RA),
                entity(PSX, "Arc the Lad (Japan).7z", 400_000_000),
                entity(PSX, "[BIOS] PlayStation (USA) (v4.1).zip", 512),
                entity(GB, "Adventure Island (USA, Europe).zip", 76_172),
                entity(GB, "Adventure Island (USA, Europe).zip", 76_172, RA),
                entity(GB, "Alleyway (World).zip", 20_000),
                entity(GB, "Alleyway (World).zip", 20_000, RA),
                entity(GB, "Wario Land (USA).zip", 300_000),
                entity(GB, "Wario Land (USA).zip", 300_000, RA),
                entity(GBA, "Snakes (World) (Aftermarket).zip", 9_700),
            )
        )
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `a console page lists one entry per game, A to Z`() = runBlocking {
        val page = catalog.consolePage(PSX)
        assertEquals(
            listOf("Ape Escape", "Arc the Lad", "Final Fantasy VII", "Final Fantasy VIII"),
            page.map { it.displayTitle },
        )
        val ff7 = page[2]
        assertEquals(GameKey(PSX, "final fantasy vii"), ff7.key)
        assertEquals(FF7_USA_SIZE, ff7.defaultSize)
        assertEquals(listOf("USA"), ff7.defaultRegions)
        assertEquals(7, ff7.otherCount)
        assertTrue(ff7.hasAchievements)
        assertEquals(listOf("Final Fantasy VIII"), catalog.consolePage(PSX, offset = 3, limit = 10).map { it.displayTitle })
    }

    @Test
    fun `games of several consoles come back as asked, not another console's game of the same title`() = runBlocking {
        // One query looks up every console asked for with every title asked for: GBA's Alleyway is found too.
        db.downloadableFileDao().insertAll(listOf(entity(GBA, "Alleyway (World).zip", 20_000)))
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()

        val keys = listOf(GameKey(GBA, "snakes"), GameKey(PSX, "missing"), GameKey(GB, "alleyway"), GameKey(GBA, "snakes"))
        assertEquals(listOf(GameKey(GBA, "snakes"), GameKey(GB, "alleyway")), catalog.games(keys).map { it.key })
    }

    @Test
    fun `a game is owned through any of its files, its game folder or its playlist`() = runBlocking {
        assertFalse(catalog.game(GameKey(PSX, "final fantasy vii"))!!.owned)

        // The installer's layout for a multi-disc game: a game folder, the discs in it, and a playlist.
        library(PSX, "/ROMs/psx/Final Fantasy VII (USA)", "final fantasy vii (usa)", 0)
        assertTrue(catalog.game(GameKey(PSX, "final fantasy vii"))!!.owned)

        // The catalog has no playlist for Final Fantasy VIII: its game folder is named after the version.
        library(PSX, "/ROMs/psx/Final Fantasy VIII (USA)", "final fantasy viii (usa)", 0)
        library(PSX, "/ROMs/psx/Final Fantasy VIII (USA).m3u", "final fantasy viii (usa)", 40)
        assertTrue(catalog.game(GameKey(PSX, "final fantasy viii"))!!.owned)

        library(GB, "/ROMs/gb/Wario Land (USA).zip", "wario land (usa)", 300_000)
        assertTrue(catalog.game(GameKey(GB, "wario land"))!!.owned)
        assertFalse(catalog.game(GameKey(GB, "alleyway"))!!.owned)
        assertEquals(
            listOf("Final Fantasy VII", "Final Fantasy VIII", "Wario Land").sorted(),
            catalog.library().map { it.displayTitle }.sorted(),
        )
    }

    @Test
    fun `the versions of a game are marked when the library has them`() = runBlocking {
        library(PSX, "/ROMs/psx/Final Fantasy VII (USA)/Final Fantasy VII (USA) (Disc 1).bin", "final fantasy vii (usa) (disc 1)", 700_000_000)

        val versions = catalog.versions(GameKey(PSX, "final fantasy vii"))

        assertEquals(1, versions.versions.size)
        assertEquals(FF7_USA_SIZE, versions.default!!.size)
        assertTrue(versions.default!!.inLibrary)
        assertEquals(7, versions.others.size)
        assertTrue(versions.others.none { it.inLibrary })
        assertTrue("a game the catalog doesn't have has no versions", catalog.versions(GameKey(PSX, "nothing")).isEmpty)
    }

    @Test
    fun `a version is in the library through its game folder`() = runBlocking {
        // The catalog has no playlist for Final Fantasy VIII, and the library only its game folder, named after the
        // version: no file of the version itself.
        library(PSX, "/ROMs/psx/Final Fantasy VIII (USA)", "final fantasy viii (usa)", 0)

        val versions = catalog.versions(GameKey(PSX, "final fantasy viii"))

        assertEquals("Final Fantasy VIII (USA)", versions.default!!.key)
        assertTrue(versions.default!!.inLibrary)
    }

    @Test
    fun `a game whose only RetroAchievements file is no version's twin isn't on the achievements shelf`() = runBlocking {
        db.downloadableFileDao().insertAll(
            listOf(
                entity(GB, "Aerostar (USA, Europe).zip", 131_072),
                entity(GB, "Aerostar (USA, Europe) (Fr).zip", 131_072, RA),
            )
        )
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()

        assertFalse(catalog.game(GameKey(GB, "aerostar"))!!.hasAchievements)
        val achievements = catalog.shelves().single { it.kind == ShelfKind.ACHIEVEMENTS }.games.map { it.displayTitle }
        assertTrue("Adventure Island" in achievements)
        assertFalse("Aerostar" in achievements)
    }

    @Test
    fun `a folder two consoles install into is listed once, under the first, at the size of one copy`() = runBlocking {
        // The library scanner files a shared folder's entries under every console that installs into it.
        for (console in listOf(GBA, GB)) {
            library(console, "/ROMs/gb/Homebrew Hero (World).gb", "homebrew hero (world)", 8_000)
            library(console, "/ROMs/gb/Apotris", "apotris", 0)
            library(console, "/ROMs/gb/Apotris/Apotris.gb", "apotris", 4_000)
        }

        assertEquals(
            listOf(
                LibraryFile(GB, "Apotris", "Apotris", "/ROMs/gb/Apotris", 4_000, isFolder = true),
                LibraryFile(GB, "Homebrew Hero (World).gb", "Homebrew Hero", "/ROMs/gb/Homebrew Hero (World).gb", 8_000, isFolder = false),
            ),
            catalog.libraryFiles(),
        )
    }

    @Test
    fun `the store's shelves`() = runBlocking {
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA", "apotris-v4.1.0gba", 0)
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA/Apotris.gba", "apotris", 4_194_304)
        library(GB, "/ROMs/gb/Wario Land (USA).zip", "wario land (usa)", 300_000)

        val shelves = catalog.shelves(
            featured = listOf(GameKey(GB, "wario land"), GameKey(PSX, "missing"), GameKey(PSX, "final fantasy vii")),
        )

        assertEquals(
            listOf(
                ShelfKind.FEATURED to "Featured",
                ShelfKind.CONSOLE to "PlayStation", // the mockup's order: PSP, SNES, GC, PS1 ... GBA ...
                ShelfKind.CONSOLE to "Game Boy Advance",
                ShelfKind.ACHIEVEMENTS to "With achievements",
                ShelfKind.CONSOLE to "Game Boy",
                ShelfKind.LIBRARY to "In your library",
            ),
            shelves.map { it.kind to it.title },
        )
        assertEquals("in the given order, unknown ones left out", listOf("Wario Land", "Final Fantasy VII"), shelves[0].games.map { it.displayTitle })
        assertEquals(
            "USA and World releases first",
            listOf("Ape Escape", "Final Fantasy VII", "Final Fantasy VIII", "Arc the Lad"),
            shelves[1].games.map { it.displayTitle },
        )
        assertEquals(
            "a few of every console in turn",
            listOf("Ape Escape", "Adventure Island", "Final Fantasy VII", "Alleyway", "Wario Land"),
            shelves[3].games.map { it.displayTitle },
        )
        val library = shelves.last()
        assertEquals(listOf("Wario Land"), library.games.map { it.displayTitle })
        assertEquals(listOf("Apotris-v4.1.0GBA"), library.files.map { it.title })
    }

    @Test
    fun `the library's files that aren't catalog games, one per file or folder in the console's folder, emulator data left out`() = runBlocking {
        // Apotris as the owner has it: a folder with the ROM, its build tools and sounds.
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA", "apotris-v4.1.0gba", 0)
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA/Apotris.gba", "apotris", 4_194_304)
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA/tools", "tools", 0)
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA/tools/Apotris-base.gba", "apotris-base", 474_368)
        library(GBA, "/ROMs/gba/Homebrew Hero (World).gba", "homebrew hero (world)", 8_000)
        library(GBA, "/ROMs/gba/Snakes (World) (Aftermarket).zip", "snakes (world) (aftermarket)", 9_700) // a catalog game
        library(GBA, "/ROMs/gba/cheats", "cheats", 0) // an empty folder
        // A disc in a folder named by hand: the folder belongs to the game the disc does.
        library(PSX, "/ROMs/psx/FF7", "ff7", 0)
        library(PSX, "/ROMs/psx/FF7/Final Fantasy VII (USA) (Disc 1).bin", "final fantasy vii (usa) (disc 1)", 700_000_000)
        library(PSX, "/ROMs/psx/scph5501.bin", "scph5501", 524_288) // a BIOS the catalog doesn't have
        library(PSX, "/ROMs/psx/[BIOS] PlayStation (USA) (v4.1).bin", "[bios] playstation (usa) (v4.1)", 524_288) // one it has
        // What emulators keep next to the ROMs, as on the Thor: Azahar's states and sysdata, PPSSPP's memory stick, a save.
        library(N3DS, "/ROMs/n3ds/states", "states", 0)
        library(N3DS, "/ROMs/n3ds/states/00040000000A5E00.01.cst", "00040000000a5e00.01", 13_689_207)
        library(N3DS, "/ROMs/n3ds/sysdata", "sysdata", 0)
        library(N3DS, "/ROMs/n3ds/sysdata/mcu.dat", "mcu", 24)
        library(N3DS, "/ROMs/n3ds/sysdata/play_time.bin", "play_time", 32)
        library(PSP, "/ROMs/psp/PSP", "psp", 0)
        library(PSP, "/ROMs/psp/PSP/PPSSPP_STATE", "ppsspp_state", 0)
        library(PSP, "/ROMs/psp/PSP/PPSSPP_STATE/ULUS10080_1.00_0.ppst", "ulus10080_1.00_0", 11_368_722)
        library(PSP, "/ROMs/psp/PSP/SYSTEM", "system", 0)
        library(PSP, "/ROMs/psp/PSP/SYSTEM/ppsspp_retroachievements.dat", "ppsspp_retroachievements", 16)
        library(GBA, "/ROMs/gba/Homebrew Hero (World).sav", "homebrew hero (world)", 131_072)

        assertEquals(
            listOf(
                LibraryFile(GBA, "Apotris-v4.1.0GBA", "Apotris-v4.1.0GBA", "/ROMs/gba/Apotris-v4.1.0GBA", 4_194_304L + 474_368L, isFolder = true),
                LibraryFile(GBA, "Homebrew Hero (World).gba", "Homebrew Hero", "/ROMs/gba/Homebrew Hero (World).gba", 8_000, isFolder = false),
                LibraryFile(PSX, "scph5501.bin", "scph5501", "/ROMs/psx/scph5501.bin", 524_288, isFolder = false),
            ),
            catalog.libraryFiles(),
        )
        assertTrue(catalog.game(GameKey(PSX, "final fantasy vii"))!!.owned)
        assertNull(catalog.game(GameKey(PSX, "playstation")))
    }

    @Test
    fun `the consoles with games, in shelf order, by their library names`() = runBlocking {
        assertEquals(
            listOf("PlayStation" to 4, "Game Boy Advance" to 1, "Game Boy" to 3),
            catalog.consoles().map { it.name to it.gameCount },
        )
        assertEquals(listOf("PS1", "GBA", "GB"), catalog.consoles().map { it.shortName })
    }

    @Test
    fun `the library shelf reads the games it shows, and the library's other files only when there is room for them`() = runBlocking {
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA", "apotris-v4.1.0gba", 0)
        library(GBA, "/ROMs/gba/Apotris-v4.1.0GBA/Apotris.gba", "apotris", 4_194_304)
        library(GB, "/ROMs/gb/Wario Land (USA).zip", "wario land (usa)", 300_000)
        library(GB, "/ROMs/gb/Alleyway (World).zip", "alleyway (world)", 20_000)
        library(PSX, "/ROMs/psx/Ape Escape (USA).7z", "ape escape (usa)", 300_000_000)
        val dao = Counting(db.storeGamesDao())
        val catalog = GameCatalog(dao)

        val full = catalog.shelves(perShelf = 2).single { it.kind == ShelfKind.LIBRARY }
        assertEquals(listOf("Alleyway", "Wario Land"), full.games.map { it.displayTitle })
        assertEquals(emptyList<LibraryFile>(), full.files)
        assertEquals("only the shelf's games", listOf(2), dao.ownedLimits)
        assertEquals("no room for files", 0, dao.entryReads)

        val room = catalog.shelves(perShelf = 4).single { it.kind == ShelfKind.LIBRARY }
        assertEquals(listOf("Alleyway", "Wario Land", "Ape Escape"), room.games.map { it.displayTitle })
        assertEquals(listOf("Apotris-v4.1.0GBA"), room.files.map { it.title })
        assertEquals(1, dao.entryReads)
        assertEquals("every game the library has", 3, catalog.library().size)
    }

    @Test
    fun `the achievements shelf asks each console for its share, and for more only when the shelf is short`() = runBlocking {
        // PS1 has 2 games with achievements, Game Boy 3, Game Boy Advance none: 3 consoles.
        val dao = Counting(db.storeGamesDao())
        val catalog = GameCatalog(dao)
        fun achievements(perShelf: Int) = runBlocking {
            catalog.shelves(perShelf = perShelf).single { it.kind == ShelfKind.ACHIEVEMENTS }.games.map { it.displayTitle }
        }

        assertEquals(listOf("Ape Escape", "Adventure Island", "Final Fantasy VII", "Alleyway"), achievements(4))
        assertEquals("2 of each fill a shelf of 4", listOf(2), dao.achievementLimits)

        dao.achievementLimits.clear()
        assertEquals(listOf("Ape Escape", "Adventure Island", "Final Fantasy VII", "Alleyway", "Wario Land"), achievements(5))
        assertEquals("2 of each leave a shelf of 5 short, and Game Boy may have more", listOf(2, 5), dao.achievementLimits)

        dao.achievementLimits.clear()
        assertEquals(listOf("Ape Escape", "Adventure Island", "Final Fantasy VII", "Alleyway", "Wario Land"), achievements(20))
        assertEquals("no console has 7", listOf(7), dao.achievementLimits)
    }

    @Test
    fun `interleave takes one of each in turn`() {
        assertEquals(listOf(1, 10, 2, 20, 3), GameCatalog.interleave(listOf(listOf(1, 2, 3), listOf(10, 20)), 5))
        assertEquals(listOf(1, 10, 2), GameCatalog.interleave(listOf(listOf(1, 2, 3), listOf(10, 20)), 3))
        assertEquals(emptyList<Int>(), GameCatalog.interleave(listOf(emptyList<Int>()), 3))
    }

    private suspend fun library(consoleId: String, path: String, nameKey: String, size: Long) =
        db.libraryDao().insertEntries(listOf(LibraryEntryEntity(consoleId, nameKey, path, size, 0L)))

    private fun console(id: String, name: String) = ConsoleEntity(id, name, id.substringBefore('_'), "[]")

    /** The store's database, noting what the catalog reads of the library. */
    private class Counting(private val real: StoreGamesDao) : StoreGamesDao by real {
        val ownedLimits = ArrayList<Int>()
        val achievementLimits = ArrayList<Int>()
        var entryReads = 0

        override suspend fun owned(limit: Int): List<StoreGameRow> = real.owned(limit).also { ownedLimits += limit }

        override suspend fun achievementShelves(limit: Int): List<GameKey> =
            real.achievementShelves(limit).also { achievementLimits += limit }

        override suspend fun libraryEntries(systemFlags: Int): List<LibraryEntryMatch> =
            real.libraryEntries(systemFlags).also { entryReads++ }
    }
}
