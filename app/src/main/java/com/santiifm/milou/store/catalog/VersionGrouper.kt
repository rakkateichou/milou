package com.santiifm.milou.store.catalog

import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.store.model.CatalogFile
import com.santiifm.milou.store.model.GameVersions
import com.santiifm.milou.store.model.Version
import java.util.Locale

/**
 * Turns the catalog files of one title on one console into the versions the store offers (pure Kotlin).
 *
 * - **Discs:** the files of a version are the ones whose names are the same without their disc groups
 *   ([RomName.multiDiscBaseName]), so a multi-disc game is one version with every disc, its size summed.
 * - **Twins:** a RetroAchievements set mostly repeats the GAME set's files under the same names (sometimes in another
 *   format, chd for 7z). Such a twin is the GAME version, which is kept and marked as having achievements.
 * - **Hidden:** demos, betas, prototypes, hacks and translations, bad dumps, BIOS, alternates, pirates,
 *   RetroAchievements subsets and non-games go behind "+N other files" ([GameVersions.others]), and so does a
 *   RetroAchievements version without a GAME twin (a patched or re-dumped set) when the title has GAME versions.
 *   A title with no GAME version to offer offers its RetroAchievements versions.
 * - **Default:** USA first ([RomName.REGION_ORDER] through `regionRank`), an original before a re-release, then the
 *   newest revision.
 * - **Labels:** the regions, plus the revision when two versions share the regions, or the rest of the name when that
 *   isn't enough.
 */
object VersionGrouper {
    /** What goes behind "+N other files". Unlicensed and aftermarket games and re-releases stay versions. */
    const val HIDDEN_FLAGS = RomFlags.BETA or RomFlags.PROTO or RomFlags.DEMO or RomFlags.DEBUG or RomFlags.HACK or
        RomFlags.BIOS or RomFlags.BAD_DUMP or RomFlags.NOT_A_GAME or RomFlags.PIRATE or RomFlags.SUBSET or
        RomFlags.ALT

    /** Not games at all (BIOS and firmware, tools, memory cards): never a library-only file either. */
    const val SYSTEM_FLAGS = RomFlags.BIOS or RomFlags.NOT_A_GAME

    /** A title's key: lower case, by Kotlin's rules (SQLite's lower() only folds ASCII). */
    fun titleKey(title: String): String = title.lowercase(Locale.ROOT)

    /** The key of the version a file belongs to: its name without disc groups, in lower case. */
    fun versionKey(name: String): String = RomName.multiDiscBaseName(name).lowercase(Locale.ROOT)

    /** Groups [files], the catalog files of one title on one console. Rom packs (MISCELLANEOUS) are not games. */
    fun group(files: List<CatalogFile>): GameVersions {
        val candidates = files.asSequence()
            .filter { it.contentType != CatalogFile.MISCELLANEOUS }
            .groupBy { it.isRetroAchievements to versionKey(it.name) }
            .map { (key, same) -> Candidate(key.second, same) }
        val gameKeys = candidates.filterNot { it.ra }.mapTo(HashSet()) { it.key }
        val raKeys = candidates.filter { it.ra }.mapTo(HashSet()) { it.key }

        val shown = candidates.filterNot { it.ra && it.key in gameKeys } // twins are their GAME version
        val offersGame = shown.any { !it.ra && it.listable }
        val listed = shown.filter { it.listable && (!it.ra || !offersGame) }.sortedWith(DEFAULT_FIRST)
        val listedSet = listed.toSet()
        val others = shown.filterNot { it in listedSet }.sortedWith(compareBy({ it.regionRank }, { it.key }))

        val labels = labels(listed)
        return GameVersions(
            versions = listed.mapIndexed { i, c -> c.toVersion(labels[i], achievements = c.key in raKeys) },
            others = others.map { c -> c.toVersion(c.name, achievements = c.key in raKeys) },
        )
    }

