package com.santiifm.milou.data.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.santiifm.milou.core.platform.Platform
import com.santiifm.milou.core.platform.PlatformCatalog
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where things go in the ROM library: its root folder and the platform folder of each console.
 */
@Singleton
class LibraryLocator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val consoleDao: ConsoleDao,
) {
    private object None

    private val platforms = ConcurrentHashMap<String, Any>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Forget cached folders when the user maps a console to another folder or the consoles change.
        scope.launch {
            combine(settings.platformOverrides, consoleDao.getAllConsoles()) { o, c -> o to c }.collect { platforms.clear() }
        }
    }

    suspend fun root(): File = File(settings.libraryRoot.first())

    /** Forget cached console folders now (after the user remaps one), rather than when the settings flow catches up. */
    fun forget() = platforms.clear()

    /** The library folder (platform) of a console, or null when it has none. */
    suspend fun platformFor(consoleId: String): Platform? {
        platforms[consoleId]?.let { return if (it === None) null else it as Platform }
        val name = consoleDao.getConsoleById(consoleId)?.name
        val override = settings.platformOverrides.first()[consoleId]
        val platform = PlatformCatalog.forConsole(consoleId, name, override)
        platforms[consoleId] = platform ?: None
        return platform
    }

    /** Whether Milou r can write anywhere in shared storage (needed to install into the library). */
    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Installs go into the library (rather than the plain download folder) when this is true. */
    suspend fun libraryModeActive(): Boolean = settings.libraryMode.first() && hasAllFilesAccess()

    /** Where files of consoles without a library folder go (rom packs and the like). */
    fun fallbackDir(consoleName: String): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Milou/" + consoleName.replace(Regex("""[\\/:*?"<>|]"""), "_"))
}
