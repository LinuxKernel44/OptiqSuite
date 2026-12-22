package io.github.linuxkernel44.optiq.camera.engine

import android.net.Uri
import android.util.Size

enum class CaptureMode { PHOTO, VIDEO }

enum class FlashMode(val label: String) { OFF("Flash off"), AUTO("Flash auto"), ON("Flash on") }

data class VideoQuality(val width: Int, val height: Int, val fps: Int) {
    val label: String
        get() = when (height) {
            2160 -> "4K $fps"
            else -> "${height}p $fps"
        }
}

data class Shot(val uri: Uri, val mimeType: String)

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
    val ready: Boolean = false,
    val capturing: Boolean = false,
    /** SystemClock.elapsedRealtime() when recording started, or null. */
    val recordingSince: Long? = null,
    val startingRecording: Boolean = false,
    val lastShot: Shot? = null,
    /** Incremented each time a still is exposed, to drive the shutter blink. */
    val shutterCount: Int = 0,
    val message: String? = null,
)
