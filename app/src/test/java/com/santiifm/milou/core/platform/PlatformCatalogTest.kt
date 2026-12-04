package com.santiifm.milou.core.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformCatalogTest {
    /** Every console milou ships (assets/consoles.json) and the ES-DE folder its games belong in. */
    private val shipped = mapOf(
        "nintendo_gameboy_advance" to "gba",
        "nintendo_gameboy_color" to "gbc",
        "nintendo_gameboy" to "gb",
        "nintendo_super_nintendo_entertainment_system" to "snes",
        "nintendo_nintendo_64" to "n64",
        "nintendo_nintendo_entertainment_system" to "nes",
        "nintendo_nintendo_ds" to "nds",
        "nintendo_nintendo_3ds" to "n3ds",
        "nintendo_gamecube" to "gc",
        "sony_playstation_portable" to "psp",
        "sony_playstation_2" to "ps2",
        "sony_playstation" to "psx",
        "sega_master_system" to "mastersystem",
        "sega_genesis" to "genesis",
        "sega_dreamcast" to "dreamcast",
        "sega_cd" to "segacd",
    )

    @Test
    fun `shipped consoles map to ES-DE folders, not milou's display names`() {
        // Upstream saved to folders like "Gameboy Advance" and "Playstation Portable", which no frontend scans.
        for ((consoleId, folder) in shipped) {
            assertEquals(consoleId, folder, PlatformCatalog.forConsole(consoleId)?.id)
        }
    }

    @Test
    fun `rom packs have no library folder`() {
        assertNull(PlatformCatalog.forConsole("rompacks_proper_romsets", "Proper Romsets"))
    }

    @Test
    fun `consoles added by hand are matched by name`() {
        assertEquals("genesis", PlatformCatalog.forConsole("sega_mega_drive", "Mega Drive")?.id)
        assertEquals("psx", PlatformCatalog.forConsole("custom_1", "PS1")?.id)
        assertEquals("wii", PlatformCatalog.forConsole("nintendo_wii")?.id)
        assertEquals("n3ds", PlatformCatalog.forConsole("x", "Nintendo 3DS")?.id)
        assertNull(PlatformCatalog.forConsole("acme_toaster", "Toaster"))
    }

    @Test
    fun `a folder picked by the user wins`() {
        assertEquals("megadrive", PlatformCatalog.forConsole("sega_genesis", override = "megadrive").let { it?.id })
        assertEquals("gba", PlatformCatalog.forConsole("sega_genesis", override = "GBA")?.id)
    }

    @Test
    fun `archive policy`() {
        assertEquals(ArchivePolicy.KEEP_ZIP, PlatformCatalog.GBA.archivePolicy)
        assertEquals(ArchivePolicy.EXTRACT, PlatformCatalog.N3DS.archivePolicy)
        assertEquals(ArchivePolicy.EXTRACT, PlatformCatalog.PSX.archivePolicy)
    }

    @Test
    fun `every platform with box art names its libretro system`() {
        assertEquals("Sega - Mega Drive - Genesis", PlatformCatalog.GENESIS.libretroSystem)
        assertEquals("Sony - PlayStation", PlatformCatalog.PSX.libretroSystem)
        assertNull(PlatformCatalog.SWITCH.libretroSystem)
    }
}
