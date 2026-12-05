package com.santiifm.milou.store.meta

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A box art's two colours (the mockup's scripts/images.py): [vivid], the colour the cover is known by (of a 5-colour
 * median-cut palette, the one with the most pixels weighted by how colourful it is: count x (chroma + 30)), and
 * [average], the whole cover's mean. The 3D kit tints a game's spine, back and placeholders from them
 * ([com.santiifm.milou.store.stage3d.Tones.of]). ARGB, opaque.
 */
data class CoverColors(val vivid: Int, val average: Int) {
    companion object {
        /** How many colours the palette has (images.py `quantize(colors=5)`). */
        const val PALETTE = 5

        /** The most pixels [of] reads of a bitmap: a 64 x 64 grid is plenty for two colours. */
        const val SAMPLES = 64

        /** The colours of [pixels] (ARGB; the alpha is ignored, as images.py converts to RGB). Null when empty. */
        fun of(pixels: IntArray): CoverColors? {
            if (pixels.isEmpty()) return null
            return CoverColors(vivid(pixels), average(pixels))
        }

        /** The colours of [bitmap], read on a grid of at most [SAMPLES] x [SAMPLES] pixels. */
        fun of(bitmap: Bitmap): CoverColors? {
            val w = bitmap.width; val h = bitmap.height
            if (w <= 0 || h <= 0) return null
            val nx = minOf(w, SAMPLES); val ny = minOf(h, SAMPLES)
            val px = IntArray(nx * ny)
            var i = 0
            for (y in 0 until ny) for (x in 0 until nx) {
                px[i++] = bitmap.getPixel(((x + 0.5f) * w / nx).toInt().coerceIn(0, w - 1), ((y + 0.5f) * h / ny).toInt().coerceIn(0, h - 1))
            }
            return of(px)
        }

        /** The mean colour (images.py: the cover resized to 1 x 1). */
        fun average(pixels: IntArray): Int {
            var r = 0L; var g = 0L; var b = 0L
            for (p in pixels) { r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255 }
            val n = pixels.size.coerceAtLeast(1)
            return argb(((r + n / 2) / n).toInt(), ((g + n / 2) / n).toInt(), ((b + n / 2) / n).toInt())
        }

        /** The palette colour with the largest count x (chroma + 30), chroma = max - min of its channels. */
        fun vivid(pixels: IntArray): Int =
            palette(pixels).maxByOrNull { (c, n) -> n.toLong() * (chroma(c) + 30) }?.first ?: average(pixels)

        fun chroma(argb: Int): Int {
            val r = (argb shr 16) and 255; val g = (argb shr 8) and 255; val b = argb and 255
            return maxOf(r, g, b) - minOf(r, g, b)
        }

        /**
         * A median-cut palette of at most [size] colours: (colour, how many pixels it stands for). Each step splits the
         * box with the most pixels (of those with more than one colour) at the median of its widest channel; a box's
         * colour is its pixels' mean.
         */
        fun palette(pixels: IntArray, size: Int = PALETTE): List<Pair<Int, Int>> {
            if (pixels.isEmpty()) return emptyList()
            val boxes = ArrayList<IntArray>()
            boxes += IntArray(pixels.size) { pixels[it] and 0xFFFFFF }
            while (boxes.size < size) {
                val i = boxes.indices.filter { spread(boxes[it]).second > 0 }.maxByOrNull { boxes[it].size } ?: break
                val box = boxes.removeAt(i)
                val (channel, _) = spread(box)
                val sorted = box.sortedBy { (it shr channel) and 255 }
                // Split at the median, but never inside a run of the same value (both halves non-empty and distinct).
                var cut = sorted.size / 2
                val v = (sorted[cut] shr channel) and 255
                var lo = cut; while (lo > 0 && ((sorted[lo - 1] shr channel) and 255) == v) lo--
                var hi = cut; while (hi < sorted.size && ((sorted[hi] shr channel) and 255) == v) hi++
                cut = if (lo > 0 && (cut - lo <= hi - cut || hi >= sorted.size)) lo else hi
                boxes += sorted.subList(0, cut).toIntArray()
                boxes += sorted.subList(cut, sorted.size).toIntArray()
            }
            return boxes.map { average(it) to it.size }
        }

        /** The channel (bit shift 16, 8 or 0) with the widest range in [box], and that range. */
        private fun spread(box: IntArray): Pair<Int, Int> {
            var best = 16; var range = -1
            for (s in intArrayOf(16, 8, 0)) {
                var lo = 255; var hi = 0
                for (p in box) { val v = (p shr s) and 255; if (v < lo) lo = v; if (v > hi) hi = v }
                if (hi - lo > range) { range = hi - lo; best = s }
            }
            return best to range
        }

        private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }
}

