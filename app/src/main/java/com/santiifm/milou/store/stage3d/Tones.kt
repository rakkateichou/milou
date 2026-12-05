package com.santiifm.milou.store.stage3d

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * d-kit.js `tones()`: a game's printed colours (spine gradient, back cover, placeholder cover), from its box art's
 * vivid and average colours when known, else from a hue picked by the id's number on the golden angle (so neighbours
 * on a shelf differ), never on the walnut of the shelves. Colours are ARGB, as a browser renders the mockup's hsl().
 * Doubles throughout, as in JavaScript, so the rounding to whole degrees and percents agrees with the mockup.
 */
data class Tones(
    val spine: Int, val spine2: Int, val spineHi: Int,
    val back: Int, val back2: Int,
    val ph: Int, val ph2: Int,
) {
    companion object {
        /** [vivid] and [average] are the box art's colours (ARGB) or null; [id] and [title] pick a hue without them. */
        fun of(id: String, title: String, vivid: Int? = null, average: Int? = null): Tones {
            val v = vivid ?: average
            val a = average ?: v
            val n = Regex("""(\d+)$""").find(id)?.groupValues?.get(1)
            val base = if (v != null) hslOf(v) else doubleArrayOf(
                (if (n != null) n.toDouble() * 137.508 + 20 else hash(title).toDouble()) % 360, 0.55, 0.42,
            )
            var h = base[0]; var s = base[1]; val l = base[2]
            // A made-up hue must not land on the walnut of the shelves (it would read as a piece of shelf).
            if (v == null && h >= 10 && h <= 55) h = (h + 205) % 360
            val ahsl = if (a != null) hslOf(a) else doubleArrayOf(h, s, l)
            val ah = ahsl[0]; val aSat = ahsl[1]; val al = ahsl[2]
            if (s < 0.08) { s = min(aSat, 0.3); h = ah } // greys take the box's own hue, lightly
            val sl = l.coerceIn(0.2, 0.4)
            val ss = min(s, 0.72)
            return Tones(
                spine = css(h, ss, sl), spine2 = css(h, ss, sl * 0.62), spineHi = css(h, ss, min(0.55, sl * 1.3)),
                back = css(ah, min(aSat, 0.45), (al * 0.32).coerceIn(0.07, 0.15)),
                back2 = css(ah, min(aSat, 0.4), (al * 0.16).coerceIn(0.035, 0.08)),
                ph = css(h, s.coerceIn(0.4, 0.7), l.coerceIn(0.32, 0.46)),
                ph2 = css(h + 18, s.coerceIn(0.4, 0.7), l.coerceIn(0.32, 0.46) * 0.5),
            )
        }

        /** d-kit.js `hash()`: 31-based over the title's code points, unsigned 32 bits. */
        fun hash(s: String): Long {
            var h = 7L
            var i = 0
            while (i < s.length) {
                h = (h * 31 + s[i].code) and 0xFFFFFFFFL // charCodeAt(0) of the code point: its first UTF-16 unit
                i += Character.charCount(s.codePointAt(i))
            }
            return h
        }

        /** Hue (degrees), saturation and lightness (0..1) of an ARGB colour, as d-kit.js `hslOf()`. */
        fun hslOf(argb: Int): DoubleArray {
            val r = ((argb shr 16) and 255) / 255.0
            val g = ((argb shr 8) and 255) / 255.0
            val b = (argb and 255) / 255.0
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val l = (mx + mn) / 2
            if (mx == mn) return doubleArrayOf(0.0, 0.0, l)
            val d = mx - mn
            val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
            val h = when (mx) {
                r -> (g - b) / d + (if (g < b) 6 else 0)
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
            return doubleArrayOf(h * 60, s, l)
        }

        /** CSS `hsl(round(h) round(s%) round(l%))` as the browser renders it (CSS Color 4), ARGB. */
        fun css(h: Double, s: Double, l: Double): Int {
            val hue = ((jsRound(h) % 360) + 360) % 360
            val sat = jsRound(s * 100) / 100.0
            val light = jsRound(l * 100) / 100.0
            fun f(n: Int): Int {
                val k = (n + hue / 30.0) % 12
                val a = sat * min(light, 1 - light)
                val v = light - a * max(-1.0, min(min(k - 3, 9 - k), 1.0))
                return (v * 255).roundToInt().coerceIn(0, 255)
            }
            return (0xFF shl 24) or (f(0) shl 16) or (f(8) shl 8) or f(4)
        }

        /** JavaScript's Math.round: halves go up. */
        private fun jsRound(x: Double): Long = Math.floor(x + 0.5).toLong()
    }
}

/** sRGB ARGB -> linear RGBA 0..1, for material colours (baseColorFactor) and vertex colours. */
fun linearRgba(argb: Int, alpha: Float = 1f): FloatArray {
    fun ch(v: Int): Float {
        val c = v / 255.0
        return (if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)).toFloat()
    }
    return floatArrayOf(ch((argb shr 16) and 255), ch((argb shr 8) and 255), ch(argb and 255), alpha)
}
