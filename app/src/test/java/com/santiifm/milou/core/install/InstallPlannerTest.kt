package com.santiifm.milou.core.install

import com.santiifm.milou.core.platform.PlatformCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallPlannerTest {
    private fun entries(vararg names: String) = names.map { ArchiveEntry(it, 1000) }

    @Test
    fun `cartridge zips stay zipped where the emulators read zips`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.GBA, "Pokemon - Emerald Version (USA, Europe).zip",
            entries("Pokemon - Emerald Version (USA, Europe).gba"),
        )
        assertEquals(InstallPlan.Copy("gba/Pokemon - Emerald Version (USA, Europe).zip"), plan)
    }

    @Test
    fun `keep-zip can be turned off`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.GBA, "Pokemon - Emerald Version (USA, Europe).zip",
            entries("pokemon emerald.gba"), keepZip = false,
        )
        assertEquals(
            InstallPlan.Extract(mapOf("pokemon emerald.gba" to "gba/Pokemon - Emerald Version (USA, Europe).gba"), null),
            plan,
        )
    }

    @Test
    fun `single ROM is extracted and named after the archive`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.N3DS, "Legend of Zelda, The - Majora's Mask 3D (USA) (En,Fr,Es) (Rev 1).7z",
            entries("0123.3DS", "readme.txt"),
        )
        assertEquals(
            InstallPlan.Extract(
                mapOf("0123.3DS" to "n3ds/Legend of Zelda, The - Majora's Mask 3D (USA) (En,Fr,Es) (Rev 1).3ds"), null,
            ),
            plan,
        )
    }

    @Test
    fun `7z is extracted even on keep-zip platforms`() {
        val plan = InstallPlanner.plan(PlatformCatalog.SNES, "Chrono Trigger (USA).7z", entries("Chrono Trigger (USA).sfc"))
        assertEquals(InstallPlan.Extract(mapOf("Chrono Trigger (USA).sfc" to "snes/Chrono Trigger (USA).sfc"), null), plan)
    }

    @Test
    fun `bin and cue tracks go in a folder named after the game`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.PSX, "Metal Gear Solid - VR Missions (USA).7z",
            entries("Metal Gear Solid - VR Missions (USA).cue", "Metal Gear Solid - VR Missions (USA).bin"),
        ) as InstallPlan.Extract
        assertEquals("psx/Metal Gear Solid - VR Missions (USA)", plan.folder)
        assertEquals(
            setOf("psx/Metal Gear Solid - VR Missions (USA)/Metal Gear Solid - VR Missions (USA).cue",
                "psx/Metal Gear Solid - VR Missions (USA)/Metal Gear Solid - VR Missions (USA).bin"),
            plan.paths.toSet(),
        )
        assertEquals(
            "psx/Metal Gear Solid - VR Missions (USA)/Metal Gear Solid - VR Missions (USA).cue",
            InstallPlanner.launchFile(plan.paths),
        )
    }

    @Test
    fun `discs of one game share a folder and get a playlist`() {
        val d1 = InstallPlanner.plan(
            PlatformCatalog.PSX, "Final Fantasy IX (USA) (Disc 1) (Rev 1).7z",
            entries("Final Fantasy IX (USA) (Disc 1) (Rev 1).cue", "Final Fantasy IX (USA) (Disc 1) (Rev 1).bin"),
        ) as InstallPlan.Extract
        val d2 = InstallPlanner.plan(
            PlatformCatalog.PSX, "Final Fantasy IX (USA) (Disc 2) (Rev 1).7z",
            entries("Final Fantasy IX (USA) (Disc 2) (Rev 1).cue", "Final Fantasy IX (USA) (Disc 2) (Rev 1).bin"),
        ) as InstallPlan.Extract
        assertEquals("psx/Final Fantasy IX (USA) (Rev 1)", d1.folder)
        assertEquals(d1.folder, d2.folder)

        val launch = listOfNotNull(InstallPlanner.launchFile(d2.paths), InstallPlanner.launchFile(d1.paths))
        val m3u = InstallPlanner.m3uFor(PlatformCatalog.PSX, "Final Fantasy IX (USA) (Disc 2) (Rev 1)", launch)!!
        assertEquals("psx/Final Fantasy IX (USA) (Rev 1).m3u", m3u.path)
        assertEquals(
            listOf(
                "Final Fantasy IX (USA) (Rev 1)/Final Fantasy IX (USA) (Disc 1) (Rev 1).cue",
                "Final Fantasy IX (USA) (Rev 1)/Final Fantasy IX (USA) (Disc 2) (Rev 1).cue",
            ),
            m3u.lines,
        )
    }

    @Test
    fun `one disc alone gets no playlist unless asked`() {
        val one = listOf("psx/Game (USA)/Game (USA) (Disc 1).chd")
        assertNull(InstallPlanner.m3uFor(PlatformCatalog.PSX, "Game (USA) (Disc 1)", one))
        assertEquals(
            listOf("Game (USA)/Game (USA) (Disc 1).chd"),
            InstallPlanner.m3uFor(PlatformCatalog.PSX, "Game (USA) (Disc 1)", one, always = true)!!.lines,
        )
    }

    @Test
    fun `flat disc layout keeps discs next to the playlist`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.PSX, "Game (USA) (Disc 2).chd", discLayout = DiscLayout.FLAT,
        )
        assertEquals(InstallPlan.Copy("psx/Game (USA) (Disc 2).chd"), plan)
        val m3u = InstallPlanner.m3uFor(PlatformCatalog.PSX, "Game (USA) (Disc 2)", listOf("psx/Game (USA) (Disc 2).chd", "psx/Game (USA) (Disc 1).chd"))!!
        assertEquals(listOf("Game (USA) (Disc 1).chd", "Game (USA) (Disc 2).chd"), m3u.lines)
    }

    @Test
    fun `playlists of other games are not mixed in`() {
        val m3u = InstallPlanner.m3uFor(
            PlatformCatalog.PSX, "Game (USA) (Disc 1)",
            listOf("psx/Game (USA)/Game (USA) (Disc 1).chd", "psx/Game (USA)/Game (USA) (Disc 2).chd",
                "psx/Game (Europe)/Game (Europe) (Disc 1).chd", "psx/Game II (USA)/Game II (USA) (Disc 2).chd"),
        )!!
        assertEquals(2, m3u.lines.size)
    }

    @Test
    fun `bios files go to the bios folder`() {
        assertEquals(InstallPlan.Copy("bios/scph101.bin"), InstallPlanner.plan(PlatformCatalog.PSX, "scph101.bin"))
        assertEquals(InstallPlan.Copy("bios/SCPH1001.BIN"), InstallPlanner.plan(PlatformCatalog.PSX, "SCPH1001.BIN"))
        val gba = InstallPlanner.plan(PlatformCatalog.GBA, "[BIOS] Game Boy Advance (World).zip", entries("gba_bios.bin"))
        assertEquals(InstallPlan.Extract(mapOf("gba_bios.bin" to "bios/gba_bios.bin"), "bios"), gba)
        // SNES coprocessor firmware is loaded like a BIOS; in ROMs/snes a frontend would list it as a game.
        val dsp = InstallPlanner.plan(PlatformCatalog.SNES, "DSP1 (World) (Enhancement Chip).zip", entries("DSP1 (World) (Enhancement Chip).bin"))
        assertEquals(InstallPlan.Extract(mapOf("DSP1 (World) (Enhancement Chip).bin" to "bios/DSP1 (World) (Enhancement Chip).bin"), "bios"), dsp)
    }

    @Test
    fun `a downloaded playlist asks for its discs`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.PSX, "Ace Combat 3 - Electrosphere (Japan, Asia) (Es) (v1.1) (Tio Victor).m3u",
        )
        assertEquals(
            InstallPlan.Playlist(
                "psx/Ace Combat 3 - Electrosphere (Japan, Asia) (Es) (v1.1) (Tio Victor).m3u",
                "Ace Combat 3 - Electrosphere (Japan, Asia) (Es) (v1.1) (Tio Victor)",
            ),
            plan,
        )
        assertEquals(
            listOf("Ace Combat 3 (Disc 1).cue", "Ace Combat 3 (Disc 2).cue"),
            InstallPlanner.parseM3u("﻿#EXTM3U\r\nsub\\Ace Combat 3 (Disc 1).cue\r\n\r\nAce Combat 3 (Disc 2).cue\r\n"),
        )
    }

    @Test
    fun `consoles without a library folder fall back`() {
        assertEquals(InstallPlan.Unmapped, InstallPlanner.plan(null, "Pack.zip", entries("a.gba")))
    }

    @Test
    fun `colliding entry names are kept apart`() {
        val plan = InstallPlanner.plan(
            PlatformCatalog.DREAMCAST, "Game (USA).7z", entries("a/track01.bin", "b/track01.bin", "a/game.gdi"),
        ) as InstallPlan.Extract
        assertEquals(3, plan.paths.toSet().size)
        assertTrue(plan.paths.all { it.startsWith("dreamcast/Game (USA)/") })
    }

    @Test
    fun `names are made safe for shared storage`() {
        assertEquals("What_ The_ (USA)", InstallPlanner.safeName("What? The* (USA)."))
        assertEquals(
            InstallPlan.Copy("psp/Game_ Part 2 (USA).iso"),
            InstallPlanner.plan(PlatformCatalog.PSP, "Game: Part 2 (USA).iso"),
        )
    }
}
