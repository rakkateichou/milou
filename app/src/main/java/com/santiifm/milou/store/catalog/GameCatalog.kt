package com.santiifm.milou.store.catalog

import android.os.SystemClock
import android.util.Log
import com.santiifm.milou.core.browse.BrowseQuery
import com.santiifm.milou.core.platform.PlatformCatalog
import com.santiifm.milou.store.model.Game
import com.santiifm.milou.store.model.GameKey
import com.santiifm.milou.store.model.GameVersions
import com.santiifm.milou.store.model.LibraryFile
import com.santiifm.milou.store.model.Shelf
import com.santiifm.milou.store.model.ShelfKind
import com.santiifm.milou.store.model.StoreConsole
import com.santiifm.milou.store.model.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Milou r: the store's catalog, one entry per game ([Game]) rather than per file: the Store tab's shelves, console
 * pages, search grouped by game, a game's versions, and the library's games and the files in it that aren't
 * catalog games. Reads the tables [StoreGamesBuilder] fills; every call runs on IO.
 */
@Singleton
class GameCatalog @Inject constructor(private val dao: StoreGamesDao) {
    /** The consoles that have games, in shelf order. */
    suspend fun consoles(): List<StoreConsole> = io {
        dao.consolesWithGames()
            .map { console ->
                val platform = PlatformCatalog.forConsole(console.id, console.name)
                StoreConsole(
                    id = console.id,
                    name = platform?.displayName ?: console.name,
                    shortName = platform?.shortName ?: console.name,
                    gameCount = console.gameCount,
                )
            }
            .sortedWith(compareBy({ shelfOrder(it.id) }, { it.name.lowercase(Locale.ROOT) }))
    }

    /**
     * The Store tab's shelves, as in the mockup: Featured ([featured], in that order; the ones the catalog doesn't
     * have are left out), two consoles, With achievements (a few of every console in turn), a third console, In your
     * library (its games, then the files that aren't catalog games), then the other consoles. Empty shelves are left
     * out. A console shelf starts with the games out in USA or World.
     */
    suspend fun shelves(featured: List<GameKey> = emptyList(), perShelf: Int = SHELF_SIZE): List<Shelf> = io {
        val start = SystemClock.elapsedRealtime()
        val consoles = consoles()
        val shelfGames = dao.consoleShelves(perShelf).groupBy { it.game.consoleId }
        val consoleShelves = consoles.map { c ->
            Shelf(ShelfKind.CONSOLE, c.name, c.id, shelfGames[c.id].orEmpty().map { it.toGame() })
        }
        val achievements = games(achievementShelf(consoles, perShelf))
        val libraryGames = dao.owned(perShelf).map { it.toGame() }
        // The library's other files only fill what its games leave of the shelf: finding them reads every entry.
        val libraryFiles = if (libraryGames.size < perShelf) libraryFiles().take(perShelf - libraryGames.size) else emptyList()
        val shelves = buildList {
            add(Shelf(ShelfKind.FEATURED, "Featured", null, games(featured)))
            addAll(consoleShelves.take(2))
            add(Shelf(ShelfKind.ACHIEVEMENTS, "With achievements", null, achievements))
            addAll(consoleShelves.drop(2).take(1))
            add(Shelf(ShelfKind.LIBRARY, "In your library", null, libraryGames, libraryFiles))
            addAll(consoleShelves.drop(3))
        }.filter { it.games.isNotEmpty() || it.files.isNotEmpty() }
        Log.d(TAG, "shelves: ${shelves.size} in ${SystemClock.elapsedRealtime() - start} ms")
        shelves
    }

