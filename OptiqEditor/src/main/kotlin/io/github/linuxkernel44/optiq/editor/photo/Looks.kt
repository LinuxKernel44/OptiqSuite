package io.github.linuxkernel44.optiq.editor.photo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.linuxkernel44.optiq.common.SuiteMedia
import java.io.ByteArrayOutputStream
import java.io.File

/** LUTs and presets the user imported, kept in the app's own storage. */
object Looks {
    private const val MAX_BYTES = 20_000_000

    class Imported(val name: String, val lut: CubeLut?, val preset: ByteArray?)

    fun luts(context: Context): List<String> = names(folder(context, "luts"))

    fun presets(context: Context): List<String> = names(folder(context, "presets"))

    fun loadLut(context: Context, name: String): CubeLut =
        File(folder(context, "luts"), name).bufferedReader().useLines { CubeLut.parse(it) }

    fun loadPreset(context: Context, name: String): ByteArray = File(folder(context, "presets"), name).readBytes()

    /** Reads a .cube or .xmp file, checks it, and keeps a copy. */
    fun import(context: Context, uri: Uri): Imported {
        val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                require(out.size() <= MAX_BYTES) { "This file is too large to be a LUT or a preset" }
            }
            out.toByteArray()
        }
        // The name comes from whoever made the file, so only harmless characters are kept.
        val name = displayName(context, uri).substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9 _()+-]"), "_").trim().take(60).ifEmpty { "Look" }
        val isLut = String(bytes, Charsets.ISO_8859_1).contains("LUT_3D_SIZE") ||
            String(bytes, Charsets.ISO_8859_1).contains("LUT_1D_SIZE")
        return if (isLut) {
            val lut = CubeLut.parse(bytes.inputStream().bufferedReader().lineSequence())
            File(folder(context, "luts"), name).writeBytes(bytes)
            Imported(name, lut, null)
        } else {
            XmpPreset.apply(bytes, Adjustments())
            File(folder(context, "presets"), name).writeBytes(bytes)
            Imported(name, null, bytes)
        }
    }

    /** Writes the current look as an XMP preset in Downloads and keeps it in the list. */
    fun save(context: Context, adjustments: Adjustments): String {
        val name = SuiteMedia.fileName("OQ_look", "xmp")
        val bytes = XmpPreset.write(adjustments, name.removeSuffix(".xmp")).toByteArray()
        // A generic type, or the system appends its own extension to the name.
        val uri = SuiteMedia.createDownload(context, name, "application/octet-stream")
        try {
            checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
            SuiteMedia.publish(context, uri)
        } catch (e: Exception) {
            SuiteMedia.discard(context, uri)
            throw e
        }
        File(folder(context, "presets"), name.removeSuffix(".xmp")).writeBytes(bytes)
        return name
    }

    private fun folder(context: Context, name: String) = File(context.filesDir, name).apply { mkdirs() }

    private fun names(folder: File) = folder.list()?.sorted().orEmpty()

    private fun displayName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
}
