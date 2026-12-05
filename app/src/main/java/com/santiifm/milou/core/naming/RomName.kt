package com.santiifm.milou.core.naming

/**
 * What a No-Intro / Redump style file name says about a dump, e.g.
 * `Legend of Zelda, The - Majora's Mask 3D (USA) (En,Fr,Es) (Rev 1).3ds`.
 *
 * Pure Kotlin (no Android types) so it can be unit tested on the JVM.
 */
data class RomInfo(
    /** The file name without its extension: the No-Intro name, the key libretro-thumbnails and frontends use. */
    val baseName: String,
    /** Lowercase extension without the dot ("" when there is none). */
    val extension: String,
    /** The title without any (...) or [...] groups, in No-Intro order ("Legend of Zelda, The - ..."). */
    val title: String,
    /** [title] with a trailing article moved to the front ("The Legend of Zelda - ..."), for display. */
    val displayTitle: String,
    val regions: List<String>,
    /** Two-letter language codes as written (En, Fr, Ja...), or inferred from the regions when the name has none. */
    val languages: List<String>,
    /** Bit set of [RomFlags]. */
    val flags: Int,
    /** 0 when the name has no (Disc N) / (Disc A) group. */
    val disc: Int,
    /** "Rev 1", "v1.1"... or null. */
    val revision: String?,
    /** Every (...) and [...] group, in order, without the brackets. */
    val tags: List<String>,
) {
    val isBios: Boolean get() = flags and RomFlags.BIOS != 0
    /** Lower-case [baseName]: how a catalog entry is matched against files already in the library. */
    val nameKey: String get() = RomName.nameKey(baseName)
    /** 0 for the preferred regions (USA, World, Europe, Japan...), higher for the rest. */
    val regionRank: Int get() = RomName.regionRank(regions)
}

object RomFlags {
    const val BETA = 1 shl 0
    const val PROTO = 1 shl 1
    const val DEMO = 1 shl 2          // Demo, Sample, Kiosk, Taikenban, Trial, Promo
    const val UNLICENSED = 1 shl 3    // Unl, Aftermarket, Homebrew
    const val PIRATE = 1 shl 4
    const val HACK = 1 shl 5          // Hack, translations and other fan modifications
    const val BIOS = 1 shl 6
    const val BAD_DUMP = 1 shl 7      // [b]
    const val ALT = 1 shl 8           // Alt, Alt 2
    const val RERELEASE = 1 shl 9     // Virtual Console, Evercade, collections and other re-releases
    const val DEBUG = 1 shl 10
    const val NOT_A_GAME = 1 shl 11   // tools, installers, memory cards, test programs that ship next to the games
    const val SUBSET = 1 shl 12       // RetroAchievements subsets: the same game with an extra achievement set

    /** "Prototypes, betas & demos": what most people never want in a game list. */
    const val PRERELEASE = BETA or PROTO or DEMO or DEBUG
}

object RomName {
    private val EXTENSION = Regex("""\.([A-Za-z0-9]{1,4})$""")
    private val GROUP = Regex("""\(([^()]*)\)|\[([^\[\]]*)]""")
    private val LANGUAGE = Regex("""^[A-Z][a-z](-[A-Za-z]{2,4})?$""")
    private val DISC = Regex("""^(?:Disc|Disk|CD)\s*([0-9]+|[A-Z])(?:\s+of\s+\d+)?$""", RegexOption.IGNORE_CASE)
    private val REVISION = Regex("""^(?:Rev\s*[0-9A-Z.]+|v\s?\d+(?:\.\d+)*[a-z]?|Version\s+\d+(?:\.\d+)*)$""", RegexOption.IGNORE_CASE)
    private val TRAILING_ARTICLE = Regex("""^(.+?), (The|A|An|Die|Der|Das|Le|La|Les|L'|El|Los|Las|Il|Lo|I|Gli)( - .*|: .*)?$""")

