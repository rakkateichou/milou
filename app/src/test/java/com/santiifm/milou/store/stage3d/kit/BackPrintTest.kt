package com.santiifm.milou.store.stage3d.kit

import com.santiifm.milou.store.stage3d.KitFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The back cover prints only what the data has (d-kit.js `backHTML`): a missing fact is left out, never filled in,
 * and every line it prints comes from the game's own data.
 */
class BackPrintTest {
    private val ff7 = BackFacts(
        title = "Final Fantasy VII",
        genre = "Role-playing (RPG)",
        year = 1997,
        developer = "Square",
        publisher = "Sony Computer Entertainment / Square",
        languages = listOf("En"),
        description = "A blurb long enough to print on the back, past the forty characters.",
        region = "USA",
        sizeBytes = 483_813_448L,
    )

    @Test
    fun `a game with only a title prints only its title and the format`() {
        val l = BackPrint.layout(BackFacts("Metroid Prime"), KitFormats.GC, 135f, 190f, big = false, hasShot = false)
        assertEquals(emptyList<String>(), l.facts)
        assertNull(l.description)
        assertNull(l.region)
        assertNull(l.size)
        assertEquals(listOf("DISC", "Metroid Prime"), l.texts())
        assertTrue("no screenshot: type only", l.typeOnly)
    }

    @Test
    fun `every fact the data has, in d-kit's lines`() {
        val l = BackPrint.layout(ff7, KitFormats.PS1, 142f, 125f, big = false, hasShot = true)
        assertEquals(listOf("Role-playing · 1997", "Square / Sony Computer Entertainment / Square", "En"), l.facts)
        assertEquals(ff7.description, l.description)
        assertEquals("USA", l.region)
        assertEquals("484 MB", l.size)
        assertEquals("CD-ROM", l.band)
        assertFalse(l.typeOnly)
    }

    @Test
    fun `the turntable's back prints the main facts only`() {
        val l = BackPrint.layout(ff7, KitFormats.PS1, 142f, 125f, big = true, hasShot = true)
        assertEquals(listOf("Role-playing · 1997", "Square"), l.facts)
        assertNull(l.description)
        // Only a publisher: it stands in for the developer.
        val pub = BackPrint.layout(BackFacts("X", publisher = "Konami"), KitFormats.PS2, 135f, 190f, big = true, hasShot = false)
        assertEquals(listOf("Konami"), pub.facts)
    }

    @Test
    fun `partial facts leave the rest out`() {
        // Genre without year, developer without publisher, no languages.
        val l = BackPrint.layout(BackFacts("Chrono Trigger", genre = "Role-playing (RPG)", developer = "Square Enix"),
            KitFormats.NDS, 137f, 124f, big = false, hasShot = false)
        assertEquals(listOf("Role-playing", "Square Enix"), l.facts)
        // Year only.
        assertEquals(listOf("2005"), BackPrint.layout(BackFacts("T", year = 2005), KitFormats.PS2, 135f, 190f, false, false).facts)
        // A publisher the same as the developer prints once; trailing spaces and question marks go.
        val same = BackPrint.layout(BackFacts("T", developer = "Namco ?", publisher = "Namco ?"), KitFormats.PS2, 135f, 190f, false, false)
        assertEquals(listOf("Namco"), same.facts)
        // A short blurb is not printed.
        assertNull(BackPrint.layout(BackFacts("T", description = "Too short to print."), KitFormats.PS2, 135f, 190f, false, false).description)
        // Blank strings are no facts.
        val blank = BackPrint.layout(BackFacts("T", genre = " ", region = "  ", languages = listOf("", " ")), KitFormats.PS2, 135f, 190f, false, false)
        assertEquals(emptyList<String>(), blank.facts)
        assertNull(blank.region)
    }

