package com.santiifm.milou.core.install

import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.core.platform.ArchivePolicy
import com.santiifm.milou.core.platform.Platform

/** One file inside a downloaded archive. */
data class ArchiveEntry(val path: String, val size: Long)

/** Where the discs of a multi-disc game go. */
enum class DiscLayout {
    /** Discs in `<platform>/<Game>/`, the .m3u in `<platform>/`: the frontend lists the game once. */
    SUBFOLDER,
    /** Discs and the .m3u side by side in `<platform>/`. */
    FLAT,
}

/**
 * How one downloaded file is put into the library. All paths are relative to the library root (`ROMs/`) and use '/'.
 */
sealed interface InstallPlan {
    /** Every path this install creates or replaces (files, not folders), so it can be undone and shown. */
    val paths: List<String>

    /** Copy the downloaded file as it is. */
    data class Copy(val target: String) : InstallPlan {
        override val paths get() = listOf(target)
    }

    /** Unpack the archive; [entries] maps archive entry paths to target paths. Entries not listed are skipped. */
    data class Extract(val entries: Map<String, String>, val folder: String?) : InstallPlan {
        override val paths get() = entries.values.toList()
    }

    /** A downloaded .m3u: the discs it names are wanted; the app queues them and writes its own playlist. */
    data class Playlist(val playlistPath: String, val gameBaseName: String) : InstallPlan {
        override val paths get() = listOf(playlistPath)
    }

    /** No library folder for this console: the app falls back to its plain download folder. */
    data object Unmapped : InstallPlan {
        override val paths get() = emptyList<String>()
    }
}

/** The .m3u to (re)write after a disc of a multi-disc game is installed. */
data class M3uUpdate(val path: String, val lines: List<String>)

