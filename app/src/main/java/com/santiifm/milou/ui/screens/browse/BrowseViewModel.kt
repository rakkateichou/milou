package com.santiifm.milou.ui.screens.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.core.browse.FilterSpec
import com.santiifm.milou.core.browse.FilterSpecCodec
import com.santiifm.milou.core.browse.LibraryState
import com.santiifm.milou.core.browse.SortField
import com.santiifm.milou.core.browse.SourceKind
import com.santiifm.milou.core.platform.PlatformCatalog
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.repository.BrowseRepository
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.repository.SettingsRepository
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.data.service.key
import com.santiifm.milou.data.state.RescanStateHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A console chip: its id, a short label and how many catalog entries match the other filters. */
data class ConsoleChip(val id: String, val label: String, val count: Int)

data class BrowseUiState(
    val spec: FilterSpec = FilterSpec(),
    val rows: List<BrowseRow> = emptyList(),
    /** The filters [rows] were loaded for (null before the first load); a new one means a new result list. */
    val rowsSpec: FilterSpec? = null,
    val total: Int = 0,
    val loading: Boolean = true,
    val endReached: Boolean = false,
    val consoles: List<ConsoleChip> = emptyList(),
    val regions: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val grid: Boolean = true,
    val libraryAccess: Boolean = true,
    val libraryMode: Boolean = true,
    val catalogEmpty: Boolean = false,
    /** Milou r: the catalog is empty, and a scrape is filling it (the first start's, or a rescan in Sources). */
    val building: Boolean = false,
)

/**
 * Milou r: whether nothing matching means the catalog is empty ([BrowseUiState.catalogEmpty]: "Add or rescan
 * sources") or still being filled by a scrape ([BrowseUiState.building]). Browse used to say the catalog was empty
 * all through the first start's scrape, though its consoles were in and their games coming.
 */
fun BrowseUiState.withCatalog(matching: Int, catalogTotal: Int, scraping: Boolean): BrowseUiState {
    val empty = matching == 0 && catalogTotal == 0
    return copy(catalogEmpty = empty && !scraping, building = empty && scraping)
}

