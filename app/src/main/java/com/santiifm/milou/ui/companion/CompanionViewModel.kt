package com.santiifm.milou.ui.companion

import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.data.library.InstallTargetHint
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.repository.BrowseRepository
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.repository.SettingsRepository
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.data.service.key
import com.santiifm.milou.data.state.RescanStateHolder
import com.santiifm.milou.util.Constants
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/** What the bottom screen asks the top to show. */
sealed interface CompanionRequest {
    data class OpenDetails(val id: Long) : CompanionRequest
    data object OpenDownloads : CompanionRequest
}

/** What [CompanionHost] needs to know to show the window. */
interface CompanionSource {
    /** The Settings switch. */
    val enabled: StateFlow<Boolean>

    /** The Hide button, until Milou r next comes to the front. */
    val hidden: StateFlow<Boolean>

    fun onForeground()

    /** [recreating]: the activity stops for a configuration change, not because the user left. */
    fun onBackground(recreating: Boolean)
}

enum class DetailsTab { VERSIONS, QUEUE }

/** What the companion's buttons do. Work is only started or stopped by a hold (see [HoldButton]). */
interface CompanionActions {
    fun openDetails(id: Long)
    fun openDownloads()
    fun hide()
    /** A hold on a game's or a version's button. Does nothing if the download has moved on meanwhile. */
    fun act(file: DownloadableFileEntity, action: GameAction)
    fun stop(key: DownloadKey)
    fun retry(key: DownloadKey)
    fun retryFailed()
    fun showTab(detailsId: Long, tab: DetailsTab)
    fun listScrolled(detailsId: Long, tab: DetailsTab, firstVisible: Int)
}

/** What the catalog and the library say about a game. The details fields stay empty until [loaded]. */
data class GameFacts(
    val file: DownloadableFileEntity,
    /** The console's short name ("GBA"). */
    val label: String,
    val inLibrary: Boolean,
    /** The first library file, relative to the library root's parent ("ROMs/gba/Game.zip"). */
    val firstPath: String? = null,
    val addedOutside: Boolean = false,
    val targetHint: String? = null,
    val otherVersions: Int = 0,
    val loaded: Boolean = false,
)

/** A game with its download, if it has one. */
data class CompanionGame(val facts: GameFacts, val download: DownloadItemModel?) {
    val file: DownloadableFileEntity get() = facts.file
    val action: GameAction get() = gameAction(facts.inLibrary, download)
    val status: StatusLine get() = statusLine(download, facts.inLibrary, facts.firstPath, facts.addedOutside)
}

/** A row of a game's Versions list. */
data class CompanionVersion(val row: BrowseRow, val download: DownloadItemModel?) {
    val file: DownloadableFileEntity get() = row.file
    val action: GameAction get() = gameAction(row.inLibrary, download)
}

/** A game's page as loaded from the database: [game] is null when the entry is no longer in the catalog. */
data class DetailsFacts(val id: Long, val game: GameFacts?, val versions: List<BrowseRow>)

/** The companion's Details page. */
data class CompanionDetails(
    val id: Long,
    val game: CompanionGame?,
    val versions: List<CompanionVersion>,
    /** The download queue without this game's own entry (its strip shows it). */
    val queue: List<DownloadItemModel>,
    val tab: DetailsTab,
    val versionsStart: Int = 0,
    val queueStart: Int = 0,
)

/** The chosen Details tab and each list's first visible row, per game page. */
data class DetailsMemory(
    val tabs: Map<Long, DetailsTab> = emptyMap(),
    val starts: Map<Pair<Long, DetailsTab>, Int> = emptyMap(),
)

/** Everything the companion shows. */
data class CompanionUi(
    val page: CompanionPage = CompanionPage.BROWSE,
    val legend: String = legendFor(CompanionPage.BROWSE, searchFocused = false, filtersOpen = false),
    /** The rescan's progress message while the catalog is being rescanned. */
    val rescan: String? = null,
    val totals: DownloadTotals = DownloadTotals(),
    /** Every download, in [queueOrder]. */
    val queue: List<DownloadItemModel> = emptyList(),
    /** Browse: the game under the D-pad on top. */
    val game: CompanionGame? = null,
    /** Details: null while it loads. */
    val details: CompanionDetails? = null,
    /** Free space where downloads go (Downloads page only). */
    val freeBytes: Long? = null,
    /** KB/s; infinite means no limit. */
    val limitKbs: Float = Float.POSITIVE_INFINITY,
    val concurrent: Int = Constants.DEFAULT_CONCURRENT_DOWNLOADS,
) {
    companion object {
        val Empty = CompanionUi()
    }
}

