package com.santiifm.milou.store.stage3d

import com.santiifm.milou.store.stage3d.kit.CartKind
import com.santiifm.milou.store.stage3d.kit.KitShapes
import com.santiifm.milou.store.stage3d.kit.Ridges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The formats are the mockup's (d-kit.js FMT, GENERIC, SHAPES and CARTS, copied here as the mockup has them), plus the
 * ones it doesn't have: PS Vita (research/vita.md), Sega CD (a CD jewel case), and the Game Boy, Game Boy Color and
 * Master System cartridges.
 */
class FormatTableTest {
    private class Fmt(
        val key: String, val kind: ObjectKind, val w: Float, val h: Float, val d: Float, val shell: Int, val rad: Float,
        val med: MediumKind, val disc: Float, val data: DiscData?, val band: String, val z: Float, val x: Float, val y: Float,
        val light: Boolean = false, val card: CardKind? = null,
    )

    // d-kit.js FMT (crop x and y in %). A cartridge has no band in d-kit (its label prints the title only): ours is
    // CARTRIDGE, for a placeholder that would print one.
    private val dkit = listOf(
        Fmt("SNES", ObjectKind.CART, 135f, 105f, 20f, 0xFF8F8D97.toInt(), 0f, MediumKind.NONE, 0f, null, "CARTRIDGE", 1.08f, 50f, 22f),
        Fmt("NES", ObjectKind.CART, 120f, 133f, 17f, 0xFFA4A4A7.toInt(), 0f, MediumKind.NONE, 0f, null, "CARTRIDGE", 1.0f, 50f, 4f),
        Fmt("N64", ObjectKind.CART, 116f, 75f, 18f, 0xFF76787E.toInt(), 0f, MediumKind.NONE, 0f, null, "CARTRIDGE", 1.0f, 50f, 64f),
        Fmt("MD", ObjectKind.CART, 110f, 135f, 17f, 0xFF161618.toInt(), 0f, MediumKind.NONE, 0f, null, "CARTRIDGE", 1.22f, 96f, 44f),
        Fmt("GBA", ObjectKind.CART, 57f, 35f, 8f, 0xFF5E5F69.toInt(), 0f, MediumKind.NONE, 0f, null, "CARTRIDGE", 1.14f, 100f, 5f),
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
        assertEquals(KitFormats.GENERIC, KitFormats.of("PCE"))
        assertEquals(KitFormats.GENERIC, KitFormats.of(null))
        // The SNES was one until the cartridges came.
        assertEquals(ObjectKind.CART, KitFormats.of("SNES").kind)
    }

    // d-kit.js CARTS: label, ridges, step, back ridges, sticker (mm).
    private class Cart(val label: List<Float>, val ridges: List<Ridges>, val step: Float?, val back: List<Ridges>, val sticker: List<Float>)

    private fun r(x: Float, y: Float, w: Float, h: Float, dir: String) = Ridges(x, y, w, h, dir == "v")

    private val carts = mapOf(
        CartKind.SNES to Cart(listOf(19f, 7f, 97f, 60f), listOf(r(5f, 12f, 9f, 56f, "v"), r(121f, 12f, 9f, 56f, "v")), 80f,
            listOf(r(14f, 8f, 107f, 18f, "h")), listOf(36f, 44f, 63f, 34f)),
        CartKind.NES to Cart(listOf(9f, 8f, 102f, 77f), listOf(r(7f, 96f, 106f, 31f, "h")), 89f,
            listOf(r(7f, 100f, 106f, 27f, "h")), listOf(22f, 20f, 76f, 40f)),
        CartKind.N64 to Cart(listOf(14f, 6f, 88f, 56f), listOf(r(3f, 14f, 7f, 34f, "h"), r(106f, 14f, 7f, 34f, "h")), 66f,
            listOf(r(14f, 6f, 88f, 20f, "h")), listOf(30f, 34f, 56f, 28f)),
        CartKind.MD to Cart(listOf(15f, 11f, 80f, 102f), listOf(r(3f, 16f, 8f, 56f, "h"), r(99f, 16f, 8f, 56f, "h")), 122f,
            listOf(r(12f, 10f, 86f, 24f, "h")), listOf(26f, 50f, 58f, 40f)),
        CartKind.GBA to Cart(listOf(4.5f, 7f, 46f, 25f), listOf(r(4f, 1.2f, 49f, 3.4f, "v")), null,
            listOf(r(4f, 1.2f, 49f, 3.4f, "v")), listOf(12f, 12f, 33f, 15f)),
    )

