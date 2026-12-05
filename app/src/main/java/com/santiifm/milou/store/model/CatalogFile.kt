package com.santiifm.milou.store.model

/**
 * A catalog file (a `downloadable_files` row) as the store reads it: every column but the download ones, whose magnet
 * links run to kilobytes per row. A download loads the full row by [id].
 */
data class CatalogFile(
    val id: Long,
    /** The No-Intro name without its extension: "Final Fantasy VII (USA) (Disc 1)". */
    val name: String,
    val fileName: String,
    val consoleId: String,
    val fileSize: Long,
    /** Lower-case, without the dot. */
    val fileExtension: String,
    /** No-Intro order: "Legend of Zelda, The - Ocarina of Time". */
    val title: String,
    /** The article in front: "The Legend of Zelda - Ocarina of Time". */
    val displayTitle: String,
    /** Lower-case [name]: how the library is matched. */
    val nameKey: String,
    /** "|USA|Europe|". */
    val regions: String,
    /** "|En|Fr|". */
    val languages: String,
    /** [com.santiifm.milou.core.naming.RomFlags] bits. */
    val flags: Int,
    /** 0 when the name has no disc group. */
    val disc: Int,
    val regionRank: Int,
    /** GAME, RETROACHIEVEMENTS or MISCELLANEOUS: the kind of source the file came from. */
    val contentType: String,
) {
    /** A multi-disc playlist (RetroAchievements sets have one per multi-disc game). */
    val isPlaylist: Boolean get() = fileExtension.equals("m3u", ignoreCase = true)

    val isRetroAchievements: Boolean get() = contentType == RETROACHIEVEMENTS

    companion object {
        const val GAME = "GAME"
        const val RETROACHIEVEMENTS = "RETROACHIEVEMENTS"
        const val MISCELLANEOUS = "MISCELLANEOUS"
    }
}
