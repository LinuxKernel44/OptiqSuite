package io.github.linuxkernel44.optiq.camera.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pure orientation and lens math, kept free of Android types so it can be unit tested. */
object Geometry {

    /**
     * Snaps an orientation sensor reading (0..359, clockwise) to a quarter turn. The current value
     * is kept until the reading moves well past the midpoint, so it does not flicker at 45 degrees.
     */
    fun snapOrientation(degrees: Int, current: Int): Int {
        val distance = abs((degrees - current + 540) % 360 - 180)
        return if (distance <= 55) current else ((degrees + 45) / 90 * 90) % 360
    }

    /**
     * Whether gravity says which way up the phone is held. Aimed down or up, a slight sideways lean
     * outweighs the rest, so it only counts once the phone is well clear of flat. The threshold
     * depends on [wasUpright] to stop it flickering at the boundary.
     */
    fun isUpright(x: Float, y: Float, z: Float, wasUpright: Boolean): Boolean {
        val fromFlat = Math.toDegrees(atan2(hypot(x, y), abs(z)).toDouble())
        return fromFlat > if (wasUpright) 35 else 45
    }

    /** Gravity sensor reading to clockwise degrees from natural portrait, 0..359. */
    fun gravityOrientation(x: Float, y: Float): Int =
        (90 - Math.toDegrees(atan2(y, -x).toDouble()).roundToInt() + 360) % 360

    /** Value for CaptureRequest.JPEG_ORIENTATION and MediaRecorder.setOrientationHint. */
    fun outputRotation(sensorOrientation: Int, deviceOrientation: Int, front: Boolean): Int {
        val device = if (front) -deviceOrientation else deviceOrientation
        return (sensorOrientation + device + 360) % 360
    }

    /**
     * Maps a tap in the upright preview (0..1 on both axes) to sensor coordinates (0..1).
     * [rotation] is the clockwise angle from the sensor image to the displayed image.
     */
    fun viewToSensor(u: Float, v: Float, rotation: Int, mirrored: Boolean): Pair<Float, Float> {
        val x = if (mirrored) 1f - u else u
        return when (((rotation % 360) + 360) % 360) {
            90 -> v to 1f - x
            180 -> 1f - x to 1f - v
            270 -> 1f - v to x
            else -> x to v
        }
    }

    fun equivalentFocalLength(focalLength: Float, sensorWidth: Float, sensorHeight: Float): Float {
        val diagonal = sqrt(sensorWidth * sensorWidth + sensorHeight * sensorHeight)
        return if (diagonal > 0f) focalLength * 43.27f / diagonal else 0f
    }

    /** "0.6×", "1×", "3.5×". */
    fun zoomLabel(ratio: Float): String {
        val rounded = Math.round(ratio * 10) / 10f
        return if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}×" else String.format(Locale.US, "%.1f×", rounded)
    }
}
