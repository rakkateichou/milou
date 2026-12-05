package com.santiifm.milou.ui.screens.browse

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.santiifm.milou.core.browse.FilterSpec
import com.santiifm.milou.core.browse.SortField
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.ui.companion.CompanionReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Browse's focus wiring ([BrowseFocusState]) with the real search field and focusable result cards, without the view
 * model: B out of the field, new results coming in, the game come back to while in touch mode, and what the
 * companion hears. The window starts in touch mode, as the Thor's does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BrowseFocusStateTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    private val touchMode = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().setInTouchMode(true) // before the window is added
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(touchMode).around(rule)

    private class Reports : CompanionReporter {
        val focused = mutableListOf<Long>()
        val replaced = mutableListOf<Set<Long>>()
        var context = false to false
        override fun gameFocused(row: BrowseRow) { focused += row.file.id }
        override fun resultsReplaced(ids: Set<Long>) { replaced += ids }
        override fun browseContext(searchFocused: Boolean, filtersOpen: Boolean) { context = searchFocused to filtersOpen }
    }

    private val companion = Reports()
    private val all = FilterSpec()
    private var state by mutableStateOf(BrowseUiState(spec = all, rows = rows(1, 2, 3), rowsSpec = all, loading = false))
    private val fieldFocus = FocusRequester()
    private val chipFocus = FocusRequester()
    private var scrolls = 0
    private lateinit var focus: BrowseFocusState
    private lateinit var inputModes: InputModeManager

    private val field get() = rule.onNodeWithTag("browse_search")
    private val chip get() = rule.onNodeWithTag("chip")
    private fun card(id: Long) = rule.onNodeWithTag("card$id")

    private fun row(id: Long) = BrowseRow(
        DownloadableFileEntity(id = id, name = "Game $id", fileName = "game$id.zip", consoleId = "gba", downloadUrl = ""),
        inLibrary = false,
    )

    private fun rows(vararg ids: Long) = ids.map(::row)

    @Before
    fun noTarget() {
        BrowseFocus.cancel()
    }

    /**
     * The search field, a console chip and the result cards, wired as BrowseScreen wires them, with the rail on the
     * left: as in the app, the rail's top item is above the search field, so focus the window hands out lands there.
     */
    private fun show() {
        rule.setContent {
            inputModes = LocalInputModeManager.current
            val focusManager = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            val f = remember { BrowseFocusState(companion, state.rowsSpec) }
            focus = f
            f.Effects(state, filtersOpen = false) { scrolls++ }
            Row {
                Button(onClick = {}, modifier = Modifier.testTag("rail")) { Text("Browse") }
                Results(f, focusManager, keyboard)
            }
        }
    }

    @Composable
    private fun Results(f: BrowseFocusState, focusManager: FocusManager, keyboard: SoftwareKeyboardController?) {
        Column {
            Spacer(Modifier.height(8.dp))
            BrowseSearchField(
                query = state.spec.query,
                onQueryChange = { state = state.copy(spec = state.spec.copy(query = it)) },
                onLeave = { f.leaveSearch(state, focusManager, keyboard, inputModes) { scrolls++ } },
                onFocusChange = { f.onSearchFocus(it, state.spec) },
                focusRequester = fieldFocus,
            )
            Button(onClick = {}, modifier = Modifier.focusRequester(chipFocus).testTag("chip")) { Text("All") }
            state.rows.forEach { row -> key(row.file.id) { Card(f, row, isFirst = row === state.rows.first()) } }
        }
    }

    @Composable
    private fun Card(f: BrowseFocusState, row: BrowseRow, isFirst: Boolean) {
        val modes = LocalInputModeManager.current
        val requester = rememberCardFocus(row.file.id, isFirst, f.firstFocusGen, f.cards)
        Button(
            onClick = {},
            modifier = Modifier
                .focusRequester(requester)
                .onFocusChanged { f.onCardFocus(row, it.isFocused, touchMode = modes.inputMode == InputMode.Touch) }
                .testTag("card${row.file.id}"),
        ) { Text(row.file.name) }
    }

    private fun focusCard(id: Long) {
        rule.runOnIdle { inputModes.requestInputMode(InputMode.Keyboard) }
        rule.runOnIdle { focus.cards.focus(id) }
        card(id).assertIsFocused()
    }

    /** Y, as BrowseScreen takes it, and the switch to keyboard mode that comes with every shortcut. */
    private fun pressY() {
        rule.runOnIdle {
            focus.focusLeavingCards()
            fieldFocus.requestFocus()
            inputModes.requestInputMode(InputMode.Keyboard)
        }
        rule.waitForIdle()
    }

    /** X, as BrowseScreen takes it: the filter panel opens and its first chip (here the chip) takes the focus. */
    private fun pressX() {
        rule.runOnIdle { focus.focusLeavingCards() }
        rule.runOnIdle { chipFocus.requestFocus() }
        chip.assertIsFocused()
    }

    /** The Odin's B, in the field. */
    private fun pressB() {
        val b = AndroidKeyEvent(
            0, 0, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_BUTTON_B, 0, 0, 29, 0, AndroidKeyEvent.FLAG_FALLBACK,
            InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_GAMEPAD,
        )
        field.performKeyPress(KeyEvent(b))
        rule.waitForIdle()
    }

    /** The view model's new rows for the filters as they are now. */
    private fun resultsIn(vararg ids: Long) {
        state = state.copy(rows = rows(*ids), rowsSpec = state.spec)
        rule.waitForIdle()
    }

    @Test
    fun `B without a new search goes back to the game focused before`() {
        show()
        focusCard(2)
        pressY()
        field.assertIsFocused()
        assertEquals("the companion's legend", true to false, companion.context)
        pressB()
        card(2).assertIsFocused()
        assertEquals(0, scrolls)
        assertEquals(listOf(2L, 2L), companion.focused)
    }

    @Test
    fun `B while the new results load goes to the first of them once they're in`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("mario")
        pressB()
        field.assertIsFocused()

        resultsIn(7, 8)
        card(7).assertIsFocused()
        assertEquals(listOf(setOf(7L, 8L)), companion.replaced)
        assertEquals(1, scrolls)
    }

    @Test
    fun `B while the new results load goes to the first of them even when that game was showing already`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("gam") // the list already starts with Game 1
        pressB()

        resultsIn(1, 8)
        card(1).assertIsFocused()
    }

    @Test
    fun `Select puts the first game of the new order under the focus, though it was showing already`() {
        show()
        focusCard(2)
        val bySize = all.copy(sort = SortField.SIZE, ascending = false)
        rule.runOnIdle {
            state = state.copy(spec = bySize)
            focus.resultsChangedByButton(filtersOpen = false, state.spec)
        }
        resultsIn(3, 2, 1)
        card(3).assertIsFocused()
        assertEquals(listOf(setOf(3L, 2L, 1L)), companion.replaced)
    }

    @Test
    fun `B with the new results in goes to the first of them, which never took the field's focus meanwhile`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("mario")
        resultsIn(7, 8)
        field.assertIsFocused()

        pressB()
        card(7).assertIsFocused()
        assertEquals("the new results, then the first of them", 2, scrolls)
    }

    @Test
    fun `a search typed and cleared again goes to the first result, the card before went with the old results`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("mario")
        resultsIn(7, 8)
        rule.runOnIdle { state = state.copy(spec = all) } // erased again
        resultsIn(1, 2, 3)

        pressB()
        card(1).assertIsFocused()
    }

    @Test
    fun `B with nothing found goes to the chips, and the next results don't take the focus from there`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("zzz")
        pressB()
        resultsIn() // nothing

        rule.onNodeWithTag("chip").assertIsFocused()
        assertEquals("no first card is waiting for the focus", BrowseFocus.NONE, BrowseFocus.target)
        state = state.copy(spec = all, rows = rows(9), rowsSpec = all) // A on a chip brings results back
        rule.waitForIdle()
        rule.onNodeWithTag("chip").assertIsFocused()
    }

    @Test
    fun `X after B while the results load, the filter panel keeps the focus when they come in`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("mario")
        pressB()
        pressX()

        resultsIn(7, 8)
        chip.assertIsFocused()
    }

    @Test
    fun `Y again after B while the results load, they don't take the field's focus when they come in`() {
        show()
        focusCard(2)
        pressY()
        field.performTextInput("mario")
        pressB()
        pressY() // to type on
        field.performTextInput(" kart")

        resultsIn(7, 8)
        field.assertIsFocused()
    }

    @Test
    fun `Y before R1's new console has loaded, its results don't take the field's focus`() {
        show()
        focusCard(2)
        rule.runOnIdle {
            state = state.copy(spec = state.spec.copy(consoleIds = setOf("gba")))
            focus.resultsChangedByButton(filtersOpen = false, state.spec)
        }
        pressY()
        field.performTextInput("m")

        resultsIn(7, 8)
        field.assertIsFocused()
    }

    @Test
    fun `R1 that leaves the filters as they are doesn't leave a first game waiting to take the field's focus`() {
        show()
        pressY()
        field.performTextInput("zeldq")
        resultsIn() // nothing found, in any console: "All" is the only one R1 can pick
        rule.runOnIdle { focus.resultsChangedByButton(filtersOpen = false, state.spec) } // R1, the field still focused
        field.performTextReplacement("zelda")

        resultsIn(7, 8)
        field.assertIsFocused()
    }

    @Test
    fun `a rescan with the same filters keeps the place and the companion's game`() {
        show()
        focusCard(2)
        state = state.copy(rows = rows(1, 2, 3, 4))
        rule.waitForIdle()
        assertTrue(companion.replaced.isEmpty())
        assertEquals(0, scrolls)
        card(2).assertIsFocused()
    }

    @Test
    fun `the game come back to in touch mode doesn't take the focus from the search field`() {
        BrowseFocus.returnTo(2) // its page was left by touch: the card waits for keyboard mode
        show()
        card(2).assertIsNotFocused()

        pressY()
        field.assertIsFocused()
        card(2).assertIsNotFocused()
        pressB()
        card(2).assertIsFocused()
    }

    @Test
    fun `the game come back to in touch mode doesn't take the focus from a tapped search field either`() {
        BrowseFocus.returnTo(2)
        show()
        field.performClick() // a tap, no Y
        field.assertIsFocused()

        rule.runOnIdle { inputModes.requestInputMode(InputMode.Keyboard) } // the next controller key
        rule.waitForIdle()
        field.assertIsFocused()
        card(2).assertIsNotFocused()
        pressB()
        card(2).assertIsFocused()
    }

    @Test
    fun `a card that lost the focus to touch mode gets it back with the D-pad`() {
        show()
        focusCard(2)
        touchModeChanged(true) // a tap, say on the second screen
        assertEquals(InputMode.Touch, rule.runOnIdle { inputModes.inputMode })
        card(2).assertIsNotFocused()

        touchModeChanged(false) // the next D-pad press: the window's focus goes to the rail, then back to the card
        assertEquals(InputMode.Keyboard, rule.runOnIdle { inputModes.inputMode })
        card(2).assertIsFocused()
    }

    /** What the window manager tells the window when touch mode changes (Robolectric doesn't pass it on). */
    private fun touchModeChanged(inTouchMode: Boolean) {
        rule.runOnUiThread {
            val viewRoot = View::class.java.getMethod("getViewRootImpl").invoke(rule.activity.window.decorView)!!
            viewRoot.javaClass.getMethod("touchModeChanged", Boolean::class.javaPrimitiveType).invoke(viewRoot, inTouchMode)
        }
        rule.waitForIdle()
    }
}
