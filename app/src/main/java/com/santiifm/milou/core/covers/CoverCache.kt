package com.santiifm.milou.core.covers

import java.io.File

/**
 * Milou r: the folder box art is cached in on disk.
 *
 * Before 1.0.5-r.13 Coil stored libretro-thumbnails' symlinks (a short text holding the target's name) as if they
 * were covers. A disk-cache hit never reaches [LibretroSymlinkInterceptor], so those covers stayed blank after the
 * fix. A new folder drops every entry cached by older versions, once; the covers are fetched again as they're shown.
 */
object CoverCache {
    const val DIR = "covers-v2"

    /** Folders older versions cached covers in. */
    private val LEGACY = listOf("covers")

    fun directory(cacheDir: File): File = File(cacheDir, DIR)

    /** Deletes the folders older versions cached covers in. Blocking: call it off the main thread. */
    fun removeLegacy(cacheDir: File) {
        for (name in LEGACY) File(cacheDir, name).deleteRecursively()
    }
}
