package com.santiifm.milou.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TorrentCacheTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `the emptied tree goes, up to the cache folder`() {
        val root = tmp.newFolder("torrent_data")
        val leaf = File(root, "Minerva_Myrient/RetroAchievements/RA - Nintendo Game Boy Advance").apply { mkdirs() }
        TorrentCache.pruneEmptyDirs(leaf, root)
        assertTrue(root.isDirectory)
        assertEquals(0, root.list()!!.size)
    }

    @Test
    fun `folders still in use stay`() {
        val root = tmp.newFolder("torrent_data")
        val ra = File(root, "Minerva_Myrient/RetroAchievements").apply { mkdirs() }
        val gba = File(ra, "RA - Nintendo Game Boy Advance").apply { mkdirs() }
        val nes = File(ra, "RA - Nintendo Entertainment System").apply { mkdirs() }
        File(nes, "Another download.zip").writeText("x")
        TorrentCache.pruneEmptyDirs(gba, root)
        assertFalse(gba.exists())
        assertTrue("a sibling download is still there", nes.isDirectory && ra.isDirectory)
    }

    @Test
    fun `never above the root, and nothing for paths outside it`() {
        val root = tmp.newFolder("cache", "torrent_data")
        val outside = tmp.newFolder("elsewhere")
        TorrentCache.pruneEmptyDirs(root, root)
        TorrentCache.pruneEmptyDirs(outside, root)
        TorrentCache.pruneEmptyDirs(null, root)
        assertTrue(root.isDirectory && outside.isDirectory)
    }
}
