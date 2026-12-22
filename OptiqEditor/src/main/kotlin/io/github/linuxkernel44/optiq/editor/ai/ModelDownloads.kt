package io.github.linuxkernel44.optiq.editor.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.linuxkernel44.optiq.ai.ModelCatalog
import io.github.linuxkernel44.optiq.ai.ModelFile
import io.github.linuxkernel44.optiq.ai.ModelFiles
import io.github.linuxkernel44.optiq.ai.ModelPack
import io.github.linuxkernel44.optiq.ai.copyHashing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Where one file of a download stands. */
data class Progress(val bytes: Long, val verifying: Boolean = false, val waiting: Boolean = false)

/**
 * Fetches model files with the system's download manager, which carries on when the app is closed
 * and resumes after a lost connection. A file is put under its real name only once it checks out.
 */
class ModelDownloads(context: Context) {
    private val context = context.applicationContext
    private val manager = context.getSystemService(DownloadManager::class.java)
    private val ids = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val directory = checkNotNull(context.getExternalFilesDir("models"))
    val files = ModelFiles(directory)

    /** The file being checked right now, by the screen or in the background. */
    val checking: ModelFile? get() = current

    fun anyPending() = ModelCatalog.ALL.any(::pending)

    /** Keeps a problem found in the background until the screen can show it. */
    fun rememberFailure(message: String) = ids.edit().putString(FAILURE, message).apply()

    fun takeFailure(): String? = ids.getString(FAILURE, null)?.also { ids.edit().remove(FAILURE).apply() }

    private fun part(file: ModelFile) = File(directory, file.name + ".download")

    fun pending(pack: ModelPack) = pack.files.any { ids.contains(it.name) }

    fun start(pack: ModelPack, allowMetered: Boolean) {
        for (file in pack.files) {
            if (files.has(file) || ids.contains(file.name)) continue
            part(file).delete()
            val request = DownloadManager.Request(Uri.parse(file.url))
                .setTitle("${pack.title} AI model")
                .setDescription(file.name)
                .setDestinationInExternalFilesDir(context, "models", file.name + ".download")
                .setAllowedOverMetered(allowMetered)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            ids.edit().putLong(file.name, manager.enqueue(request)).apply()
        }
    }

    fun cancel(pack: ModelPack) {
        for (file in pack.files) {
            val id = ids.getLong(file.name, -1)
            if (id >= 0) manager.remove(id)
            ids.edit().remove(file.name).apply()
            part(file).delete()
        }
    }

    /**
     * Looks at what is downloading, and checks and keeps what has arrived. [report] is told where
     * each unfinished file stands. Throws when a file could not be fetched.
     */
    suspend fun update(report: (ModelFile, Progress) -> Unit) = mutex.withLock {
        withContext(Dispatchers.IO) {
            for (pack in ModelCatalog.ALL) {
                for (file in pack.files) {
                    val id = ids.getLong(file.name, -1)
                    if (id < 0) continue
                    var status = -1
                    var reason = 0
                    var bytes = 0L
                    manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
                        if (cursor.moveToFirst()) {
                            status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        }
                    }
                    when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            current = file
                            val problem = try {
                                report(file, Progress(file.bytes, verifying = true))
                                keep(part(file), file)
                            } finally {
                                current = null
                            }
                            ids.edit().remove(file.name).apply()
                            if (problem != null) throw IOException(problem)
                        }
                        DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> report(file, Progress(bytes))
                        DownloadManager.STATUS_PAUSED -> report(file, Progress(bytes, waiting = true))
                        else -> {
                            // Failed, or removed from outside the app.
                            manager.remove(id)
                            ids.edit().remove(file.name).apply()
                            part(file).delete()
                            throw IOException(failure(reason))
                        }
                    }
                }
            }
        }
    }

    /** Gives a downloaded file its real name, or says why it could not. */
    private fun keep(source: File, file: ModelFile): String? {
        val valid = source.length() == file.bytes && source.inputStream().use { copyHashing(it, null) } == file.sha256
        val problem = when {
            !valid -> "${file.name} arrived damaged. Download it again."
            !source.renameTo(files.file(file.name)) -> "${file.name} could not be saved. Download it again."
            else -> null
        }
        if (problem != null) source.delete()
        return problem
    }

    private fun failure(reason: Int) = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough free storage for this model"
        DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_CANNOT_RESUME -> "The connection dropped. Try again."
        else -> "The download failed (code $reason)"
    }

    /**
     * Copies a file the user picked. A known model is recognized and checked; any other GGUF file
     * becomes the custom model or, when its name says mmproj, its vision file. Returns what it was
     * kept as.
     */
    suspend fun import(uri: Uri, progress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        var name = uri.lastPathSegment.orEmpty()
        var size = -1L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                size = it.getLong(1)
            }
        }
        if (size > directory.usableSpace) throw IOException("Not enough free storage for $name")
        val known = ModelCatalog.ALL.flatMap { it.files }.firstOrNull { it.bytes == size }
        val target = when {
            known != null -> known.name
            !name.endsWith(".gguf", ignoreCase = true) -> throw IOException("$name is not a GGUF model file")
            name.contains("mmproj", ignoreCase = true) -> ModelCatalog.CUSTOM_VISION
            else -> ModelCatalog.CUSTOM_MODEL
        }
        val temporary = File(directory, "$target.import")
        try {
            val hash = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temporary.outputStream().use { output ->
                    copyHashing(input, output) { if (size > 0) progress(it.toFloat() / size) }
                }
            }
            if (known != null && hash != known.sha256) throw IOException("$name does not match the published file")
            val magic = ByteArray(4).also { header -> temporary.inputStream().use { it.read(header) } }
            if (known == null && magic.decodeToString() != "GGUF") {
                throw IOException("$name is not a GGUF model file")
            }
            if (!temporary.renameTo(files.file(target))) throw IOException("$name could not be saved")
            target
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val FAILURE = "failure"

        /** Shared, so that the screen and the background job never check the same file at once. */
        val mutex = Mutex()

        @Volatile var current: ModelFile? = null
    }
}
