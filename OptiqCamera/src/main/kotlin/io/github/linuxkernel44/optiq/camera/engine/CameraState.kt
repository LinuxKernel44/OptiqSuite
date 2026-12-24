package io.github.linuxkernel44.optiq.camera.engine

import android.net.Uri
import android.util.Size

enum class CaptureMode { PHOTO, VIDEO }

enum class FlashMode(val label: String) { OFF("Flash off"), AUTO("Flash auto"), ON("Flash on") }

data class VideoQuality(val width: Int, val height: Int, val fps: Int, val highSpeed: Boolean = false) {
    val label: String
        get() = when (height) {
            2160 -> "4K $fps"
            else -> "${height}p $fps"
        }
}

/** How a chosen video quality is kept between launches. */
fun VideoQuality.encode() = "$width,$height,$fps,$highSpeed"

/** Null for anything that is not a video quality. */
fun decodeVideoQuality(text: String?): VideoQuality? {
    val parts = text?.split(',')?.takeIf { it.size == 4 } ?: return null
    return VideoQuality(
        parts[0].toIntOrNull() ?: return null,
        parts[1].toIntOrNull() ?: return null,
        parts[2].toIntOrNull() ?: return null,
        parts[3] == "true",
    )
}

data class Shot(val uri: Uri, val mimeType: String)

/** Manual overrides. A null value means the camera decides. */
data class Manual(
    /** Sensitivity and shutter are both set or both null: Camera2 has no priority modes. */
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val kelvin: Int? = null,
    /** Focus distance in diopters, 0 being infinity. */
    val focus: Float? = null,
    /** Exposure compensation in camera steps, used only while exposure is automatic. */
    val ev: Int = 0,
) {
    val manualExposure get() = iso != null && shutterNs != null
}

/** What the current camera lets the user set. Empty ranges hide the matching control. */
data class ManualLimits(
    val iso: IntRange = IntRange.EMPTY,
    val shutterNs: LongRange = LongRange.EMPTY,
    val maxFocus: Float = 0f,
    val ev: IntRange = 0..0,
    val evStep: Float = 0f,
    val whiteBalance: Boolean = false,
) {
    val exposure get() = !iso.isEmpty() && !shutterNs.isEmpty()
}

/** What the camera is currently doing on its own, shown next to the automatic settings. */
data class Metered(val iso: Int = 0, val shutterNs: Long = 0, val focus: Float = 0f)

data class CameraState(
    val lenses: List<Lens> = emptyList(),
    val lens: Lens? = null,
    val mode: CaptureMode = CaptureMode.PHOTO,
    val flash: FlashMode = FlashMode.OFF,
    val flashAvailable: Boolean = false,
    val zoom: Float = 1f,
    val videoQualities: List<VideoQuality> = emptyList(),
    val videoQuality: VideoQuality? = null,
    /** Preview buffer size in sensor orientation (wider than tall). */
    val previewSize: Size = Size(1440, 1080),
    val sensorOrientation: Int = 90,
    val photoMegapixels: Float = 0f,
    /** Whether a DNG is saved next to each photo. */
    val raw: Boolean = false,
    val rawAvailable: Boolean = false,
    val manual: Manual = Manual(),
    val limits: ManualLimits = ManualLimits(),
    val metered: Metered = Metered(),
    val ready: Boolean = false,
    val capturing: Boolean = false,
    /** SystemClock.elapsedRealtime() when recording started, or null. */
    val recordingSince: Long? = null,
    val startingRecording: Boolean = false,
    val lastShot: Shot? = null,
    /** Incremented each time a still is exposed, to drive the shutter blink. */
    val shutterCount: Int = 0,
    val message: String? = null,
) {
    /** High frame rates leave exposure, focus and white balance to the camera. */
    val highSpeed get() = mode == CaptureMode.VIDEO && videoQuality?.highSpeed == true
}
