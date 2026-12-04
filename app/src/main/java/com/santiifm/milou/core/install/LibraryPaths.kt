package com.santiifm.milou.core.install

/** Paths of the ROM library that the settings let the user change. */
object LibraryPaths {
    /**
     * A console folder override as a single folder name under the library root: letters, digits, `-`, `_`, `.` and
     * spaces only, so it can't reach outside the library ("../x", "a/b"). Returns "" (the built-in folder) when
     * nothing usable is left.
     */
    fun sanitizeFolder(folder: String): String {
        val f = folder.trim().filter { it.isLetterOrDigit() || it in "-_ ." }.trim()
        return if (f.isEmpty() || f.all { it == '.' }) "" else f
    }

    /** The storage provider's document id of a path in primary shared storage ("primary:ROMs"), or null. */
    fun primaryDocId(path: String): String? {
        val p = path.trim().trimEnd('/')
        for (prefix in listOf("/storage/emulated/0", "/sdcard")) {
            if (p.startsWith("$prefix/")) return "primary:" + p.removePrefix("$prefix/")
        }
        return null
    }
}
