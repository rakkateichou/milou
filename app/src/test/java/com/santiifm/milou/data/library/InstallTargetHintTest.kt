package com.santiifm.milou.data.library

import com.santiifm.milou.core.platform.PlatformCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "Installs to" line, as the game's page printed it before it moved here (and the companion prints it now). */
class InstallTargetHintTest {
    private val root = "/storage/emulated/0/ROMs"

    private fun hint(leaf: String, platform: com.santiifm.milou.core.platform.Platform? = PlatformCatalog.GBA, active: Boolean = true, keepZip: Boolean = true) =
        installTargetHint(leaf, platform, root, active, keepZip)

    @Test
    fun `library off or without access`() {
        assertEquals(
            "Library install is off or lacks storage access: goes to the download folder",
            hint("Game (USA).zip", active = false),
        )
    }

    @Test
    fun `console without a library folder`() {
        assertEquals("No library folder for this console: goes to Download/Milou", hint("Pack.zip", platform = null))
    }

    @Test
    fun bios() {
        assertEquals("ROMs/bios/", hint("gba_bios.bin"))
        assertEquals("ROMs/bios/", hint("scph1001.bin", PlatformCatalog.PSX))
    }

    @Test
    fun playlist() {
        assertEquals("ROMs/psx/ — downloads every disc of the playlist", hint("Game (USA).m3u", PlatformCatalog.PSX))
    }

    @Test
    fun `not an archive`() {
        assertEquals("ROMs/gba/ — copied as is", hint("Game (USA).gba"))
    }

    @Test
    fun `zip kept for cartridge systems`() {
        assertEquals("ROMs/gba/ — zip kept as is (emulators read it)", hint("Game (USA).zip"))
    }

    @Test
    fun extracted() {
        assertEquals("ROMs/gba/ — extracted", hint("Game (USA).zip", keepZip = false))
        assertEquals("ROMs/gba/ — extracted", hint("Game (USA).7z"))
        assertEquals("ROMs/psx/ — extracted", hint("Game (USA).zip", PlatformCatalog.PSX))
        assertEquals("ROMs/n64/ — extracted", hint("Game (USA).zip", PlatformCatalog.N64))
    }
}
