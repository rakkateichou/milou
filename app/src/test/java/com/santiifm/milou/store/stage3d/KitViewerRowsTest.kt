package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * The kit viewer's shelves: the cases (the second plank has one game of every case format, sized to fit the plank)
 * and the cartridges (the mockup's SNES shelf, then one of every other cartridge at the mixed shelf's sizes).
 */
class KitViewerRowsTest {
    private val row = KitViewerActivity.ITEMS.filter { it.row == 1 }
    private val room = 833f - 36f

    @Test
    fun `every case format once`() {
        // The PSP has the shelf above to itself; the second plank has all the others, once each.
        val cases = KitFormats.CASES.map { it.key }.toSet()
        assertEquals(cases - "PSP", row.map { it.format }.toSet())
        assertEquals(row.size, row.map { it.format }.toSet().size)
        assertEquals(cases, KitViewerActivity.ITEMS.map { it.format }.toSet())
    }

    @Test
    fun `the case row fits the plank`() {
        val formats = row.map { KitFormats.of(it.format) }
        val k = KitViewerActivity.rowScale(formats.map { it.w * it.fit(150f, 136f) }, room, 16f)
        assertTrue(k in 0.1f..1f)
        val width = formats.sumOf { (it.w * it.fit(150f * k, 136f * k)).toDouble() } + 16.0 * (formats.size - 1)
        assertEquals(room.toDouble(), width, 0.5)
        // The viewer's own sizes are those.
        val px = KitViewerActivity.pxOf(KitViewerActivity.ITEMS, KitSet.CASES)
        KitViewerActivity.ITEMS.forEachIndexed { i, it ->
            val f = KitFormats.of(it.format)
            assertEquals(it.title, if (it.row == 0) f.fit(150f, 136f) else f.fit(150f * k, 136f * k), px[i], 1e-4f)
        }
        // A short row keeps the shelf's own size.
        assertEquals(1f, KitViewerActivity.rowScale(listOf(KitFormats.PS2.w * KitFormats.PS2.fit(150f, 136f)), room, 16f), 0f)
    }

    @Test
    fun `the cartridges - the SNES shelf, then every other cartridge once`() {
        val items = KitViewerActivity.itemsOf(KitSet.CARTS)
        assertEquals(KitViewerActivity.CART_ITEMS, items)
        assertEquals(setOf("SNES"), items.filter { it.row == 0 }.map { it.format }.toSet())
        // The mockup's shot: Super Mario World, Super Metroid, A Link to the Past, Chrono Trigger, EarthBound.
        assertEquals(listOf("snes-44", "snes-45", "snes-46", "snes-47", "snes-48"), items.filter { it.row == 0 }.map { it.id })
        val second = items.filter { it.row == 1 }.map { it.format }
        assertEquals(KitFormats.CARTS.map { it.key }.toSet() - "SNES", second.toSet())
        assertEquals(second.size, second.toSet().size)
        assertTrue(items.all { KitFormats.of(it.format).kind == ObjectKind.CART })
        assertEquals(KitViewerActivity.ITEMS, KitViewerActivity.itemsOf(KitSet.CASES))
    }

    @Test
    fun `the cartridge row has the mixed shelf's sizes and fits the plank`() {
        val items = KitViewerActivity.CART_ITEMS
        val px = KitViewerActivity.pxOf(items, KitSet.CARTS)
        var width = -16f
        items.forEachIndexed { i, it ->
            val f = KitFormats.of(it.format)
            if (it.row == 0) {
                // The SNES shelf as the mockup's: each cartridge fits the shelf's box (150 dp wide, as in the shot).
                assertEquals(f.fit(150f, 136f), px[i], 1e-4f)
                assertEquals(150f, f.w * px[i], 0.01f)
            } else {
                // dir-d.js `mix`: the mixed shelf's size, never larger than the box; the row fits without shrinking.
                assertEquals(it.title, min(f.mix(136f), f.fit(150f, 136f)), px[i], 1e-4f)
                width += f.w * px[i] + 16f
            }
        }
        assertTrue("the row is $width dp", width <= room)
        // A GBA cartridge prints its label at a third of the case height at least (d-kit.js), so it's no smudge.
        val gba = items.indexOfFirst { it.format == "GBA" }
        assertEquals(136f * 0.33f, KitFormats.GBA.cart!!.label[3] * px[gba], 0.01f)
    }
}
