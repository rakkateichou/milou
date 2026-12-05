package com.santiifm.milou.store.catalog

import java.util.Locale

/**
 * How well a game's name answers a search (pure Kotlin). Lower is better: the name starts with the query, then every
 * word of the query starts a word of the name ("zel oca" for "The Legend of Zelda: Ocarina of Time"), then the name
 * contains the query, then anything else the search matched (a region or edition in a file name, a hidden file).
 * Both the display title and the No-Intro title count ("zelda" starts "Legend of Zelda, The" as a word, "legend"
 * starts it outright).
 */
object SearchRank {
    const val PREFIX = 0
    const val WORD = 1
    const val CONTAINS = 2
    const val OTHER = 3

    fun rank(query: String, displayTitle: String, title: String): Int {
        val q = normalize(query)
        if (q.isEmpty()) return OTHER
        val names = listOf(normalize(displayTitle), normalize(title))
        if (names.any { it.startsWith(q) }) return PREFIX
        val tokens = q.split(' ')
        if (names.any { name -> val words = name.split(' '); tokens.all { t -> words.any { it.startsWith(t) } } }) return WORD
        if (names.any { it.contains(q) }) return CONTAINS
        return OTHER
    }

    /** Lower case, with every run of anything but letters and digits as one space. */
    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT).replace(NON_WORD, " ").trim()

    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
}