    /** Region names No-Intro and Redump use, in the order they are preferred when sorting by region. */
    val REGION_ORDER = listOf(
        "USA", "World", "Europe", "Japan", "UK", "Canada", "Australia", "Germany", "France", "Spain", "Italy",
        "Netherlands", "Sweden", "Scandinavia", "Denmark", "Norway", "Finland", "Portugal", "Brazil", "Russia",
        "Poland", "Greece", "Belgium", "Switzerland", "Austria", "Ireland", "New Zealand", "Mexico", "Argentina",
        "Latin America", "Korea", "China", "Taiwan", "Hong Kong", "Asia", "India", "South Africa", "Israel",
        "Turkey", "United Kingdom", "Unknown",
    )
    private val REGIONS: Map<String, String> = REGION_ORDER.associateBy { it.lowercase() }

    /** Languages a region implies when a name has no language group (how 1G1R tools read No-Intro names). */
    private val REGION_LANGUAGE = mapOf(
        "USA" to "En", "World" to "En", "Europe" to "En", "UK" to "En", "United Kingdom" to "En", "Canada" to "En",
        "Australia" to "En", "New Zealand" to "En", "Ireland" to "En", "Japan" to "Ja", "Germany" to "De",
        "Austria" to "De", "France" to "Fr", "Spain" to "Es", "Mexico" to "Es", "Argentina" to "Es",
        "Latin America" to "Es", "Italy" to "It", "Netherlands" to "Nl", "Sweden" to "Sv", "Denmark" to "Da",
        "Norway" to "No", "Finland" to "Fi", "Portugal" to "Pt", "Brazil" to "Pt", "Russia" to "Ru", "Poland" to "Pl",
        "Greece" to "El", "Korea" to "Ko", "China" to "Zh", "Taiwan" to "Zh", "Hong Kong" to "Zh", "Turkey" to "Tr",
    )

    private val DEMO_WORDS = setOf("demo", "sample", "kiosk", "taikenban", "trial", "promo", "trial edition", "kiosk demo")
    private val NOT_A_GAME_TAGS = setOf("program", "test program", "save data", "dvd-video", "test cartridge", "diagnostic")
    private val HACK_TAGS = setOf("t", "undub", "60fps", "widescreen", "fan translation")
    private val RERELEASE_WORDS = listOf(
        "virtual console", "evercade", "switch online", "classic mini", "collection", "gamecube", "wii u",
        "nintendo power", "np", "game boy advance", "e-reader", "retro-bit", "limited run", "steam",
        "genesis mini", "mega drive mini", "arcade", "nso", "capcom town", "lodgenet", "switch", "psn", "digital",
        "rerelease", "atari flashback", "qubyte classics", "wiiware", "playstation store",
    )
    private val NOT_A_GAME_EXTENSIONS = setOf("exe", "msi", "mcr", "mcd", "txt", "nfo", "dat", "pdf", "jpg", "png")

