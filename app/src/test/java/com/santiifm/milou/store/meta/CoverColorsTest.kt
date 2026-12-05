package com.santiifm.milou.store.meta

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A cover's two colours from synthetic box art (the mockup's scripts/images.py: the vivid one of a 5-colour palette by
 * count x (chroma + 30), and the mean), and the file that keeps them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverColorsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val red = 0xFFE02020.toInt()
    private val grey = 0xFF808080.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val navy = 0xFF102060.toInt()

    /** [n] pixels of each colour, in bands. */
    private fun pixels(vararg parts: Pair<Int, Int>): IntArray = parts.flatMap { (c, n) -> List(n) { c } }.toIntArray()

    @Test
    fun `a colourful patch beats a larger grey ground`() {
        // 70 % grey, 30 % red: grey scores 70 x 30, red 30 x (192 + 30).
        val c = CoverColors.of(pixels(grey to 700, red to 300))!!
        assertEquals(red, c.vivid)
    }

    @Test
    fun `a tiny colourful speck doesn't win over a coloured ground`() {
        // 98 % navy (chroma 80), 2 % red: 980 x 110 against 20 x 222.
        assertEquals(navy, CoverColors.of(pixels(navy to 980, red to 20))!!.vivid)
    }

    @Test
    fun `the + 30 lets a large quiet ground beat a small colourful patch`() {
        // 90 % of a near grey (chroma 10), 10 % red: 900 x (10 + 30) against 100 x (192 + 30). Counted by chroma alone
        // the red would win (900 x 10 against 100 x 192).
        val quiet = 0xFF808A80.toInt()
        assertEquals(10, CoverColors.chroma(quiet))
        assertEquals(quiet, CoverColors.of(pixels(quiet to 900, red to 100))!!.vivid)
    }

    @Test
    fun `the average is the mean of every pixel`() {
        val c = CoverColors.of(pixels(0xFF000000.toInt() to 1, white to 1))!!
        assertEquals(0xFF808080.toInt(), c.average)
        assertEquals(grey, CoverColors.average(pixels(grey to 9)))
        assertEquals(0xFF704050.toInt(), CoverColors.average(intArrayOf(0xFF604050.toInt(), 0xFF804050.toInt())))
    }

    @Test
    fun `the palette has at most five colours and counts every pixel`() {
        val colours = (0 until 12).map { 0xFF000000.toInt() or (it * 20 shl 16) or (255 - it * 20) }
        val px = colours.flatMap { c -> List(10) { c } }.toIntArray()
        val p = CoverColors.palette(px)
        assertEquals(5, p.size)
        assertEquals(px.size, p.sumOf { it.second })
        // One colour: one entry.
        assertEquals(listOf(red to 50), CoverColors.palette(pixels(red to 50)))
        // Two colours: each its own box, its own colour exactly.
        assertEquals(setOf(red to 30, navy to 70), CoverColors.palette(pixels(red to 30, navy to 70)).toSet())
    }

    @Test
    fun `nothing to read is no colours`() {
        assertNull(CoverColors.of(IntArray(0)))
        assertEquals(0, CoverColors.palette(IntArray(0)).size)
    }

    @Test
    fun `read from a bitmap`() {
        val bmp = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(grey)
        // The right third red.
        for (y in 0 until 100) for (x in 134 until 200) bmp.setPixel(x, y, red)
        val c = CoverColors.of(bmp)!!
        assertEquals(red, c.vivid)
        val r = (c.average shr 16) and 255
        assertTrue("the mean is between grey and red: $r", r in 0x80 + 1 until 0xE0)
    }

    @Test
    fun `the cache keeps colours in a file and skips lines it can't read`() {
        val file = tmp.root.resolve("files").resolve(CoverColorCache.FILE)
        val cache = CoverColorCache(file)
        assertNull(cache["a"])
        cache.put("a", CoverColors(red, grey))
        cache.put("b c", CoverColors(navy, white))
        assertEquals(CoverColors(red, grey), cache["a"])
        // A new cache reads the file back; broken lines are skipped.
        file.appendText("broken\n\nx\t#zzzzzz\t#000000\ny\t#123456\n")
        val again = CoverColorCache(file)
        assertEquals(CoverColors(red, grey), again["a"])
        assertEquals(CoverColors(navy, white), again["b c"])
        assertNull(again["x"])
        assertNull(again["y"])
        assertEquals(2, again.size())
        // Read once: a second ask doesn't read the cover again.
        var reads = 0
        val first = again.getOrPut("d") { reads++; CoverColors(white, white) }
        val second = again.getOrPut("d") { reads++; CoverColors(red, red) }
        assertEquals(first, second)
        assertEquals(1, reads)
        assertEquals("a\t#e02020\t#808080\n", CoverColorCache.line("a", CoverColors(red, grey)))
    }

    private fun cacheFile() = tmp.root.resolve("files").resolve(CoverColorCache.FILE).also { it.parentFile!!.mkdirs() }

    private val a = "a\t#e02020\t#808080\n"
    private val b = "b c\t#102060\t#ffffff\n"

    @Test
    fun `lines that don't parse and keys written twice are dropped from the file as it is read`() {
        val file = cacheFile()
        file.writeText(a + "broken\n\nx\t#zzzzzz\t#000000\n" + "b c\t#000000\t#000000\n" + b)
        val cache = CoverColorCache(file)
        cache.load()
        assertEquals("rewritten clean, the last line of a key winning", a + b, file.readText())
        assertEquals(CoverColors(navy, white), cache["b c"])
        assertTrue(file.parentFile!!.listFiles()!!.none { it.name.endsWith(".tmp") })
        // A clean file is left alone.
        val stamp = file.lastModified() - 10_000
        file.setLastModified(stamp)
        CoverColorCache(file).load()
        assertEquals(stamp, file.lastModified())
    }

    @Test
    fun `a line cut short by a kill doesn't swallow the next one`() {
        val file = cacheFile()
        file.writeText(a + "b c\t#1020")
        CoverColorCache(file).put("d", CoverColors(white, red))
        val again = CoverColorCache(file)
        assertEquals(CoverColors(red, grey), again["a"])
        assertEquals(CoverColors(white, red), again["d"])
        assertNull(again["b c"])
        assertEquals(a + "d\t#ffffff\t#e02020\n", file.readText())
    }

    @Test
    fun `a last line whole but for its line break is kept, and the next one starts a line of its own`() {
        val file = cacheFile()
        file.writeText(a + b.trimEnd('\n'))
        CoverColorCache(file).put("d", CoverColors(white, red))
        val again = CoverColorCache(file)
        assertEquals(CoverColors(navy, white), again["b c"])
        assertEquals(CoverColors(white, red), again["d"])
        assertEquals(3, again.size())
    }

    @Test
    fun `the same colours again write nothing`() {
        val file = cacheFile()
        val cache = CoverColorCache(file)
        cache.put("a", CoverColors(red, grey))
        cache.put("a", CoverColors(red, grey))
        assertEquals(a, file.readText())
        // New colours for a key: the new line wins when the file is read.
        cache.put("a", CoverColors(navy, white))
        assertEquals(CoverColors(navy, white), CoverColorCache(file)["a"])
    }

    @Test
    fun `load reads the whole file up front, so a later get doesn't touch the disk`() {
        val file = cacheFile()
        file.writeText(a + b)
        val cache = CoverColorCache(file)
        cache.load() // on a background dispatcher, in the store
        assertTrue(file.delete())
        assertEquals(CoverColors(red, grey), cache["a"])
        assertEquals(CoverColors(navy, white), cache["b c"])
    }
}