@OptIn(FlowPreview::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val repository: BrowseRepository,
    private val consoleRepository: ConsoleRepository,
    private val settings: SettingsRepository,
    private val downloadService: DownloadService,
    private val scanner: LibraryScanner,
    private val locator: LibraryLocator,
    private val rescanState: RescanStateHolder,
) : ViewModel() {

    private val _state = MutableStateFlow(BrowseUiState())
    val state: StateFlow<BrowseUiState> = _state.asStateFlow()

    /** Downloads by key (console, file, source), for progress on the cards. */
    val downloads: StateFlow<Map<DownloadKey, DownloadItemModel>> = downloadService.downloads
        .map { list -> list.associateBy { it.key } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val spec = MutableStateFlow<FilterSpec?>(null)
    private var consoles: List<ConsoleEntity> = emptyList()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = FilterSpecCodec.decode(settings.browseFilter.first())
            spec.value = saved
            _state.value = _state.value.copy(spec = saved, grid = settings.browseGrid.first())
        }
        viewModelScope.launch {
            settings.browseGrid.collect { grid -> _state.value = _state.value.copy(grid = grid) }
        }
        // Reload when the filters change (search typing is debounced), the catalog is rescanned or the library changes.
        viewModelScope.launch {
            combine(
                spec.debounce(200).distinctUntilChanged(),
                rescanState.lastRescanTime,
                scanner.changes,
                consoleRepository.getAllConsoles(),
                rescanState.isRescanning, // Milou r: a scrape's start, for BrowseUiState.building
            ) { s, _, _, c, _ -> s to c }.collect { (s, c) ->
                consoles = c
                if (s != null) reload(s)
            }
        }
        // Milou r: a scrape reports each console as it starts on it, and the one before is in by then. While the
        // catalog shows nothing, Browse looks again: the first start's games show as each console's come in, not
        // only once all are done. Not once it shows games: a reload goes back to the first page.
        viewModelScope.launch {
            rescanState.progressMessage.collect {
                val s = spec.value
                if (s != null && _state.value.building) reload(s)
            }
        }
        // Save the filters (not on every keystroke).
        viewModelScope.launch {
            spec.debounce(1000).drop(1).collect { s -> if (s != null) settings.setBrowseFilter(FilterSpecCodec.encode(s)) }
        }
        viewModelScope.launch {
            val regions = repository.regions()
            val languages = repository.languages()
            _state.value = _state.value.copy(regions = regions, languages = languages)
        }
    }

    private fun reload(s: FilterSpec) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            val rows = repository.page(s, PAGE, 0)
            val total = repository.count(s)
            val counts = repository.consoleCounts(s)
            val catalogTotal = if (total == 0) repository.total() else total
            val chips = consoles.map { c ->
                val platform = locator.platformFor(c.id)
                ConsoleChip(c.id, platform?.shortName ?: c.name, counts[c.id] ?: 0)
            }.sortedWith(compareBy({ order(it.id) }, { it.label }))
            _state.value = _state.value.copy(
                spec = s, rows = rows, rowsSpec = s, total = total, loading = false, endReached = rows.size < PAGE, consoles = chips,
                libraryAccess = locator.hasAllFilesAccess(), libraryMode = settings.libraryMode.first(),
            ).withCatalog(total, catalogTotal, rescanState.isRescanning.value)
        }
    }

    private fun order(consoleId: String): Int {
        val ids = PlatformCatalog.ALL.map { it.id }
        val i = PlatformCatalog.forConsole(consoleId)?.let { ids.indexOf(it.id) } ?: -1
        return if (i < 0) Int.MAX_VALUE else i
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.endReached || loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            val more = repository.page(s.spec, PAGE, s.rows.size)
            // Offset paging can repeat a row when the catalog changes in between; the grid's keys must stay unique.
            val rows = (_state.value.rows + more).distinctBy { it.file.id }
            _state.value = _state.value.copy(rows = rows, endReached = more.size < PAGE)
        }
    }

    private fun update(change: (FilterSpec) -> FilterSpec) {
        val current = spec.value ?: return
        val next = change(current)
        spec.value = next
        _state.value = _state.value.copy(spec = next)
    }

    fun setQuery(q: String) = update { it.copy(query = q) }
    fun toggleConsole(id: String) = update { it.copy(consoleIds = it.consoleIds.toggle(id)) }
    fun onlyConsole(id: String?) = update { it.copy(consoleIds = if (id == null) emptySet() else setOf(id)) }
    fun toggleRegion(r: String) = update { it.copy(regions = it.regions.toggle(r)) }
    fun toggleLanguage(l: String) = update { it.copy(languages = it.languages.toggle(l)) }
    fun toggleHidden(flag: Int) = update { it.copy(hiddenFlags = it.hiddenFlags xor flag) }
    fun toggleSource(k: SourceKind) = update { it.copy(sources = it.sources.toggle(k)) }
    fun setLibrary(l: LibraryState) = update { it.copy(library = l) }
    fun setSize(min: Long?, max: Long?) = update { it.copy(minSize = min, maxSize = max) }
    fun setSort(field: SortField) = update {
        if (it.sort == field) it.copy(ascending = !it.ascending)
        else it.copy(sort = field, ascending = SortField.defaultAscending(field))
    }
    fun cycleSort() = update {
        val next = SortField.next(it.sort)
        it.copy(sort = next, ascending = SortField.defaultAscending(next))
    }
    fun resetFilters() = update { FilterSpec(query = it.query, sort = it.sort, ascending = it.ascending) }

    /** L1 / R1: step through the consoles one at a time ("All" included). */
    fun stepConsole(delta: Int) {
        val ids = listOf<String?>(null) + _state.value.consoles.filter { it.count > 0 }.map { it.id }
        val current = spec.value?.consoleIds?.singleOrNull()
        val i = ids.indexOf(current).let { if (it < 0) 0 else it }
        onlyConsole(ids[(i + delta).mod(ids.size)])
    }

    fun setGrid(grid: Boolean) = viewModelScope.launch { settings.setBrowseGrid(grid) }

    fun download(row: BrowseRow) = downloadService.startDownload(row.file)

    fun rescanLibrary() = viewModelScope.launch { scanner.scanAll() }

    private fun <T> Set<T>.toggle(v: T): Set<T> = if (v in this) this - v else this + v

    companion object {
        const val PAGE = 120
    }
}
