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
import androidx.compose.material3.ColorScheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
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
import com.santiifm.milou.core.browse.SortField
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.local.entity.splitBars
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.service.DownloadKey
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
    // Where the D-pad focus goes around the search field and the results; the second screen's companion shows the
    // game that last gained it.
    val companion = LocalCompanion.current
    val focusState = remember(companion) { BrowseFocusState(companion, state.rowsSpec) }
    val cards = focusState.cards
    val onCardFocus: (BrowseRow, Boolean) -> Unit = { row, focused ->
        focusState.onCardFocus(row, focused, touchMode = inputModes.inputMode == InputMode.Touch)
    }
    val scrollToTop: suspend () -> Unit = { if (state.grid) gridState.scrollToItem(0) else listState.scrollToItem(0) }
    // B, Search/Enter and Back leave the search field for the results.
    val leaveSearch: () -> Unit = {
        focusState.leaveSearch(viewModel.state.value, focusManager, keyboard, inputModes) { scope.launch { scrollToTop() } }
    }
    val toggleFilters: () -> Unit = {
        showFilters = !showFilters
        if (showFilters) focusState.focusLeavingCards()
    }

    // Shortcut buttons work wherever focus is (the activity routes them here while this screen shows).
    // L1/R1/Select replace the results under the focused game: focus moves to the new first game once it loads.
    val byButton: (change: () -> Unit) -> Boolean = { change ->
        change()
        focusState.resultsChangedByButton(showFilters, viewModel.state.value.spec)
        true
    }
    GamepadShortcutHandler { code ->
        when (code) {
            AndroidKeyEvent.KEYCODE_BUTTON_X -> { toggleFilters(); true }
            AndroidKeyEvent.KEYCODE_BUTTON_Y -> {
                focusState.focusLeavingCards() // now, before the switch to keyboard mode could give a card the focus
                try { searchFocus.requestFocus() } catch (_: Exception) {}
                keyboard?.show()
                true
            }
            AndroidKeyEvent.KEYCODE_BUTTON_L1 -> byButton { viewModel.stepConsole(-1) }
            AndroidKeyEvent.KEYCODE_BUTTON_R1 -> byButton { viewModel.stepConsole(1) }
            AndroidKeyEvent.KEYCODE_BUTTON_SELECT -> byButton { viewModel.cycleSort() }
            else -> false
        }
    }
    // B closes the filter panel before it leaves the screen.
    BackHandler(enabled = showFilters) { showFilters = false }
    // New results, a card that lost the focus to touch mode (say, a tap on the second screen) getting it back with
    // the next D-pad press, the companion's legend. Before the filter panel's own effect, so the panel's first chip
    // still wins when X opened it.
    focusState.Effects(state, showFilters, scrollToTop)
    val inputMode = inputModes.inputMode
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
                    onFocusChange = { focused -> focusState.onSearchFocus(focused, viewModel.state.value.spec) },
                    focusRequester = searchFocus,
                    modifier = Modifier.weight(1f),
                    leaveOnBack = !showFilters, // Back closes the filters first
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
                        onClick = toggleFilters,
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
                    if (focusState.searchFocused) SEARCH_HINT else BROWSE_HINT,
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

            if (state.building) {
                // Milou r: the top bar says which console the scrape is on; its games show here as they come in.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (state.catalogEmpty && !state.loading) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("The catalog is empty.", style = MaterialTheme.typography.titleMedium)
                    Text("Add or rescan sources to fill it.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { navController.navigate(NavRoutes.Sources.route) }) { Text("Sources") }
                }
            } else if (state.grid) {
                ResultsGrid(state, gridState, focusState.firstFocusGen, cards, onCardFocus, downloads, labels, viewModel, openDetails)
            } else {
                ResultsList(state, listState, focusState.firstFocusGen, cards, onCardFocus, downloads, labels, viewModel, openDetails)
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
    downloads: Map<DownloadKey, DownloadItemModel>,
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
            GameCard(row, downloads[DownloadKey.of(row.file)], labels[row.file.consoleId] ?: "", open, isFirst = row === state.rows.firstOrNull(), focusGen, cards, onFocus)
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
    downloads: Map<DownloadKey, DownloadItemModel>,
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
            GameRow(row, downloads[DownloadKey.of(row.file)], labels[row.file.consoleId] ?: "", open, isFirst = row === state.rows.firstOrNull(), focusGen, cards, onFocus)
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
internal fun rememberCardFocus(id: Long, isFirst: Boolean, focusGen: Int, cards: CardFocusMemory): FocusRequester {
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

/** The badge on a game's cover, here and on the second screen's companion. */
@Composable
internal fun StatusBadge(inLibrary: Boolean, download: DownloadItemModel?, modifier: Modifier) {
    val badge = coverBadge(inLibrary, download, MaterialTheme.colorScheme) ?: return
    Surface(color = badge.container, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            badge.text,
            style = MaterialTheme.typography.labelSmall,
            color = badge.content,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** A cover badge's text and colours. */
internal data class CoverBadge(val text: String, val container: Color, val content: Color)

/**
 * The badge for a game's state, or null for none. Its text is the theme's surface colour, or onSurface where that
 * reads better: the light theme's teal is too pale for the light surface colour (about 1.7:1).
 */
internal fun coverBadge(inLibrary: Boolean, download: DownloadItemModel?, colors: ColorScheme): CoverBadge? {
    val status = download?.status
    val progress = download?.progress ?: 0f
    val (text, container) = when {
        status == DownloadStatus.FAILED -> "Failed" to colors.error
        // A queued download shows as one at 0 %, as before it had its own status.
        status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED -> "${(progress * 100).toInt()}%" to colors.secondary
        status == DownloadStatus.UNZIPPING || status == DownloadStatus.COPYING -> "Installing" to colors.secondary
        inLibrary || status == DownloadStatus.COMPLETED -> "✓ In library" to colors.primary
        else -> return null
    }
    val content = if (contrast(colors.surface, container) >= contrast(colors.onSurface, container)) colors.surface else colors.onSurface
    return CoverBadge(text, container, content)
}

/** The WCAG contrast ratio of two colours, from 1 to 21. */
internal fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

@Composable
private fun DownloadBar(download: DownloadItemModel?, modifier: Modifier) {
    if (download == null) return
    when (download.status) {
        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.UNZIPPING, DownloadStatus.COPYING ->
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
