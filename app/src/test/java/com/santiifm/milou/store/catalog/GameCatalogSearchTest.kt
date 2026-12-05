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
        catalog = GameCatalog(db.storeGamesDao(), db.consoleDao())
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
}
