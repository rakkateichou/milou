package com.santiifm.milou.store.stage3d.kit

import android.graphics.Bitmap
import android.graphics.Color
import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.DiscData
import com.santiifm.milou.store.stage3d.KitFormats
import com.santiifm.milou.store.stage3d.ObjectPrints
import com.santiifm.milou.store.stage3d.PrintKind
import com.santiifm.milou.store.stage3d.PrintShop
import com.santiifm.milou.store.stage3d.Tones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The kit's prints, drawn with the real Canvas (Robolectric's native graphics): each puts its parts where d-kit.css
 * paints them (the placeholder's band and title strip, the medium's shadow, a disc's clear hub, a card's contacts, the
 * UMD's label, the back's screenshot), and every print an object can ask for draws.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KitPrintsTest {
    private val tones = Tones.of("ps2-7", "Some Game")

    private fun lum(c: Int) = 0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)

    private fun solid(c: Int, w: Int = 40, h: Int = 60) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }

    @Test
    fun `a placeholder cover has the format on a dark band at the top and the title on a dark strip at the bottom`() {
        val w = 200; val h = 280
        val b = PrintShop.placeholder("A Long Game Title", "DVD-ROM", tones, w, h)
        val fs = minOf(w * 0.15f, h * 0.13f)
        // At the left edge (no text there): the band and the strip are darker than the ground between them.
        val band = lum(b.getPixel(1, (fs * 0.3f).toInt()))
        val ground = lum(b.getPixel(1, h / 2))
        val strip = lum(b.getPixel(1, h - 3))
        assertTrue("band $band vs ground $ground", band < ground * 0.5f)
        assertTrue("strip $strip vs ground $ground", strip < ground * 0.8f)
        // The ground is the game's colour, not grey.
        val g = b.getPixel(w / 2, h / 2)
        assertTrue(maxOf(Color.red(g), Color.green(g), Color.blue(g)) - minOf(Color.red(g), Color.green(g), Color.blue(g)) > 20)
    }

    @Test
    fun `the medium's shadow is darkest in the middle and fades out to its edge`() {
        val b = CasePrints.mediumShadow(64)
        val centre = Color.alpha(b.getPixel(32, 32))
        val half = Color.alpha(b.getPixel(32 + 16, 32))
        val edge = Color.alpha(b.getPixel(63, 32))
        assertTrue("centre $centre", centre in 165..180)
        assertTrue(half in 60..140)
        assertTrue(edge < 10)
        assertEquals(0, Color.alpha(b.getPixel(0, 0)))
        assertEquals(0, Color.red(b.getPixel(32, 32)))
    }

    @Test
    fun `a disc's data side has its sheen, its clear hub, and nothing outside the disc`() {
        val s = 240
        val b = CasePrints.discData(DiscData.BLUE, 120f, s)
        assertEquals(0, Color.alpha(b.getPixel(2, 2)))
        val hub = b.getPixel(s / 2 + (s * 0.12f).toInt(), s / 2)
        assertEquals(DiscData.BLUE.hub, hub)
        val data = b.getPixel(s / 2, (s * 0.1f).toInt())
        assertTrue("blue sheen", Color.blue(data) > Color.red(data))
    }

    @Test
    fun `a DS card's back has its gold contacts along the bottom`() {
        val k = CardKind.DS
        val b = CasePrints.cardBack(k, 175, 165)
        val mm = 175f / k.w
        val pin = b.getPixel(((5f + 1.1f) * mm).toInt(), (165 - 3.5f * mm).toInt())
        assertTrue("gold", Color.red(pin) > Color.blue(pin) + 60)
        val shell = b.getPixel((17.5f * mm).toInt(), (10f * mm).toInt())
        assertTrue("grey shell", kotlin.math.abs(Color.red(shell) - Color.blue(shell)) < 20)
    }

    @Test
    fun `the UMD's face shows the box art in its round label and the shell around it`() {
        val red = 0xFFE02020.toInt()
        val w = 256; val h = 260
        val b = CasePrints.umdFace(solid(red), "UMD Game", KitFormats.PSP, tones, w, h)
        val mm = w / KitShapes.UMD_W
        val c = b.getPixel((32 * mm).toInt(), (32 * mm).toInt())
        assertEquals(red, c)
        val shell = b.getPixel((2 * mm).toInt(), (62 * mm).toInt())
        assertTrue("grey shell", Color.red(shell) < 120 && kotlin.math.abs(Color.red(shell) - Color.blue(shell)) < 20)
        // Without art: the round placeholder in the game's colour, not an empty label.
        val ph = CasePrints.umdFace(null, "UMD Game", KitFormats.PSP, tones, w, h).getPixel((32 * mm).toInt(), (20 * mm).toInt())
        assertTrue(Color.alpha(ph) == 255 && Color.red(ph) + Color.green(ph) + Color.blue(ph) > 40)
    }

    @Test
    fun `a jewel case's side shows the clear tray's grey ends and the back insert's spine between them`() {
        val w = 40; val h = 500
        val b = CasePrints.jewelSpine("Game", "CD-ROM", tones, w, h, 10f, big = false)
        // The grey ends (3.2 % of the height), lit at the edges by the clear plastic.
        val end = b.getPixel(w / 2, 2)
        assertTrue("grey end", Color.red(end) in 0x40..0x60 && kotlin.math.abs(Color.red(end) - Color.blue(end)) < 16)
        // The insert is 19 % in from each long edge: the edges are the dark tray, the middle the game's spine colour.
        val x = (w * 0.12f).toInt()
        val edge = b.getPixel(x, h / 3)
        assertEquals("plain tray, no print", edge, b.getPixel(x, 2 * h / 3))
        assertTrue("dark tray edge", lum(edge) < 80f)
        assertTrue("the insert", b.getPixel(w / 2, h / 3) != edge)
    }

    @Test
    fun `the back prints the screenshot where the layout has room for it`() {
        val green = 0xFF20C040.toInt()
        val w = 135f; val h = 190f
        val l = BackPrint.layout(BackFacts("Game", genre = "Action", year = 2005), KitFormats.PS2, w, h, big = false, hasShot = true)
        val b = BackPrint.draw(l, tones, solid(green, 160, 120), 540, 760)
        // The screenshot sits under the band and the title: somewhere in the top half is the shot's colour.
        val hit = (0 until 380 step 4).any { y -> b.getPixel(270, y) == green }
        assertTrue(hit)
        // Without a screenshot nothing green.
        val none = BackPrint.draw(BackPrint.layout(BackFacts("Game"), KitFormats.PS2, w, h, false, false), tones, null, 540, 760)
        assertTrue((0 until 760 step 4).none { y -> none.getPixel(270, y) == green })
    }

    @Test
    fun `every print an object can ask for draws, at both tiers`() {
        val art = solid(0xFF3060A0.toInt(), 200, 280)
        for (f in KitFormats.ALL) for (tier in 0..1) {
            val px = f.fit(150f, 136f)
            val keys = ObjectPrints.keys("g-${f.key}", f, tier, full = true)
            for (a in listOf(art, null)) {
                val out = ObjectPrints.draw(keys, a, "Game - Subtitle", f, tones, f.w * px, f.h * px, maxOf(2.5f, f.d * px), px,
                    facts = BackFacts("Game - Subtitle", "Action", 2001), shot = if (a != null) art else null)
                assertEquals("${f.key} tier $tier", keys.toSet(), out.keys)
                for ((k, bmp) in out) assertTrue("${f.key} ${k.kind}", bmp.width > 0 && bmp.height > 0)
                // A jewel case's spine print covers its side; the cover print has the cover's shape.
                val cover = out.entries.first { it.key.kind == PrintKind.COVER }.value
                val r = CaseGeometry(f, px).coverRect()
                assertEquals("${f.key} cover aspect", r[2] / r[3], cover.width.toFloat() / cover.height, 0.05f)
            }
        }
    }
}
