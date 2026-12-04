package com.santiifm.milou.core.browse

/**
 * Saves a [FilterSpec] as plain `key=value` lines, so the browse screen opens the way it was left.
 * Hand-written rather than reflective (Gson) so that release builds, whose field names R8 renames, can still read
 * what an earlier build saved. Unknown keys and bad values are ignored and fall back to the defaults.
 */
object FilterSpecCodec {
    private const val SEP = "\u001f"

    fun encode(spec: FilterSpec): String = buildList {
        add("query=" + spec.query.replace("\n", " "))
        add("consoles=" + spec.consoleIds.sorted().joinToString(SEP))
        add("regions=" + spec.regions.sorted().joinToString(SEP))
        add("languages=" + spec.languages.sorted().joinToString(SEP))
        add("hidden=" + spec.hiddenFlags)
        add("sources=" + spec.sources.map { it.name }.sorted().joinToString(SEP))
        add("minSize=" + (spec.minSize?.toString() ?: ""))
        add("maxSize=" + (spec.maxSize?.toString() ?: ""))
        add("library=" + spec.library.name)
        add("sort=" + spec.sort.name)
        add("ascending=" + spec.ascending)
    }.joinToString("\n")

    fun decode(text: String?): FilterSpec {
        if (text.isNullOrBlank()) return FilterSpec()
        val map = text.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
        }.toMap()
        fun set(key: String) = map[key]?.split(SEP)?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
        val d = FilterSpec()
        return FilterSpec(
            query = map["query"] ?: d.query,
            consoleIds = set("consoles"),
            regions = set("regions"),
            languages = set("languages"),
            hiddenFlags = map["hidden"]?.toIntOrNull() ?: d.hiddenFlags,
            sources = set("sources").mapNotNull { n -> SourceKind.entries.firstOrNull { it.name == n } }.toSet(),
            minSize = map["minSize"]?.toLongOrNull(),
            maxSize = map["maxSize"]?.toLongOrNull(),
            library = LibraryState.entries.firstOrNull { it.name == map["library"] } ?: d.library,
            sort = SortField.entries.firstOrNull { it.name == map["sort"] } ?: d.sort,
            ascending = map["ascending"]?.toBooleanStrictOrNull() ?: d.ascending,
        )
    }
}
