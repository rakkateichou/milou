package com.santiifm.milou.store.model

/**
 * One version of a game: what one Get downloads. A multi-disc game's version holds every disc, so Final Fantasy VII
 * (USA) is one version of three discs and 1.38 GB, not three versions.
 */
data class Version(
    /** The name the version's files share without their disc groups: "Final Fantasy VII (USA)". */
    val key: String,
    /**
     * What the version is called next to the others: its regions ("USA, Europe"), plus the revision when two versions
     * share the regions ("USA (Rev 1)"), or the rest of the name when that isn't enough. Hidden versions are called by
     * [key].
     */
    val label: String,
    val regions: List<String>,
    val languages: List<String>,
    /** "Rev 1", "v1.1"... or null. */
    val revision: String?,
    /** [com.santiifm.milou.core.naming.RomFlags] bits. */
    val flags: Int,
    /** [CatalogFile.GAME] or [CatalogFile.RETROACHIEVEMENTS]: where the files come from. */
    val source: String,
    /** What Get downloads: one file per disc, in disc order, then the playlist (.m3u) when the source has one. */
    val files: List<CatalogFile>,
    /** Every disc, summed (a playlist is a few bytes and isn't counted). */
    val size: Long,
    /** RetroAchievements has this version: it comes from the RetroAchievements source, or that source has a twin. */
    val hasAchievements: Boolean,
    /** A file of the version (or its game folder or playlist) is in the ROM library. Set by the catalog. */
    val inLibrary: Boolean = false,
) {
    val discs: List<CatalogFile> get() = files.filterNot { it.isPlaylist }
}

/** The versions of one game. */
data class GameVersions(
    /** The versions the store offers, the default (USA first) first. */
    val versions: List<Version>,
    /** Demos, betas, hacks, bad dumps, BIOS and the like: the "+N other files" behind the versions. */
    val others: List<Version>,
) {
    val default: Version? get() = versions.firstOrNull()

    /** Not a game the store lists: nothing but hidden files. */
    val isEmpty: Boolean get() = versions.isEmpty()
}
