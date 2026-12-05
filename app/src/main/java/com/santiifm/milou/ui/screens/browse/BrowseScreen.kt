package com.santiifm.milou.ui.screens.browse

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.santiifm.milou.R
import com.santiifm.milou.core.browse.FilterSpec
import com.santiifm.milou.core.browse.SortField
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.ui.companion.LocalCompanion
import com.santiifm.milou.ui.input.GamepadShortcutHandler
import com.santiifm.milou.ui.input.focusRing
import com.santiifm.milou.ui.navigation.NavRoutes
import com.santiifm.milou.util.FileSizeFormat
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
fun BrowseScreen(
    navController: NavController,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val filterButtonFocus = remember { FocusRequester() }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val labels = remember(state.consoles) { state.consoles.associate { it.id to it.label } }

    val openDetails: (DownloadableFileEntity) -> Unit = { file ->
        BrowseFocus.returnTo(file.id)
        navController.navigate(NavRoutes.Details.of(file.id))
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val inputModes = LocalInputModeManager.current
    val cards = remember { CardFocusMemory() }
    // The second screen's companion shows the game that last gained the focus.
    val companion = LocalCompanion.current
    val onCardFocus: (BrowseRow, Boolean) -> Unit = { row, focused ->
        if (cards.onFocusChanged(row.file.id, focused, touchMode = inputModes.inputMode == InputMode.Touch)) {
            companion.gameFocused(row)
        }
    }
    // L1/R1/Select replace the results under the focused game: focus moves to the new first game once it loads.
    var focusFirstPending by remember { mutableStateOf(false) }
    var firstFocusGen by remember { mutableIntStateOf(0) }
    val resultsChangedByButton: () -> Unit = {
        cards.clearRestore()
        if (!showFilters) focusFirstPending = true
    }

    // The search field: B, Search/Enter and Back leave it for the results. Without a new search that's the game
    // focused before (Y pressed by accident), otherwise the first result, once it has loaded.
    var searchFocused by remember { mutableStateOf(false) }
    var specAtSearch by remember { mutableStateOf<FilterSpec?>(null) }
    val leaveSearch: () -> Unit = {
        keyboard?.hide()
        if (inputModes.inputMode != InputMode.Keyboard) inputModes.requestInputMode(InputMode.Keyboard)
        val s = viewModel.state.value
        val last = cards.lastFocusedId
        when (searchExit(s.spec != specAtSearch, s.spec != s.rowsSpec, s.rows.isNotEmpty(), last != null && cards.isAttached(last))) {
            SearchExit.LAST_CARD -> if (last != null) cards.focus(last)
            SearchExit.FIRST_RESULT -> {
                scope.launch { if (s.grid) gridState.scrollToItem(0) else listState.scrollToItem(0) }
                BrowseFocus.focusFirst()
                firstFocusGen++
            }
            SearchExit.FIRST_WHEN_LOADED -> {
                focusFirstPending = true // the results effect below finishes it
                BrowseFocus.focusFirst()
            }
            SearchExit.CHIPS -> focusManager.moveFocus(FocusDirection.Down)
        }
    }

    // A new console, sort, filter or search shows its results from the top (a library rescan keeps the place).
    val rowsSpec = state.rowsSpec
    val shownRowsSpec = remember { mutableStateOf(rowsSpec) }
    LaunchedEffect(rowsSpec) {
        val previous = shownRowsSpec.value
        shownRowsSpec.value = rowsSpec
        if (rowsSpec == null || previous == null || previous == rowsSpec) return@LaunchedEffect
        cards.resultsReplaced()
        companion.resultsReplaced(state.rows.mapTo(HashSet()) { it.file.id })
        if (state.grid) gridState.scrollToItem(0) else listState.scrollToItem(0)
        if (focusFirstPending) {
            focusFirstPending = false
            BrowseFocus.focusFirst()
            firstFocusGen++
        }
    }

    // Shortcut buttons work wherever focus is (the activity routes them here while this screen shows).
    GamepadShortcutHandler { code ->
        when (code) {
            AndroidKeyEvent.KEYCODE_BUTTON_X -> { showFilters = !showFilters; true }
            AndroidKeyEvent.KEYCODE_BUTTON_Y -> {
                cards.clearRestore() // now, before the switch to keyboard mode could give a card the focus back
                try { searchFocus.requestFocus() } catch (_: Exception) {}
                keyboard?.show()
                true
            }
            AndroidKeyEvent.KEYCODE_BUTTON_L1 -> { resultsChangedByButton(); viewModel.stepConsole(-1); true }
            AndroidKeyEvent.KEYCODE_BUTTON_R1 -> { resultsChangedByButton(); viewModel.stepConsole(1); true }
            AndroidKeyEvent.KEYCODE_BUTTON_SELECT -> { resultsChangedByButton(); viewModel.cycleSort(); true }
            else -> false
        }
    }
    // B closes the filter panel before it leaves the screen.
    BackHandler(enabled = showFilters) { showFilters = false }
    // Back (gesture, a keyboard's Esc) with the on-screen keyboard closed leaves the search field, not the app.
    BackHandler(enabled = searchFocused && !showFilters) { leaveSearch() }
    LaunchedEffect(searchFocused, showFilters) { companion.browseContext(searchFocused, showFilters) }
    val inputMode = inputModes.inputMode
    // A card that lost the focus to touch mode (say, a tap on the second screen) gets it back with the next D-pad
    // press. Before the filter panel's own effect, so the panel's first chip still wins when X opened it.
    LaunchedEffect(inputMode) {
        if (inputMode == InputMode.Keyboard) cards.takeRestore()?.let { cards.focus(it) }
    }
    // Focus back on the filter button when the panel closes, so the D-pad doesn't start over in the rail.
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showFilters) {
        if (showFilters) {
            panelWasOpen = true
            BrowseFocus.focusTakenElsewhere()
            cards.clearRestore()
        } else if (panelWasOpen && inputMode == InputMode.Keyboard) {
            try { filterButtonFocus.requestFocus() } catch (_: Exception) {}
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        if (showFilters) {
            FilterPanel(
                state = state,
                viewModel = viewModel,
                onClose = { showFilters = false },
                modifier = Modifier.width(280.dp).fillMaxHeight(),
            )
        }

        Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrowseSearchField(
                    query = state.spec.query,
                    onQueryChange = viewModel::setQuery,
                    onLeave = leaveSearch,
                    onFocusChange = { focused ->
                        if (focused && !searchFocused) {
                            specAtSearch = viewModel.state.value.spec
                            // A first card showing up now must not pull the focus out of the field while typing.
                            BrowseFocus.focusTakenElsewhere()
                            cards.clearRestore()
                        }
                        searchFocused = focused
                    },
                    focusRequester = searchFocus,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                SortButton(state.spec.sort, state.spec.ascending, viewModel::setSort)
                IconButton(onClick = { viewModel.setGrid(!state.grid) }, modifier = Modifier.focusRing(CircleShape)) {
                    Icon(
                        painterResource(if (state.grid) R.drawable.ic_view_list else R.drawable.ic_grid_view),
                        contentDescription = if (state.grid) "Show as list" else "Show as grid",
                    )
                }
                BadgedBox(badge = { if (state.spec.activeCount > 0) Badge { Text("${state.spec.activeCount}") } }) {
                    IconButton(
                        onClick = { showFilters = !showFilters },
                        modifier = Modifier.focusRequester(filterButtonFocus).focusRing(CircleShape),
                    ) {
                        Icon(painterResource(R.drawable.ic_filter), contentDescription = "Filters (X)")
                    }
                }
            }

            ConsoleChips(state, viewModel)

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    "${NumberFormat.getIntegerInstance().format(state.total)} ${if (state.total == 1) "result" else "results"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.loading) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    if (searchFocused) SEARCH_HINT else BROWSE_HINT,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                )
            }

            if (state.libraryMode && !state.libraryAccess) {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "To install games into your ROMs folder, Milou r needs \"All files access\".",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                )
                            }
                        }) { Text("Allow") }
                    }
                }
            }

            if (state.catalogEmpty && !state.loading) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("The catalog is empty.", style = MaterialTheme.typography.titleMedium)
                    Text("Add or rescan sources to fill it.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { navController.navigate(NavRoutes.Sources.route) }) { Text("Sources") }
                }
            } else if (state.grid) {
                ResultsGrid(state, gridState, firstFocusGen, cards, onCardFocus, downloads, labels, viewModel, openDetails)
            } else {
                ResultsList(state, listState, firstFocusGen, cards, onCardFocus, downloads, labels, viewModel, openDetails)
            }
        }
    }
}

