package com.santiifm.milou.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.santiifm.milou.data.library.LibraryScanner
import com.santiifm.milou.data.model.DownloadStatus
import com.santiifm.milou.data.service.DownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Milou r: app-wide start-up work and the downloads badge. */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val downloadService: DownloadService,
    private val scanner: LibraryScanner,
) : ViewModel() {
    private var started = false

    val activeDownloads: StateFlow<Int> = downloadService.downloads
        .map { list -> list.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.UNZIPPING || it.status == DownloadStatus.COPYING } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun onStart() {
        if (started) return
        started = true
        viewModelScope.launch {
            scanner.scanAll()
            downloadService.restoreQueue()
        }
    }

    /** After the user comes back from granting storage access. */
    fun rescan() {
        if (!started) return // the first resume: onStart() scans
        viewModelScope.launch { scanner.scanAll() }
    }
}
