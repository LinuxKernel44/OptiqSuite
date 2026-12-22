package io.github.linuxkernel44.optiq.common

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MediaStore entries written by the suite. Entries stay pending until [publish] is called. */
object SuiteMedia {
    const val FOLDER = "OptiqSuite"

    fun fileName(prefix: String, extension: String, timeMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timeMillis))
        return "${prefix}_$stamp.$extension"
    }

    fun createCapture(context: Context, name: String, mimeType: String): Uri = create(
        context,
        if (mimeType.startsWith("video/")) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        },
        name,
        mimeType,
        "${Environment.DIRECTORY_DCIM}/$FOLDER",
    )

    fun createExport(context: Context, name: String, mimeType: String): Uri = create(
        context,
        if (mimeType.startsWith("video/")) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        },
        name,
        mimeType,
        if (mimeType.startsWith("video/")) "${Environment.DIRECTORY_MOVIES}/$FOLDER" else "${Environment.DIRECTORY_PICTURES}/$FOLDER",
    )

    fun createDownload(context: Context, name: String, mimeType: String): Uri = create(
        context,
        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        name,
        mimeType,
        "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER",
    )

    private fun create(context: Context, collection: Uri, name: String, mimeType: String, path: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return checkNotNull(context.contentResolver.insert(collection, values)) { "MediaStore rejected $name" }
    }

    fun publish(context: Context, uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(uri, values, null, null)
    }

    fun discard(context: Context, uri: Uri) {
        context.contentResolver.delete(uri, null, null)
    }
}