/** Puts the companion's state together (the downloads are joined to the games here). */
internal fun companionUi(
    page: CompanionPage,
    searchFocused: Boolean,
    filtersOpen: Boolean,
    downloads: List<DownloadItemModel>,
    browse: GameFacts?,
    details: DetailsFacts?,
    memory: DetailsMemory,
    rescan: String?,
    limitKbs: Float,
    concurrent: Int,
    freeBytes: Long?,
): CompanionUi {
    val byKey = downloads.associateBy { it.key }
    val detailsUi = details?.let { d ->
        val versions = d.versions.map { CompanionVersion(it, byKey[DownloadKey.of(it.file)]) }
        val tab = memory.tabs[d.id] ?: if (versions.isNotEmpty()) DetailsTab.VERSIONS else DetailsTab.QUEUE
        CompanionDetails(
            id = d.id,
            game = d.game?.let { CompanionGame(it, byKey[DownloadKey.of(it.file)]) },
            versions = versions,
            queue = queueOrder(downloads, exclude = d.game?.file?.let(DownloadKey::of)),
            tab = tab,
            versionsStart = memory.starts[d.id to DetailsTab.VERSIONS] ?: 0,
            queueStart = memory.starts[d.id to DetailsTab.QUEUE] ?: 0,
        )
    }
    return CompanionUi(
        page = page,
        legend = legendFor(page, searchFocused, filtersOpen),
        rescan = rescan,
        totals = downloadTotals(downloads),
        queue = queueOrder(downloads),
        game = browse?.let { CompanionGame(it, byKey[DownloadKey.of(it.file)]) },
        details = detailsUi,
        freeBytes = freeBytes,
        limitKbs = limitKbs,
        concurrent = concurrent,
    )
}

