package com.santiifm.milou.ui.companion

import androidx.compose.runtime.staticCompositionLocalOf
import com.santiifm.milou.data.local.dao.BrowseRow

/** Milou r: what the screens on top tell the second-screen companion. */
interface CompanionReporter {
    /** A result card or row gained the D-pad focus. */
    fun gameFocused(row: BrowseRow)

    /** New results (search, filters, console, sort): the game shown stays only if it's among [ids]. */
    fun resultsReplaced(ids: Set<Long>)

    /** Where the focus is on Browse, for the companion's key legend. */
    fun browseContext(searchFocused: Boolean, filtersOpen: Boolean)

    /** No companion: previews, tests and phones. */
    object None : CompanionReporter {
        override fun gameFocused(row: BrowseRow) = Unit
        override fun resultsReplaced(ids: Set<Long>) = Unit
        override fun browseContext(searchFocused: Boolean, filtersOpen: Boolean) = Unit
    }
}

/** The activity provides its companion; without one, reports go nowhere. */
val LocalCompanion = staticCompositionLocalOf<CompanionReporter> { CompanionReporter.None }
