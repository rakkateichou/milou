package com.santiifm.milou.data.repository

import androidx.datastore.preferences.core.Preferences
import com.santiifm.milou.data.local.SettingsDataStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val settingsDataStore: SettingsDataStore
) : SettingsRepository {

    override val downloadDirectory: Flow<String> = settingsDataStore.downloadDirectory
    override val separateByConsole: Flow<Boolean> = settingsDataStore.separateByConsole
    override val limitSpeed: Flow<Float> = settingsDataStore.limitSpeed
    override val autoUnzip: Flow<Boolean> = settingsDataStore.autoUnzip
    override val concurrentDownloads: Flow<Int> = settingsDataStore.concurrentDownloads
    override val consoleDownloadDirectories: Flow<Map<String, String>> = settingsDataStore.consoleDownloadDirectories

    override suspend fun updateDownloadDirectory(path: String): Preferences {
        return settingsDataStore.updateDownloadDirectory(path)
    }

    override suspend fun setSeparateByConsole(enabled: Boolean): Preferences {
        return settingsDataStore.setSeparateByConsole(enabled)
    }

    override suspend fun setLimitSpeed(limit: Float): Preferences {
        return settingsDataStore.setLimitSpeed(limit)
    }

    override suspend fun setAutoUnzip(enabled: Boolean): Preferences {
        return settingsDataStore.setAutoUnzip(enabled)
    }

    override suspend fun setConcurrentDownloads(count: Int): Preferences {
        return settingsDataStore.setConcurrentDownloads(count)
    }

    override suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String) {
        settingsDataStore.updateConsoleDownloadDirectory(consoleId, path)
    }

    override val libraryMode: Flow<Boolean> = settingsDataStore.libraryMode
    override val libraryRoot: Flow<String> = settingsDataStore.libraryRoot
    override val keepZip: Flow<Boolean> = settingsDataStore.keepZip
    override val discLayout: Flow<String> = settingsDataStore.discLayout
    override val platformOverrides: Flow<Map<String, String>> = settingsDataStore.platformOverrides
    override val browseFilter: Flow<String> = settingsDataStore.browseFilter
    override val browseGrid: Flow<Boolean> = settingsDataStore.browseGrid
    override val romsTreeUri: Flow<String> = settingsDataStore.romsTreeUri

    override suspend fun setLibraryMode(enabled: Boolean) { settingsDataStore.setLibraryMode(enabled) }
    override suspend fun setLibraryRoot(path: String) { settingsDataStore.setLibraryRoot(path) }
    override suspend fun setKeepZip(enabled: Boolean) { settingsDataStore.setKeepZip(enabled) }
    override suspend fun setDiscLayout(layout: String) { settingsDataStore.setDiscLayout(layout) }
    override suspend fun setPlatformOverride(consoleId: String, platformId: String) { settingsDataStore.setPlatformOverride(consoleId, platformId) }
    override suspend fun setBrowseFilter(encoded: String) { settingsDataStore.setBrowseFilter(encoded) }
    override suspend fun setBrowseGrid(grid: Boolean) { settingsDataStore.setBrowseGrid(grid) }
    override suspend fun setRomsTreeUri(uri: String) { settingsDataStore.setRomsTreeUri(uri) }
}
