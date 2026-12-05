package com.santiifm.milou.store.stage3d

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A game's printed colours equal the mockup's: the expected values are d-kit.js `tones()` run in node (v24) on the
 * same games, its hsl() strings turned into RGB with CSS Color 4's conversion, as the browser does.
 */
class TonesTest {

    private class Case(val id: String, val title: String, val vivid: Int?, val avg: Int?, vararg val expected: Long)

    private val cases = listOf(
        Case("psp-5", "Crisis Core", null, null, 0xFF9E2E44, 0xFF631D2B, 0xFFC8415C, 0xFF301218, 0xFF190B0E, 0xFFA63048, 0xFF531E18),
        Case("ps2-32", "Okami", null, null, 0xFF539E2E, 0xFF34631D, 0xFF6EC841, 0xFF1C3012, 0xFF0F190B, 0xFF57A630, 0xFF1A5318),
        Case("gc-70", "Metroid Prime", null, null, 0xFF842E9E, 0xFF521D63, 0xFFA941C8, 0xFF291230, 0xFF160B19, 0xFF8B30A6, 0xFF53184F),
        // No number in the id: the hue comes from the title's hash.
        Case("x", "Homebrew Disc", null, null, 0xFF6F9E2E, 0xFF46631D, 0xFF90C841, 0xFF243012, 0xFF13190B, 0xFF75A630, 0xFF295318),
        // 0 * 137.508 + 20 and 8 * 137.508 + 20 (40) land on the walnut (10..55): moved away by 205 degrees.
        Case("psp-0", "LocoRoco", null, null, 0xFF2E4A9E, 0xFF1D2E63, 0xFF4163C8, 0xFF121A30, 0xFF0B0E19, 0xFF304EA6, 0xFF1B1853),
        Case("nes-8", "Zelda", null, null, 0xFF372E9E, 0xFF231D63, 0xFF4C41C8, 0xFF151230, 0xFF0C0B19, 0xFF3A30A6, 0xFF2F1853),
        Case("snes-47", "Earthbound", null, null, 0xFF9E342E, 0xFF63201D, 0xFFC84841, 0xFF301412, 0xFF190B0B, 0xFFA63630, 0xFF532D18),
        Case("a", "Ōkami — 大神", null, null, 0xFF9E2E53, 0xFF631D34, 0xFFC8416E, 0xFF30121C, 0xFF190B0F, 0xFFA63057, 0xFF53181A),
        Case("c1", "Vivid", 0xFFD23C1E.toInt(), 0xFF5A4A3A.toInt(), 0xFFAF351D, 0xFF6E2112, 0xFFDD4A2C, 0xFF1C1712, 0xFF100D0A, 0xFFC73F23, 0xFF643812),
        // A grey box takes its average's hue, lightly.
        Case("c2", "Grey box", 0xFF808080.toInt(), 0xFF3A5A8A.toInt(), 0xFF476085, 0xFF2D3C53, 0xFF607DA9, 0xFF121C2B, 0xFF090E15, 0xFF466CA4, 0xFF232852),
        Case("c3", "Avg only", null, 0xFF20C0A0.toInt(), 0xFF1EAE91, 0xFF126D5B, 0xFF2EDCB9, 0xFF14342D, 0xFF0B1916, 0xFF22BF9F, 0xFF11585F),
        Case("c4", "Light", 0xFFF8F0E0.toInt(), null, 0xFFA67B26, 0xFF684D18, 0xFFD29E37, 0xFF372C15, 0xFF1D170C, 0xFFBF8E2B, 0xFF605D16),
    )

    @Test
    fun `tones equal d-kit's`() {
        for (c in cases) {
            val t = Tones.of(c.id, c.title, c.vivid, c.avg)
            val got = listOf(t.spine, t.spine2, t.spineHi, t.back, t.back2, t.ph, t.ph2)
            val names = listOf("spine", "spine2", "spineHi", "back", "back2", "ph", "ph2")
            for (i in names.indices) {
                assertEquals("${c.id} ${names[i]}", "%08X".format(c.expected[i].toInt()), "%08X".format(got[i]))
            }
        }
    }

    @Test
    fun `hsl() is rounded like JavaScript, halves up`() {
        // d-kit.js writes Math.round(h) into the CSS: hue 2.5 is 3 (half-to-even rounding would give 2).
        assertEquals(Tones.css(3.0, 0.5, 0.5), Tones.css(2.5, 0.5, 0.5))
        assertEquals(Tones.css(1.0, 0.5, 0.5), Tones.css(0.5, 0.5, 0.5))
    }

    @Test
    fun `colours go to the GPU linear`() {
        val white = linearRgba(0xFFFFFFFF.toInt())
        assertEquals(1f, white[0], 1e-6f)
        val mid = linearRgba(0xFF808080.toInt(), 0.5f)
        assertEquals(0.2158605f, mid[1], 1e-5f) // sRGB 128 -> linear
        assertEquals(0.5f, mid[3], 0f)
        assertEquals(0f, linearRgba(0xFF000000.toInt())[2], 0f)
    }
}