    /** The files of one source that make one version. */
    private class Candidate(val key: String, files: List<CatalogFile>) {
        val ra = files.first().isRetroAchievements
        /** One file per disc: a source can hold the same file under two casings ("TY the..." and "Ty the..."). */
        val discs: List<CatalogFile> = files.filterNot { it.isPlaylist }
            .groupBy { it.disc }.toSortedMap().values.map { same -> same.minBy { it.id } }
        val playlist: CatalogFile? = files.filter { it.isPlaylist }.minByOrNull { it.id }
        val first: CatalogFile = discs.firstOrNull() ?: playlist!!
        val name: String = RomName.multiDiscBaseName(first.name)
        val flags: Int = files.fold(0) { acc, f -> acc or f.flags }
        /** Something to download that isn't hidden (a playlist alone isn't a game). */
        val listable: Boolean = discs.isNotEmpty() && flags and HIDDEN_FLAGS == 0
        val regionRank: Int = first.regionRank
        val rerelease: Boolean = flags and RomFlags.RERELEASE != 0
        val regions: List<String> = splitBars(first.regions)
        /** The parsed name, for the revision and the tags: only needed to break ties and name look-alikes. */
        val info by lazy {
            RomName.parse(if (first.fileExtension.isEmpty()) first.name else "${first.name}.${first.fileExtension}")
        }

        fun toVersion(label: String, achievements: Boolean) = Version(
            key = name,
            label = label,
            regions = regions,
            languages = splitBars(first.languages),
            revision = info.revision,
            flags = flags,
            source = first.contentType,
            files = discs + listOfNotNull(playlist),
            size = discs.sumOf { it.fileSize },
            hasAchievements = ra || achievements,
        )
    }

    private val DEFAULT_FIRST: Comparator<Candidate> = compareBy<Candidate> { it.regionRank }
        .thenBy { it.rerelease }
        .thenComparator { a, b -> compareRevisions(b.info.revision, a.info.revision) } // newest first
        .thenBy { it.key }

    private fun labels(listed: List<Candidate>): List<String> {
        val base = listed.map { c -> c.regions.joinToString(", ").ifEmpty { extraTags(c).joinToString(", ").ifEmpty { "Other" } } }
        val withRevision = disambiguate(base) { i -> listed[i].info.revision?.let { "${base[i]} ($it)" } }
        return disambiguate(withRevision) { i ->
            val extra = extraTags(listed[i])
            if (extra.isEmpty() || listed[i].regions.isEmpty()) null else "${base[i]} (${extra.joinToString(", ")})"
        }
    }

    /** [labels] where a label is shared, replaced by [better] when it has one. */
    private fun disambiguate(labels: List<String>, better: (Int) -> String?): List<String> {
        val counts = labels.groupingBy { it }.eachCount()
        return labels.mapIndexed { i, label -> if (counts.getValue(label) > 1) better(i) ?: label else label }
    }

    /** The name's groups other than its regions and disc: languages, revision, edition... */
    private fun extraTags(c: Candidate): List<String> {
        var regionSeen = false
        return c.info.tags.filter { tag ->
            val parts = tag.split(',').map { it.trim() }
            val isRegion = !regionSeen && parts.isNotEmpty() && parts.all { it in REGIONS }
            if (isRegion) regionSeen = true
            !isRegion && !DISC.matches(tag)
        }
    }

    private val REGIONS = RomName.REGION_ORDER.toSet()
    private val DISC = Regex("""^(?:Disc|Disk|CD)\s*(?:[0-9]+|[A-Z])(?:\s+of\s+\d+)?$""", RegexOption.IGNORE_CASE)

    /** No revision before any; "Rev 2" after "Rev 1", "v1.10" after "v1.9". */
    internal fun compareRevisions(a: String?, b: String?): Int = when {
        a == b -> 0
        a == null -> -1
        b == null -> 1
        else -> compareNatural(a, b)
    }

    private val CHUNK = Regex("""\d+|\D+""")

    private fun compareNatural(a: String, b: String): Int {
        val x = CHUNK.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val y = CHUNK.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) {
                p.trimStart('0').length.compareTo(q.trimStart('0').length).takeIf { it != 0 }
                    ?: p.trimStart('0').compareTo(q.trimStart('0'))
            } else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size.compareTo(y.size)
    }
}
