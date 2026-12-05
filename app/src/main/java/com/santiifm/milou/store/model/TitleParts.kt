package com.santiifm.milou.store.model

/**
 * A game's name as the store shows it: the title, and the subtitle after its first " - ", where any further " - "
 * reads as ": " ("The Legend of Zelda - Majora's Mask 3D" is "The Legend of Zelda" over "Majora's Mask 3D").
 */
data class TitleParts(val title: String, val subtitle: String?) {
    /** One line: "The Legend of Zelda: Majora's Mask 3D". */
    val full: String get() = if (subtitle == null) title else "$title: $subtitle"

    companion object {
        private const val SEPARATOR = " - "

        /** From a display title ([com.santiifm.milou.core.naming.RomName.displayTitle], the article in front). */
        fun of(displayTitle: String): TitleParts {
            val text = displayTitle.trim()
            val i = text.indexOf(SEPARATOR)
            if (i <= 0) return TitleParts(text, null)
            val subtitle = text.substring(i + SEPARATOR.length).replace(SEPARATOR, ": ").trim()
            return if (subtitle.isEmpty()) TitleParts(text.substring(0, i), null)
            else TitleParts(text.substring(0, i).trim(), subtitle)
        }
    }
}
