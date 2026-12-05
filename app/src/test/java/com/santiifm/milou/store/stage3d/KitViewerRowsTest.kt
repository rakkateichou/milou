package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kit viewer's second plank has one game of every case format, sized to fit the plank. */
class KitViewerRowsTest {
    private val row = KitViewerActivity.ITEMS.filter { it.row == 1 }

    @Test
    fun `every case format once`() {
        // The PSP has the shelf above to itself; the second plank has all the others, once each.
        val cases = KitFormats.ALL.filter { it.kind != ObjectKind.CART }.map { it.key }.toSet()
        assertEquals(cases - "PSP", row.map { it.format }.toSet())
        assertEquals(row.size, row.map { it.format }.toSet().size)
        assertEquals(cases, KitViewerActivity.ITEMS.map { it.format }.toSet())
    }

    @Test
    fun `the row fits the plank`() {
        val formats = row.map { KitFormats.of(it.format) }
        val room = 833f - 36f
        val k = KitViewerActivity.rowScale(formats, room, 16f)
        assertTrue(k in 0.1f..1f)
        val width = formats.sumOf { (it.w * it.fit(150f * k, 136f * k)).toDouble() } + 16.0 * (formats.size - 1)
        assertEquals(room.toDouble(), width, 0.5)
        // A short row keeps the shelf's own size.
        assertEquals(1f, KitViewerActivity.rowScale(listOf(KitFormats.PS2), room, 16f), 0f)
    }
}
