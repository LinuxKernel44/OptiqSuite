package io.github.linuxkernel44.optiq.editor.photo

import kotlin.math.ln
import kotlin.math.roundToInt

enum class Scope(val title: String) { HISTOGRAM("Histogram"), WAVEFORM("Waveform"), VECTORSCOPE("Vectorscope") }

/** Draws measurement scopes of an image into a small ARGB picture. */
object Scopes {
    const val WIDTH = 192
    const val HEIGHT = 128

    private const val BACK = 0xC8000000.toInt()
    private const val GUIDE = 0xFF4A4A4A.toInt()

    /** [pixels] are ARGB, row by row. */
    fun draw(scope: Scope, pixels: IntArray, width: Int, height: Int): IntArray = when (scope) {
        Scope.HISTOGRAM -> histogram(pixels)
        Scope.WAVEFORM -> waveform(pixels, width, height)
        Scope.VECTORSCOPE -> vectorscope(pixels)
    }

    private fun histogram(pixels: IntArray): IntArray {
        val levels = Array(3) { IntArray(256) }
        for (p in pixels) {
            for (channel in 0..2) levels[channel][p shr (16 - 8 * channel) and 0xFF]++
        }
        val counts = Array(3) { columns(levels[it]) }
        // The two ends are ignored for the scale so that clipping does not flatten the rest.
        val peak = counts.maxOf { c -> (1 until WIDTH - 1).maxOf { c[it] } }.coerceAtLeast(1)
        return IntArray(WIDTH * HEIGHT) { index ->
            val x = index % WIDTH
            val level = HEIGHT - index / WIDTH
            var color = 0
            for (channel in 0..2) {
                if (counts[channel][x] * HEIGHT / peak >= level) color = color or (0xE0 shl (16 - 8 * channel))
            }
            if (color == 0) BACK else color or 0xFF000000.toInt()
        }
    }

    /**
     * Spreads 256 levels evenly over the columns. A level on a boundary is shared between its two
     * columns, else some columns would collect more levels than others and the graph would comb.
     */
    private fun columns(levels: IntArray): IntArray {
        // In units where a level is WIDTH long and a column 256 long, both are whole numbers.
        val sums = LongArray(WIDTH)
        for (level in levels.indices) {
            val start = level * WIDTH
            val end = start + WIDTH
            for (column in start / 256..(end - 1) / 256) {
                val overlap = minOf(end, (column + 1) * 256) - maxOf(start, column * 256)
                sums[column] += levels[level].toLong() * overlap
            }
        }
        return IntArray(WIDTH) { (sums[it] / 256).toInt() }
    }

    private fun waveform(pixels: IntArray, width: Int, height: Int): IntArray {
        val hits = IntArray(WIDTH * HEIGHT)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val p = pixels[y * width + x]
                val luma = ((p shr 16 and 0xFF) * 54 + (p shr 8 and 0xFF) * 183 + (p and 0xFF) * 19) shr 8
                hits[(HEIGHT - 1 - luma * (HEIGHT - 1) / 255) * WIDTH + x * WIDTH / width]++
            }
        }
        val full = (height.toFloat() * width / WIDTH / 12f).coerceAtLeast(2f)
        return IntArray(WIDTH * HEIGHT) { index ->
            val guide = (index / WIDTH) % (HEIGHT / 4) == 0
            trace(hits[index], full, if (guide) GUIDE else BACK, 0x2E, 0xF2, 0xD0)
        }
    }

    private fun vectorscope(pixels: IntArray): IntArray {
        val hits = IntArray(WIDTH * HEIGHT)
        val centerX = WIDTH / 2
        val centerY = HEIGHT / 2
        val radius = HEIGHT / 2 - 2
        for (p in pixels) {
            val r = (p shr 16 and 0xFF) / 255f
            val g = (p shr 8 and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val cb = (b - luma) / 1.8556f
            val cr = (r - luma) / 1.5748f
            val x = centerX + (cb * 2 * radius).roundToInt()
            val y = centerY - (cr * 2 * radius).roundToInt()
            if (x in 0 until WIDTH && y in 0 until HEIGHT) hits[y * WIDTH + x]++
        }
        val full = (pixels.size / 3000f).coerceAtLeast(2f)
        return IntArray(WIDTH * HEIGHT) { index ->
            val dx = index % WIDTH - centerX
            val dy = index / WIDTH - centerY
            val distance = dx * dx + dy * dy
            val ring = distance in (radius - 1) * (radius - 1)..radius * radius
            val cross = (dx == 0 || dy == 0) && distance < radius * radius
            trace(hits[index], full, if (ring || cross) GUIDE else BACK, 0xFF, 0xD9, 0x4A)
        }
    }

    /** Brighter the more pixels landed there, on a logarithmic scale so that rare ones still show. */
    private fun trace(hits: Int, full: Float, empty: Int, r: Int, g: Int, b: Int): Int {
        if (hits == 0) return empty
        val strength = (0.35f + 0.65f * (ln(1f + hits) / ln(1f + full))).coerceAtMost(1f)
        return (0xFF shl 24) or ((r * strength).toInt() shl 16) or ((g * strength).toInt() shl 8) or (b * strength).toInt()
    }
}
