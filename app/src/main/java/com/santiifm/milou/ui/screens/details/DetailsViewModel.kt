package com.santiifm.milou.ui.screens.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.core.install.InstallPlanner
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.core.platform.ArchivePolicy
import com.santiifm.milou.core.platform.Platform
import com.santiifm.milou.data.library.LibraryInstaller
import com.santiifm.milou.data.library.LibraryLocator
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.model.DownloadItemModel
import com.santiifm.milou.data.repository.BrowseRepository
import com.santiifm.milou.data.repository.ConsoleRepository
import com.santiifm.milou.data.repository.SettingsRepository
import com.santiifm.milou.data.service.DownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class DetailsUiState(
    val file: DownloadableFileEntity? = null,
    val consoleName: String = "",
    val platform: Platform? = null,
    val inLibrary: List<LibraryEntryEntity> = emptyList(),
    val install: InstallEntity? = null,
    val versions: List<DownloadableFileEntity> = emptyList(),
    /** Every disc of this game (same name apart from the disc), when it has several. */
    val discs: List<DownloadableFileEntity> = emptyList(),
    val targetHint: String = "",
    val libraryRoot: String = "",
    val notFound: Boolean = false,
)

@HiltViewModel
class DetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: BrowseRepository,
    private val consoleRepository: ConsoleRepository,
    private val downloadService: DownloadService,
    private val installer: LibraryInstaller,
    private val locator: LibraryLocator,
    private val scanner: LibraryScanner,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val id: Long = savedStateHandle.get<Long>("id") ?: -1L

    private val _state = MutableStateFlow(DetailsUiState())
    val state: StateFlow<DetailsUiState> = _state.asStateFlow()

    val downloads: StateFlow<Map<String, DownloadItemModel>> = downloadService.downloads
        .map { list -> list.associateBy { it.fileName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        viewModelScope.launch { scanner.changes.collect { load() } }
    }

    private suspend fun load() {
        val file = repository.file(id) ?: run { _state.value = DetailsUiState(notFound = true); return }
        val platform = locator.platformFor(file.consoleId)
        val versions = repository.versions(file)
        val info = RomName.parse(file.leafName)
        val discs = if (info.disc > 0) {
            val base = RomName.multiDiscBaseName(info.baseName)
            versions.filter { it.disc > 0 && RomName.multiDiscBaseName(it.name).equals(base, ignoreCase = true) }.sortedBy { it.disc }
        } else emptyList()
        val root = settings.libraryRoot.first()
        _state.value = DetailsUiState(
            file = file,
            consoleName = consoleRepository.getConsoleById(file.consoleId)?.name ?: file.consoleId,
            platform = platform,
            inLibrary = repository.libraryEntries(file),
            install = repository.install(file),
            versions = versions.filter { it.id != file.id },
            discs = discs,
            targetHint = targetHint(file, platform, root),
            libraryRoot = root,
        )
    }

    private suspend fun targetHint(file: DownloadableFileEntity, platform: Platform?, root: String): String {
        if (!locator.libraryModeActive()) return "Library install is off or lacks storage access: goes to the download folder"
        val folder = File(root).name
        if (platform == null) return "No library folder for this console: goes to Download/Milou"
        val leaf = file.leafName
        if (InstallPlanner.isBios(leaf)) return "$folder/${InstallPlanner.BIOS_FOLDER}/"
        val archive = InstallPlanner.isArchive(leaf)
        val keepZip = settings.keepZip.first() && platform.archivePolicy == ArchivePolicy.KEEP_ZIP &&
            leaf.endsWith(".zip", ignoreCase = true) && !platform.discBased
        val how = when {
            leaf.endsWith(".m3u", ignoreCase = true) -> "downloads every disc of the playlist"
            !archive -> "copied as is"
            keepZip -> "zip kept as is (emulators read it)"
            else -> "extracted"
        }
        return "$folder/${platform.id}/ — $how"
    }

    fun download() {
        val file = _state.value.file ?: return
        downloadService.startDownload(file)
    }

    fun downloadAllDiscs() {
        val discs = _state.value.discs
        val inLibrary = _state.value.inLibrary.isNotEmpty()
        discs.forEach { disc ->
            if (disc.id != _state.value.file?.id || !inLibrary) downloadService.startDownload(disc)
        }
    }

    fun uninstall() {
        val file = _state.value.file ?: return
        viewModelScope.launch {
            if (installer.uninstall(file)) downloadService.markRemoved(file.fileName)
            load()
        }
    }
}