/**
 * The colours of box art already looked at, kept in a file in the app's files dir (no database: a line per cover,
 * `key<TAB>vivid<TAB>average` with the colours as #rrggbb), so a cover is read once.
 *
 * The file is read once, by [load]: call it on a background dispatcher before the main thread first asks, or the first
 * [get] or [put] reads it on its own thread (the store's input never waits for the disk, plan §3.2). A file with a line
 * that doesn't parse (a write cut short when the app was killed), a key twice, or no line break at its end is
 * rewritten clean as it is read, so the next line appended starts a line of its own. Thread-safe.
 */
class CoverColorCache(private val file: File) {
    private val map = LinkedHashMap<String, CoverColors>()
    private var loaded = false

    // Whether the file ends with a line break (or is empty): a line appended after one that was cut short would join it.
    private var endsWithBreak = true

    @Synchronized
    operator fun get(key: String): CoverColors? {
        load()
        return map[key]
    }

    /** Remembers [colors] for [key] (a cover's url or name) and appends it to the file (nothing when it has them). */
    @Synchronized
    fun put(key: String, colors: CoverColors) {
        require('\t' !in key && '\n' !in key) { "a cache key has no tabs or line breaks" }
        load()
        if (map[key] == colors) return
        map[key] = colors
        file.parentFile?.mkdirs()
        file.appendText((if (endsWithBreak) "" else "\n") + line(key, colors))
        endsWithBreak = true
    }

    /** The colours for [key], from the cache or worked out by [read] (and kept); null when [read] gives none. */
    fun getOrPut(key: String, read: () -> CoverColors?): CoverColors? = get(key) ?: read()?.also { put(key, it) }

    @Synchronized
    fun size(): Int { load(); return map.size }

    /** Reads the file, the first time only; rewrites it clean when it isn't (see the class). Any thread. */
    @Synchronized
    fun load() {
        if (loaded) return
        loaded = true
        if (!file.isFile) return
        val text = file.readText()
        if (text.isEmpty()) return
        endsWithBreak = text.endsWith('\n')
        var clean = endsWithBreak
        val lines = text.split('\n').let { if (endsWithBreak) it.dropLast(1) else it }
        for (l in lines) {
            val e = parse(l)
            if (e == null || e.first in map) clean = false
            if (e != null) map[e.first] = e.second
        }
        if (!clean) rewrite()
    }

    /** Writes the file anew from what was read, through a temporary file (a kill mid-write leaves the old one). */
    private fun rewrite() {
        val tmp = File(file.path + ".tmp")
        try {
            tmp.writeText(map.entries.joinToString("") { (k, c) -> line(k, c) })
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            endsWithBreak = true
        } catch (e: IOException) {
            // Kept as it is: put() still starts its line on a line of its own.
            tmp.delete()
        }
    }

    companion object {
        /** The file's name in the files dir. */
        const val FILE = "cover-colors.tsv"

        fun line(key: String, c: CoverColors) = "$key\t${hex(c.vivid)}\t${hex(c.average)}\n"

        /** A line of the file, or null when it isn't one. */
        fun parse(line: String): Pair<String, CoverColors>? {
            val f = line.split('\t')
            if (f.size != 3 || f[0].isEmpty()) return null
            val v = color(f[1]) ?: return null
            val a = color(f[2]) ?: return null
            return f[0] to CoverColors(v, a)
        }

        fun hex(argb: Int) = "#%06x".format(argb and 0xFFFFFF)

        private fun color(s: String): Int? {
            if (s.length != 7 || s[0] != '#') return null
            return s.substring(1).toIntOrNull(16)?.let { it or (0xFF shl 24) }
        }
    }
}
