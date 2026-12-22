package io.github.linuxkernel44.optiq.editor.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import io.github.linuxkernel44.optiq.common.SuiteMedia
import kotlin.math.min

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

    /** Saves a new JPEG in Pictures/OptiqSuite, carrying over the shooting data of [original]. */
    fun export(context: Context, rendered: Bitmap, original: Uri): Uri {
        val uri = SuiteMedia.createExport(context, SuiteMedia.fileName("OQ_edit", "jpg"), "image/jpeg")
        try {
            checkNotNull(context.contentResolver.openOutputStream(uri)).use {
                check(rendered.compress(Bitmap.CompressFormat.JPEG, 97, it)) { "JPEG encoding failed" }
            }
            runCatching { copyExif(context, original, uri, rendered.width, rendered.height) }
                .onFailure { Log.w("OptiqEditor", "Shooting data was not copied", it) }
            SuiteMedia.publish(context, uri)
            return uri
        } catch (e: Exception) {
            SuiteMedia.discard(context, uri)
            throw e
        }
    }

    private fun copyExif(context: Context, from: Uri, to: Uri, width: Int, height: Int) {
        val source = checkNotNull(context.contentResolver.openInputStream(from)).use { ExifInterface(it) }
        checkNotNull(context.contentResolver.openFileDescriptor(to, "rw")).use { file ->
            val target = ExifInterface(file.fileDescriptor)
            for (tag in TAGS) source.getAttribute(tag)?.let { target.setAttribute(tag, it) }
            target.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            target.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            target.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            target.setAttribute(ExifInterface.TAG_SOFTWARE, "OptiqEditor")
            target.saveAttributes()
        }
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