@Composable
private fun SortButton(sort: SortField, ascending: Boolean, onSort: (SortField) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.focusRing(RoundedCornerShape(20.dp))) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("${sortLabel(sort)} ${if (ascending) "↑" else "↓"}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortField.offered.forEach { field ->
                DropdownMenuItem(
                    text = { Text(sortLabel(field) + if (field == sort) (if (ascending) "  ↑" else "  ↓") else "") },
                    onClick = { onSort(field); open = false },
                )
            }
        }
    }
}

private fun sortLabel(field: SortField) = when (field) {
    SortField.NAME -> "Name"
    SortField.SIZE -> "Size"
    SortField.ADDED -> "Catalog order"
    SortField.REGION -> "Region"
}

@Composable
private fun ConsoleChips(state: BrowseUiState, viewModel: BrowseViewModel) {
    val selected = state.spec.consoleIds
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        item {
            FilterChip(
                selected = selected.isEmpty(),
                onClick = { viewModel.onlyConsole(null) },
                label = { Text("All") },
                modifier = Modifier.focusRing(),
            )
        }
        items(state.consoles.filter { it.count > 0 || it.id in selected }, key = { it.id }) { chip ->
            FilterChip(
                selected = chip.id in selected,
                onClick = { viewModel.toggleConsole(chip.id) },
                label = { Text("${chip.label}  ${chip.count}") },
                modifier = Modifier.focusRing(),
            )
        }
    }
}

