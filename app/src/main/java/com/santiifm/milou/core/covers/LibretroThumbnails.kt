package com.santiifm.milou.core.covers

import com.santiifm.milou.core.naming.RomName
import java.net.URLEncoder

/**
 * Box art from libretro-thumbnails: one PNG per No-Intro / Redump name and system, no account or key needed.
 *
 * Files are named after the game's No-Intro name with the characters & * / : ` < > ? \ | " replaced by `_`.
 * The same files are served by
 * thumbnails.libretro.com and by the per-system GitHub repositories (github.com/libretro-thumbnails/<System_Name>).
 */
object LibretroThumbnails {
    private val ILLEGAL = Regex("""[&*/:`<>?\\|"]""")

    /** The name libretro gives the thumbnail of a game called [baseName] (no extension). */
    fun thumbnailName(baseName: String): String = ILLEGAL.replace(baseName, "_")

    /** "Nintendo - Game Boy Advance" -> "Nintendo_-_Game_Boy_Advance", the GitHub repository's name. */
    fun repoName(system: String): String = system.replace(' ', '_')

    fun githubUrl(system: String, thumbnailName: String, kind: String = "Named_Boxarts"): String =
        "https://raw.githubusercontent.com/libretro-thumbnails/${repoName(system)}/master/$kind/${encode(thumbnailName)}.png"

    fun libretroUrl(system: String, thumbnailName: String, kind: String = "Named_Boxarts"): String =
        "https://thumbnails.libretro.com/${encode(system)}/$kind/${encode(thumbnailName)}.png"

    /** GitHub's tree API for a repository folder (lists every thumbnail name of a system in one request). */
    fun treeApiUrl(system: String, sha: String = "master"): String =
        "https://api.github.com/repos/libretro-thumbnails/${repoName(system)}/git/trees/$sha"

    /** Percent-encodes a path segment the way the thumbnail servers expect (spaces as %20, not '+'). */
    fun encode(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    /**
     * Whether a catalog entry should get box art at all. BIOS and firmware dumps have no box: libretro gives all
     * SNES enhancement chips (DSP1, ST010, Super Game Boy CPU...) one shared placeholder box, which looks like a
     * game cover, so they keep the plain console tile instead.
     */
    fun wantsCover(baseName: String): Boolean = !RomName.parse("$baseName.x").isBios

    /**
     * Thumbnail names to try for [baseName], best first, when no index of the system's thumbnails is at hand:
     * the exact name, then the title with its first region only, then the title with common regions.
     */
    fun candidates(baseName: String): List<String> {
        val info = RomName.parse("$baseName.x")
        if (info.isBios) return emptyList()
        val out = LinkedHashSet<String>()
        out += thumbnailName(info.baseName)
        val title = info.title
        if (info.regions.isNotEmpty()) out += thumbnailName("$title (${info.regions.joinToString(", ")})")
        info.regions.firstOrNull()?.let { out += thumbnailName("$title ($it)") }
        for (region in listOf("USA", "World", "Europe", "USA, Europe", "Japan")) out += thumbnailName("$title ($region)")
        return out.toList()
    }

    /**
     * Picks the best of a system's thumbnail [names] (without ".png") for a game called [baseName]:
     * the exact name; else a thumbnail of the same title whose region and flags agree best
     * (so "Game (USA) (Rev 1)" gets "Game (USA)", and a Japanese-only game gets the Japanese box).
     */
    fun bestMatch(baseName: String, names: ThumbnailIndex): String? {
        if (!wantsCover(baseName)) return null
        val exact = thumbnailName(baseName)
        if (names.contains(exact)) return exact
        val info = RomName.parse("$baseName.x")
        val sameTitle = names.byTitle(thumbnailName(info.title).lowercase())
        if (sameTitle.isEmpty()) return null
        return sameTitle.maxByOrNull { candidate -> score(info.regions, info.disc, RomName.parse("$candidate.x")) }
    }

    private fun score(regions: List<String>, disc: Int, c: com.santiifm.milou.core.naming.RomInfo): Int {
        var s = 0
        val shared = c.regions.intersect(regions.toSet()).size
        s += shared * 10
        if (c.regions == regions) s += 5
        if (shared == 0 && "World" in c.regions) s += 6
        if (shared == 0 && regions.isEmpty() && c.regions.firstOrNull() == "USA") s += 3
        if (c.disc == disc) s += 4 else if (c.disc == 1 || c.disc == 0) s += 1
        if (c.flags == 0) s += 2
        s -= c.tags.size
        return s
    }
}

/** A system's thumbnail names, indexed by their title for quick fuzzy lookups. */
class ThumbnailIndex(names: Collection<String>) {
    private val all: Set<String> = names.toHashSet()
    private val titles: Map<String, List<String>> = names.groupBy {
        LibretroThumbnails.thumbnailName(RomName.parse("$it.x").title).lowercase()
    }

    val size get() = all.size
    fun contains(name: String) = name in all
    fun byTitle(titleLower: String): List<String> = titles[titleLower].orEmpty()

    companion object {
        /** Thumbnail names from a GitHub tree API response for a Named_Boxarts folder (only the "path" fields). */
        fun parseTreeJsonPaths(json: String): List<String> =
            Regex(""""path"\s*:\s*"((?:[^"\\]|\\.)*)"""").findAll(json)
                .map { unescapeJson(it.groupValues[1]) }
                .filter { it.endsWith(".png", ignoreCase = true) }
                .map { it.dropLast(4) }
                .toList()

        private fun unescapeJson(s: String): String {
            if (!s.contains('\\')) return s
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (val n = s[i + 1]) {
                        'u' -> { sb.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 6; continue }
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                        else -> sb.append(n)
                    }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }
    }
}