    fun parse(fileName: String): RomInfo {
        val name = fileName.substringAfterLast('/').trim()
        val ext = EXTENSION.find(name)?.groupValues?.get(1)?.lowercase().orEmpty()
        val base = if (ext.isEmpty()) name else name.dropLast(ext.length + 1).trimEnd()

        val tags = GROUP.findAll(base).map { (it.groups[1] ?: it.groups[2])!!.value.trim() }.toList()
        var title = GROUP.replace(base, " ").replace(Regex("""\s+"""), " ").trim()
            .trimEnd('-', ' ').trim()
        if (title.isEmpty()) title = base

        var regions = emptyList<String>()
        var languages = emptyList<String>()
        var flags = 0
        var disc = 0
        var revision: String? = null

        if (base.startsWith("[BIOS]", ignoreCase = true)) flags = flags or RomFlags.BIOS
        if (ext in NOT_A_GAME_EXTENSIONS) flags = flags or RomFlags.NOT_A_GAME

        for (tag in tags) {
            val parts = tag.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val lower = tag.lowercase()
            when {
                parts.isNotEmpty() && regions.isEmpty() && parts.all { it.lowercase() in REGIONS } ->
                    regions = parts.map { REGIONS.getValue(it.lowercase()) }
                parts.isNotEmpty() && languages.isEmpty() && parts.all { LANGUAGE.matches(it) } ->
                    languages = parts
                DISC.matches(tag) -> disc = discNumber(DISC.find(tag)!!.groupValues[1])
                REVISION.matches(tag) -> if (revision == null) revision = tag
                // SNES coprocessor firmware ("DSP1 (World) (Enhancement Chip)"): emulators load it like a BIOS.
                lower == "bios" || lower == "enhancement chip" -> flags = flags or RomFlags.BIOS
                lower == "b" || lower.startsWith("b ") || lower == "bad dump" -> flags = flags or RomFlags.BAD_DUMP
                lower.startsWith("beta") || lower.endsWith(" beta") -> flags = flags or RomFlags.BETA
                lower.startsWith("proto") || lower.endsWith("prototype") || lower.endsWith(" proto") ->
                    flags = flags or RomFlags.PROTO
                lower in DEMO_WORDS || lower.startsWith("demo") || lower.endsWith(" demo") || lower.endsWith(" kiosk") ->
                    flags = flags or RomFlags.DEMO
                lower.contains("subset") -> flags = flags or RomFlags.SUBSET
                lower in NOT_A_GAME_TAGS -> flags = flags or RomFlags.NOT_A_GAME
                lower in HACK_TAGS -> flags = flags or RomFlags.HACK
                lower.startsWith("debug") -> flags = flags or RomFlags.DEBUG
                lower == "unl" || lower == "aftermarket" || lower == "homebrew" -> flags = flags or RomFlags.UNLICENSED
                lower == "pirate" -> flags = flags or RomFlags.PIRATE
                lower == "hack" || lower.endsWith(" hack") || lower.startsWith("hack ") || lower.startsWith("t+") ||
                    lower.startsWith("t-") || lower.contains("translation") || lower.contains("patched") ->
                    flags = flags or RomFlags.HACK
                lower == "alt" || lower.matches(Regex("""alt \d+""")) ->
                    flags = flags or RomFlags.ALT
                RERELEASE_WORDS.any { lower == it || lower.endsWith(" $it") || lower.startsWith("$it ") } ->
                    flags = flags or RomFlags.RERELEASE
            }
        }

        // Fan translations in RetroAchievements sets: "(Japan) (En) (v1.0) (Hilltop)" after an official release,
        // i.e. a language group that is followed by a version and a group name. Mark those as hacks.
        if (languages.isNotEmpty() && revision != null && revision.startsWith("v", ignoreCase = true)) {
            val revIndex = tags.indexOf(revision)
            if (revIndex >= 0 && revIndex < tags.lastIndex) flags = flags or RomFlags.HACK
        }

        if (languages.isEmpty()) {
            languages = regions.mapNotNull { REGION_LANGUAGE[it] }.distinct()
        }

        if (base.startsWith("[BIOS]", ignoreCase = true)) {
            title = title.removePrefix("[BIOS]").trim()
        }

        return RomInfo(
            baseName = base,
            extension = ext,
            title = title,
            displayTitle = displayTitle(title),
            regions = regions,
            languages = languages,
            flags = flags,
            disc = disc,
            revision = revision,
            tags = tags,
        )
    }

    /** "Legend of Zelda, The - Majora's Mask 3D" -> "The Legend of Zelda - Majora's Mask 3D". */
    fun displayTitle(title: String): String {
        val m = TRAILING_ARTICLE.matchEntire(title) ?: return title
        val (head, article, rest) = m.destructured
        val sep = if (article.endsWith("'")) "" else " "
        return "$article$sep$head$rest"
    }

    fun nameKey(baseName: String): String = baseName.trim().lowercase()

    fun regionRank(regions: List<String>): Int =
        regions.minOfOrNull { REGION_ORDER.indexOf(it).let { i -> if (i < 0) REGION_ORDER.size else i } }
            ?: REGION_ORDER.size + 1

    /** The base name with any (Disc N) group removed: what the discs of one game have in common. */
    fun multiDiscBaseName(baseName: String): String =
        baseName.replace(DISC_GROUP, "").replace(WHITESPACE, " ").trim()

    // Compiled once: the store builds a key for each of the catalog's 60k files (Milou r).
    private val DISC_GROUP = Regex("""\s*\((?:Disc|Disk|CD)\s*(?:[0-9]+|[A-Z])(?:\s+of\s+\d+)?\)""", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("""\s+""")

    private fun discNumber(token: String): Int =
        token.toIntOrNull() ?: (token.uppercase().first() - 'A' + 1)
}
