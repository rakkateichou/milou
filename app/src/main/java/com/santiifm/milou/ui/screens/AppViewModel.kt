package com.santiifm.milou.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.service.DownloadService
import com.santiifm.milou.store.boot.StartupWork
import com.santiifm.milou.ui.companion.activeCount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Milou r: starts the app-wide start-up work, rescans the library on resume, and the downloads badge. */
@HiltViewModel
class AppViewModel @Inject constructor(
    downloadService: DownloadService,
    private val scanner: LibraryScanner,
    private val startupWork: StartupWork,
) : ViewModel() {
    /** Downloads running now; queued ones aren't counted. */
    val activeDownloads: StateFlow<Int> = downloadService.downloads
        .map(::activeCount)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Library scan, download queue and catalog bootstrap: [StartupWork] runs them once per process. */
    fun onStart() = startupWork.start()

    /** After the user comes back from granting storage access, or to a new activity of a running process. */
    fun rescan() {
        if (!startupWork.hasStarted) return // the first resume: the start-up work scans
        viewModelScope.launch { scanner.scanAll() }
    }
}
