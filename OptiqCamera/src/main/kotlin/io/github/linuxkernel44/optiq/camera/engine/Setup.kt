package io.github.linuxkernel44.optiq.camera.engine

import kotlin.math.abs

enum class ZoomChoice { WIDE, ONE, TWO, TELE }

enum class VideoChoice { SLOW, UHD, FHD }

/** Several settings to change at once. A null value leaves that setting as it is. */
data class Setup(
    val mode: CaptureMode? = null,
    val front: Boolean? = null,
    val zoom: ZoomChoice? = null,
    val video: VideoChoice? = null,
    val flash: FlashMode? = null,
    /** Exposure compensation in stops. */
    val stops: Float? = null,
    val raw: Boolean? = null,
    /** A shutter fast enough to stop motion, applied only where the camera is currently slower. */
    val shutterNs: Long? = null,
) {
    val isEmpty get() = this == Setup()

    companion object {
        /** The lens nearest to what was asked for, among those on the wanted side of the phone. */
        fun pickLens(lenses: List<Lens>, front: Boolean, zoom: ZoomChoice): Lens? {
            val side = lenses.filter { it.front == front }.ifEmpty { lenses }
            return when (zoom) {
                ZoomChoice.WIDE -> side.minByOrNull { it.ratio }
                ZoomChoice.ONE -> side.minByOrNull { abs(it.ratio - 1f) }
                ZoomChoice.TWO -> side.minByOrNull { abs(it.ratio - 2f) }
                ZoomChoice.TELE -> side.maxByOrNull { it.ratio }
            }
        }

        fun pickQuality(qualities: List<VideoQuality>, choice: VideoChoice): VideoQuality? = when (choice) {
            // The fastest, and among equals the largest. Nothing below 60 fps counts as slow motion.
            VideoChoice.SLOW -> qualities.filter { it.fps >= 60 }.maxWithOrNull(compareBy<VideoQuality> { it.fps }.thenBy { it.height })
            VideoChoice.UHD -> qualities.filter { it.height == 2160 }.minByOrNull { it.fps }
            VideoChoice.FHD -> qualities.filter { it.height == 1080 }.minByOrNull { it.fps }
        }
    }
}
