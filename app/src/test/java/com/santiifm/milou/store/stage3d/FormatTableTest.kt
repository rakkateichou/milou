package com.santiifm.milou.store.stage3d

import com.santiifm.milou.store.stage3d.kit.KitShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The case formats are the mockup's (d-kit.js FMT and GENERIC, copied here as the mockup has them), plus the two it
 * doesn't have: PS Vita (research/vita.md) and Sega CD (a CD jewel case).
 */
class FormatTableTest {
    private class Fmt(
        val key: String, val kind: ObjectKind, val w: Float, val h: Float, val d: Float, val shell: Int, val rad: Float,
        val med: MediumKind, val disc: Float, val data: DiscData?, val band: String, val z: Float, val x: Float, val y: Float,
        val light: Boolean = false, val card: CardKind? = null,
    )

    // d-kit.js FMT (crop x and y in %), the case formats; the cartridges come with store3d-carts.
    private val dkit = listOf(
        Fmt("PSP", ObjectKind.KEEP, 105f, 180f, 14f, 0xFF22242B.toInt(), 4f, MediumKind.UMD, 0f, null, "UMD", 1.3f, 50f, 64f),
        Fmt("PS1", ObjectKind.JEWEL, 142f, 125f, 10f, 0xFF0B0B0D.toInt(), 0f, MediumKind.DISC, 120f, DiscData.BLACK, "CD-ROM", 1.32f, 96f, 46f),
        Fmt("PS2", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF0C0C0F.toInt(), 5f, MediumKind.DISC, 120f, DiscData.BLUE, "DVD-ROM", 1.16f, 50f, 64f),
        Fmt("GC", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF0E0E12.toInt(), 5f, MediumKind.DISC, 80f, DiscData.SILVER, "DISC", 1.16f, 50f, 66f),
        Fmt("DC", ObjectKind.JEWEL, 142f, 125f, 10f, 0xFF17181C.toInt(), 0f, MediumKind.DISC, 120f, DiscData.GD, "DISC", 1.3f, 96f, 50f),
        Fmt("NDS", ObjectKind.KEEP, 137f, 124f, 14f, 0xFF2C2E35.toInt(), 5f, MediumKind.CARD, 0f, null, "GAME CARD", 1.3f, 96f, 40f, card = CardKind.DS),
        Fmt("3DS", ObjectKind.KEEP, 137f, 124f, 14f, 0xFFE6E8EB.toInt(), 5f, MediumKind.CARD, 0f, null, "GAME CARD", 1.22f, 50f, 34f, light = true, card = CardKind.N3DS),
        Fmt("X", ObjectKind.KEEP, 135f, 190f, 14f, 0xFF111114.toInt(), 5f, MediumKind.DISC, 120f, DiscData.SILVER, "DISC", 1.1f, 50f, 50f),
    )

    private fun check(e: Fmt, f: KitFormat) {
        val k = e.key
        assertEquals(k, e.key, f.key)
        assertEquals(k, e.kind, f.kind)
        assertEquals("$k w", e.w, f.w, 0f)
        assertEquals("$k h", e.h, f.h, 0f)
        assertEquals("$k d", e.d, f.d, 0f)
        assertEquals("$k shell", e.shell, f.shell)
        assertEquals("$k radius", e.rad, f.radius, 0f)
        assertEquals(k, e.med, f.medium)
        if (e.med == MediumKind.DISC) {
            assertEquals("$k disc", e.disc, f.discMm, 0f)
            assertEquals("$k data", e.data, f.data)
        }
        assertEquals(k, e.band, f.band)
        assertEquals("$k crop zoom", e.z, f.cropZoom, 1e-6f)
        assertEquals("$k crop x", e.x / 100f, f.cropX, 1e-6f)
        assertEquals("$k crop y", e.y / 100f, f.cropY, 1e-6f)
        assertEquals("$k light", e.light, f.light)
        assertEquals("$k card", e.card, f.card)
    }

    @Test
    fun `the case formats are d-kit's`() {
        for (e in dkit) check(e, KitFormats.of(e.key))
    }

