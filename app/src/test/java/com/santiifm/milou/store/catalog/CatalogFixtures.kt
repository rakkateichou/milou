package com.santiifm.milou.store.catalog

import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.withRomInfo
import com.santiifm.milou.store.model.CatalogFile

/** Catalog rows for the store's tests, parsed from their file names as the scrapers parse them. */
object CatalogFixtures {
    const val GAME = CatalogFile.GAME
    const val RA = CatalogFile.RETROACHIEVEMENTS
    const val MISC = CatalogFile.MISCELLANEOUS

    const val PSX = "sony_playstation"
    const val GB = "nintendo_gameboy"
    const val N64 = "nintendo_nintendo_64"
    const val GBA = "nintendo_gameboy_advance"
    const val N3DS = "nintendo_nintendo_3ds"
    const val PSP = "sony_playstation_portable"
    const val ROMPACKS = "rompacks_proper_romsets"

    /** A catalog row as a scraper inserts it (id 0: the database numbers it). */
    fun entity(consoleId: String, fileName: String, size: Long, source: String = GAME): DownloadableFileEntity =
        DownloadableFileEntity(
            name = "", fileName = fileName, consoleId = consoleId, downloadUrl = "magnet:?xt=urn:btih:$consoleId-$source",
            fileSize = size, torrentFileIndex = 0, torrentMagnet = "magnet:?xt=urn:btih:$consoleId-$source",
        ).withRomInfo(source)

    private var nextId = 1L

    /** The same as the store reads it, with an id of its own. */
    fun file(fileName: String, size: Long, source: String = GAME, consoleId: String = PSX): CatalogFile =
        entity(consoleId, fileName, size, source).let { e ->
            CatalogFile(
                id = nextId++, name = e.name, fileName = e.fileName, consoleId = e.consoleId, fileSize = e.fileSize,
                fileExtension = e.fileExtension, title = e.title, displayTitle = e.displayTitle, nameKey = e.nameKey,
                regions = e.regions, languages = e.languages, flags = e.flags, disc = e.disc, regionRank = e.regionRank,
                contentType = e.contentType,
            )
        }

    /** Final Fantasy VII on the PlayStation as the owner's catalog has it (names and sizes from the Thor). */
    val FF7: List<Triple<String, Long, String>> = listOf(
        Triple("Final Fantasy VII (T) (Disc 1).7z", 488_282_526, GAME),
        Triple("Final Fantasy VII (T) (Disc 2).7z", 478_987_555, GAME),
        Triple("Final Fantasy VII (T) (Disc 3).7z", 435_779_806, GAME),
        Triple("Final Fantasy VII (USA) (Disc 1).7z", 483_813_448, GAME),
        Triple("Final Fantasy VII (USA) (Disc 2).7z", 476_722_896, GAME),
        Triple("Final Fantasy VII (USA) (Disc 3).7z", 420_731_834, GAME),
        Triple("Final Fantasy VII (Subset - Bonus) (Spirit Bug Fix).m3u", 196, RA),
        Triple("Final Fantasy VII (Subset - Bonus) (Disc 4).chd", 168_800_733, RA),
        Triple("Final Fantasy VII (Subset - Bonus).m3u", 145, RA),
        Triple("Final Fantasy VII (Subset - LLNIIENACMO).m3u", 163, RA),
        Triple("Final Fantasy VII (Subset - Solo Lowest Level Party).m3u", 199, RA),
        Triple("Final Fantasy VII (USA) (Pt) (v0.95) (Cetranslators) (Disc 1).chd", 482_298_670, RA),
        Triple("Final Fantasy VII (USA) (Pt) (v0.95) (Cetranslators) (Disc 2).chd", 465_201_114, RA),
        Triple("Final Fantasy VII (USA) (Pt) (v0.95) (Cetranslators) (Disc 3).chd", 420_095_503, RA),
        Triple("Final Fantasy VII (USA) (Pt) (v0.95) (Cetranslators).m3u", 199, RA),
        Triple("Final Fantasy VII (USA) (Spirit Bug Fix) (Disc 1).chd", 482_474_360, RA),
        Triple("Final Fantasy VII (USA) (Spirit Bug Fix) (Disc 2).chd", 465_411_842, RA),
        Triple("Final Fantasy VII (USA) (Spirit Bug Fix) (Disc 3).chd", 420_302_859, RA),
        Triple("Final Fantasy VII (USA) (Spirit Bug Fix).m3u", 163, RA),
        Triple("Final Fantasy VII (USA) (Disc 1).chd", 485_446_968, RA),
        Triple("Final Fantasy VII (USA) (Disc 2).chd", 468_681_885, RA),
        Triple("Final Fantasy VII (USA) (Disc 3).chd", 424_099_534, RA),
        Triple("Final Fantasy VII (USA).m3u", 112, RA),
    )

    /** The three USA discs of the GAME set, summed: 1.38 GB. */
    const val FF7_USA_SIZE = 483_813_448L + 476_722_896L + 420_731_834L
}
