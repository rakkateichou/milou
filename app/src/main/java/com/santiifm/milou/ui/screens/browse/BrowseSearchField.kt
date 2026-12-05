package com.santiifm.milou.ui.screens.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import com.santiifm.milou.R
import com.santiifm.milou.ui.input.focusRing
import com.santiifm.milou.ui.input.gamepadTextField

/**
 * Browse's search field. The controller's D-pad moves out of it and B calls [onLeave], as do the keyboard's
 * Search key and Enter, and Back (the gesture, a keyboard's Esc) once the on-screen keyboard is closed, unless
 * [leaveOnBack] is false.
 */
@Composable
internal fun BrowseSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onLeave: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    leaveOnBack: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    BackHandler(enabled = focused && leaveOnBack, onBack = onLeave)
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text("Search  (Y)") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.focusRing(CircleShape)) {
                    Icon(painterResource(R.drawable.ic_clear_filter), contentDescription = "Clear search")
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onLeave() }),
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged {
                focused = it.isFocused
                onFocusChange(it.isFocused)
            }
            .gamepadTextField(onLeave)
            .testTag("browse_search"),
    )
}

/** The controller's keys on Browse, under the results (and on the second screen's companion). */
internal const val BROWSE_HINT = "A open · X filters · Y search · L1/R1 console · Select sort"

/** The same while the search field has the focus. */
internal const val SEARCH_HINT = "A keyboard · B results · D-pad moves out"

/** Where B (or Search) out of the search field puts the focus. */
internal enum class SearchExit { LAST_CARD, FIRST_RESULT, FIRST_WHEN_LOADED, CHIPS }

/**
 * [specChanged]: the filters differ from when the field took the focus. [loading]: the results shown aren't for
 * the current filters yet (typing is debounced). [lastCardComposed]: the card focused last is still on screen.
 */
internal fun searchExit(specChanged: Boolean, loading: Boolean, hasRows: Boolean, lastCardComposed: Boolean): SearchExit =
    when {
        !specChanged && lastCardComposed -> SearchExit.LAST_CARD // Y by accident: back to where you were
        loading -> SearchExit.FIRST_WHEN_LOADED
        hasRows -> SearchExit.FIRST_RESULT
        else -> SearchExit.CHIPS
    }
