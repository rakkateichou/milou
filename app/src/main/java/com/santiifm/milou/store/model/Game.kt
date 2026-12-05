package com.santiifm.milou.store.model

/** A game's identity: its console and its title in lower case (No-Intro order). */
data class GameKey(val consoleId: String, val titleKey: String)

/** One game of the store: every version and disc of a title on one console. */
data class Game(
    val key: GameKey,
    /** No-Intro order: "Legend of Zelda, The - Ocarina of Time". */
    val title: String,
    /** The article in front: "The Legend of Zelda - Ocarina of Time". */
    val displayTitle: String,
    /** The first file of the default version (disc 1 of a multi-disc game). */
    val defaultFileId: Long,
    /** The default version's regions, USA first. */
    val defaultRegions: List<String>,
    /** The default version's size, every disc summed. */
    val defaultSize: Long,
    /** How many versions the store offers. */
    val versionCount: Int,
    /** How many catalog files the title has (every version, disc, twin and hidden file). */
    val fileCount: Int,
    /** How many hidden versions there are ("+N other files"). */
    val otherCount: Int,
    val hasAchievements: Boolean,
    /** A file of the game (any version, its game folder or playlist) is in the ROM library. */
    val owned: Boolean,
) {
    val consoleId: String get() = key.consoleId
    val parts: TitleParts get() = TitleParts.of(displayTitle)
}

/**
 * Something in the ROM library that isn't a catalog game (a homebrew like Apotris, a game the catalog doesn't have):
 * a file or folder directly in the console's library folder, with everything under it.
 */
data class LibraryFile(
    val consoleId: String,
    /** The file's or folder's name: "Apotris.gba", "Apotris-v4.1.0GBA". */
    val name: String,
    /** What to call it: [name] without its extension and (...) groups. */
    val title: String,
    /** Absolute path. */
    val path: String,
    /** The file's size, or everything in the folder. */
    val size: Long,
    val isFolder: Boolean,
)

/** A console that has store games. */
data class StoreConsole(
    val id: String,
    /** "PlayStation Portable" (the library platform's name, which is better cased than the console's own). */
    val name: String,
    /** "PSP". */
    val shortName: String,
    val gameCount: Int,
)

enum class ShelfKind { FEATURED, CONSOLE, ACHIEVEMENTS, LIBRARY }

/** A row of the Store tab. */
data class Shelf(
    val kind: ShelfKind,
    val title: String,
    /** The console of a [ShelfKind.CONSOLE] shelf. */
    val consoleId: String? = null,
    val games: List<Game>,
    /** On the [ShelfKind.LIBRARY] shelf, after its games: library files that aren't catalog games. */
    val files: List<LibraryFile> = emptyList(),
)
