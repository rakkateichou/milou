package com.santiifm.milou.ui.screens.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import com.santiifm.milou.core.browse.FilterSpec
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.ui.companion.CompanionReporter

/**
 * Milou r: where the D-pad focus goes on Browse when it leaves the search field, when new results come in and when
 * touch mode ends, and what the second screen's companion hears of it. One per Browse screen (unlike [BrowseFocus],
 * which outlives the trip to a game's page). Kept out of BrowseScreen so it is tested without the view model.
 *
 * [shownRowsSpec]: the filters of the results showing when the screen is composed.
 */
@Stable
internal class BrowseFocusState(
    private val companion: CompanionReporter,
    private var shownRowsSpec: FilterSpec?,
) {
    /** The result cards composed now, and the one focused last. */
    val cards = CardFocusMemory()

    /** The search field has the focus. */
    var searchFocused by mutableStateOf(false)
        private set

    /** Changes when the first result is to take the focus again (see rememberCardFocus). */
    var firstFocusGen by mutableIntStateOf(0)
        private set

    /** The first of the results on their way takes the focus once they're in: after L1/R1/Select, or B while typing. */
    private var focusFirstPending = false

    /** The filters when the search field took the focus: unchanged, B goes back to the game focused before. */
    private var specAtSearch: FilterSpec? = null

    /** A card's focus changed; [touchMode]: the screen is in touch mode now. The companion hears of the gains. */
    fun onCardFocus(row: BrowseRow, focused: Boolean, touchMode: Boolean) {
        if (cards.onFocusChanged(row.file.id, focused, touchMode)) companion.gameFocused(row)
    }

    /** The search field's focus changed; [spec]: the filters now. */
    fun onSearchFocus(focused: Boolean, spec: FilterSpec) {
        if (focused && !searchFocused) {
            specAtSearch = spec
            focusLeavingCards()
        }
        searchFocused = focused
    }

    /**
     * The user is taking the focus somewhere (Y to the search field, X to the filter panel). No card may pull it
     * back from there: not a first card showing up while typing, not the first of results still on their way
     * after L1/R1/Select or B, not the game come back to from its page (it is still waiting when that page was left
     * in touch mode). B out of the search field goes to that game instead.
     */
    fun focusLeavingCards() {
        cards.clearRestore()
        focusFirstPending = false
        BrowseFocus.cancel()?.let(cards::cameBackFrom)
    }

    /**
     * L1/R1/Select set the filters to [spec]: the new first game takes the focus once it's in, unless the filters are
     * open. When [spec] is what's showing (R1 with "All" the only console left, or R1 and L1 in a row) no results
     * are coming, and nothing may wait for them: the next search's would take the focus out of the field.
     */
    fun resultsChangedByButton(filtersOpen: Boolean, spec: FilterSpec) {
        cards.clearRestore()
        when {
            spec == shownRowsSpec -> focusFirstPending = false
            !filtersOpen -> focusFirstPending = true
        }
    }

    /**
     * B, Search/Enter or Back out of the search field, [state] being the screen's state now. Without a new search
     * that's the game focused before (Y pressed by accident), otherwise the first result, once it has loaded.
     */
    fun leaveSearch(
        state: BrowseUiState,
        focusManager: FocusManager,
        keyboard: SoftwareKeyboardController?,
        inputModes: InputModeManager,
        scrollToTop: () -> Unit,
    ): SearchExit {
        keyboard?.hide()
        if (inputModes.inputMode != InputMode.Keyboard) inputModes.requestInputMode(InputMode.Keyboard)
        val last = cards.lastFocusedId
        val exit = searchExit(
            specChanged = state.spec != specAtSearch,
            loading = state.spec != state.rowsSpec,
            hasRows = state.rows.isNotEmpty(),
            lastCardComposed = last != null && cards.isAttached(last),
        )
        when (exit) {
            SearchExit.LAST_CARD -> if (last != null) cards.focus(last)
            SearchExit.FIRST_RESULT -> {
                scrollToTop()
                BrowseFocus.focusFirst()
                firstFocusGen++
            }
            SearchExit.FIRST_WHEN_LOADED -> {
                focusFirstPending = true // resultsShown finishes it
                BrowseFocus.focusFirst()
            }
            SearchExit.CHIPS -> focusManager.moveFocus(FocusDirection.Down)
        }
        return exit
    }

    /**
     * [state] shows new rows. New results (a new console, sort, filter or search) start from the top and replace the
     * game the companion shows; a reload with the same filters (a library rescan) keeps the place.
     */
    suspend fun resultsShown(state: BrowseUiState, focusManager: FocusManager, scrollToTop: suspend () -> Unit) {
        val previous = shownRowsSpec
        val rowsSpec = state.rowsSpec
        shownRowsSpec = rowsSpec
        if (rowsSpec == null || previous == null || previous == rowsSpec) return
        cards.resultsReplaced()
        companion.resultsReplaced(state.rows.mapTo(HashSet()) { it.file.id })
        scrollToTop()
        if (!focusFirstPending) return
        focusFirstPending = false
        if (state.rows.isNotEmpty()) {
            BrowseFocus.focusFirst()
            firstFocusGen++
        } else {
            // Nothing to focus. No later first card may take the focus from wherever it goes now, and B out of the
            // search field (it still has the focus while the results load) still leaves it.
            BrowseFocus.focusTakenElsewhere()
            if (searchFocused) focusManager.moveFocus(FocusDirection.Down)
        }
    }

    /** Keyboard mode again (a D-pad press after a touch): the card that lost the focus to touch mode gets it back. */
    fun keyboardMode() {
        cards.takeRestore()?.let { cards.focus(it) }
    }

    /**
     * What this follows on its own: the results shown, keyboard mode coming back, and where the focus is (for the
     * companion's legend). Call it before the screen's layout, so that the filter panel's first-chip effect runs
     * after the card restore and still wins when X opened the panel.
     */
    @Composable
    fun Effects(state: BrowseUiState, filtersOpen: Boolean, scrollToTop: suspend () -> Unit) {
        val focusManager = LocalFocusManager.current
        LaunchedEffect(state.rowsSpec) { resultsShown(state, focusManager, scrollToTop) }
        LaunchedEffect(searchFocused, filtersOpen) { companion.browseContext(searchFocused, filtersOpen) }
        val inputMode = LocalInputModeManager.current.inputMode
        LaunchedEffect(inputMode) { if (inputMode == InputMode.Keyboard) keyboardMode() }
    }
}
