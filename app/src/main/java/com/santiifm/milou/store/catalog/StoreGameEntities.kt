package com.santiifm.milou.store.catalog

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.store.model.Game
import com.santiifm.milou.store.model.GameKey
import java.util.Locale

/**
 * Milou r: one row per store game (a title on a console, every version and disc of it), built from the catalog by
 * [StoreGamesBuilder] so the store lists games without grouping 60,000 files on every query. A console's rows go with
 * the console (the catalog's files do too).
 */
@Entity(
    tableName = "store_games",
    primaryKeys = ["consoleId", "titleKey"],
    foreignKeys = [
        ForeignKey(entity = ConsoleEntity::class, parentColumns = ["id"], childColumns = ["consoleId"], onDelete = ForeignKey.CASCADE),
    ],
    // A console's shelf and its achievements shelf, in shelf order: read from these, not sorted per query. The names
    // search looks up by their start.
    indices = [
        Index(value = ["consoleId", "regionGroup", "titleKey"]),
        Index(value = ["consoleId", "hasAchievements", "regionGroup", "titleKey"]),
        Index(value = ["searchDisplay"]),
        Index(value = ["searchTitle"]),
    ],
)
data class StoreGameEntity(
    val consoleId: String,
    /** [title] in lower case ([VersionGrouper.titleKey]): titles that differ only in case are one game. */
    val titleKey: String,
    /** No-Intro order, from the default version. */
    val title: String,
    val displayTitle: String,
    /** The default version's first file (disc 1). */
    val defaultFileId: Long,
    /** The default version's regions, "|USA|Europe|". */
    val defaultRegions: String,
    /** The default version's size, every disc summed. */
    val defaultSize: Long,
    /** The default version's region rank (0 = USA). */
    val regionRank: Int,
    val versionCount: Int,
    /** Every catalog file of the title: versions, discs, twins and hidden files. */
    val fileCount: Int,
    /** Hidden versions: "+N other files". */
    val otherCount: Int,
    val hasAchievements: Boolean,
    // The columns below are computed when the console is built and kept: change how, and StoreGamesBuilder.RULES
    // must be bumped, or installed databases keep the old values.
    /** 0 when [regionRank] is a region the store prefers (USA, World), 1 otherwise: the first key of shelf order. */
    val regionGroup: Int = regionGroupOf(regionRank),
    /** [displayTitle] as search results are sorted by it. */
    val sortKey: String = displayTitle.lowercase(Locale.ROOT),
    /** [displayTitle] and [title] as search compares them ([SearchRank.normalize]): a name starts with the query. */
    val searchDisplay: String = SearchRank.normalize(displayTitle),
    val searchTitle: String = SearchRank.normalize(title),
) {
    companion object {
        /** USA (0) and World (1) come first on a shelf. */
        fun regionGroupOf(regionRank: Int): Int = if (regionRank > 1) 1 else 0
    }
}

/**
 * Milou r: the names of a store game's files, and of its versions without their disc groups (what a game folder or a
 * playlist is called). A game is in the library when a library entry has one of its keys; search finds games
 * through the keys of the files it matches.
 */
@Entity(
    tableName = "store_game_keys",
    primaryKeys = ["consoleId", "nameKey"],
    foreignKeys = [
        ForeignKey(entity = ConsoleEntity::class, parentColumns = ["id"], childColumns = ["consoleId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["consoleId", "titleKey"])],
)
data class StoreGameKeyEntity(
    val consoleId: String,
    /** Lower case, as `downloadable_files.nameKey` and `library_entries.nameKey`. */
    val nameKey: String,
    val titleKey: String,
)

/**
 * Milou r: what each console's store games were built from, so they are rebuilt when the catalog changes (a scrape,
 * a rescan in Sources) and only then. Catalog rows are only ever added and deleted, never changed, and their ids
 * never come back (AUTOINCREMENT), so the file count and the highest id tell whether anything changed.
 */
@Entity(
    tableName = "store_builds",
    foreignKeys = [
        ForeignKey(entity = ConsoleEntity::class, parentColumns = ["id"], childColumns = ["consoleId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class StoreBuildEntity(
    @PrimaryKey val consoleId: String,
    val fileCount: Int,
    val maxFileId: Long,
    /** [StoreGamesBuilder.RULES] when built: new grouping rules rebuild every console. */
    val rules: Int,
    val builtAt: Long,
    /** How many store games the build wrote: [StoreGamesDao.replaceConsole] sets it with the games. */
    val gameCount: Int = 0,
)

/** A console that has store games: its catalog name and how many games. */
data class ConsoleGames(val id: String, val name: String, val gameCount: Int)

/** A console's catalog files at a glance: how many and the highest id. */
data class ConsoleFiles(
    val consoleId: String,
    val fileCount: Int,
    val maxFileId: Long,
)

/** A store game with whether the library has it. */
data class StoreGameRow(
    @Embedded val game: StoreGameEntity,
    val owned: Boolean,
) {
    fun toGame() = Game(
        key = GameKey(game.consoleId, game.titleKey),
        title = game.title,
        displayTitle = game.displayTitle,
        defaultFileId = game.defaultFileId,
        defaultRegions = splitBars(game.defaultRegions),
        defaultSize = game.defaultSize,
        versionCount = game.versionCount,
        fileCount = game.fileCount,
        otherCount = game.otherCount,
        hasAchievements = game.hasAchievements,
        owned = owned,
    )
}

/** A game search found, before ranking. */
data class SearchCandidate(val consoleId: String, val titleKey: String, val title: String, val displayTitle: String)

/** A game whose name starts with the query, with whether the library has it and its default file's name. */
data class PrefixMatch(
    @Embedded val game: StoreGameEntity,
    val owned: Boolean,
    /** Null when the catalog no longer has the file (until the console is built again). */
    val defaultName: String?,
)

/** A library entry, and whether it belongs to a store game or is a system file the catalog knows (BIOS). */
data class LibraryEntryMatch(
    val consoleId: String,
    val nameKey: String,
    val path: String,
    val size: Long,
    val matched: Boolean,
)
