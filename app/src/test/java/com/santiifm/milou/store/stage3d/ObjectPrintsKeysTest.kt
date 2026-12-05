package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which prints an object needs: the front on a shelf; the back, the inside and the medium only once it opens or
 * turns (d-kit.js detail tiers); the prints that don't depend on the game shared by every game of a format.
 */
class ObjectPrintsKeysTest {
    private fun kinds(keys: List<PrintKey>) = keys.map { it.kind }.toSet()

    @Test
    fun `a shelf object loads its front only`() {
        assertEquals(setOf(PrintKind.COVER, PrintKind.COVER_GREY, PrintKind.SPINE), kinds(ObjectPrints.keys("a", KitFormats.PS2, 0)))
        // A jewel case's hinge strip is on its front.
        assertEquals(setOf(PrintKind.COVER, PrintKind.COVER_GREY, PrintKind.SPINE, PrintKind.HINGE), kinds(ObjectPrints.keys("a", KitFormats.PS1, 0)))
    }

    @Test
    fun `an object that opens or turns loads its back, inside and medium`() {
        val disc = kinds(ObjectPrints.keys("a", KitFormats.PS2, 1, full = true))
        assertTrue(disc.containsAll(listOf(PrintKind.BACK, PrintKind.LID, PrintKind.FLOOR, PrintKind.LABEL, PrintKind.DATA, PrintKind.SHADOW)))
        assertTrue(PrintKind.LABEL_GREY !in disc && PrintKind.MEDIUM_BACK !in disc)
        val card = kinds(ObjectPrints.keys("a", KitFormats.NDS, 1, full = true))
        assertTrue(card.containsAll(listOf(PrintKind.LABEL, PrintKind.LABEL_GREY, PrintKind.MEDIUM_BACK)))
        assertTrue(PrintKind.DATA !in card)
        // The UMD: its face and the silver disc behind the window.
        val umd = ObjectPrints.keys("a", KitFormats.PSP, 1, full = true)
        assertTrue(kinds(umd).containsAll(listOf(PrintKind.LABEL, PrintKind.DATA)))
        assertEquals(PrintKey("kit:data:SILVER:60", PrintKind.DATA, 1), umd.first { it.kind == PrintKind.DATA })
        // Every key once.
        for (f in KitFormats.ALL) {
            val k = ObjectPrints.keys("g", f, 0, full = true)
            assertEquals(f.key, k.size, k.toSet().size)
        }
    }

    @Test
    fun `prints that don't depend on the game are shared`() {
        val a = ObjectPrints.keys("a", KitFormats.PS2, 0, full = true)
        val b = ObjectPrints.keys("b", KitFormats.PS2, 0, full = true)
        val shared = a.intersect(b.toSet())
        assertEquals(setOf(PrintKind.FLOOR, PrintKind.DATA, PrintKind.SHADOW), kinds(shared.toList()))
        assertTrue(shared.all { it.gameId.startsWith("kit:") })
        // Per format: a GameCube disc is not a PS2 disc; a DS card back is not a Vita one.
        fun key(f: KitFormat, k: PrintKind) = ObjectPrints.keys("a", f, 0, full = true).first { it.kind == k }
        assertNotEquals(key(KitFormats.PS2, PrintKind.DATA), key(KitFormats.GC, PrintKind.DATA))
        assertNotEquals(key(KitFormats.PS2, PrintKind.FLOOR), key(KitFormats.GC, PrintKind.FLOOR))
        assertNotEquals(key(KitFormats.NDS, PrintKind.MEDIUM_BACK), key(KitFormats.VITA, PrintKind.MEDIUM_BACK))
        // The game's own prints are its own.
        assertTrue(a.filter { !it.gameId.startsWith("kit:") }.all { it.gameId == "a" })
    }
}
