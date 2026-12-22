package io.github.linuxkernel44.optiq.editor.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import io.github.linuxkernel44.optiq.common.SuiteMedia
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

object PhotoFiles {

    /** Decodes upright (EXIF orientation applied) in sRGB, at most [maxEdge] pixels on the long side. */
    fun decode(context: Context, uri: Uri, maxEdge: Int = Int.MAX_VALUE): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val size = info.size
            val scale = min(1f, maxEdge.toFloat() / maxOf(size.width, size.height))
            if (scale < 1f) {
                decoder.setTargetSize(
                    (size.width * scale).toInt().coerceAtLeast(1),
                    (size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    }

    /**
     * Saves a new JPEG in Pictures/OptiqSuite, carrying over the shooting data of [original].
     * [shooting] fills what Android cannot read from a RAW file itself.
     */
    fun export(context: Context, rendered: Bitmap, original: Uri, shooting: Shooting? = null): Uri {
        val uri = SuiteMedia.createExport(context, SuiteMedia.fileName("OQ_edit", "jpg"), "image/jpeg")
        try {
            checkNotNull(context.contentResolver.openOutputStream(uri)).use {
                check(rendered.compress(Bitmap.CompressFormat.JPEG, 97, it)) { "JPEG encoding failed" }
            }
            runCatching { copyExif(context, original, uri, rendered.width, rendered.height, shooting) }
                .onFailure { Log.w("OptiqEditor", "Shooting data was not copied", it) }
            SuiteMedia.publish(context, uri)
            return uri
        } catch (e: Exception) {
            SuiteMedia.discard(context, uri)
            throw e
        }
    }

    private fun copyExif(context: Context, from: Uri, to: Uri, width: Int, height: Int, shooting: Shooting?) {
        val source = runCatching {
            checkNotNull(context.contentResolver.openInputStream(from)).use { ExifInterface(it) }
        }.getOrNull()
        checkNotNull(context.contentResolver.openFileDescriptor(to, "rw")).use { file ->
            val target = ExifInterface(file.fileDescriptor)
            for (tag in TAGS) source?.getAttribute(tag)?.let { target.setAttribute(tag, it) }
            shooting?.let { fill(target, it) }
            target.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            target.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            target.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            target.setAttribute(ExifInterface.TAG_SOFTWARE, "OptiqEditor")
            target.saveAttributes()
        }
    }

    private fun fill(target: ExifInterface, shooting: Shooting) {
        fun set(tag: String, value: String?) {
            if (value != null && target.getAttribute(tag) == null) target.setAttribute(tag, value)
        }
        set(ExifInterface.TAG_MAKE, shooting.make)
        set(ExifInterface.TAG_MODEL, shooting.model)
        set(ExifInterface.TAG_LENS_MODEL, shooting.lens)
        set(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, shooting.iso.takeIf { it > 0 }?.roundToInt()?.toString())
        set(ExifInterface.TAG_EXPOSURE_TIME, shooting.seconds.takeIf { it > 0 }?.toString())
        set(ExifInterface.TAG_F_NUMBER, shooting.aperture.takeIf { it > 0 }?.toString())
        set(ExifInterface.TAG_FOCAL_LENGTH, shooting.focalLength.takeIf { it > 0 }?.let { "${(it * 100).roundToInt()}/100" })
        set(
            ExifInterface.TAG_DATETIME_ORIGINAL,
            shooting.time.takeIf { it > 0 }?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(it * 1000)) },
        )
    }

    private val TAGS = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    )
}
