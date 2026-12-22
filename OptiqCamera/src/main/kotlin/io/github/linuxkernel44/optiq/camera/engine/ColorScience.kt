package io.github.linuxkernel44.optiq.camera.engine

import kotlin.math.pow

/** White balance from a color temperature, using the sensor's own calibration matrices. */
object ColorScience {

    /** CIE 1931 chromaticity of light at [kelvin]: black body below 4000 K, daylight above. */
    fun chromaticity(kelvin: Int): Pair<Double, Double> {
        val t = kelvin.toDouble().coerceIn(1667.0, 25000.0)
        return if (t < 4000) {
            val x = -0.2661239e9 / t.pow(3) - 0.2343589e6 / t.pow(2) + 0.8776956e3 / t + 0.179910
            val y = if (t < 2222) {
                -1.1063814 * x.pow(3) - 1.34811020 * x.pow(2) + 2.18555832 * x - 0.20219683
            } else {
                -0.9549476 * x.pow(3) - 1.37418593 * x.pow(2) + 2.09137015 * x - 0.16748867
            }
            x to y
        } else {
            val x = if (t <= 7000) {
                -4.6070e9 / t.pow(3) + 2.9678e6 / t.pow(2) + 0.09911e3 / t + 0.244063
            } else {
                -2.0064e9 / t.pow(3) + 1.9018e6 / t.pow(2) + 0.24748e3 / t + 0.237040
            }
            x to (-3.0 * x * x + 2.87 * x - 0.275)
        }
    }

    /**
     * Red, green and blue gains that render light of [kelvin] as neutral. [matrix1] and [matrix2]
     * are row-major XYZ to camera matrices calibrated at [kelvin1] and [kelvin2].
     */
    fun whiteBalanceGains(kelvin: Int, matrix1: DoubleArray, kelvin1: Int, matrix2: DoubleArray?, kelvin2: Int): FloatArray {
        val (x, y) = chromaticity(kelvin)
        val xyz = doubleArrayOf(x / y, 1.0, (1 - x - y) / y)
        // DNG interpolates the two calibrations linearly in inverse temperature.
        val weight = if (matrix2 == null || kelvin1 == kelvin2) {
            1.0
        } else {
            ((1.0 / kelvin - 1.0 / kelvin2) / (1.0 / kelvin1 - 1.0 / kelvin2)).coerceIn(0.0, 1.0)
        }
        val neutral = DoubleArray(3) { row ->
            (0..2).sumOf { column ->
                val index = row * 3 + column
                val value = matrix1[index] * weight + (matrix2?.get(index) ?: matrix1[index]) * (1 - weight)
                value * xyz[column]
            }.coerceAtLeast(0.05)
        }
        val gains = DoubleArray(3) { neutral[1] / neutral[it] }
        // The camera expects no gain below 1.
        val lowest = gains.min()
        return FloatArray(3) { (gains[it] / lowest).toFloat() }
    }

    /** Color temperature of a DNG reference illuminant code. */
    fun illuminantKelvin(code: Int): Int = when (code) {
        3, 17 -> 2856
        23 -> 5003
        1, 4, 9, 20 -> 5503
        10, 21 -> 6504
        11, 22 -> 7504
        else -> 5003
    }
}
