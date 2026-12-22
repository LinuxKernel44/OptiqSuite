package io.github.linuxkernel44.optiq.editor.photo

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The native decoder. See src/main/cpp/raw.cpp. */
internal object LibRaw {
    init {
        System.loadLibrary("optiqraw")
    }

    /** Fills [size] with width and height, [names] with make, model and lens, [values] with ISO, seconds, f-number, millimeters and time. */
    external fun decode(fd: Int, maxEdge: Int, size: IntArray, names: Array<String?>, values: DoubleArray): ByteBuffer

    external fun free(buffer: ByteBuffer)
}

/** How a RAW file was shot, as far as it says. Zero or null means it does not. */
data class Shooting(
    val make: String?,
    val model: String?,
    val lens: String?,
    val iso: Double,
    val seconds: Double,
    val aperture: Double,
    val focalLength: Double,
    /** Seconds since 1970. */
    val time: Long,
)

/** A developed RAW file: half-float RGBA in linear light. Its memory is released by [close]. */
class RawImage(val pixels: ByteBuffer, val width: Int, val height: Int, val shooting: Shooting) : AutoCloseable {
    override fun close() = LibRaw.free(pixels)
}

object RawFiles {
    private val EXTENSIONS = setOf("dng", "cr2", "cr3", "crw", "nef", "nrw", "arw", "srf", "sr2", "raf", "orf", "rw2", "pef", "srw", "3fr", "iiq", "rwl")

    fun hasRawName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** Decides by file name first: providers report many different types for the same format. */
    fun isRaw(context: Context, uri: Uri): Boolean {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (name != null && hasRawName(name)) return true
        val type = context.contentResolver.getType(uri) ?: return false
        return type.startsWith("image/x-") && type.substringAfterLast('-').lowercase() in EXTENSIONS + "dng"
    }

    /** Upright, at most [maxEdge] pixels on the long side. */
    fun develop(context: Context, uri: Uri, maxEdge: Int = Int.MAX_VALUE): RawImage {
        checkNotNull(context.contentResolver.openFileDescriptor(uri, "r")).use { file ->
            // Some providers hand out a stream rather than a file, which cannot be mapped.
            if (file.statSize > 0) return decode(file.fd, maxEdge)
        }
        val copy = File.createTempFile("raw", null, context.cacheDir)
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input -> copy.outputStream().use(input::copyTo) }
            copy.inputStream().use { input ->
                ParcelFileDescriptor.dup(input.fd).use { return decode(it.fd, maxEdge) }
            }
        } finally {
            copy.delete()
        }
    }

    private fun decode(fd: Int, maxEdge: Int): RawImage {
        val size = IntArray(2)
        val names = arrayOfNulls<String>(3)
        val values = DoubleArray(5)
        val pixels = LibRaw.decode(fd, maxEdge, size, names, values).order(ByteOrder.nativeOrder())
        val shooting = Shooting(names[0], names[1], names[2], values[0], values[1], values[2], values[3], values[4].toLong())
        return RawImage(pixels, size[0], size[1], shooting)
    }
}
