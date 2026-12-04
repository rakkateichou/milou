package com.santiifm.milou.data.library

import android.content.Context
import android.util.Log
import com.google.gson.JsonParser
import com.santiifm.milou.core.covers.LibretroThumbnails
import com.santiifm.milou.core.covers.ThumbnailIndex
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Box art from libretro-thumbnails (no account or key needed).
 *
 * For each system it keeps the list of thumbnail names (two GitHub API calls, cached on disk for two weeks), so a
 * game whose exact No-Intro name has no box still gets the closest one (same title, best matching region) and the
 * grid doesn't ask for images that don't exist. Without the list (offline, rate limited) it tries the exact name.
 * The images themselves are cached by Coil.
 */
@Singleton
class CoverRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val locator: LibraryLocator,
) {
    private val indexes = ConcurrentHashMap<String, ThumbnailIndex>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val urls = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val dir get() = File(context.filesDir, "thumbnail-index").apply { mkdirs() }

    /** The box art URL for a catalog file ([baseName]: its name without extension), or null when there is none. */
    suspend fun coverUrl(consoleId: String, baseName: String): String? {
        val key = "$consoleId/$baseName"
        urls[key]?.let { return it.ifEmpty { null } }
        if (!LibretroThumbnails.wantsCover(baseName)) return null
        val system = locator.platformFor(consoleId)?.libretroSystem ?: return null
        val index = index(system)
        val name = if (index != null) LibretroThumbnails.bestMatch(baseName, index) else LibretroThumbnails.thumbnailName(baseName)
        val url = name?.let { LibretroThumbnails.githubUrl(system, it) }
        // Remember misses only when the list was there to say so.
        if (url != null || index != null) urls[key] = url ?: ""
        return url
    }

    private suspend fun index(system: String): ThumbnailIndex? {
        indexes[system]?.let { return it }
        val lock = locks.getOrPut(system) { Mutex() }
        return lock.withLock {
            indexes[system]?.let { return@withLock it }
            withContext(Dispatchers.IO) { loadIndex(system) }?.also { indexes[system] = it }
        }
    }

    private fun loadIndex(system: String): ThumbnailIndex? {
        val file = File(dir, LibretroThumbnails.repoName(system) + ".txt")
        val cached = file.takeIf { it.exists() }?.readLines()?.filter { it.isNotEmpty() }
        if (cached != null && System.currentTimeMillis() - file.lastModified() < MAX_AGE_MS) return ThumbnailIndex(cached)

        val lastFail = failedAt[system] ?: 0L
        if (System.currentTimeMillis() - lastFail > RETRY_AFTER_MS) {
            try {
                val names = fetchNames(system)
                file.writeText(names.joinToString("\n"))
                Log.i(TAG, "Thumbnail list for $system: ${names.size} box arts")
                return ThumbnailIndex(names)
            } catch (e: Exception) {
                failedAt[system] = System.currentTimeMillis()
                Log.w(TAG, "Could not load the thumbnail list for $system: ${e.message}")
            }
        }
        return cached?.let { ThumbnailIndex(it) }
    }

    private fun fetchNames(system: String): List<String> {
        val root = JsonParser.parseString(get(LibretroThumbnails.treeApiUrl(system))).asJsonObject
        val boxarts = root.getAsJsonArray("tree").map { it.asJsonObject }
            .firstOrNull { it.get("path")?.asString == "Named_Boxarts" }
            ?: throw IllegalStateException("No Named_Boxarts folder")
        val sha = boxarts.get("sha").asString
        val tree = JsonParser.parseString(get(LibretroThumbnails.treeApiUrl(system, sha))).asJsonObject
        return tree.getAsJsonArray("tree").mapNotNull { e ->
            e.asJsonObject.get("path")?.asString?.takeIf { it.endsWith(".png", ignoreCase = true) }?.dropLast(4)
        }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Milou-r")
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("HTTP $code for $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "CoverRepository"
        private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val RETRY_AFTER_MS = 10L * 60 * 1000
    }
}