@Composable
private fun ResultsGrid(
    state: BrowseUiState,
    gridState: LazyGridState,
    focusGen: Int,
    cards: CardFocusMemory,
    onFocus: (BrowseRow, Boolean) -> Unit,
    downloads: Map<String, DownloadItemModel>,
    labels: Map<String, String>,
    viewModel: BrowseViewModel,
    open: (DownloadableFileEntity) -> Unit,
) {
    LaunchedEffect(gridState, state.rows.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.rows.size - 24) viewModel.loadMore() }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        state = gridState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.rows, key = { it.file.id }) { row ->
            GameCard(row, downloads[row.file.fileName], labels[row.file.consoleId] ?: "", open, isFirst = row === state.rows.firstOrNull(), focusGen, cards, onFocus)
        }
    }
}

@Composable
private fun ResultsList(
    state: BrowseUiState,
    listState: LazyListState,
    focusGen: Int,
    cards: CardFocusMemory,
    onFocus: (BrowseRow, Boolean) -> Unit,
    downloads: Map<String, DownloadItemModel>,
    labels: Map<String, String>,
    viewModel: BrowseViewModel,
    open: (DownloadableFileEntity) -> Unit,
) {
    LaunchedEffect(listState, state.rows.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.rows.size - 24) viewModel.loadMore() }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.rows, key = { it.file.id }) { row ->
            GameRow(row, downloads[row.file.fileName], labels[row.file.consoleId] ?: "", open, isFirst = row === state.rows.firstOrNull(), focusGen, cards, onFocus)
        }
    }
}

/**
 * Focus handling shared by cards and rows: focus starts on the first game and comes back to the game last opened.
 * Only with a D-pad/keyboard: in touch mode cards can't take focus, so the target waits until a key is pressed.
 * [focusGen] changes when the results were replaced by a button press and the first game should take focus again.
 * The card is registered in [cards] while it's composed.
 */
@Composable
private fun rememberCardFocus(id: Long, isFirst: Boolean, focusGen: Int, cards: CardFocusMemory): FocusRequester {
    val requester = remember { FocusRequester() }
    DisposableEffect(id, cards) {
        cards.attach(id, requester)
        onDispose { cards.detach(id, requester) }
    }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(id, inputMode, focusGen) {
        if (inputMode == InputMode.Keyboard && BrowseFocus.claim(id, isFirst)) {
            try { requester.requestFocus() } catch (_: Exception) {}
        }
    }
    return requester
}

