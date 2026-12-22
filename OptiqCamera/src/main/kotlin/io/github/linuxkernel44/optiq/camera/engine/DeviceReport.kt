package io.github.linuxkernel44.optiq.camera.engine

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import io.github.linuxkernel44.optiq.common.SuiteMedia
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Array as ReflectArray

/**
 * Lists what this phone's cameras and encoders offer to third-party apps. It holds hardware
 * capabilities only: no serial number, account or location.
 */
object DeviceReport {

    fun build(context: Context): JSONObject {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val manager = context.getSystemService(CameraManager::class.java)
        val cameras = JSONObject()
        val physical = linkedSetOf<String>()
        for (id in manager.cameraIdList) {
            cameras.put(id, describe(manager, id))
            runCatching { physical += manager.getCameraCharacteristics(id).physicalCameraIds }
        }
        for (id in physical - manager.cameraIdList.toSet()) {
            cameras.put(id, describe(manager, id).put("physicalOnly", true))
        }
        // Ids some vendors leave out of the public list but still answer for.
        for (id in (0..9).map(Int::toString) - manager.cameraIdList.toSet() - physical) {
            val hidden = describe(manager, id)
            if (!hidden.has("error")) cameras.put(id, hidden.put("unlisted", true))
        }
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("soc", "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
            .put("android", Build.VERSION.RELEASE)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("ramBytes", memory.totalMem)
            .put("publicCameraIds", JSONArray(manager.cameraIdList.toList()))
            .put("cameras", cameras)
            .put("videoEncoders", encoders())
    }

    /** Writes the report to Downloads/OptiqSuite and returns its uri. */
    fun save(context: Context): Uri {
        val report = build(context).toString(2)
        val uri = SuiteMedia.createDownload(context, SuiteMedia.fileName("device-report", "json"), "application/json")
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(report.toByteArray()) }
        SuiteMedia.publish(context, uri)
        return uri
    }

    private fun describe(manager: CameraManager, id: String): JSONObject {
        val out = JSONObject()
        val info = try {
            manager.getCameraCharacteristics(id)
        } catch (e: Exception) {
            return out.put("error", e.javaClass.simpleName)
        }
        for (key in info.keys) {
            if (key == CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) continue
            runCatching {
                @Suppress("UNCHECKED_CAST")
                val value = info.get(key as CameraCharacteristics.Key<Any>)
                out.put(key.name, json(value))
            }
        }
        val map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        if (map != null) {
            val formats = JSONObject()
            fun sizes(name: String, list: kotlin.Array<android.util.Size>?) {
                if (!list.isNullOrEmpty()) formats.put(name, JSONArray(list.map { "${it.width}x${it.height}" }))
            }
            sizes("jpeg", map.getOutputSizes(ImageFormat.JPEG))
            sizes("jpegHighResolution", map.getHighResolutionOutputSizes(ImageFormat.JPEG))
            sizes("raw", map.getOutputSizes(ImageFormat.RAW_SENSOR))
            sizes("yuv", map.getOutputSizes(ImageFormat.YUV_420_888))
            sizes("p010", map.getOutputSizes(ImageFormat.YCBCR_P010))
            sizes("preview", map.getOutputSizes(SurfaceTexture::class.java))
            sizes("recorder", map.getOutputSizes(MediaRecorder::class.java))
            out.put("streams", formats)
            out.put(
                "highSpeedVideo",
                JSONArray(
                    map.highSpeedVideoSizes.map { size ->
                        "${size.width}x${size.height} ${map.getHighSpeedVideoFpsRangesFor(size).joinToString()}"
                    },
                ),
            )
        }
        out.put("physicalCameraIds", JSONArray(info.physicalCameraIds.toList()))
        out.put("requestKeys", JSONArray(info.availableCaptureRequestKeys.map { it.name }))
        out.put("sessionKeys", JSONArray(info.availableSessionKeys?.map { it.name }.orEmpty()))
        return out
    }

    private fun json(value: Any?): Any = when {
        value == null -> JSONObject.NULL
        value is Boolean || value is Int || value is Long || value is String -> value
        // Has no readable toString, so list the HDR formats it holds.
        Build.VERSION.SDK_INT >= 33 && value is DynamicRangeProfiles -> JSONArray(value.supportedProfiles.sorted())
        value.javaClass.isArray -> {
            val length = ReflectArray.getLength(value)
            // Large tables such as tone curves add size without telling us anything.
            if (length > 64) "$length values" else JSONArray((0 until length).map { json(ReflectArray.get(value, it)) })
        }
        else -> value.toString()
    }

    private fun encoders(): JSONArray {
        val out = JSONArray()
        for (codec in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (!codec.isEncoder) continue
            for (type in codec.supportedTypes.filter { it.startsWith("video/") }) {
                val capabilities = codec.getCapabilitiesForType(type)
                val video = capabilities.videoCapabilities ?: continue
                out.put(
                    JSONObject()
                        .put("name", codec.name)
                        .put("type", type)
                        .put("hardware", codec.isHardwareAccelerated)
                        .put("maxWidth", video.supportedWidths.upper)
                        .put("maxHeight", video.supportedHeights.upper)
                        .put("uhd120", runCatching { video.areSizeAndRateSupported(3840, 2160, 120.0) }.getOrDefault(false))
                        .put("uhd60", runCatching { video.areSizeAndRateSupported(3840, 2160, 60.0) }.getOrDefault(false))
                        .put("profiles", JSONArray(capabilities.profileLevels.map { it.profile }.distinct())),
                )
            }
        }
        return out
    }
}