    @Test
    fun `nothing printed is made up`() {
        val inputs = listOf(
            BackFacts("A - B"),
            BackFacts("A", genre = "Action"),
            BackFacts("A", year = 1999, region = "Japan"),
            BackFacts("A", developer = "Dev", languages = listOf("En", "Fr", "De", "Es", "It", "Nl", "Pt", "Sv")),
            ff7,
        )
        for (f in inputs) for (big in listOf(false, true)) for (shot in listOf(false, true)) for (fmt in KitFormats.ALL) {
            val l = BackPrint.layout(f, fmt, fmt.w, fmt.h, big, shot)
            val words = (listOfNotNull(f.title, f.genre, f.developer, f.publisher, f.description, f.region, fmt.band,
                f.year?.toString(), BackPrint.sizeText(f.sizeBytes)) + f.languages)
                .flatMap { it.split(' ', ',', '/', '-', ':', '(', ')') }.filter { it.isNotBlank() }.toSet()
            for (t in l.texts()) for (w in t.split(' ', ',', '/', '-', ':', '·', '(', ')').filter { it.isNotBlank() }) {
                assertTrue("'$w' in '$t' isn't in the data of $f", w in words || w.startsWith("+"))
            }
        }
    }

    @Test
    fun `the title prints as a name, the languages as d-kit lists them`() {
        assertEquals("Fire Emblem: Awakening", BackPrint.layout(BackFacts("Fire Emblem - Awakening"), KitFormats.N3DS, 137f, 124f, false, false).title)
        assertEquals("En, Fr", BackPrint.languages(listOf("En", "Fr")))
        assertEquals("En, Fr, De, Es, It, Nl +2", BackPrint.languages(listOf("En", "Fr", "De", "Es", "It", "Nl", "Pt", "Sv")))
        assertEquals("", BackPrint.languages(emptyList()))
    }

    @Test
    fun `sizes as d-kit's sizeText`() {
        assertNull(BackPrint.sizeText(null))
        assertNull(BackPrint.sizeText(0))
        assertEquals("1 KB", BackPrint.sizeText(200))
        assertEquals("14 KB", BackPrint.sizeText(14_457))
        assertEquals("14 MB", BackPrint.sizeText(14_457_755))
        assertEquals("484 MB", BackPrint.sizeText(483_813_448))
        assertEquals("1.2 GB", BackPrint.sizeText(1_159_093_902))
        assertEquals("7.1 GB", BackPrint.sizeText(7_138_254_776))
        assertEquals("11 GB", BackPrint.sizeText(10_600_000_000))
    }

    @Test
    fun `the screenshot's room follows backHTML`() {
        // A keep case (tall): 3/4 of the inner width, at most half the height; the jewel case (square-ish): half the
        // inner width, at most 40 % of the height; none without a screenshot.
        val keep = BackPrint.layout(ff7, KitFormats.PS2, 135f, 190f, big = false, hasShot = true)
        val fs = minOf(190f * 0.036f, 135f * 0.052f).coerceIn(2.5f, 16f)
        assertEquals(fs, keep.em, 1e-4f)
        assertEquals(minOf((135f - 1.8f * fs) * 0.75f, 190f * 0.5f), keep.shotHeight, 1e-3f)
        val jewel = BackPrint.layout(ff7, KitFormats.PS1, 142f, 125f, big = false, hasShot = true)
        val jfs = minOf(125f * 0.036f, 142f * 0.052f).coerceIn(2.5f, 16f)
        assertEquals(minOf((142f - 1.8f * jfs) * 0.5f, 125f * 0.4f), jewel.shotHeight, 1e-3f)
        assertTrue(jewel.jewel)
        assertEquals(0f, BackPrint.layout(ff7, KitFormats.PS2, 135f, 190f, big = false, hasShot = false).shotHeight, 0f)
        // The turntable's type is larger.
        val big = BackPrint.layout(ff7, KitFormats.PS2, 135f, 190f, big = true, hasShot = true)
        assertEquals(minOf(190f * 0.062f, 135f * 0.085f).coerceIn(5f, 22f), big.em, 1e-4f)
    }
}
