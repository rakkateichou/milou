package com.santiifm.milou.data.library

import com.santiifm.milou.core.install.InstallPlanner
import com.santiifm.milou.core.platform.ArchivePolicy
import com.santiifm.milou.core.platform.Platform
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.leafName
import com.santiifm.milou.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Milou r: where a download goes, in a few words ("ROMs/gba/ — zip kept as is"), for a game's page and the
 * second-screen companion. [leaf] is the file's own name, [root] the library folder, [keepZip] the setting.
 */
fun installTargetHint(leaf: String, platform: Platform?, root: String, libraryActive: Boolean, keepZip: Boolean): String {
    if (!libraryActive) return "Library install is off or lacks storage access: goes to the download folder"
    val folder = File(root).name
    if (platform == null) return "No library folder for this console: goes to Download/Milou"
    if (InstallPlanner.isBios(leaf)) return "$folder/${InstallPlanner.BIOS_FOLDER}/"
    val archive = InstallPlanner.isArchive(leaf)
    val zipKept = keepZip && platform.archivePolicy == ArchivePolicy.KEEP_ZIP &&
        leaf.endsWith(".zip", ignoreCase = true) && !platform.discBased
    val how = when {
        leaf.endsWith(".m3u", ignoreCase = true) -> "downloads every disc of the playlist"
        !archive -> "copied as is"
        zipKept -> "zip kept as is (emulators read it)"
        else -> "extracted"
    }
    return "$folder/${platform.id}/ — $how"
}

/** [installTargetHint] with the current settings. */
@Singleton
class InstallTargetHint @Inject constructor(
    private val locator: LibraryLocator,
    private val settings: SettingsRepository,
) {
    suspend fun of(file: DownloadableFileEntity, platform: Platform?, root: String): String =
        installTargetHint(file.leafName, platform, root, locator.libraryModeActive(), settings.keepZip.first())
}
