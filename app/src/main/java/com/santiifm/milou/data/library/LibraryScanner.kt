package com.santiifm.milou.data.library

import android.util.Log
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists what is already in the ROM library, so the catalog can show "in library" and avoid duplicates.
 * Files match catalog entries by name ("Game (USA).zip" and "Game (USA).gba" are the same game), including
 * games kept in a folder of their own (bin/cue sets, multi-disc folders).
 */
@Singleton
class LibraryScanner @Inject constructor(
    private val locator: LibraryLocator,
    private val consoleDao: ConsoleDao,
    private val libraryDao: LibraryDao,
) {
    private val mutex = Mutex()
    private val _changes = MutableStateFlow(0L)
    /** Bumped after every scan, so screens can refresh "in library" badges. */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    suspend fun scanAll() = withContext(Dispatchers.IO) {
        if (!locator.hasAllFilesAccess()) return@withContext
        mutex.withLock {
            _scanning.value = true
            try {
                val root = locator.root()
                val consoles = consoleDao.getAllConsoles().first()
                for (console in consoles) scanLocked(console.id, root)
                libraryDao.retainConsoles(consoles.map { it.id })
            } catch (e: Exception) {
                Log.e(TAG, "Library scan failed: ${e.message}", e)
            } finally {
                _scanning.value = false
                _changes.value = System.currentTimeMillis()
            }
        }
    }

    suspend fun scanConsole(consoleId: String) = withContext(Dispatchers.IO) {
        if (!locator.hasAllFilesAccess()) return@withContext
        mutex.withLock {
            try {
                scanLocked(consoleId, locator.root())
            } catch (e: Exception) {
                Log.e(TAG, "Library scan of $consoleId failed: ${e.message}", e)
            }
            _changes.value = System.currentTimeMillis()
        }
    }

    private suspend fun scanLocked(consoleId: String, root: File) {
        val platform = locator.platformFor(consoleId)
        if (platform == null) {
            libraryDao.clearConsole(consoleId)
            return
        }
        val entries = ArrayList<LibraryEntryEntity>()
        collect(File(root, platform.id), consoleId, depth = 0, out = entries)
        libraryDao.replaceConsole(consoleId, entries)
    }

    private fun collect(dir: File, consoleId: String, depth: Int, out: MutableList<LibraryEntryEntity>) {
        val children = dir.listFiles() ?: return
        for (f in children) {
            val name = f.name
            if (name.startsWith(".")) continue
            if (f.isDirectory) {
                if (depth >= 2) continue
                // A game in a folder of its own counts under the folder's name too.
                out += LibraryEntryEntity(consoleId, RomName.nameKey(name), f.absolutePath, 0L, f.lastModified())
                collect(f, consoleId, depth + 1, out)
            } else {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in IGNORED_EXTENSIONS || name.equals("systeminfo.txt", ignoreCase = true)) continue
                out += LibraryEntryEntity(consoleId, RomName.parse(name).nameKey, f.absolutePath, f.length(), f.lastModified())
            }
        }
    }

    fun markChanged() {
        _changes.value = System.currentTimeMillis()
    }

    companion object {
        private const val TAG = "LibraryScanner"
        private val IGNORED_EXTENSIONS = setOf("txt", "nfo", "xml", "png", "jpg", "jpeg", "webp", "srm", "sav", "state", "cfg", "ini", "tmp")
    }
}