    /**
     * The achievements shelf's games, every console's in turn ([interleave]) up to [perShelf]: with 16 consoles, 2 of
     * each at most. So each console is asked for its share first, and for a whole shelf's worth only when that leaves
     * the shelf short and a console may have more. Each row read costs on the device.
     */
    private suspend fun achievementShelf(consoles: List<StoreConsole>, perShelf: Int): List<GameKey> {
        if (consoles.isEmpty()) return emptyList()
        suspend fun shelf(limit: Int): Pair<List<GameKey>, Boolean> {
            val keys = dao.achievementShelves(limit).groupBy { it.consoleId }
            return interleave(consoles.map { keys[it.id].orEmpty() }, perShelf) to keys.values.any { it.size >= limit }
        }
        val few = (perShelf + consoles.size - 1) / consoles.size
        val (games, mayHaveMore) = shelf(few)
        return if (games.size < perShelf && mayHaveMore && few < perShelf) shelf(perShelf).first else games
    }

    /** A console's games by title, A to Z. */
    suspend fun consolePage(consoleId: String, offset: Int = 0, limit: Int = PAGE_SIZE): List<Game> = io {
        val start = SystemClock.elapsedRealtime()
        dao.consolePage(consoleId, offset, limit).map { it.toGame() }
            .also { Log.d(TAG, "console page $consoleId @$offset: ${it.size} in ${SystemClock.elapsedRealtime() - start} ms") }
    }

    suspend fun game(key: GameKey): Game? = games(listOf(key)).firstOrNull()

    /** The games of [keys], in that order; keys the catalog doesn't have are left out. One query for most lists. */
    suspend fun games(keys: List<GameKey>): List<Game> = io {
        if (keys.isEmpty()) return@io emptyList()
        val wanted = keys.distinct()
        val consoleIds = wanted.map { it.consoleId }.distinct()
        val found = HashMap<GameKey, Game>()
        val wantedSet = wanted.toHashSet()
        wanted.map { it.titleKey }.distinct().chunked(MAX_ARGS - consoleIds.size).forEach { titleKeys ->
            for (row in dao.games(consoleIds, titleKeys)) {
                val key = GameKey(row.game.consoleId, row.game.titleKey)
                if (key in wantedSet) found[key] = row.toGame()
            }
        }
        wanted.mapNotNull { found[it] }
    }

    /**
     * Games whose file names match [query], one result per game however many of its files match, best first
     * ([SearchRank]: prefix, then words, then contains, then the rest), then by name. The query's words are matched as
     * word prefixes by the catalog's full-text index ("zel oca" finds Zelda: Ocarina of Time). A one-letter query
     * gives only the names that start with it: the rest would be most of the catalog (every "(USA)" for "u").
     */
    suspend fun search(query: String, limit: Int = SEARCH_LIMIT): List<Game> = io {
        val match = BrowseQuery.ftsMatch(query) ?: return@io emptyList()
        val start = SystemClock.elapsedRealtime()
        val q = SearchRank.normalize(query)
        val prefixOnly = q.codePointCount(0, q.length) == 1
        (prefixMatches(q, match, limit, prefixOnly) ?: ranked(query, match, limit, prefixOnly))
            .also { Log.d(TAG, "search \"$query\": ${it.size} in ${SystemClock.elapsedRealtime() - start} ms") }
    }

    /**
     * The results when they are all names that start with [q] ([SearchRank.PREFIX] comes first), read from the names'
     * indexes instead of ranking every game the full-text index finds (thousands for a letter); null when that can't
     * tell. That is when there are [limit] such names (any number for [prefixOnly]) and the full-text index finds each
     * one too, so they are what [ranked] gives. A query outside ASCII is left to [ranked].
     */
    private suspend fun prefixMatches(q: String, match: String, limit: Int, prefixOnly: Boolean): List<Game>? {
        if (q.isEmpty() || q.any { it.code >= 0x80 }) return null
        val consoleOrder = dao.consoleIds().sortedWith(compareBy({ shelfOrder(it) }, { it }))
        val rows = dao.prefixMatches(q, q.dropLast(1) + (q.last() + 1), consoleOrder.joinToString(",", ",", ","), limit)
        if (rows.size < limit && !prefixOnly) return null
        // The full-text index finds a game through its default file, if through no other.
        if (rows.any { it.defaultName == null || !FtsPrefixes.matches(match, it.defaultName) }) return null
        // SQLite sorts text by code point, Kotlin by UTF-16 unit: the two differ only past U+D7FF.
        if (rows.any { row -> row.game.sortKey.any { it >= '\uD800' } }) return null
        // Names kept by a build whose normalize differed (a change without a StoreGamesBuilder.RULES bump) would put a
        // game here that ranking doesn't: then rank.
        if (rows.any { SearchRank.rank(q, it.game.displayTitle, it.game.title) != SearchRank.PREFIX }) return null
        return rows
            .sortedWith(compareBy<PrefixMatch> { it.game.sortKey }.thenBy { consoleOrder.indexOf(it.game.consoleId) }.thenBy { it.game.titleKey })
            .map { StoreGameRow(it.game, it.owned).toGame() }
    }

