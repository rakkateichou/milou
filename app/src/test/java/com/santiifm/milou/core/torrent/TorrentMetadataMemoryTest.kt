package com.santiifm.milou.core.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentMetadataMemoryTest {
    @Test
    fun `a torrent's metadata is there for its next download`() {
        val memory = TorrentMetadataMemory<String>()
        memory.remember(GBA, "GBA set")

        assertEquals("GBA set", memory.recall(GBA))
        assertNull(memory.recall(NES))
    }

    @Test
    fun `past its capacity the least recently used torrent goes first`() {
        val memory = TorrentMetadataMemory<String>(capacity = 2)
        memory.remember(GBA, "GBA set")
        memory.remember(NES, "NES set")
        memory.recall(GBA) // downloaded from again

        memory.remember(SNES, "SNES set")

        assertEquals("GBA set", memory.recall(GBA))
        assertNull(memory.recall(NES))
        assertEquals("SNES set", memory.recall(SNES))
    }

    private companion object {
        const val GBA = "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val NES = "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        const val SNES = "magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"
    }
}
