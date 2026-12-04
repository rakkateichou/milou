package com.santiifm.milou.core.naming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RomNameTest {
    private fun has(info: RomInfo, flag: Int) = info.flags and flag != 0

    @Test
    fun `plain No-Intro name`() {
        val info = RomName.parse("Pokemon - Emerald Version (USA, Europe).zip")
        assertEquals("Pokemon - Emerald Version (USA, Europe)", info.baseName)
        assertEquals("zip", info.extension)
        assertEquals("Pokemon - Emerald Version", info.title)
        assertEquals(listOf("USA", "Europe"), info.regions)
        assertEquals(listOf("En"), info.languages)
        assertEquals(0, info.flags)
        assertEquals(0, info.disc)
        assertNull(info.revision)
    }

    @Test
    fun `title keeps no extension or trailing space (upstream kept both)`() {
        // milou showed "Aconcagua .7z": the catalog name kept the extension and a trailing space.
        val info = RomName.parse("Aconcagua (Japan) (Disc 1).7z")
        assertEquals("Aconcagua", info.title)
        assertEquals("Aconcagua (Japan) (Disc 1)", info.baseName)
        assertEquals(1, info.disc)
        assertEquals(listOf("Ja"), info.languages)
    }

    @Test
    fun `trailing article moves to the front for display only`() {
        val info = RomName.parse("Legend of Zelda, The - Majora's Mask 3D (USA) (En,Fr,Es) (Rev 1).3ds")
        assertEquals("Legend of Zelda, The - Majora's Mask 3D", info.title)
        assertEquals("The Legend of Zelda - Majora's Mask 3D", info.displayTitle)
        assertEquals(listOf("En", "Fr", "Es"), info.languages)
        assertEquals("Rev 1", info.revision)
        assertEquals("3ds", info.extension)
        assertEquals("legend of zelda, the - majora's mask 3d (usa) (en,fr,es) (rev 1)", info.nameKey)
    }

    @Test
    fun `display title without a subtitle`() {
        assertEquals("The Lion King", RomName.displayTitle("Lion King, The"))
        assertEquals("Die Siedler", RomName.displayTitle("Siedler, Die"))
        assertEquals("Final Fantasy IX", RomName.displayTitle("Final Fantasy IX"))
    }

    @Test
    fun `multi-disc with revision`() {
        val info = RomName.parse("Final Fantasy IX (USA) (Disc 3) (Rev 1).7z")
        assertEquals(3, info.disc)
        assertEquals("Rev 1", info.revision)
        assertEquals("Final Fantasy IX (USA) (Rev 1)", RomName.multiDiscBaseName(info.baseName))
    }

    @Test
    fun `lettered discs count from one`() {
        assertEquals(2, RomName.parse("Riven (USA) (Disc B).chd").disc)
    }

    @Test
    fun `fan translation in a RetroAchievements set is a hack`() {
        val info = RomName.parse("Ace Combat 3 - Electrosphere (Japan, Asia) (Es) (v1.1) (Tio Victor).m3u")
        assertEquals(listOf("Japan", "Asia"), info.regions)
        assertEquals(listOf("Es"), info.languages)
        assertTrue(has(info, RomFlags.HACK))
        assertEquals("m3u", info.extension)
    }

    @Test
    fun `official version number is not a hack`() {
        val info = RomName.parse("Super Mario 64 (Japan) (En) (v1.1).z64")
        assertFalse(has(info, RomFlags.HACK))
        assertEquals("v1.1", info.revision)
    }

    @Test
    fun `prerelease flags`() {
        assertTrue(has(RomName.parse("Bounty Arms (Jan 30, 1995 Prototype).rar"), RomFlags.PROTO))
        assertTrue(has(RomName.parse("Sonic (Japan) (Beta 2).zip"), RomFlags.BETA))
        assertTrue(has(RomName.parse("Kirby (USA) (Demo) (Kiosk).zip"), RomFlags.DEMO))
        assertTrue(has(RomName.parse("Kirby (Japan) (Taikenban).zip"), RomFlags.DEMO))
        assertTrue(has(RomName.parse("Thing (World) (Unl).zip"), RomFlags.UNLICENSED))
        assertTrue(has(RomName.parse("Thing (World) (Pirate).zip"), RomFlags.PIRATE))
        assertTrue(has(RomName.parse("Thing (USA) [b].zip"), RomFlags.BAD_DUMP))
        assertTrue(has(RomName.parse("Thing (USA) (Alt 2).zip"), RomFlags.ALT))
        assertTrue(has(RomName.parse("Metroid (USA) (Virtual Console).zip"), RomFlags.RERELEASE))
        assertTrue(has(RomName.parse("Metroid (USA) (Wii U Virtual Console).zip"), RomFlags.RERELEASE))
        assertTrue(has(RomName.parse("Contra (USA) (Contra Anniversary Collection).zip"), RomFlags.RERELEASE))
        assertTrue(has(RomName.parse("Zoop (USA) (Possible Proto).zip"), RomFlags.PROTO))
        assertTrue(has(RomName.parse("Mario Kart DS (USA) (Wi-Fi Kiosk).zip"), RomFlags.DEMO))
        assertTrue(has(RomName.parse("Ace Combat 3 - Electrosphere (T) (Disc 1).7z"), RomFlags.HACK))
        assertTrue(has(RomName.parse("Tales of Destiny (USA) (Undub).chd"), RomFlags.HACK))
    }

    @Test
    fun `RetroAchievements subsets`() {
        val info = RomName.parse("Pokemon - Crystal Version (Subset - Professor Oak Challenge).zip")
        assertTrue(has(info, RomFlags.SUBSET))
        assertEquals("Pokemon - Crystal Version", info.title)
        assertTrue(has(RomName.parse("Legend of Zelda, The - Majora's Mask (Exclusive Subset - 4th Day).zip"), RomFlags.SUBSET))
    }

    @Test
    fun `a single letter A is not an alternate dump`() {
        // "(A)" used to match a bogus "a" check; only "Alt" and "Alt N" are alternates.
        assertFalse(has(RomName.parse("Thing (USA) (A).zip"), RomFlags.ALT))
    }

    @Test
    fun `bios names`() {
        val info = RomName.parse("[BIOS] Game Boy Advance (World).zip")
        assertTrue(info.isBios)
        assertEquals("Game Boy Advance", info.title)
        assertTrue(RomName.parse("PlayStation (USA) (BIOS).zip").isBios)
        // Two BIOS entries that differ only by revision: the list shows the revision.
        assertEquals("Rev 1", RomName.parse("[BIOS] Nintendo Game Boy Advance - Game Boy Color Mode Boot ROM (World) (Rev 1).zip").revision)
        assertNull(RomName.parse("[BIOS] Nintendo Game Boy Advance - Game Boy Color Mode Boot ROM (World).zip").revision)
    }

    @Test
    fun `SNES enhancement chips are firmware, not games`() {
        val dsp = RomName.parse("DSP2 (World) (Enhancement Chip).zip")
        assertTrue(dsp.isBios)
        assertEquals("DSP2", dsp.title)
        assertTrue(RomName.parse("Super Game Boy SGB-CPU (World) (Enhancement Chip).zip").isBios)
        // The Super Game Boy cartridge itself is a game entry.
        assertFalse(RomName.parse("Super Game Boy (World) (Rev 2).zip").isBios)
    }

    @Test
    fun `tools and memory cards are not games`() {
        assertTrue(has(RomName.parse("ePSXe-2.0.5.msi"), RomFlags.NOT_A_GAME))
        assertTrue(has(RomName.parse("Mcd001.mcr"), RomFlags.NOT_A_GAME))
        assertTrue(has(RomName.parse("SNES Test Program (USA) (Test Program).zip"), RomFlags.NOT_A_GAME))
        assertFalse(has(RomName.parse("Pokemon Yellow (USA, Europe) (SGB Enhanced, GB Compatible).zip"), RomFlags.NOT_A_GAME))
        assertFalse(has(RomName.parse("Geometry Wars Portable (v0.7) (Victory Studio).pbp"), RomFlags.NOT_A_GAME))
    }

    @Test
    fun `names without groups or extension`() {
        val info = RomName.parse("Readme")
        assertEquals("Readme", info.title)
        assertEquals("", info.extension)
        assertEquals(emptyList<String>(), info.regions)
    }

    @Test
    fun `dotted titles keep their dots`() {
        val info = RomName.parse("Dr. Mario (Japan, USA) (Rev 1).nes")
        assertEquals("Dr. Mario", info.title)
        assertEquals(listOf("Japan", "USA"), info.regions)
    }

    @Test
    fun `region rank prefers USA, World, Europe, Japan`() {
        assertEquals(0, RomName.parse("A (USA).zip").regionRank)
        assertEquals(0, RomName.parse("A (Europe, USA).zip").regionRank)
        assertTrue(RomName.parse("A (World).zip").regionRank < RomName.parse("A (Japan).zip").regionRank)
        assertTrue(RomName.parse("A (Japan).zip").regionRank < RomName.parse("A (Korea).zip").regionRank)
        assertTrue(RomName.parse("A (Korea).zip").regionRank < RomName.parse("A.zip").regionRank)
    }
}
