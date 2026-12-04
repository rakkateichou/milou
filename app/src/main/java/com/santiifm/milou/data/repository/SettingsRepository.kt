package com.santiifm.milou.data.repository

import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val downloadDirectory: Flow<String>
    val separateByConsole: Flow<Boolean>
    val limitSpeed: Flow<Float>
    val autoUnzip: Flow<Boolean>
    val concurrentDownloads: Flow<Int>
    val consoleDownloadDirectories: Flow<Map<String, String>>

    suspend fun updateDownloadDirectory(path: String): Preferences
    suspend fun setSeparateByConsole(enabled: Boolean): Preferences
    suspend fun setLimitSpeed(limit: Float): Preferences
    suspend fun setAutoUnzip(enabled: Boolean): Preferences
    suspend fun setConcurrentDownloads(count: Int): Preferences
    suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String)

    // Milou r: the ROM library
    val libraryMode: Flow<Boolean>
    val libraryRoot: Flow<String>
    val keepZip: Flow<Boolean>
    val discLayout: Flow<String>
    val platformOverrides: Flow<Map<String, String>>
    val browseFilter: Flow<String>
    val browseGrid: Flow<Boolean>
    val romsTreeUri: Flow<String>

    suspend fun setLibraryMode(enabled: Boolean)
    suspend fun setLibraryRoot(path: String)
    suspend fun setKeepZip(enabled: Boolean)
    suspend fun setDiscLayout(layout: String)
    suspend fun setPlatformOverride(consoleId: String, platformId: String)
    suspend fun setBrowseFilter(encoded: String)
    suspend fun setBrowseGrid(grid: Boolean)
    suspend fun setRomsTreeUri(uri: String)
}
