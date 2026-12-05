package com.santiifm.milou.store.catalog

import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.store.model.LibraryFile
import java.util.Locale

/**
 * Milou r: what the ROM library holds that isn't a store game (pure Kotlin): a homebrew like Apotris, a game the
 * catalog doesn't have, a version the owner renamed.
 *
 * The library scanner lists every file and folder two levels down, each folder also as an entry of its own. One item
 * here is a file or folder directly in the console's library folder, with everything under it. It is left out when
 * any of that belongs to a store game or is a system file the catalog knows (a BIOS) ([LibraryEntryMatch.matched]),
 * when it holds no bytes at all (an empty folder), and when it is an emulator's: a folder emulators keep in the ROM
 * folder (PPSSPP's `PSP`, Azahar's `states` and `sysdata`), or nothing but saves, save states and data files. A folder
 * two consoles install into is listed once, under the first.
 */
object LibraryOnly {
    fun files(entries: List<LibraryEntryMatch>): List<LibraryFile> {
        val byTop = HashMap<String, MutableList<LibraryEntryMatch>>()
        val consoleOf = HashMap<String, String>()
        for ((consoleId, ofConsole) in entries.groupBy { it.consoleId }.toSortedMap()) {
            val paths = ofConsole.mapTo(HashSet()) { it.path }
            for (entry in ofConsole) {
                val top = topOf(entry.path, paths)
                byTop.getOrPut(top) { ArrayList() } += entry
                consoleOf.putIfAbsent(top, consoleId)
            }
        }
        return byTop.mapNotNull { (top, under) ->
            if (under.any { it.matched }) return@mapNotNull null
            val consoleId = consoleOf.getValue(top)
            val own = under.filter { it.consoleId == consoleId } // another console's copies of the same paths
            val size = own.sumOf { it.size }
            if (size <= 0L) return@mapNotNull null
            val name = top.substringAfterLast('/')
            val isFolder = own.size > 1
            if (isFolder && name.lowercase(Locale.ROOT) in EMULATOR_FOLDERS) return@mapNotNull null
            if (own.filter { it.size > 0 }.all { DATA_EXTENSION.matches(extensionOf(it.path)) }) return@mapNotNull null
            LibraryFile(consoleId, name, titleOf(name, isFolder), top, size, isFolder)
        }.sortedWith(compareBy({ it.consoleId }, { it.title.lowercase(Locale.ROOT) }, { it.path }))
    }

    /** The highest folder above [path] that is a library entry itself, or [path]. */
    private fun topOf(path: String, paths: Set<String>): String {
        var top = path
        while (true) {
            val parent = top.substringBeforeLast('/', "")
            if (parent.isEmpty() || parent !in paths) return top
            top = parent
        }
    }

    private fun extensionOf(path: String): String =
        path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** Folders emulators make in a console's ROM folder, by name in lower case. */
    private val EMULATOR_FOLDERS = setOf(
        "psp", "states", "savestates", "saves", "sysdata", "cheats", "textures", "shaders", "screenshots", "memcards",
    )

    /** Saves, save states (Azahar `.cst`, PPSSPP `.ppst`, RetroArch `.state1`) and emulator data files. */
    private val DATA_EXTENSION = Regex("""sav|srm|dsv|eep|fla|rtc|mcr|mcd|cst|ppst|state\d*|st\d|ss\d|dat|ini|cfg|txt|nfo|log""")

    /** "Apotris.gba" is "Apotris"; a folder keeps the dots in its name ("Apotris-v4.1.0GBA"). */
    private fun titleOf(name: String, isFolder: Boolean): String {
        // RomName takes what follows the last dot as an extension; a one-letter stand-in keeps a folder's name whole.
        val info = RomName.parse(if (isFolder) "$name.d" else name)
        return info.displayTitle.ifBlank { name }
    }
}