    @Test
    fun `the cartridges' faces and outlines are d-kit's`() {
        for ((k, e) in carts) {
            assertEquals("$k label", e.label, k.label.toList())
            assertEquals("$k ridges", e.ridges, k.ridges)
            assertEquals("$k step", e.step, k.step)
            assertEquals("$k back ridges", e.back, k.backRidges)
            assertEquals("$k sticker", e.sticker, k.sticker.toList())
        }
        fun pts(vararg p: Float) = p.toList().chunked(2).map { it[0] to it[1] }
        assertEquals(pts(10f, 0f, 106f, 0f, 116f, 10f, 116f, 73f, 114f, 75f, 2f, 75f, 0f, 73f, 0f, 10f), CartKind.N64.outline().map { it.x to it.y })
        assertEquals(pts(0f, 2.5f, 2.5f, 0f, 54.5f, 0f, 57f, 2.5f, 57f, 30f, 53.5f, 30f, 53.5f, 35f, 2.5f, 35f, 0f, 32.5f),
            CartKind.GBA.outline().map { it.x to it.y })
        // rr(w, h, [tl, tr, br, bl], seg): the NES with one segment less (at least 2).
        assertEquals(Outline.roundedRect(135f, 105f, 12f, 12f, 3f, 3f, 7), CartKind.SNES.outline(7))
        assertEquals(Outline.roundedRect(120f, 133f, 3f, 3f, 2.5f, 2.5f, 2), CartKind.NES.outline(3))
        assertEquals(Outline.roundedRect(120f, 133f, 3f, 3f, 2.5f, 2.5f, 6), CartKind.NES.outline(7))
        assertEquals(Outline.roundedRect(110f, 135f, 14f, 14f, 3f, 3f, 3), CartKind.MD.outline(3))
        // Every cartridge's outline fills its format's size.
        for (f in KitFormats.CARTS) {
            val b = Outline.bounds(f.cart!!.outline())
            for ((i, v) in listOf(0f, 0f, f.w, f.h).withIndex()) assertEquals("${f.key} bounds", v, b[i], 1e-4f)
            assertTrue("${f.key} clockwise on screen", Outline.area(f.cart!!.outline()) > 0f)
            assertEquals(MediumKind.NONE, f.medium)
        }
    }

    @Test
    fun `Game Boy, Game Boy Color and Master System are their published sizes`() {
        // Game Boy Game Pak 57 x 65.5 x 7.5 mm (Wikipedia); the Color's is the same mould in black.
        for (f in listOf(KitFormats.GB, KitFormats.GBC)) {
            assertEquals(ObjectKind.CART, f.kind)
            assertEquals(57f, f.w, 0f); assertEquals(65.5f, f.h, 0f); assertEquals(7.5f, f.d, 0f)
            assertEquals(CartKind.GB, f.cart)
        }
        assertTrue("the Game Boy's grey", (KitFormats.GB.shell and 0xFF) > 0x90)
        assertTrue("the Color's black", (KitFormats.GBC.shell and 0xFF) < 0x40)
        // The power switch's notch, top right.
        val gb = CartKind.GB.outline()
        assertTrue(gb.map { it.x to it.y }.containsAll(listOf(51f to 0f, 51f to 3f, 57f to 3f)))
        // Master System: 108 x 69 x 16 mm, black.
        val sms = KitFormats.SMS
        assertEquals(108f, sms.w, 0f); assertEquals(69f, sms.h, 0f); assertEquals(16f, sms.d, 0f)
        assertEquals(CartKind.SMS, sms.cart)
        assertTrue((sms.shell and 0xFF) < 0x40)
    }

    @Test
    fun `the mixed shelf shrinks small formats less, and a cartridge's label never below a third of the case`() {
        // d-kit.js D3.px({mix: h}): (h / 190) (190 / the longer side)^.45; a cart label at least h .33 tall.
        assertEquals(136f / 190f, KitFormats.PS2.mix(136f), 1e-5f)
        val nes = (136f / 190f) * Math.pow(190.0 / 133.0, 0.45).toFloat()
        assertEquals(nes, KitFormats.NES.mix(136f), 1e-5f)
        assertEquals(136f * 0.33f / 25f, KitFormats.GBA.mix(136f), 1e-5f)
        assertEquals(136f * 0.33f / 42f, KitFormats.SMS.mix(136f), 1e-5f)
        // The Game Boy's label is tall enough: the size rule alone.
        assertEquals((136f / 190f) * Math.pow(190.0 / 65.5, 0.45).toFloat(), KitFormats.GB.mix(136f), 1e-5f)
        // A case has no label floor.
        val psp = (136f / 190f) * Math.pow(190.0 / 180.0, 0.45).toFloat()
        assertEquals(psp, KitFormats.PSP.mix(136f), 1e-5f)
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
    fun `every format once`() {
        assertEquals(listOf("PSP", "PS1", "PS2", "GC", "DC", "SCD", "NDS", "3DS", "VITA", "X"), KitFormats.CASES.map { it.key })
        assertEquals(listOf("SNES", "NES", "N64", "MD", "GBA", "GB", "GBC", "SMS"), KitFormats.CARTS.map { it.key })
        assertEquals(KitFormats.CASES + KitFormats.CARTS, KitFormats.ALL)
        assertTrue(KitFormats.CASES.none { it.kind == ObjectKind.CART || it.cart != null })
        assertTrue(KitFormats.CARTS.all { it.kind == ObjectKind.CART && it.cart != null })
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
