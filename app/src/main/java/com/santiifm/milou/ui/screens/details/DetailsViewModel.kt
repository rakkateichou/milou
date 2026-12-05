package com.santiifm.milou.ui.screens.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.core.platform.Platform
import com.santiifm.milou.data.library.InstallTargetHint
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
import com.santiifm.milou.data.service.DownloadKey
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.data.service.key
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
    private val installHint: InstallTargetHint,
) : ViewModel() {
    private val id: Long = savedStateHandle.get<Long>("id") ?: -1L

    private val _state = MutableStateFlow(DetailsUiState())
    val state: StateFlow<DetailsUiState> = _state.asStateFlow()

    val downloads: StateFlow<Map<DownloadKey, DownloadItemModel>> = downloadService.downloads
        .map { list -> list.associateBy { it.key } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init {
        viewModelScope.launch { scanner.changes.collect { load() } }
    }

    private suspend fun load() {
        val file = repository.file(id) ?: run { _state.value = DetailsUiState(notFound = true); return }
        val platform = locator.platformFor(file.consoleId)
        val versions = repository.versions(file)
        val discs = discsOf(file, versions)
        val root = settings.libraryRoot.first()
        _state.value = DetailsUiState(
            file = file,
            consoleName = consoleRepository.getConsoleById(file.consoleId)?.name ?: file.consoleId,
            platform = platform,
            inLibrary = repository.libraryEntries(file),
            install = repository.install(file),
            versions = versions.filter { it.id != file.id },
            discs = discs,
            targetHint = installHint.of(file, platform, root),
            libraryRoot = root,
        )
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
            if (installer.uninstall(file)) downloadService.markRemoved(file)
            load()
        }
    }
}

/**
 * The discs of a multi-disc [file] among its [versions], in order. Each disc once, from [file]'s source when it has
 * the disc: a disc and its twin from the console's other source install to the same place ("All 6 discs" for 3).
 */
internal fun discsOf(file: DownloadableFileEntity, versions: List<DownloadableFileEntity>): List<DownloadableFileEntity> {
    val info = RomName.parse(file.leafName)
    if (info.disc <= 0) return emptyList()
    val base = RomName.multiDiscBaseName(info.baseName)
    val all = versions.filter { it.disc > 0 && RomName.multiDiscBaseName(it.name).equals(base, ignoreCase = true) }
    return DownloadKey.oneSourceEach(all, file.contentType).sortedBy { it.disc }
}
