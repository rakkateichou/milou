package com.santiifm.milou.core.covers

import coil3.disk.DiskCache
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Before the symlink fix Coil cached libretro-thumbnails' symlink texts as covers, and a cache hit never goes through
 * [LibretroSymlinkInterceptor]: on the Thor, Ace Combat X, Burnout Legends, Brandish... stayed blank after updating.
 */
class CoverCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val daxter = "https://raw.githubusercontent.com/libretro-thumbnails/Sony_-_PlayStation_Portable/master/" +
        "Named_Boxarts/Daxter%20(USA)%20(En%2CFr%2CDe%2CEs%2CIt).png"

    private fun cache(dir: File) = DiskCache.Builder().directory(dir.toOkioPath()).maxSizeBytes(1024 * 1024).build()

    private fun DiskCache.put(key: String, text: String) {
        val editor = openEditor(key)!!
        fileSystem.write(editor.data) { writeUtf8(text) }
        editor.commit()
    }

    @Test
    fun `a symlink text cached by an older version isn't served again`() {
        val cacheDir = tmp.root
        // What 1.0.5-r.12 left behind: the link's text stored as Daxter's cover (closed, as by the old app's exit).
        cache(File(cacheDir, "covers")).run { put(daxter, "Daxter (USA).png"); shutdown() }

        CoverCache.removeLegacy(cacheDir)
        val covers = cache(CoverCache.directory(cacheDir))

        assertNull(covers.openSnapshot(daxter))
        assertFalse(File(cacheDir, "covers").exists())
    }

    @Test
    fun `covers cached by this version and the download folders are kept`() {
        val cacheDir = tmp.root
        cache(CoverCache.directory(cacheDir)).put(daxter, "PNG")
        File(cacheDir, "torrent_data").mkdirs()

        CoverCache.removeLegacy(cacheDir)

        assertNotNull(cache(CoverCache.directory(cacheDir)).openSnapshot(daxter)?.also { it.close() })
        assertTrue(File(cacheDir, "torrent_data").isDirectory)
    }
}
