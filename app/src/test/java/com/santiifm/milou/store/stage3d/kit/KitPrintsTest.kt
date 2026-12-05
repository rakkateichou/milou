package com.santiifm.milou.store.stage3d.kit

import android.graphics.Bitmap
import android.graphics.Color
import com.santiifm.milou.store.stage3d.CardKind
import com.santiifm.milou.store.stage3d.DiscData
import com.santiifm.milou.store.stage3d.GameObject3d
import com.santiifm.milou.store.stage3d.KitFormats
import com.santiifm.milou.store.stage3d.ObjectPrints
import com.santiifm.milou.store.stage3d.PrintKey
import com.santiifm.milou.store.stage3d.PrintKind
import com.santiifm.milou.store.stage3d.PrintLayout
import com.santiifm.milou.store.stage3d.PrintShop
import com.santiifm.milou.store.stage3d.TexturePool
import com.santiifm.milou.store.stage3d.Tones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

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
            val keys = ObjectPrints.keys("g-${f.key}", f, tier, full = true, grey = true)
            for (a in listOf(art, null)) {
                val out = ObjectPrints.draw(keys, a, "Game - Subtitle", f, tones, f.w * px, f.h * px, maxOf(2.5f, f.d * px), px,
                    facts = BackFacts("Game - Subtitle", "Action", 2001), shot = if (a != null) art else null)
                assertEquals("${f.key} tier $tier", keys.toSet(), out.keys)
                for ((k, bmp) in out) {
                    assertTrue("${f.key} ${k.kind}", bmp.width > 0 && bmp.height > 0)
                    assertFalse("${f.key} ${k.kind} handed back recycled", bmp.isRecycled)
                }
                if (f.cart != null) {
                    // A cartridge's label has the label's shape, its face and back the outline's bounds.
                    val g = CartridgeGeometry(f, px)
                    val label = out.entries.first { it.key.kind == PrintKind.LABEL }.value
                    assertEquals("${f.key} label aspect", g.labelSize()[0] / g.labelSize()[1], label.width.toFloat() / label.height, 0.05f)
                    val face = out.entries.first { it.key.kind == PrintKind.CART_FACE }.value
                    assertEquals("${f.key} face aspect", f.w / f.h, face.width.toFloat() / face.height, 0.05f)
                    val end = out.entries.first { it.key.kind == PrintKind.SPINE }.value
                    assertEquals("${f.key} end label aspect", g.endLabelSize()!![0] / g.endLabelSize()!![1], end.width.toFloat() / end.height, 0.05f)
                    continue
                }
                // A jewel case's spine print covers its side; the cover print has the cover's shape.
                val cover = out.entries.first { it.key.kind == PrintKind.COVER }.value
                val r = CaseGeometry(f, px).coverRect()
                assertEquals("${f.key} cover aspect", r[2] / r[3], cover.width.toFloat() / cover.height, 0.05f)
            }
        }
    }

    @Test
    fun `a grey copy drawn on its own comes back whole, and a cover asked for is never recycled`() {
        val art = solid(0xFF3060A0.toInt(), 200, 280)
        for (f in KitFormats.ALL.filter { it.cart == null }) {
            val px = f.fit(150f, 136f)
            fun draw(vararg keys: PrintKey) = ObjectPrints.draw(keys.toList(), art, "Game", f, tones, f.w * px, f.h * px,
                maxOf(2.5f, f.d * px), px)
            val size = CaseGeometry(f, px).coverRect().let { PrintLayout.textureSize(it[2], it[3], 1) }
            // A download starts on an object whose cover is in the pool: its grey copy alone.
            val grey = draw(PrintKey("g", PrintKind.COVER_GREY, 1))
            assertEquals(setOf(PrintKey("g", PrintKind.COVER_GREY, 1)), grey.keys)
            grey.values.single().let {
                assertFalse(f.key, it.isRecycled)
                assertEquals(f.key, size[0] to size[1], it.width to it.height)
            }
            // A shared print (tier 0) first: the cover still at its own tier, and not recycled.
            val out = draw(ObjectPrints.shared(PrintKind.HINGE, f, 1), PrintKey("g", PrintKind.COVER, 1), PrintKey("g", PrintKind.COVER_GREY, 1))
            for (k in listOf(PrintKind.COVER, PrintKind.COVER_GREY)) {
                val b = out.getValue(PrintKey("g", k, 1))
                assertFalse("${f.key} $k", b.isRecycled)
                assertEquals("${f.key} $k", size[0] to size[1], b.width to b.height)
            }
        }
    }

    @Test
    fun `the prints of a top screen of 40 shelf objects fit in the pool's budget`() {
        // three-d §5.5: ~55 MB for ~40 objects at the shelf tier, of the 96 MiB both screens share. At the largest
        // shelf size (150 x 136) a DS or 3DS shelf takes 63 MiB. The grey copies would double the covers (PS1 100 MiB,
        // DS 120 MiB: over the budget on their own), so they load only while a game downloads.
        val art = solid(0xFF3060A0.toInt(), 200, 280)
        for (f in KitFormats.ALL) {
            val px = f.fit(150f, 136f)
            val out = ObjectPrints.draw(ObjectPrints.keys("g", f, 0), art, "Game - Subtitle", f, tones, f.w * px, f.h * px,
                maxOf(2.5f, f.d * px), px)
            fun bytes(shared: Boolean) = out.filterKeys { it.gameId.startsWith("kit:") == shared }.values
                .sumOf { TexturePool.bytesOf(it.width, it.height) }
            val shelf = 40 * bytes(shared = false) + bytes(shared = true)
            assertTrue("${f.key}: ${shelf / (1 shl 20)} MiB", shelf <= TexturePool.DEFAULT_BUDGET)
        }
    }

    // ---- cartridges ----

    @Test
    fun `a cartridge's face has the recess round the label, the ridges and the step`() {
        val f = KitFormats.SNES
        val k = f.cart!!
        val b = CartridgePrints.face(f, 540, 420)
        val mm = 540f / f.w
        // The shell lit from above: the top lighter than the middle, the bottom darker.
        // (The middle between the label's recess, 67 mm down, and the step at 80.)
        val top = lum(b.getPixel(270, 1)); val mid = lum(b.getPixel(270, (74 * mm).toInt())); val bottom = lum(b.getPixel(270, 418))
        assertTrue("top $top vs middle $mid", top > mid)
        assertTrue("bottom $bottom vs middle $mid", bottom < mid)
        // The recess under the label: the shell 22 % darker.
        val l = k.label
        val rec = b.getPixel(((l[0] + l[2] / 2) * mm).toInt(), ((l[1] + l[3] / 2) * mm).toInt())
        assertEquals(lum(GameObject3d.mixBlack(f.shell, 0.22f)), lum(rec), 3f)
        // The left ridges run up and down: along a row across them dark and light lines alternate, more than 3 of each.
        val g = k.ridges.first()
        val y = ((g.y + g.h / 2) * mm).toInt()
        val row = (((g.x) * mm).toInt() until ((g.x + g.w) * mm).toInt()).map { lum(b.getPixel(it, y)) }
        val changes = row.zipWithNext().count { (a, c) -> abs(a - c) > 12f }
        assertTrue("ridge lines across: $changes", changes >= 6)
        // ... and not along a column (lines up and down are each one colour along their length).
        val col = (((g.y + 2) * mm).toInt() until ((g.y + g.h - 2) * mm).toInt()).map { lum(b.getPixel(((g.x + 1) * mm).toInt(), it)) }
        assertTrue(col.max() - col.min() < 6f)
        // The step: a shade line across at 80 mm.
        val step = (k.step!! * mm).toInt()
        assertTrue(lum(b.getPixel(270, step)) < lum(b.getPixel(270, step - 6)) - 5f)
        // Where nothing is moulded, the shell itself (between the ridges and the label's recess).
        val plain = b.getPixel(((l[0] - 2.5f) * mm).toInt(), (40 * mm).toInt())
        assertEquals(lum(f.shell), lum(plain), 6f)
    }

    @Test
    fun `a cartridge's back prints its ridges as seen from behind`() {
        // d-kit.js mirror(): a patch given at x (as seen from the front) prints at w - x - its width on the back. Every
        // format's own back ridges are centred, so a lopsided patch shows it: 10 mm wide, 5 mm from the left edge.
        val f = KitFormats.SNES
        val w = 540; val h = 420
        val mm = w / f.w
        val patch = Ridges(5f, 60f, 10f, 30f, vertical = true)
        val b = CartridgePrints.back(f, w, h, listOf(patch))
        val y = (75f * mm).toInt()
        fun ridged(x0: Float) = ((x0 * mm).toInt() until ((x0 + 9f) * mm).toInt()).map { lum(b.getPixel(it, y)) }
            .zipWithNext().count { (a, c) -> abs(a - c) > 12f } >= 4
        assertTrue("printed at 135 - 5 - 10 = 120 mm", ridged(120.5f))
        assertFalse("not where it is seen from the front", ridged(5.5f))
        // The format's own back ridges: the SNES's band across the top (14..121 mm, 8..26 mm), lines across.
        val own = CartridgePrints.back(f, w, h)
        val col = ((8f * mm).toInt() until (26f * mm).toInt()).map { lum(own.getPixel(w / 2, it)) }
        assertTrue(col.zipWithNext().count { (a, c) -> abs(a - c) > 12f } >= 6)
        // The face's ridges (up and down at 5..14 mm) are not on the back.
        val row = ((5.5f * mm).toInt() until (13.5f * mm).toInt()).map { lum(own.getPixel(it, (40f * mm).toInt())) }
        assertTrue(row.max() - row.min() < 6f)
    }

    @Test
    fun `a cartridge's label is the art cropped with its sheen, grey while it downloads, the title without art`() {
        val f = KitFormats.SNES
        val art = solid(0xFF3060A0.toInt(), 200, 280)
        val c = CartridgePrints.label(art, "Game", f, tones, 388, 240, 4f, grey = false)
        // The sheen lights the top left a little; the bottom right is the art itself.
        assertEquals(0xFF3060A0.toInt(), c.getPixel(380, 232))
        assertTrue(lum(c.getPixel(2, 2)) > lum(0xFF3060A0.toInt()) + 5f)
        val g = CartridgePrints.label(art, "Game", f, tones, 388, 240, 4f, grey = true)
        val p = g.getPixel(380, 232)
        assertEquals("grey", Color.red(p), Color.green(p)); assertEquals(Color.green(p), Color.blue(p))
        assertTrue(lum(p) < lum(0xFF3060A0.toInt()))
        // No art: the game's colour, the title in white in the middle.
        val ph = CartridgePrints.label(null, "Game", f, tones, 388, 240, 4f, grey = false)
        val centre = (180 until 208).flatMap { x -> (100 until 140).map { y -> ph.getPixel(x, y) } }
        assertTrue("white title", centre.any { lum(it) > 240f })
        assertTrue("no title at the edge", (0 until 240).none { lum(ph.getPixel(386, it)) > 240f })
    }

    @Test
    fun `the end label is the game's colour across, its title reading down the middle`() {
        val b = CartridgePrints.endLabel("A Long Game Title", tones, 80, 400, 20f)
        // The gradient: the edges darker (spine2), the middle lighter (spineHi).
        assertTrue(lum(b.getPixel(1, 2)) < lum(b.getPixel(40, 2)))
        // The title in the middle third along the label, white, centred across.
        assertTrue((150 until 250).any { y -> lum(b.getPixel(40, y)) > 240f })
        assertTrue((0 until 400).none { y -> lum(b.getPixel(2, y)) > 240f })
    }

    @Test
    fun `the sticker prints the title, the region when known, and the mark at its foot`() {
        val w = 252; val h = 136; val dpPx = 4f
        val with = CartridgePrints.sticker("A Game", "USA", w, h, dpPx, 34f)
        val without = CartridgePrints.sticker("A Game", null, w, h, dpPx, 34f)
        assertEquals(CartridgePrints.STICKER, with.getPixel(w - 2, 2))
        val em = (34f * 0.16f).coerceIn(2f, 12f) * dpPx
        // The mark: the store's accent at its foot, .7 em in.
        val mx = (0.7f * em + em / 2).toInt(); val my = (h - 0.55f * em - em * 0.1f).toInt()
        assertEquals(PrintShop.ACCENT, with.getPixel(mx, my))
        // The region's grey line under the title: in one, not the other.
        fun greyInk(b: Bitmap) = (0 until w).flatMap { x -> (0 until h).map { y -> b.getPixel(x, y) } }
            .count { Color.red(it) in 70..110 && Color.red(it) == Color.green(it) }
        assertTrue(greyInk(with) > greyInk(without) + 10)
    }
}