@Composable
private fun GameCard(
    row: BrowseRow,
    download: DownloadItemModel?,
    label: String,
    open: (DownloadableFileEntity) -> Unit,
    isFirst: Boolean,
    focusGen: Int,
    cards: CardFocusMemory,
    onFocus: (BrowseRow, Boolean) -> Unit,
) {
    val file = row.file
    var focused by remember { mutableStateOf(false) }
    val requester = rememberCardFocus(file.id, isFirst, focusGen, cards)
    Surface(
        onClick = { open(file) },
        shape = RoundedCornerShape(10.dp),
        border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        tonalElevation = if (focused) 6.dp else 1.dp,
        modifier = Modifier
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; onFocus(row, it.isFocused) }
            .graphicsLayer { val s = if (focused) 1.04f else 1f; scaleX = s; scaleY = s },
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(0.8f)) {
                CoverImage(file, label, modifier = Modifier.fillMaxSize())
                StatusBadge(row.inLibrary, download, Modifier.align(Alignment.TopEnd).padding(4.dp))
                DownloadBar(download, Modifier.align(Alignment.BottomCenter))
            }
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    file.displayTitle.ifEmpty { file.name },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle(file),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val tags = flagLabels(file)
                if (tags.isNotEmpty()) {
                    Text(
                        tags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun GameRow(
    row: BrowseRow,
    download: DownloadItemModel?,
    label: String,
    open: (DownloadableFileEntity) -> Unit,
    isFirst: Boolean,
    focusGen: Int,
    cards: CardFocusMemory,
    onFocus: (BrowseRow, Boolean) -> Unit,
) {
    val file = row.file
    var focused by remember { mutableStateOf(false) }
    val requester = rememberCardFocus(file.id, isFirst, focusGen, cards)
    Surface(
        onClick = { open(file) },
        shape = RoundedCornerShape(8.dp),
        border = if (focused) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        tonalElevation = if (focused) 6.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; onFocus(row, it.isFocused) },
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(file, label, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), compact = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    file.displayTitle.ifEmpty { file.name },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$label · ${subtitle(file)}" + flagLabels(file).joinToString("") { " · $it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                DownloadBar(download, Modifier.fillMaxWidth().padding(top = 2.dp))
            }
            StatusBadge(row.inLibrary, download, Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun StatusBadge(inLibrary: Boolean, download: DownloadItemModel?, modifier: Modifier) {
    val status = download?.status
    val progress = download?.progress ?: 0f
    val (text, color) = when {
        status == DownloadStatus.FAILED -> "Failed" to MaterialTheme.colorScheme.error
        status == DownloadStatus.DOWNLOADING -> "${(progress * 100).toInt()}%" to MaterialTheme.colorScheme.secondary
        status == DownloadStatus.UNZIPPING || status == DownloadStatus.COPYING -> "Installing" to MaterialTheme.colorScheme.secondary
        inLibrary || status == DownloadStatus.COMPLETED -> "✓ In library" to MaterialTheme.colorScheme.primary
        else -> return
    }
    Surface(color = color, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun DownloadBar(download: DownloadItemModel?, modifier: Modifier) {
    if (download == null) return
    when (download.status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING, DownloadStatus.COPYING ->
            LinearProgressIndicator(progress = { download.progress }, modifier = modifier.fillMaxWidth().height(4.dp))
        else -> {}
    }
}

internal fun subtitle(file: DownloadableFileEntity): String {
    val regions = splitBars(file.regions).joinToString(", ").ifEmpty { "—" }
    val disc = if (file.disc > 0) " · Disc ${file.disc}" else ""
    // "Rev 1" / "v1.1" tell otherwise identical entries apart.
    val revision = RomName.parse(file.leafName).revision?.let { " · $it" } ?: ""
    return "$regions$disc$revision · ${FileSizeFormat.format(file.fileSize)}"
}

internal fun flagLabels(file: DownloadableFileEntity): List<String> = buildList {
    val f = file.flags
    fun has(bit: Int) = f and bit != 0
    if (has(com.santiifm.milou.core.naming.RomFlags.BIOS)) add("BIOS")
    if (has(com.santiifm.milou.core.naming.RomFlags.BETA)) add("Beta")
    if (has(com.santiifm.milou.core.naming.RomFlags.PROTO)) add("Proto")
    if (has(com.santiifm.milou.core.naming.RomFlags.DEMO)) add("Demo")
    if (has(com.santiifm.milou.core.naming.RomFlags.DEBUG)) add("Debug")
    if (has(com.santiifm.milou.core.naming.RomFlags.HACK)) add("Hack")
    if (has(com.santiifm.milou.core.naming.RomFlags.UNLICENSED)) add("Unl")
    if (has(com.santiifm.milou.core.naming.RomFlags.PIRATE)) add("Pirate")
    if (has(com.santiifm.milou.core.naming.RomFlags.RERELEASE)) add("Re-release")
    if (has(com.santiifm.milou.core.naming.RomFlags.ALT)) add("Alt")
    if (has(com.santiifm.milou.core.naming.RomFlags.SUBSET)) add("RA subset")
    if (has(com.santiifm.milou.core.naming.RomFlags.BAD_DUMP)) add("Bad dump")
    if (file.contentType == "RETROACHIEVEMENTS") add("RA")
}
