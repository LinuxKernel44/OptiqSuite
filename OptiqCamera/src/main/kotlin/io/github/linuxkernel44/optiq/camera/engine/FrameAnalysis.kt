package io.github.linuxkernel44.optiq.camera.engine

import kotlin.math.abs

/** Exposure and focus aids computed from a small copy of the preview. */
object FrameAnalysis {
    const val BINS = 64

    private const val ZEBRA_FROM = 242
    private const val EDGE_FROM = 46
    private const val PEAK_COLOR = 0xFF2EF2D0.toInt()
    private const val ZEBRA_LIGHT = 0xFFFFFFFF.toInt()
    private const val ZEBRA_DARK = 0xFF000000.toInt()

    /**
     * [pixels] are ARGB, row by row. The histogram of brightness is written into [histogram] and
     * the overlay into [mask] (transparent where there is nothing to mark).
     */
    fun analyze(pixels: IntArray, width: Int, height: Int, zebras: Boolean, peaking: Boolean, histogram: IntArray, mask: IntArray) {
        histogram.fill(0)
        mask.fill(0)
        val luma = IntArray(width * height)
        for (i in luma.indices) {
            val p = pixels[i]
            luma[i] = ((p shr 16 and 0xFF) * 54 + (p shr 8 and 0xFF) * 183 + (p and 0xFF) * 19) shr 8
            histogram[luma[i] * BINS / 256]++
        }
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (zebras && luma[i] >= ZEBRA_FROM) {
                    mask[i] = if ((x + y) / 4 % 2 == 0) ZEBRA_DARK else ZEBRA_LIGHT
                }
                if (peaking && x in 1 until width - 1 && y in 1 until height - 1) {
                    val edge = abs(luma[i + 1] - luma[i - 1]) + abs(luma[i + width] - luma[i - width])
                    if (edge >= EDGE_FROM) mask[i] = PEAK_COLOR
                }
            }
        }
    }
}
