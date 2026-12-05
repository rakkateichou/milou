package com.santiifm.milou.store.catalog

/**
 * Milou r: whether a file name matches a full-text query of word prefixes ([com.santiifm.milou.core.browse.BrowseQuery.ftsMatch],
 * "zel* oca*") as the catalog's FTS4 index would match it (pure Kotlin). The index uses SQLite's "simple" tokenizer:
 * a word is a run of ASCII letters and digits and of anything that isn't ASCII, and only ASCII is put in lower case.
 * Every term of the query has to start a word of the name.
 */
object FtsPrefixes {
    fun matches(match: String, name: String): Boolean {
        val words = words(name)
        return match.split(' ').filter { it.isNotEmpty() }.all { term ->
            val prefix = term.removeSuffix("*")
            words.any { it.startsWith(prefix) }
        }
    }

    fun words(text: String): List<String> {
        val words = ArrayList<String>()
        val word = StringBuilder()
        for (c in text) {
            when {
                c in 'A'..'Z' -> word.append(c + ('a' - 'A'))
                c in 'a'..'z' || c in '0'..'9' || c.code >= 0x80 -> word.append(c)
                word.isNotEmpty() -> {
                    words += word.toString()
                    word.clear()
                }
            }
        }
        if (word.isNotEmpty()) words += word.toString()
        return words
    }
}
