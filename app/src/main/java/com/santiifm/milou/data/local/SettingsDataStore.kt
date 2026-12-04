package com.santiifm.milou.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.santiifm.milou.util.Constants
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore by preferencesDataStore(name = Constants.SETTINGS_DATASTORE_NAME)

object SettingsKeys {
    val DOWNLOAD_DIRECTORY = stringPreferencesKey("download_directory")
    val SEPARATE_BY_CONSOLE = booleanPreferencesKey("separate_by_console")
    val LIMIT_SPEED = floatPreferencesKey("limit_speed")
    val AUTO_UNZIP = booleanPreferencesKey("auto_unzip")
    val CONCURRENT_DOWNLOADS = intPreferencesKey("concurrent_downloads")
    val CONSOLE_DOWNLOAD_DIRECTORIES = stringSetPreferencesKey("console_download_directories")

    // Milou r
    val LIBRARY_MODE = booleanPreferencesKey("r_library_mode")
    val LIBRARY_ROOT = stringPreferencesKey("r_library_root")
    val KEEP_ZIP = booleanPreferencesKey("r_keep_zip")
    val DISC_LAYOUT = stringPreferencesKey("r_disc_layout")
    val PLATFORM_OVERRIDES = stringSetPreferencesKey("r_platform_overrides")
    val BROWSE_FILTER = stringPreferencesKey("r_browse_filter")
    val BROWSE_GRID = booleanPreferencesKey("r_browse_grid")
    val ROMS_TREE_URI = stringPreferencesKey("r_roms_tree_uri")
}

/** Milou r: where the ES-DE style library lives unless the user picks another folder. */
const val DEFAULT_LIBRARY_ROOT = "/storage/emulated/0/ROMs"

@Singleton
class SettingsDataStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    val downloadDirectory: Flow<String> = context.dataStore.data.map { 
        it[SettingsKeys.DOWNLOAD_DIRECTORY] ?: "" 
    }
    val separateByConsole: Flow<Boolean> = context.dataStore.data.map { 
        it[SettingsKeys.SEPARATE_BY_CONSOLE] ?: false 
    }
    val limitSpeed: Flow<Float> = context.dataStore.data.map { 
        it[SettingsKeys.LIMIT_SPEED] ?: Float.POSITIVE_INFINITY 
    }
    val autoUnzip: Flow<Boolean> = context.dataStore.data.map { 
        it[SettingsKeys.AUTO_UNZIP] ?: true 
    }
    val concurrentDownloads: Flow<Int> = context.dataStore.data.map { 
        it[SettingsKeys.CONCURRENT_DOWNLOADS] ?: Constants.DEFAULT_CONCURRENT_DOWNLOADS 
    }
    val consoleDownloadDirectories: Flow<Map<String, String>> = context.dataStore.data.map { preferences ->
        (preferences[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] ?: emptySet()).associate {
            val (key, value) = it.split(":", limit = 2)
            key to value
        }
    }

    // Milou r
    val libraryMode: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.LIBRARY_MODE] ?: true }
    val libraryRoot: Flow<String> = context.dataStore.data.map {
        it[SettingsKeys.LIBRARY_ROOT]?.takeIf { root -> root.isNotBlank() } ?: DEFAULT_LIBRARY_ROOT
    }
    val keepZip: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.KEEP_ZIP] ?: true }
    val discLayout: Flow<String> = context.dataStore.data.map { it[SettingsKeys.DISC_LAYOUT] ?: "SUBFOLDER" }
    val platformOverrides: Flow<Map<String, String>> = context.dataStore.data.map { preferences ->
        (preferences[SettingsKeys.PLATFORM_OVERRIDES] ?: emptySet()).mapNotNull {
            val parts = it.split(":", limit = 2)
            if (parts.size == 2 && parts[1].isNotBlank()) parts[0] to parts[1] else null
        }.toMap()
    }
    val browseFilter: Flow<String> = context.dataStore.data.map { it[SettingsKeys.BROWSE_FILTER] ?: "" }
    val browseGrid: Flow<Boolean> = context.dataStore.data.map { it[SettingsKeys.BROWSE_GRID] ?: true }
    val romsTreeUri: Flow<String> = context.dataStore.data.map { it[SettingsKeys.ROMS_TREE_URI] ?: "" }

    suspend fun setLibraryMode(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.LIBRARY_MODE] = enabled }
    suspend fun setLibraryRoot(path: String) = context.dataStore.edit { it[SettingsKeys.LIBRARY_ROOT] = path.trim().trimEnd('/') }
    suspend fun setKeepZip(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.KEEP_ZIP] = enabled }
    suspend fun setDiscLayout(layout: String) = context.dataStore.edit { it[SettingsKeys.DISC_LAYOUT] = layout }
    suspend fun setPlatformOverride(consoleId: String, platformId: String) = context.dataStore.edit { settings ->
        val current = (settings[SettingsKeys.PLATFORM_OVERRIDES] ?: emptySet()).filterNot { it.startsWith("$consoleId:") }.toMutableSet()
        if (platformId.isNotBlank()) current.add("$consoleId:${platformId.trim()}")
        settings[SettingsKeys.PLATFORM_OVERRIDES] = current
    }
    suspend fun setBrowseFilter(encoded: String) = context.dataStore.edit { it[SettingsKeys.BROWSE_FILTER] = encoded }
    suspend fun setBrowseGrid(grid: Boolean) = context.dataStore.edit { it[SettingsKeys.BROWSE_GRID] = grid }
    suspend fun setRomsTreeUri(uri: String) = context.dataStore.edit { it[SettingsKeys.ROMS_TREE_URI] = uri }

    suspend fun updateDownloadDirectory(path: String) = context.dataStore.edit { it[SettingsKeys.DOWNLOAD_DIRECTORY] = path }
    suspend fun setSeparateByConsole(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.SEPARATE_BY_CONSOLE] = enabled }
    suspend fun setLimitSpeed(limit: Float) = context.dataStore.edit { it[SettingsKeys.LIMIT_SPEED] = limit}
    suspend fun setAutoUnzip(enabled: Boolean) = context.dataStore.edit { it[SettingsKeys.AUTO_UNZIP] = enabled }
    suspend fun setConcurrentDownloads(count: Int) = context.dataStore.edit { it[SettingsKeys.CONCURRENT_DOWNLOADS] = count }
    suspend fun updateConsoleDownloadDirectory(consoleId: String, path: String) {
        context.dataStore.edit { settings ->
            val currentDirs = settings[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] ?: emptySet()
            val newDirs = currentDirs.filterNot { it.startsWith("$consoleId:") }.toMutableSet()
            if (path.isNotEmpty()) {
                newDirs.add("$consoleId:$path")
            }
            settings[SettingsKeys.CONSOLE_DOWNLOAD_DIRECTORIES] = newDirs
        }
    }
}