object InstallPlanner {
    const val BIOS_FOLDER = "bios"
    private val ARCHIVE_EXTENSIONS = setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "cab")
    private val JUNK_EXTENSIONS = setOf("txt", "nfo", "diz", "url", "htm", "html", "jpg", "jpeg", "png", "pdf", "sfv", "md5", "sha1", "db")
    private val ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001f]""")
    /** PlayStation BIOS dumps as they appear in PSX torrents (scph1001.bin...). */
    private val PSX_BIOS = Regex("""^scph[-_]?\d{3,5}[a-z]?\.bin$""", RegexOption.IGNORE_CASE)
    private val KNOWN_BIOS = Regex(
        """^(gba_bios|bios7|bios9|firmware|dc_boot|dc_flash|dc_bios|bios_cd_[uej]|syscard\d?|sega_101|mpr-\d+|ps2-?\d+.*)\.(bin|rom|pce|bios)$""",
        RegexOption.IGNORE_CASE,
    )

    fun isArchive(fileName: String) = fileName.substringAfterLast('.', "").lowercase() in ARCHIVE_EXTENSIONS

    fun isBios(fileName: String): Boolean {
        val name = fileName.substringAfterLast('/')
        return RomName.parse(name).isBios || PSX_BIOS.matches(name) || KNOWN_BIOS.matches(name)
    }

    /** A file or folder name that Android's shared storage accepts. */
    fun safeName(name: String): String =
        ILLEGAL.replace(name, "_").trim().trimEnd('.').ifEmpty { "_" }

    /**
     * @param fileName the catalog file name ("Final Fantasy IX (USA) (Disc 1) (Rev 1).7z")
     * @param entries the archive's entries when [fileName] is an archive, else ignored
     * @param keepZip whether this platform keeps single-ROM zips (defaults to the platform's policy)
     */
    fun plan(
        platform: Platform?,
        fileName: String,
        entries: List<ArchiveEntry> = emptyList(),
        keepZip: Boolean = platform?.archivePolicy == ArchivePolicy.KEEP_ZIP,
        discLayout: DiscLayout = DiscLayout.SUBFOLDER,
    ): InstallPlan {
        val name = safeName(fileName.substringAfterLast('/'))
        val info = RomName.parse(name)
        val archive = info.extension in ARCHIVE_EXTENSIONS
        val useful = entries.filter { !it.path.endsWith("/") && it.path.substringAfterLast('.', "").lowercase() !in JUNK_EXTENSIONS }

        if (isBios(name) || (archive && useful.isNotEmpty() && useful.all { isBios(it.path) })) {
            if (!archive) return InstallPlan.Copy("$BIOS_FOLDER/$name")
            return InstallPlan.Extract(
                useful.associate { it.path to "$BIOS_FOLDER/${safeName(leaf(it.path))}" }, BIOS_FOLDER,
            )
        }

        platform ?: return InstallPlan.Unmapped
        val root = platform.id

        if (info.extension == "m3u") {
            return InstallPlan.Playlist("$root/$name", info.baseName)
        }

        // The folder a multi-disc game's discs share, when this is one of them.
        val discFolder = if (platform.discBased && info.disc > 0 && discLayout == DiscLayout.SUBFOLDER) {
            "$root/${safeName(RomName.multiDiscBaseName(info.baseName))}"
        } else null

        if (!archive) return InstallPlan.Copy("${discFolder ?: root}/$name")

        if (keepZip && info.extension == "zip" && useful.size <= 1 && !platform.discBased) {
            return InstallPlan.Copy("$root/$name")
        }

        if (useful.isEmpty()) return InstallPlan.Extract(emptyMap(), null)

        if (useful.size == 1) {
            // One ROM inside: name it after the archive (the No-Intro name the catalog, frontends and
            // libretro-thumbnails know it by), keeping its own extension.
            val inner = leaf(useful.single().path)
            val ext = inner.substringAfterLast('.', "")
            val target = if (ext.isEmpty()) safeName(inner) else "${safeName(info.baseName)}.${ext.lowercase()}"
            return InstallPlan.Extract(mapOf(useful.single().path to "${discFolder ?: root}/$target"), discFolder)
        }

        // Several files (bin/cue tracks, gdi): they belong together in a folder named after the game.
        val folder = discFolder ?: "$root/${safeName(info.baseName)}"
        val taken = HashSet<String>()
        val mapped = useful.associate { e ->
            var leaf = safeName(leaf(e.path))
            if (!taken.add(leaf.lowercase())) {
                // Two entries with the same name in different archive folders: keep both.
                val dir = safeName(e.path.substringBeforeLast('/', "").replace('/', '_'))
                leaf = "${dir}_$leaf"
                taken.add(leaf.lowercase())
            }
            e.path to "$folder/$leaf"
        }
        return InstallPlan.Extract(mapped, folder)
    }

    /** The playable file of an install: what an .m3u should point at (the .cue of a bin/cue set, the .gdi...). */
    fun launchFile(paths: List<String>): String? {
        val byExt = paths.groupBy { it.substringAfterLast('.', "").lowercase() }
        for (ext in listOf("m3u", "cue", "gdi", "ccd", "mds", "chd", "iso", "cso", "pbp", "rvz", "gcz", "wbfs", "cdi", "toc")) {
            byExt[ext]?.minByOrNull { it.length }?.let { return it }
        }
        return paths.filterNot { it.substringAfterLast('.', "").lowercase() in setOf("bin", "img", "sub", "raw", "wav") }
            .minByOrNull { it.length } ?: paths.minByOrNull { it.length }
    }

    /**
     * The playlist for a multi-disc game once one of its discs is in: lists every disc of that game found in
     * [discFiles] (paths relative to the library root, from any earlier installs too), ordered by disc number.
     * Returns null for games with fewer than two discs present... unless an .m3u was asked for explicitly
     * ([always]), e.g. because a downloaded playlist named this game.
     */
    fun m3uFor(platform: Platform, gameBaseName: String, discFiles: List<String>, always: Boolean = false): M3uUpdate? {
        val base = RomName.multiDiscBaseName(gameBaseName)
        val discs = discFiles
            .filter { RomName.multiDiscBaseName(RomName.parse(leaf(it)).baseName).equals(base, ignoreCase = true) }
            .map { it to RomName.parse(leaf(it)).disc }
            .filter { it.second > 0 }
            .sortedWith(compareBy({ it.second }, { it.first }))
        if (discs.size < 2 && !always) return null
        if (discs.isEmpty()) return null
        val m3uPath = "${platform.id}/${safeName(base)}.m3u"
        val m3uDir = m3uPath.substringBeforeLast('/')
        val lines = discs.map { (path, _) -> path.removePrefix("$m3uDir/") }
        return M3uUpdate(m3uPath, lines)
    }

    /** Disc file names an .m3u refers to (without folders), ignoring comments and blank lines. */
    fun parseM3u(content: String): List<String> =
        content.lineSequence().map { it.trim().trimStart('﻿') }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { leaf(it.replace('\\', '/')) }
            .toList()

    private fun leaf(path: String) = path.replace('\\', '/').trimEnd('/').substringAfterLast('/')
}