    /** Every game the full-text index finds, ranked; for [prefixOnly], those whose name starts with the query. */
    private suspend fun ranked(query: String, match: String, limit: Int, prefixOnly: Boolean): List<Game> {
        val ranked = dao.search(match)
            .map { it to SearchRank.rank(query, it.displayTitle, it.title) }
            .filter { !prefixOnly || it.second == SearchRank.PREFIX }
            .sortedWith(
                compareBy<Pair<SearchCandidate, Int>> { it.second }
                    .thenBy { it.first.displayTitle.lowercase(Locale.ROOT) }
                    .thenBy { shelfOrder(it.first.consoleId) }
                    .thenBy { it.first.consoleId }
                    .thenBy { it.first.titleKey }
            )
            .take(limit)
        return games(ranked.map { GameKey(it.first.consoleId, it.first.titleKey) })
    }

    /** A game's versions (the default first) and its hidden files, each marked when the library has it. */
    suspend fun versions(key: GameKey): GameVersions = io {
        val files = dao.gameFiles(key.consoleId, key.titleKey).filter { VersionGrouper.titleKey(it.title) == key.titleKey }
        val inLibrary = dao.libraryKeys(key.consoleId, key.titleKey).toSet()
        val grouped = VersionGrouper.group(files)
        fun mark(v: Version) = v.copy(
            inLibrary = VersionGrouper.versionKey(v.key) in inLibrary || v.files.any { it.nameKey in inLibrary },
        )
        GameVersions(grouped.versions.map(::mark), grouped.others.map(::mark))
    }

    /** Every game the library has a file of, by console and title. */
    suspend fun library(): List<Game> = io { dao.owned(-1).map { it.toGame() } }

    /** What the library holds that isn't a catalog game, by console and name ([LibraryOnly]). */
    suspend fun libraryFiles(): List<LibraryFile> = io {
        LibraryOnly.files(dao.libraryEntries(VersionGrouper.SYSTEM_FLAGS))
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        private const val TAG = "GameCatalog"
        const val SHELF_SIZE = 20
        const val PAGE_SIZE = 60
        const val SEARCH_LIMIT = 100
        /** SQLite's limit on bound arguments is 999 on older Androids. */
        private const val MAX_ARGS = 900

        /** The mockup's console shelves, by library platform; the rest follow by name. */
        private val SHELF_ORDER = listOf("psp", "snes", "gc", "psx", "ps2", "n64", "gba", "nds", "n3ds", "genesis", "dreamcast", "nes")

        private fun shelfOrder(consoleId: String): Int =
            PlatformCatalog.forConsole(consoleId)?.let { SHELF_ORDER.indexOf(it.id) }?.takeIf { it >= 0 } ?: SHELF_ORDER.size

        /** The first of every list, then the second of every list..., up to [limit]. */
        fun <T> interleave(lists: List<List<T>>, limit: Int): List<T> {
            val out = ArrayList<T>()
            var i = 0
            while (out.size < limit && lists.any { i < it.size }) {
                for (list in lists) if (i < list.size && out.size < limit) out += list[i]
                i++
            }
            return out
        }
    }
}