    @Test
    fun `an unknown console gets the generic case`() {
        assertEquals(KitFormats.GENERIC, KitFormats.of("SNES"))
        assertEquals(KitFormats.GENERIC, KitFormats.of(null))
    }

    @Test
    fun `PS Vita is a small blue keep case with a 22 x 30 mm card`() {
        val v = KitFormats.of("VITA")
        assertEquals(ObjectKind.KEEP, v.kind)
        assertEquals(105f, v.w, 0f); assertEquals(135f, v.h, 0f); assertEquals(12f, v.d, 0f)
        assertEquals(MediumKind.CARD, v.medium)
        assertEquals(CardKind.VITA, v.card)
        assertEquals(22f, CardKind.VITA.w, 0f); assertEquals(30f, CardKind.VITA.h, 0f)
        assertEquals(22f, v.mediumMm, 0f)
        val c = v.shell
        assertTrue("blue", (c and 0xFF) > ((c shr 16) and 0xFF))
        // The card's outline is the card's size.
        val b = Outline.bounds(KitShapes.vitaCard())
        assertEquals(0f, b[0], 0f); assertEquals(0f, b[1], 0f); assertEquals(22f, b[2], 0f); assertEquals(30f, b[3], 0f)
    }

    @Test
    fun `Sega CD is a CD jewel case, as PS1 and Dreamcast`() {
        val s = KitFormats.of("SCD")
        val ps1 = KitFormats.PS1
        assertEquals(ObjectKind.JEWEL, s.kind)
        assertEquals(ps1.w, s.w, 0f); assertEquals(ps1.h, s.h, 0f); assertEquals(ps1.d, s.d, 0f)
        assertEquals(0f, s.radius, 0f)
        assertEquals(MediumKind.DISC, s.medium)
        assertEquals(120f, s.discMm, 0f)
        assertEquals("CD-ROM", s.band)
        assertNull(s.card)
    }

    @Test
    fun `every case format once`() {
        assertEquals(listOf("PSP", "PS1", "PS2", "GC", "DC", "SCD", "NDS", "3DS", "VITA", "X"), KitFormats.ALL.map { it.key })
        for (f in KitFormats.ALL) assertEquals(f, KitFormats.of(f.key))
    }

    @Test
    fun `the media are d-kit's sizes`() {
        // d-kit.js medSize(): a disc its diameter, the UMD 64, a card 35.
        assertEquals(64f, KitFormats.PSP.mediumMm, 0f)
        assertEquals(120f, KitFormats.PS1.mediumMm, 0f)
        assertEquals(80f, KitFormats.GC.mediumMm, 0f)
        assertEquals(35f, KitFormats.NDS.mediumMm, 0f)
        // SHAPES.CARD and SHAPES.UMD.
        assertEquals(
            listOf(0f to 1.5f, 1.5f to 0f, 31f to 0f, 35f to 4f, 35f to 31.5f, 33.5f to 33f, 1.5f to 33f, 0f to 31.5f),
            KitShapes.dsCard().map { it.x to it.y },
        )
        assertEquals(35f, CardKind.DS.w, 0f); assertEquals(33f, CardKind.DS.h, 0f); assertEquals(3.8f, CardKind.DS.t, 0f)
        assertEquals(listOf(2f, 7.5f, 31f, 24f), CardKind.DS.label.toList())
        val u = KitShapes.umd()
        assertEquals(13, u.size)
        assertEquals(0f, u[0].x, 0f); assertEquals(62f, u[0].y, 0f)
        assertEquals(32f, u[5].x, 1e-4f); assertEquals(0f, u[5].y, 1e-4f) // the top of the half circle
        assertEquals(listOf(64f to 62f, 61f to 65f, 3f to 65f), u.takeLast(3).map { it.x to it.y })
        assertEquals(64f, KitShapes.UMD_W, 0f); assertEquals(65f, KitShapes.UMD_H, 0f); assertEquals(4.2f, KitShapes.UMD_T, 0f)
    }
}
