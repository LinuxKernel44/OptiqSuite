package io.github.linuxkernel44.optiq.editor.photo

import kotlin.math.abs
import kotlin.math.sqrt

/** A smooth curve through points that never overshoots them (monotone cubic interpolation). */
object Curve {
    val IDENTITY = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

    /** [size] evenly spaced outputs for inputs from 0 to 1. [points] are sorted by x. */
    fun sample(points: List<CurvePoint>, size: Int): FloatArray {
        if (points.isEmpty()) return FloatArray(size) { it / (size - 1f) }
        val n = points.size
        val slope = FloatArray((n - 1).coerceAtLeast(0)) {
            (points[it + 1].y - points[it].y) / (points[it + 1].x - points[it].x).coerceAtLeast(1e-4f)
        }
        val tangent = FloatArray(n)
        for (i in 0 until n) {
            tangent[i] = when {
                n == 1 -> 0f
                i == 0 -> slope[0]
                i == n - 1 -> slope[n - 2]
                slope[i - 1] * slope[i] <= 0f -> 0f
                else -> (slope[i - 1] + slope[i]) / 2f
            }
        }
        for (i in 0 until n - 1) {
            if (slope[i] == 0f) {
                tangent[i] = 0f
                tangent[i + 1] = 0f
                continue
            }
            val a = tangent[i] / slope[i]
            val b = tangent[i + 1] / slope[i]
            val length = a * a + b * b
            if (length > 9f) {
                val shrink = 3f / sqrt(length)
                tangent[i] = shrink * a * slope[i]
                tangent[i + 1] = shrink * b * slope[i]
            }
        }
        var segment = 0
        return FloatArray(size) { index ->
            val x = index / (size - 1f)
            val value = when {
                x <= points.first().x -> points.first().y
                x >= points.last().x -> points.last().y
                else -> {
                    while (x > points[segment + 1].x) segment++
                    val from = points[segment]
                    val to = points[segment + 1]
                    val width = to.x - from.x
                    val t = (x - from.x) / width
                    val t2 = t * t
                    val t3 = t2 * t
                    (2 * t3 - 3 * t2 + 1) * from.y + (t3 - 2 * t2 + t) * width * tangent[segment] +
                        (-2 * t3 + 3 * t2) * to.y + (t3 - t2) * width * tangent[segment + 1]
                }
            }
            value.coerceIn(0f, 1f)
        }
    }

    /**
     * The point being dragged, or a new one. Returns the changed list and the index to keep
     * dragging. The end points move only up and down.
     */
    fun grab(points: List<CurvePoint>, at: CurvePoint, reach: Float): Pair<List<CurvePoint>, Int> {
        val nearest = points.indices.minBy { abs(points[it].x - at.x) }
        if (abs(points[nearest].x - at.x) <= reach || points.size >= MAX_POINTS) {
            return move(points, nearest, at) to nearest
        }
        val index = points.indexOfFirst { it.x > at.x }.let { if (it < 0) points.size else it }
        val added = points.toMutableList().apply { add(index, CurvePoint(at.x.coerceIn(0f, 1f), at.y.coerceIn(0f, 1f))) }
        return added to index
    }

    fun move(points: List<CurvePoint>, index: Int, to: CurvePoint): List<CurvePoint> {
        val x = when (index) {
            0 -> points.first().x
            points.lastIndex -> points.last().x
            else -> to.x.coerceIn(points[index - 1].x + GAP, points[index + 1].x - GAP)
        }
        return points.toMutableList().apply { set(index, CurvePoint(x, to.y.coerceIn(0f, 1f))) }
    }

    private const val GAP = 0.02f
    private const val MAX_POINTS = 16
}