/**
 * Milou r: the second-screen companion's state, one per activity (`by viewModels()` in MainActivity, so it outlives
 * a rotation). The screens on top report to it ([CompanionReporter]), [CompanionHost] asks it whether to show
 * ([CompanionSource]), and the bottom screen acts through it ([CompanionActions]).
 *
 * The inputs are plain state flows, so reports cost nothing while the panel isn't shown; [ui] only runs while the
 * panel collects it, and stops 5 s after it goes away.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class CompanionViewModel @Inject constructor(
    private val downloadService: DownloadService,
    private val repository: BrowseRepository,
    private val consoleRepository: ConsoleRepository,
    private val locator: LibraryLocator,
    private val scanner: LibraryScanner,
    private val installHint: InstallTargetHint,
    private val settings: SettingsRepository,
    rescan: RescanStateHolder,
    prefs: CompanionPrefs,
) : ViewModel(), CompanionReporter, CompanionSource, CompanionActions {

    private val route = MutableStateFlow<String?>(null)
    private val detailsId = MutableStateFlow<Long?>(null)
    private val selected = MutableStateFlow<BrowseRow?>(null)
    private val browseFocus = MutableStateFlow(false to false)
    private val memory = MutableStateFlow(DetailsMemory())
    private val hiding = CompanionHide(prefs.enabled, viewModelScope) // the switch turned on undoes Hide
    /** Console short names seen so far, so a newly focused game's cover has its label at once. */
    private val labels = ConcurrentHashMap<String, String>()

    override val enabled: StateFlow<Boolean> = prefs.enabled
    override val hidden: StateFlow<Boolean> = hiding.hidden

    private val _navRequests = MutableSharedFlow<CompanionRequest>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Taps on the bottom screen that open a page on top. Dropped when nothing collects them. */
    val navRequests: SharedFlow<CompanionRequest> = _navRequests.asSharedFlow()

    private val page = route.map { pageOf(it) }.distinctUntilChanged()

    private val downloads: Flow<List<DownloadItemModel>> = downloadService.downloads
        .sample(DOWNLOADS_SAMPLE_MS)
        .onStart { emit(downloadService.downloads.value) }
        .distinctUntilChanged()

    /** The selected game: its title and cover at once, the rest once the D-pad has rested on it for a moment. */
    private val browseGame: Flow<GameFacts?> = selected.flatMapLatest { row ->
        if (row == null) flowOf(null)
        else flow {
            emit(GameFacts(row.file, labels[row.file.consoleId].orEmpty(), row.inLibrary))
            delay(SETTLE_MS)
            scanner.changes.collect { emit(loadFacts(row.file, countVersions = true)) }
        }
    }

    private val detailsFacts: Flow<DetailsFacts?> = detailsId.flatMapLatest { id ->
        if (id == null) flowOf(null)
        else scanner.changes.mapLatest<Long, DetailsFacts?> { loadDetails(id) }.onStart { emit(null) } // null: loading
    }

    private val rescanLine: Flow<String?> = combine(rescan.isRescanning, rescan.progressMessage) { on, message ->
        if (on) message.ifBlank { "Rescanning sources…" } else null
    }

    private val limits: Flow<Pair<Float, Int>> =
        combine(settings.limitSpeed, settings.concurrentDownloads) { limit, concurrent -> limit to concurrent }

    /** Polled only while the Downloads page shows. */
    private val freeSpace: Flow<Long?> = page.flatMapLatest { p ->
        if (p != CompanionPage.DOWNLOADS) flowOf(null)
        else flow {
            while (true) {
                emit(usableSpace())
                delay(FREE_SPACE_POLL_MS)
            }
        }.flowOn(Dispatchers.IO)
    }

    val ui: StateFlow<CompanionUi> = combine(
        combine(page, browseFocus) { p, focus -> p to focus },
        downloads,
        combine(browseGame, detailsFacts, memory) { game, details, mem -> Triple(game, details, mem) },
        combine(rescanLine, limits, freeSpace) { r, l, f -> Triple(r, l, f) },
    ) { (p, focus), list, (game, details, mem), (rescanText, limit, free) ->
        companionUi(
            page = p,
            searchFocused = focus.first,
            filtersOpen = focus.second,
            downloads = list,
            browse = game,
            details = details,
            memory = mem,
            rescan = rescanText,
            limitKbs = limit.first,
            concurrent = limit.second,
            freeBytes = free,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompanionUi.Empty)

    /** The page on top, from the navigation ([CompanionNavBridge]). [id] is the game's id on a game's page. */
    fun onPage(route: String?, id: Long?) {
        this.route.value = route
        detailsId.value = if (pageOf(route) == CompanionPage.DETAILS) id else null
    }

    // CompanionReporter

    override fun gameFocused(row: BrowseRow) {
        selected.value = row
    }

    override fun resultsReplaced(ids: Set<Long>) {
        selected.update { row -> row?.takeIf { it.file.id in ids } }
    }

    override fun browseContext(searchFocused: Boolean, filtersOpen: Boolean) {
        browseFocus.value = searchFocused to filtersOpen
    }

    // CompanionSource

    override fun onForeground() = hiding.onForeground()

    override fun onBackground(recreating: Boolean) = hiding.onBackground(recreating)

    // CompanionActions

    override fun openDetails(id: Long) {
        _navRequests.tryEmit(CompanionRequest.OpenDetails(id))
    }

    override fun openDownloads() {
        _navRequests.tryEmit(CompanionRequest.OpenDownloads)
    }

    override fun hide() = hiding.hide()

    override fun act(file: DownloadableFileEntity, action: GameAction) {
        val key = DownloadKey.of(file)
        if (!stillApplies(action, download(key))) return
        when (action) {
            GameAction.DOWNLOAD, GameAction.DOWNLOAD_AGAIN -> downloadService.startDownload(file)
            GameAction.CANCEL -> downloadService.cancelDownload(key)
            GameAction.RETRY -> downloadService.retryDownload(key)
            GameAction.BUSY -> Unit
        }
    }

    override fun stop(key: DownloadKey) {
        // Stopping a finished download would mark it stopped: only what's still running or queued.
        if (stillApplies(GameAction.CANCEL, download(key))) downloadService.cancelDownload(key)
    }

    override fun retry(key: DownloadKey) = downloadService.retryDownload(key)

    override fun retryFailed() {
        downloadService.getDownloads().filter { it.status == DownloadStatus.FAILED }
            .forEach { downloadService.retryDownload(it.key) }
    }

    override fun showTab(detailsId: Long, tab: DetailsTab) {
        memory.update { it.copy(tabs = it.tabs + (detailsId to tab)) }
    }

    override fun listScrolled(detailsId: Long, tab: DetailsTab, firstVisible: Int) {
        memory.update { it.copy(starts = it.starts + ((detailsId to tab) to firstVisible)) }
    }

    private fun download(key: DownloadKey) = downloadService.getDownloads().firstOrNull { it.key == key }

    private suspend fun loadDetails(id: Long): DetailsFacts {
        val file = repository.file(id) ?: return DetailsFacts(id, null, emptyList())
        return DetailsFacts(id, loadFacts(file, countVersions = false), repository.versionRows(file).filter { it.file.id != id })
    }

    private suspend fun loadFacts(file: DownloadableFileEntity, countVersions: Boolean): GameFacts {
        val platform = locator.platformFor(file.consoleId)
        val label = platform?.shortName ?: consoleRepository.getConsoleById(file.consoleId)?.name ?: file.consoleId
        labels[file.consoleId] = label
        val root = settings.libraryRoot.first()
        val entries = repository.libraryEntries(file)
        val install = repository.install(file)
        return GameFacts(
            file = file,
            label = label,
            inLibrary = entries.isNotEmpty(),
            // As the game's page shows them: from the library root's own folder ("ROMs/...").
            firstPath = entries.firstOrNull()?.path?.substringAfter(root.substringBeforeLast('/') + "/"),
            addedOutside = entries.isNotEmpty() && install == null,
            targetHint = installHint.of(file, platform, root),
            otherVersions = if (countVersions) (repository.versionCount(file) - 1).coerceAtLeast(0) else 0,
            loaded = true,
        )
    }

    /** Free space in the library folder, or in shared storage when the folder isn't there (yet). */
    private suspend fun usableSpace(): Long {
        val root = File(settings.libraryRoot.first())
        val free = if (root.exists()) root.usableSpace else 0L
        @Suppress("DEPRECATION")
        return if (free > 0) free else Environment.getExternalStorageDirectory().usableSpace
    }

    private companion object {
        const val DOWNLOADS_SAMPLE_MS = 250L
        /** A held D-pad moves through many games: only the one it rests on is looked up. */
        const val SETTLE_MS = 150L
        const val FREE_SPACE_POLL_MS = 10_000L
    }
}
