package io.github.linuxkernel44.optiq.camera.engine

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Size
import kotlin.math.abs

/** One entry of the lens selector: a camera id plus the zoom ratio to apply to it. */
data class Lens(
    val cameraId: String,
    val zoom: Float,
    /** Field of view relative to the main back camera, used for the label. */
    val ratio: Float,
    val front: Boolean,
) {
    val label: String get() = Geometry.zoomLabel(ratio)

    /** Close enough to twice the main camera to be offered as 2×. */
    val isTwo get() = abs(ratio - 2f) < 0.3f
}

object LensCatalog {

    fun load(manager: CameraManager): List<Lens> {
        val cameras = manager.cameraIdList.mapNotNull { id ->
            val info = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return@mapNotNull null
            val capabilities = info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return@mapNotNull null
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE !in capabilities) return@mapNotNull null
            id to info
        }
        val front = cameras.firstOrNull { it.second.facing() == CameraMetadata.LENS_FACING_FRONT }
        val back = cameras.filter { it.second.facing() == CameraMetadata.LENS_FACING_BACK }
        val lenses = mutableListOf<Lens>()
        val main = back.firstOrNull()
        if (main != null) {
            val (mainId, info) = main
            val mainEquivalent = info.equivalent()
            val zoom = info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            val minZoom = zoom?.lower ?: 1f
            val maxZoom = zoom?.upper ?: 1f
            // A logical camera that zooms out below 1x reaches the ultrawide on its own.
            if (minZoom < 0.95f) lenses += Lens(mainId, minZoom, minZoom, front = false)
            lenses += Lens(mainId, 1f, 1f, front = false)
            if (maxZoom >= 2f) lenses += Lens(mainId, 2f, 2f, front = false)
            for ((id, other) in back.drop(1)) {
                val ratio = if (mainEquivalent > 0f) other.equivalent() / mainEquivalent else 0f
                // Skip cameras that duplicate a field of view already offered.
                if (ratio <= 0f || lenses.any { abs(it.ratio - ratio) / ratio < 0.15f }) continue
                lenses += Lens(id, 1f, ratio, front = false)
            }
            lenses.sortBy { it.ratio }
        }
        if (front != null) lenses += Lens(front.first, 1f, 1f, front = true)
        return lenses
    }

    /**
     * The lenses offered while saving RAW: real cameras only, because a RAW frame is the whole
     * sensor and ignores zoom. Falls back to the main camera when none is listed on its own.
     */
    fun loadRaw(manager: CameraManager, lenses: List<Lens>): List<Lens> {
        val all = manager.cameraIdList.mapNotNull { id ->
            val info = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return@mapNotNull null
            val capabilities = info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return@mapNotNull null
            Triple(id, info, capabilities)
        }
        val mainId = lenses.firstOrNull { !it.front && it.ratio == 1f }?.cameraId
        val mainEquivalent = all.firstOrNull { it.first == mainId }?.second?.equivalent() ?: 0f
        fun usable(capabilities: IntArray) = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in capabilities
        val result = mutableListOf<Lens>()
        for ((id, info, capabilities) in all) {
            if (info.facing() != CameraMetadata.LENS_FACING_BACK || !usable(capabilities)) continue
            if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in capabilities) continue
            val ratio = if (mainEquivalent > 0f) info.equivalent() / mainEquivalent else 1f
            if (ratio <= 0f || result.any { abs(it.ratio - ratio) / ratio < 0.15f }) continue
            result += Lens(id, 1f, ratio, front = false)
        }
        // Without a separate camera at 1x, the main one still has to be there.
        if (result.none { abs(it.ratio - 1f) < 0.15f }) {
            all.firstOrNull { it.first == mainId && usable(it.third) }?.let { result += Lens(it.first, 1f, 1f, front = false) }
        }
        result.sortBy { it.ratio }
        // The front camera stays reachable even without RAW; it then shoots JPEG only.
        lenses.firstOrNull { it.front }?.let { result += it }
        return result
    }

    /**
     * The lenses offered at high speed. A camera that combines several sensors may hand a high speed
     * session to the wrong one, so the main sensor's own camera is used when it is listed.
     */
    fun loadHighSpeed(manager: CameraManager, lenses: List<Lens>): List<Lens> {
        val mainId = lenses.firstOrNull { !it.front && it.ratio == 1f }?.cameraId ?: return lenses
        val main = manager.getCameraCharacteristics(mainId)
        if (!main.has(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)) return lenses
        val wanted = main.highSpeedSizes()
        val own = manager.cameraIdList.firstOrNull { id ->
            val info = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return@firstOrNull false
            id != mainId && info.facing() == CameraMetadata.LENS_FACING_BACK &&
                !info.has(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) &&
                abs(info.equivalent() / main.equivalent() - 1f) < 0.15f && info.highSpeedSizes().containsAll(wanted)
        } ?: return lenses
        val maxZoom = manager.getCameraCharacteristics(own).get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 1f
        return listOfNotNull(
            Lens(own, 1f, 1f, front = false),
            Lens(own, 2f, 2f, front = false).takeIf { maxZoom >= 2f },
            // The front camera stays reachable even without high speed.
            lenses.firstOrNull { it.front },
        )
    }

    /**
     * The sensor behind [camera] at 1x, or [camera] itself if it is a single one. A combined camera
     * may describe its colors with a stand-in matrix, which the sensor's own does not.
     */
    fun mainSensor(manager: CameraManager, camera: CameraCharacteristics): CameraCharacteristics =
        camera.physicalCameraIds
            .mapNotNull { runCatching { manager.getCameraCharacteristics(it) }.getOrNull() }
            .minByOrNull { abs(it.equivalent() - camera.equivalent()) }
            ?: camera

    private fun CameraCharacteristics.has(capability: Int) =
        get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(capability) == true

    private fun CameraCharacteristics.highSpeedSizes(): Set<Size> =
        get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.highSpeedVideoSizes.orEmpty().toSet()

    private fun CameraCharacteristics.facing() = get(CameraCharacteristics.LENS_FACING)

    private fun CameraCharacteristics.equivalent(): Float {
        val focal = get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 0f
        val size = get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return 0f
        return Geometry.equivalentFocalLength(focal, size.width, size.height)
    }
}
