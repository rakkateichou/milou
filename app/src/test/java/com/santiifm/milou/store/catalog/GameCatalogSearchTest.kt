package com.santiifm.milou.store.catalog

import android.content.Context
import androidx.room.Room
import com.santiifm.milou.data.local.MilouDatabase
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.store.catalog.CatalogFixtures.GB
import com.santiifm.milou.store.catalog.CatalogFixtures.N64
import com.santiifm.milou.store.catalog.CatalogFixtures.RA
import com.santiifm.milou.store.catalog.CatalogFixtures.entity
import com.santiifm.milou.store.model.GameKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Search through the catalog's full-text index, grouped by game. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GameCatalogSearchTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var db: MilouDatabase
    private lateinit var catalog: GameCatalog

    @Before
    fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MilouDatabase::class.java).build()
        catalog = GameCatalog(db.storeGamesDao())
        db.consoleDao().insertConsoles(listOf(console(N64, "Nintendo 64"), console(GB, "Gameboy")))
        db.downloadableFileDao().insertAll(
            listOf(
                // Seven files of one game.
                entity(N64, "Legend of Zelda, The - Ocarina of Time (USA).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (USA) (Rev 1).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (USA) (Rev 2).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (Europe) (En,Fr,De).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (Japan).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (USA) (Beta).zip", 32_000_000),
                entity(N64, "Legend of Zelda, The - Ocarina of Time (USA).zip", 32_000_000, RA),
                entity(N64, "Legend of Zelda, The - Majora's Mask (USA).zip", 32_000_000),
                entity(N64, "Mario Kart 64 (USA).zip", 12_000_000),
                entity(N64, "Mario Tennis (USA).zip", 16_000_000),
                entity(N64, "Dr. Mario 64 (USA).zip", 4_000_000),
                entity(N64, "Super Mario 64 (USA).zip", 8_000_000),
                entity(GB, "Legend of Zelda, The - Link's Awakening (USA, Europe) (Rev 2).zip", 512_000),
                entity(GB, "Pokemon - Red Version (USA, Europe) (SGB Enhanced).zip", 1_000_000),
                // One game on two consoles: Nintendo 64's shelf comes first.
                entity(GB, "Tetris (World).zip", 32_000),
                entity(N64, "Tetris (Japan).zip", 8_000_000),
                // The full-text index has "’splosion" for this name, search "splosion": "splo" doesn't find it.
                entity(GB, "’Splosion Man (USA).zip", 1_000_000),
                // Kotlin puts the first before the second (UTF-16 units D83C < FF01), SQLite after (code points).
                entity(N64, "\uD83C\uDFAE Game Controller (USA).zip", 1_000),
                entity(N64, "\uFF01 Game Show (USA).zip", 1_000),
            )
        )
        StoreGamesBuilder(db.storeGamesDao()).rebuildStale()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `zel oca gives one game, not one per file`() = runBlocking {
        val found = catalog.search("zel oca")

        assertEquals(listOf(GameKey(N64, "legend of zelda, the - ocarina of time")), found.map { it.key })
        assertEquals("The Legend of Zelda - Ocarina of Time", found.single().displayTitle)
        assertEquals("Ocarina of Time", found.single().parts.subtitle)
    }

    @Test
    fun `results are grouped by game on every console`() = runBlocking {
        assertEquals(
            listOf("The Legend of Zelda - Link's Awakening", "The Legend of Zelda - Majora's Mask", "The Legend of Zelda - Ocarina of Time"),
            catalog.search("zelda").map { it.displayTitle },
        )
    }

    @Test
    fun `a name that starts with the query comes before one with a word that does, then anything else`() = runBlocking {
        assertEquals(
            listOf("Mario Kart 64", "Mario Tennis", "Dr. Mario 64", "Super Mario 64"),
            catalog.search("mario").map { it.displayTitle },
        )
        // "legend" starts the No-Intro title ("Legend of Zelda, The - ...").
        assertEquals(3, catalog.search("legend").size)
        // Only the file name has "SGB": the game is still found.
        assertEquals(listOf("Pokemon - Red Version"), catalog.search("sgb").map { it.displayTitle })
        assertEquals(emptyList<String>(), catalog.search("  ").map { it.displayTitle })
        assertEquals(2, catalog.search("mario", limit = 2).size)
    }

    @Test
    fun `a one-letter query gives only the names that start with it`() = runBlocking {
        assertEquals(listOf("Mario Kart 64", "Mario Tennis"), catalog.search("m").map { it.displayTitle })
        assertEquals("not Ocarina of Time", emptyList<String>(), catalog.search("o").map { it.displayTitle })
        assertEquals(listOf("Mario Kart 64"), catalog.search("M ", limit = 1).map { it.displayTitle })
        // "’Splosion Man" starts with "s" for search, but the full-text index doesn't find it for "s".
        assertEquals(listOf("Super Mario 64"), catalog.search("s").map { it.displayTitle })
    }

    @Test
    fun `names that start with the query come from their index, as ranking every match gives them`() = runBlocking {
        val counting = CountingSearch(db.storeGamesDao())
        val fast = GameCatalog(counting)
        val ranked = GameCatalog(RankEverything(db.storeGamesDao()))
        for (query in listOf("m", "s", "t", "mario", "mario k", "legend", "legend of", "the", "zel", "zelda o", "tetris", "pok", "sgb", "splosion", "64", "game")) {
            for (limit in listOf(1, 2, 3, 100)) {
                assertEquals("\"$query\", $limit", ranked.search(query, limit).map { it.key }, fast.search(query, limit).map { it.key })
            }
        }

        counting.searches = 0
        assertEquals(2, fast.search("mario", limit = 2).size)
        assertEquals(listOf("The Legend of Zelda - Link's Awakening"), fast.search("legend", limit = 1).map { it.displayTitle })
        assertEquals(listOf(N64, GB), fast.search("tetris", limit = 2).map { it.key.consoleId })
        assertEquals(listOf(N64), fast.search("tetris", limit = 1).map { it.key.consoleId })
        assertEquals(2, fast.search("m").size)
        assertEquals("the full-text index wasn't asked", 0, counting.searches)

        assertEquals("fewer names than the limit start with it", 2, fast.search("tetris").size)
        assertEquals(1, counting.searches)
    }

    @Test
    fun `names a build kept under other rules don't put a game among those that start with the query`() = runBlocking {
        // As if normalize had once dropped "The Legend of Zelda - " and StoreGamesBuilder.RULES hadn't been bumped:
        // the names' index has "majora s mask" for a game whose name, as search compares it now, doesn't start with
        // "m". Its file has a word that does, so the full-text check lets it through.
        db.openHelper.writableDatabase.execSQL(
            "UPDATE store_games SET searchDisplay = 'majora s mask' WHERE displayTitle = 'The Legend of Zelda - Majora''s Mask'"
        )
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM store_games WHERE searchDisplay = 'majora s mask'").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        assertEquals(listOf("Mario Kart 64", "Mario Tennis"), catalog.search("m").map { it.displayTitle })
    }

    @Test
    fun `names past U+D7FF are sorted as Kotlin sorts them`() = runBlocking {
        assertEquals(listOf("\uD83C\uDFAE Game Controller"), catalog.search("game", limit = 1).map { it.displayTitle })
    }

    @Test
    fun `a name the full-text index doesn't find isn't found through its start either`() = runBlocking {
        assertEquals(emptyList<String>(), catalog.search("splosion", limit = 1).map { it.displayTitle })
        assertEquals(emptyList<String>(), catalog.search("splosion").map { it.displayTitle })
        assertEquals(listOf("’Splosion Man"), catalog.search("man").map { it.displayTitle })
    }

    @Test
    fun `a file name's words as the full-text index has them`() {
        assertEquals(listOf("’splosion", "man", "usa"), FtsPrefixes.words("’Splosion Man (USA)"))
        assertEquals(listOf("pokémon", "red", "sgb"), FtsPrefixes.words("Pokémon - Red (SGB)"))
        assertEquals("only ASCII is put in lower case", listOf("Éclair"), FtsPrefixes.words("Éclair"))
        assertTrue(FtsPrefixes.matches("zel* oca*", "Legend of Zelda, The - Ocarina of Time (USA)"))
        assertTrue(FtsPrefixes.matches("rev*", "Legend of Zelda, The - Ocarina of Time (USA) (Rev 2)"))
        assertFalse(FtsPrefixes.matches("zel* maj*", "Legend of Zelda, The - Ocarina of Time (USA)"))
        assertFalse(FtsPrefixes.matches("splosion*", "’Splosion Man (USA)"))
    }

    @Test
    fun `search ranks`() {
        assertEquals(SearchRank.PREFIX, SearchRank.rank("mario k", "Mario Kart 64", "Mario Kart 64"))
        assertEquals(SearchRank.PREFIX, SearchRank.rank("legend", "The Legend of Zelda", "Legend of Zelda, The"))
        assertEquals(SearchRank.WORD, SearchRank.rank("zel oca", "The Legend of Zelda - Ocarina of Time", "Legend of Zelda, The - Ocarina of Time"))
        assertEquals(SearchRank.WORD, SearchRank.rank("mario", "Dr. Mario 64", "Dr. Mario 64"))
        assertEquals(SearchRank.CONTAINS, SearchRank.rank("ario", "Dr. Mario 64", "Dr. Mario 64"))
        assertEquals(SearchRank.OTHER, SearchRank.rank("sgb", "Pokemon - Red Version", "Pokemon - Red Version"))
        assertEquals(SearchRank.PREFIX, SearchRank.rank("pokemon: red", "Pokemon - Red Version", "Pokemon - Red Version"))
    }

    private fun console(id: String, name: String) = ConsoleEntity(id, name, id.substringBefore('_'), "[]")

    /** The store's database, counting the full-text searches. */
    private class CountingSearch(private val real: StoreGamesDao) : StoreGamesDao by real {
        var searches = 0

        override suspend fun search(match: String): List<SearchCandidate> = real.search(match).also { searches++ }
    }

    /** The store's database as if no name could be checked against the full-text index: every search ranks every match. */
    private class RankEverything(private val real: StoreGamesDao) : StoreGamesDao by real {
        override suspend fun prefixMatches(low: String, high: String, consoleOrder: String, limit: Int): List<PrefixMatch> =
            real.prefixMatches(low, high, consoleOrder, limit).map { it.copy(defaultName = null) }
    }
}
