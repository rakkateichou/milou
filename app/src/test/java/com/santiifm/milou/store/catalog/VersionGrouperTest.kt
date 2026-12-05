package com.santiifm.milou.store.catalog

import com.santiifm.milou.store.catalog.CatalogFixtures.FF7
import com.santiifm.milou.store.catalog.CatalogFixtures.FF7_USA_SIZE
import com.santiifm.milou.store.catalog.CatalogFixtures.GAME
import com.santiifm.milou.store.catalog.CatalogFixtures.GB
import com.santiifm.milou.store.catalog.CatalogFixtures.MISC
import com.santiifm.milou.store.catalog.CatalogFixtures.RA
import com.santiifm.milou.store.catalog.CatalogFixtures.file
import com.santiifm.milou.store.model.GameVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionGrouperTest {
    private fun group(vararg names: String, source: String = GAME): GameVersions =
        VersionGrouper.group(names.map { file(it, 1_000, source, GB) })

    @Test
    fun `Final Fantasy VII is one USA version of three discs and 1,38 GB`() {
        val grouped = VersionGrouper.group(FF7.map { (name, size, source) -> file(name, size, source) })

        assertEquals("one version", 1, grouped.versions.size)
        val usa = grouped.default!!
        assertEquals("Final Fantasy VII (USA)", usa.key)
        assertEquals("USA", usa.label)
        assertEquals(listOf("USA"), usa.regions)
        assertEquals("all three discs, not disc 1 at 483 MB", FF7_USA_SIZE, usa.size)
        assertEquals(listOf(1, 2, 3), usa.discs.map { it.disc })
        assertEquals("the GAME set's files, not the RetroAchievements twin's", GAME, usa.source)
        assertTrue(usa.files.all { it.fileExtension == "7z" })
        assertTrue("RetroAchievements has the same version", usa.hasAchievements)
        // The translation, the RetroAchievements-only patch and the subsets are other files.
        assertEquals(
            listOf(
                "Final Fantasy VII (USA) (Pt) (v0.95) (Cetranslators)",
                "Final Fantasy VII (USA) (Spirit Bug Fix)",
                "Final Fantasy VII (Subset - Bonus)",
                "Final Fantasy VII (Subset - Bonus) (Spirit Bug Fix)",
                "Final Fantasy VII (Subset - LLNIIENACMO)",
                "Final Fantasy VII (Subset - Solo Lowest Level Party)",
                "Final Fantasy VII (T)",
            ).sorted(),
            grouped.others.map { it.key }.sorted(),
        )
    }

    @Test
    fun `a GAME file and its RetroAchievements twin are one version`() {
        val grouped = VersionGrouper.group(
            listOf(
                file("Adventure Island (USA, Europe).zip", 76_172, GAME, GB),
                file("Adventure Island (USA, Europe).zip", 76_172, RA, GB),
            )
        )

        assertEquals(1, grouped.versions.size)
        assertEquals(0, grouped.others.size)
        val version = grouped.default!!
        assertEquals("USA, Europe", version.label)
        assertEquals(GAME, version.source)
        assertEquals(76_172L, version.size)
        assertEquals(1, version.files.size)
        assertTrue(version.hasAchievements)
    }

    @Test
    fun `demos and betas go behind the other files`() {
        val grouped = group("Wario Land (USA).zip", "Wario Land (USA) (Demo).zip", "Wario Land (Europe) (Beta).zip")

        assertEquals(listOf("Wario Land (USA)"), grouped.versions.map { it.key })
        assertEquals(listOf("Wario Land (Europe) (Beta)", "Wario Land (USA) (Demo)").sorted(), grouped.others.map { it.key }.sorted())
        assertFalse(grouped.default!!.hasAchievements)
    }

    @Test
    fun `bad dumps, alternates, pirates and debug builds go behind the other files`() {
        val grouped = group("Q (USA).zip", "Q (USA) [b].zip", "Q (USA) (Alt).zip", "Q (USA) (Pirate).zip", "Q (USA) (Debug).zip")

        assertEquals(listOf("Q (USA)"), grouped.versions.map { it.key })
        assertEquals(
            listOf("Q (USA) (Alt)", "Q (USA) (Debug)", "Q (USA) (Pirate)", "Q (USA) [b]"),
            grouped.others.map { it.key }.sorted(),
        )
    }

    @Test
    fun `a RetroAchievements-only title offers its sets, and its subsets go behind the other files`() {
        val grouped = group("R (USA).chd", "R (USA) (Subset - Bonus).chd", source = RA)

        assertEquals(listOf("R (USA)"), grouped.versions.map { it.key })
        assertEquals(listOf("R (USA) (Subset - Bonus)"), grouped.others.map { it.key })
    }

    @Test
    fun `a USA version is the default whenever there is one`() {
        val pool = listOf(
            "Z (Japan).zip", "Z (Europe).zip", "Z (World).zip", "Z (USA) (Rev 1).zip", "Z (USA).zip",
            "Z (USA) (Virtual Console).zip", "Z (USA) (Beta).zip", "Z (Japan, USA).zip", "Z (USA) (Demo).zip",
            "Z (Japan) (Rev 2).zip",
        )
        for (mask in 1 until (1 shl pool.size)) {
            val names = pool.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            val grouped = group(*names.toTypedArray())
            val anyUsa = grouped.versions.any { "USA" in it.regions }
            if (anyUsa) assertTrue("$names: ${grouped.default?.key}", "USA" in grouped.default!!.regions)
        }
    }

    @Test
    fun `the default is an original before a re-release, then the newest revision`() {
        assertEquals("Z (USA) (Rev 1)", group("Z (USA).zip", "Z (USA) (Rev 1).zip", "Z (USA) (Virtual Console).zip").default!!.key)
        assertEquals("Z (USA)", group("Z (Japan).zip", "Z (USA) (Virtual Console).zip", "Z (USA).zip").default!!.key)
        assertEquals("Z (USA) (Virtual Console)", group("Z (Japan).zip", "Z (USA) (Virtual Console).zip").default!!.key)
        assertEquals("Z (World)", group("Z (Japan).zip", "Z (World).zip", "Z (Europe).zip").default!!.key)
    }

    @Test
    fun `versions are labelled by region, then by revision or the rest of the name`() {
        val grouped = group(
            "Z (USA).zip", "Z (USA) (Rev 1).zip", "Z (Europe) (En,Fr,De).zip", "Z (Europe) (En,Es,It).zip",
            "Z (Japan).zip", "Z (USA) (Virtual Console).zip",
        )
        assertEquals(
            listOf("USA (Rev 1)", "USA", "USA (Virtual Console)", "Europe (En,Es,It)", "Europe (En,Fr,De)", "Japan"),
            grouped.versions.map { it.label },
        )
        assertEquals(listOf("Japan, USA"), group("Z (Japan, USA).zip").versions.map { it.label })
        // The revision alone tells these apart: their languages are the same.
        assertEquals(
            listOf("Europe (Rev 1)", "Europe"),
            group("Z (Europe) (En,Fr,De).zip", "Z (Europe) (En,Fr,De) (Rev 1).zip").versions.map { it.label },
        )
    }

    @Test
    fun `the same file listed under two casings is one file`() {
        val grouped = VersionGrouper.group(
            listOf(
                file("TY the Tasmanian Tiger (USA).zip", 1_021_575_397),
                file("Ty the Tasmanian Tiger (USA).zip", 1_021_575_397),
            )
        )

        assertEquals(1, grouped.versions.size)
        assertEquals(1_021_575_397L, grouped.default!!.size)
        assertEquals(1, grouped.default!!.files.size)
    }

    @Test
    fun `a RetroAchievements-only title offers its versions, discs and playlist together`() {
        val grouped = VersionGrouper.group(
            listOf(
                file("Rally (USA) (Disc 1).chd", 400, RA),
                file("Rally (USA) (Disc 2).chd", 300, RA),
                file("Rally (USA).m3u", 60, RA),
                file("Rally (Japan) (Disc 1).chd", 400, RA),
            )
        )

        assertEquals(listOf("USA", "Japan"), grouped.versions.map { it.label })
        val usa = grouped.default!!
        assertEquals(RA, usa.source)
        assertEquals(700L, usa.size)
        assertEquals(listOf("Rally (USA) (Disc 1).chd", "Rally (USA) (Disc 2).chd", "Rally (USA).m3u"), usa.files.map { it.fileName })
        assertTrue(usa.hasAchievements)
    }

    @Test
    fun `a RetroAchievements-only patch of a GAME title is another file, and the title still has its GAME versions`() {
        val grouped = VersionGrouper.group(
            listOf(
                file("Aerostar (USA, Europe).zip", 100, GAME, GB),
                file("Aerostar (USA, Europe) (Fr).zip", 100, RA, GB),
            )
        )

        assertEquals(listOf("Aerostar (USA, Europe)"), grouped.versions.map { it.key })
        assertEquals(listOf("Aerostar (USA, Europe) (Fr)"), grouped.others.map { it.key })
        assertFalse("the GAME version has no twin", grouped.default!!.hasAchievements)
    }

    @Test
    fun `a title of hidden files only, a BIOS or a rom pack is no game`() {
        assertTrue(group("Q (USA) (Beta).zip", "Q (Japan) (Proto).zip").isEmpty)
        assertEquals(2, group("Q (USA) (Beta).zip", "Q (Japan) (Proto).zip").others.size)
        assertTrue(group("[BIOS] Nintendo Game Boy Boot ROM (World) (Rev 1).zip").isEmpty)
        assertTrue(group("DSP1 (Japan, USA) (Enhancement Chip).zip").isEmpty)
        val pack = VersionGrouper.group(listOf(file("Proper Romsets Pack.zip", 1_000, MISC)))
        assertTrue(pack.isEmpty)
        assertTrue(pack.others.isEmpty())
    }

    @Test
    fun `a playlist alone is no version`() {
        val grouped = VersionGrouper.group(listOf(file("Beat Mania (Japan).m3u", 120, RA)))
        assertTrue(grouped.isEmpty)
        assertEquals(1, grouped.others.size)
    }

    @Test
    fun `revisions compare by their numbers`() {
        assertTrue(VersionGrouper.compareRevisions("Rev 2", "Rev 1") > 0)
        assertTrue(VersionGrouper.compareRevisions("v1.10", "v1.9") > 0)
        assertTrue(VersionGrouper.compareRevisions("Rev B", "Rev A") > 0)
        assertTrue(VersionGrouper.compareRevisions(null, "Rev 1") < 0)
        assertEquals(0, VersionGrouper.compareRevisions(null, null))
    }
}
