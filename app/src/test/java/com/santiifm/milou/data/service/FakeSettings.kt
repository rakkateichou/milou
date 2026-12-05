package com.santiifm.milou.data.service

import androidx.datastore.preferences.core.emptyPreferences
import com.santiifm.milou.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** The settings in memory: library mode on, into [roms]. */
internal class FakeSettings(roms: File) : SettingsRepository {
    override val downloadDirectory = MutableStateFlow("")
    override val separateByConsole = MutableStateFlow(true)
    override val limitSpeed = MutableStateFlow(Float.POSITIVE_INFINITY)
    override val autoUnzip = MutableStateFlow(true)
    override val concurrentDownloads = MutableStateFlow(3)
    override val consoleDownloadDirectories = MutableStateFlow(emptyMap<String, String>())

    override suspend fun updateDownloadDirectory(path: String) = emptyPreferences()
    override suspend fun setSeparateByConsole(enabled: Boolean) = emptyPreferences()
    override suspend fun setLimitSpeed(limit: Float) = emptyPreferences()
    override suspend fun setAutoUnzip(enabled: Boolean) = emptyPreferences()
    override suspend fun setConcurrentDownloads(count: Int) = emptyPreferences()
    override suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String) {}

    override val libraryMode = MutableStateFlow(true)
    override val libraryRoot = MutableStateFlow(roms.absolutePath)
    override val keepZip = MutableStateFlow(true)
    override val discLayout = MutableStateFlow("SUBFOLDER")
    override val platformOverrides = MutableStateFlow(emptyMap<String, String>())
    override val browseFilter = MutableStateFlow("")
    override val browseGrid = MutableStateFlow(true)
    override val romsTreeUri = MutableStateFlow("")

    override suspend fun setLibraryMode(enabled: Boolean) {}
    override suspend fun setLibraryRoot(path: String) {}
    override suspend fun setKeepZip(enabled: Boolean) {}
    override suspend fun setDiscLayout(layout: String) {}
    override suspend fun setPlatformOverride(consoleId: String, platformId: String) {}
    override suspend fun setBrowseFilter(encoded: String) {}
    override suspend fun setBrowseGrid(grid: Boolean) {}
    override suspend fun setRomsTreeUri(uri: String) {}
}
