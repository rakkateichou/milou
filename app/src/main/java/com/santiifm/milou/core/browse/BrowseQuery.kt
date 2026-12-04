package com.santiifm.milou.core.browse

import com.santiifm.milou.core.naming.RomFlags

enum class SortField {
    NAME, SIZE,
    /** Catalog row order. Not offered any more (the catalog has no dates, so it was reverse catalog order); kept so saved filters still load. */
    ADDED,
    REGION;

    companion object {
        /** The sorts the menu and the Select button offer, in Select's order. */
        val offered = listOf(NAME, SIZE, REGION)

        /** Select on the controller: the next offered sort after [current]. */
        fun next(current: SortField): SortField = offered[(offered.indexOf(current) + 1) % offered.size]

        /** Names A to Z and best region first; sizes start with the largest. */
        fun defaultAscending(field: SortField) = field == NAME || field == REGION
    }
}

enum class LibraryState { ANY, IN_LIBRARY, NOT_IN_LIBRARY }

/** The kind of source a file came from, as consoles.json labels its sources. */
enum class SourceKind { GAME, RETROACHIEVEMENTS, MISCELLANEOUS }

/**
 * Everything the browse screen filters and sorts by. Saved as is between launches.
 * Empty sets mean "no restriction".
 */
data class FilterSpec(
    val query: String = "",
    val consoleIds: Set<String> = emptySet(),
    /** Region names as [com.santiifm.milou.core.naming.RomName] reports them ("USA", "Europe"...). */
    val regions: Set<String> = emptySet(),
    /** Language codes ("En", "Ja"...). */
    val languages: Set<String> = emptySet(),
    /** [RomFlags] bits to hide. */
    val hiddenFlags: Int = DEFAULT_HIDDEN_FLAGS,
    val sources: Set<SourceKind> = emptySet(),
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val library: LibraryState = LibraryState.ANY,
    val sort: SortField = SortField.NAME,
    val ascending: Boolean = true,
) {
    /** How many filters differ from a fresh start (for the filter button's badge); the query and sort don't count. */
    val activeCount: Int
        get() = listOf(
            consoleIds.isNotEmpty(), regions.isNotEmpty(), languages.isNotEmpty(),
            hiddenFlags != DEFAULT_HIDDEN_FLAGS, sources.isNotEmpty(), minSize != null || maxSize != null,
            library != LibraryState.ANY,
        ).count { it }

    companion object {
        /** Bad dumps and non-game files (installers, memory cards) are hidden unless asked for. */
        const val DEFAULT_HIDDEN_FLAGS = RomFlags.BAD_DUMP or RomFlags.NOT_A_GAME
    }
}

/** A finished SQL statement and its arguments, in order. */
data class SqlQuery(val sql: String, val args: List<Any>)

/**
 * Builds the SQL for the browse list from a [FilterSpec]. The schema it expects (Room entities in the app):
 * `downloadable_files` with title, nameKey, regions ("|USA|Europe|"), languages ("|En|Fr|"), flags, regionRank,
 * contentType; the FTS4 table `downloadable_files_fts` over name; `library_entries(consoleId, nameKey)`.
 */
object BrowseQuery {
    const val IN_LIBRARY_SQL =
        "EXISTS (SELECT 1 FROM library_entries le WHERE le.consoleId = df.consoleId AND le.nameKey = df.nameKey)"

    /** FTS4 MATCH text for a free-text query: every word must start a word of the name ("zel oca" finds Zelda: Ocarina). */
    fun ftsMatch(query: String): String? {
        val tokens = Regex("""[\p{L}\p{N}]+""").findAll(query.lowercase()).map { it.value }.toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }

    fun where(spec: FilterSpec, args: MutableList<Any>): String {
        val clauses = mutableListOf<String>()
        ftsMatch(spec.query)?.let {
            clauses += "df.id IN (SELECT docid FROM downloadable_files_fts WHERE downloadable_files_fts MATCH ?)"
            args += it
        }
        if (spec.consoleIds.isNotEmpty()) {
            clauses += "df.consoleId IN (${spec.consoleIds.joinToString(",") { "?" }})"
            args.addAll(spec.consoleIds.sorted())
        }
        if (spec.regions.isNotEmpty()) {
            // A "World" release plays everywhere, so it counts for any region picked.
            val wanted = (spec.regions + "World").sorted()
            clauses += "(" + wanted.joinToString(" OR ") { "df.regions LIKE ?" } + ")"
            args.addAll(wanted.map { "%|$it|%" })
        }
        if (spec.languages.isNotEmpty()) {
            val wanted = spec.languages.sorted()
            clauses += "(" + wanted.joinToString(" OR ") { "df.languages LIKE ?" } + ")"
            args.addAll(wanted.map { "%|$it|%" })
        }
        if (spec.hiddenFlags != 0) {
            clauses += "(df.flags & ?) = 0"
            args += spec.hiddenFlags
        }
        if (spec.sources.isNotEmpty()) {
            val kinds = spec.sources.map { it.name }.sorted()
            clauses += "df.contentType IN (${kinds.joinToString(",") { "?" }})"
            args.addAll(kinds)
        }
        spec.minSize?.let { clauses += "df.fileSize >= ?"; args += it }
        spec.maxSize?.let { clauses += "df.fileSize <= ?"; args += it }
        when (spec.library) {
            LibraryState.IN_LIBRARY -> clauses += IN_LIBRARY_SQL
            LibraryState.NOT_IN_LIBRARY -> clauses += "NOT $IN_LIBRARY_SQL"
            LibraryState.ANY -> {}
        }
        return if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
    }

    fun orderBy(spec: FilterSpec): String {
        val dir = if (spec.ascending) "ASC" else "DESC"
        return when (spec.sort) {
            SortField.NAME -> "ORDER BY df.title COLLATE NOCASE $dir, df.regionRank ASC, df.fileName COLLATE NOCASE ASC"
            SortField.SIZE -> "ORDER BY df.fileSize $dir, df.title COLLATE NOCASE ASC"
            SortField.ADDED -> "ORDER BY df.id $dir"
            SortField.REGION -> "ORDER BY df.regionRank $dir, df.title COLLATE NOCASE ASC, df.fileName COLLATE NOCASE ASC"
        }
    }

    /** One page of results: every column of downloadable_files plus `inLibrary` (0/1). */
    fun page(spec: FilterSpec, limit: Int, offset: Int): SqlQuery {
        val args = mutableListOf<Any>()
        val where = where(spec, args)
        val sql = "SELECT df.*, ($IN_LIBRARY_SQL) AS inLibrary FROM downloadable_files df $where ${orderBy(spec)} LIMIT ? OFFSET ?"
        args += limit
        args += offset
        return SqlQuery(sql.replace(Regex("""\s+"""), " ").trim(), args)
    }

    fun count(spec: FilterSpec): SqlQuery {
        val args = mutableListOf<Any>()
        val where = where(spec, args)
        return SqlQuery("SELECT COUNT(*) FROM downloadable_files df $where".replace(Regex("""\s+"""), " ").trim(), args)
    }

    /** Per-console counts under every filter except the console one (for the console chips). */
    fun consoleCounts(spec: FilterSpec): SqlQuery {
        val args = mutableListOf<Any>()
        val where = where(spec.copy(consoleIds = emptySet()), args)
        return SqlQuery(
            "SELECT df.consoleId AS consoleId, COUNT(*) AS count FROM downloadable_files df $where GROUP BY df.consoleId"
                .replace(Regex("""\s+"""), " ").trim(),
            args,
        )
    }
}
