package io.github.linuxkernel44.optiq.camera.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** The stops offered on the manual dials, and how they are written. */
object Exposure {

    private val ISO = listOf(
        25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600,
        2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600,
    )

    /** Shutter speeds as fractions of a second, then whole seconds. */
    private val SHUTTER_NS: List<Long> = listOf(
        16000, 12800, 10000, 8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640, 500,
        400, 320, 250, 200, 160, 125, 100, 80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4,
    ).map { 1_000_000_000L / it } +
        listOf(0.3, 0.4, 0.5, 0.6, 0.8, 1.0, 1.3, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.0, 8.0, 10.0, 13.0, 15.0, 20.0, 25.0, 30.0)
            .map { (it * 1e9).toLong() }

    fun isoStops(range: IntRange): List<Int> =
        (ISO.filter { it in range } + listOf(range.first, range.last)).distinct().sorted()

    fun shutterStops(range: LongRange): List<Long> =
        SHUTTER_NS.filter { it in range }.ifEmpty { listOf(range.first, range.last).distinct() }

    /** Index of the stop closest to [value], compared in stops of light. */
    fun nearest(stops: List<Long>, value: Long): Int =
        stops.indices.minByOrNull { abs(ln(stops[it].toDouble() / value.coerceAtLeast(1))) } ?: 0

    fun shutterLabel(ns: Long): String = if (ns < 300_000_000L) {
        "1/${(1e9 / ns.coerceAtLeast(1)).roundToInt()}"
    } else {
        val seconds = ns / 1e9
        if (abs(seconds - seconds.roundToInt()) < 0.05) "${seconds.roundToInt()}s" else String.format(Locale.US, "%.1fs", seconds)
    }
}
