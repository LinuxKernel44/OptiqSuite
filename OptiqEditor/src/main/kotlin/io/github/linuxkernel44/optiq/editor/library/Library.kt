package io.github.linuxkernel44.optiq.editor.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import io.github.linuxkernel44.optiq.editor.photo.RawFiles

enum class Kind(val title: String) { PHOTO("Photo"), VIDEO("Video"), RAW("RAW") }

/** A capture or export of the suite. [key] identifies it in the ratings. */
data class LibraryItem(val uri: String, val kind: Kind, val key: String, val added: Long)

/** Everything when [kind] is null. RAW files count as their own kind, not as photos. */
fun filter(items: List<LibraryItem>, ratings: Map<String, Int>, kind: Kind?, minRating: Int): List<LibraryItem> =
    items.filter { (kind == null || it.kind == kind) && (ratings[it.key] ?: 0) >= minRating }

object Library {
    /** The folders both apps save to. */
    private val FOLDERS = listOf("DCIM/OptiqSuite/", "Pictures/OptiqSuite/", "Movies/OptiqSuite/")

    /** Newest first. Without the media permission only this app's own exports are returned. */
    fun load(context: Context): List<LibraryItem> {
        fun query(collection: Uri, video: Boolean): List<LibraryItem> {
            val found = mutableListOf<LibraryItem>()
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_ADDED,
                ),
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (${FOLDERS.joinToString { "?" }})",
                FOLDERS.toTypedArray(),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(2) ?: continue
                    val kind = when {
                        video -> Kind.VIDEO
                        RawFiles.hasRawName(name) -> Kind.RAW
                        else -> Kind.PHOTO
                    }
                    found += LibraryItem(
                        ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                        kind,
                        cursor.getString(1) + name,
                        cursor.getLong(3),
                    )
                }
            }
            return found
        }
        return (
            query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), video = false) +
                query(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), video = true)
            ).sortedByDescending { it.added }
    }
}

/** Star ratings, kept by this app. The files themselves are never changed. */
class Ratings(context: Context) {
    private val prefs = context.getSharedPreferences("ratings", Context.MODE_PRIVATE)

    fun all(): Map<String, Int> = prefs.all.mapNotNull { (key, value) -> (value as? Int)?.let { key to it } }.toMap()

    fun set(key: String, stars: Int) {
        prefs.edit().apply { if (stars > 0) putInt(key, stars.coerceAtMost(5)) else remove(key) }.apply()
    }
}
