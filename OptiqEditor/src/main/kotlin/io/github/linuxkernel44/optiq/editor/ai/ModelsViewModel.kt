package io.github.linuxkernel44.optiq.editor.ai

import android.app.ActivityManager
import android.app.Application
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.linuxkernel44.optiq.ai.ModelCatalog
import io.github.linuxkernel44.optiq.ai.ModelPack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

data class PackState(
    val pack: ModelPack,
    val installed: Boolean,
    val downloading: Boolean,
    val downloaded: Long = 0,
    val verifying: Boolean = false,
    val waiting: Boolean = false,
)

data class ModelsState(
    val packs: List<PackState> = emptyList(),
    val active: String? = null,
    val custom: Boolean = false,
    val freeBytes: Long = 0,
    val memoryGigabytes: Int = 0,
    /** A file being imported, from 0 to 1. */
    val importing: Float? = null,
    val message: String? = null,
)

class ModelsViewModel(application: Application) : AndroidViewModel(application) {

    private val downloads = ModelDownloads(application)
    private val files = downloads.files
    private val memory = ActivityManager.MemoryInfo().also {
        application.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
    }

    private val _state = MutableStateFlow(ModelsState())
    val state = _state.asStateFlow()

    /** Where the unfinished files stood when last looked at. */
    private var progress: Map<String, Progress> = emptyMap()

    /** Keeps the screen current while it is shown. */
    suspend fun watch() {
        while (kotlin.coroutines.coroutineContext.isActive) {
            refresh()
            delay(700)
        }
    }

    private suspend fun refresh() {
        // While a file is being checked in the background, show what is known rather than wait.
        if (downloads.checking == null) {
            val seen = mutableMapOf<String, Progress>()
            try {
                downloads.update { file, value ->
                    seen[file.name] = value
                    if (value.verifying) publish(seen)
                }
            } catch (e: IOException) {
                report(e.message ?: "The download failed", e)
            }
            progress = seen
        }
        downloads.takeFailure()?.let { message -> _state.update { it.copy(message = message) } }
        publish(progress)
    }

    private fun publish(progress: Map<String, Progress>) {
        val packs = ModelCatalog.ALL.map { pack ->
            val done = pack.files.sumOf { if (files.has(it)) it.bytes else progress[it.name]?.bytes ?: 0 }
            PackState(
                pack,
                installed = files.installed(pack),
                downloading = downloads.pending(pack),
                downloaded = done,
                verifying = pack.files.any { progress[it.name]?.verifying == true || it == downloads.checking },
                waiting = pack.files.any { progress[it.name]?.waiting == true },
            )
        }
        _state.update {
            it.copy(
                packs = packs,
                active = files.activeTier(),
                custom = files.hasCustom,
                freeBytes = getApplication<Application>().getExternalFilesDir(null)?.usableSpace ?: 0,
                // Android reports less than the phone has, so round up to the size it was sold with.
                memoryGigabytes = 2 * ((memory.totalMem + (1L shl 31) - 1) shr 31).toInt(),
            )
        }
    }

    /** True when a download would use a connection that may cost money. */
    fun metered() = getApplication<Application>().getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun download(pack: ModelPack, allowMetered: Boolean) {
        val missing = pack.files.filterNot(files::has).sumOf { it.bytes }
        if (missing + SPARE_BYTES > _state.value.freeBytes) {
            _state.update { it.copy(message = "Free some storage first: this model needs ${gigabytes(missing)}") }
            return
        }
        downloads.start(pack, allowMetered)
        viewModelScope.launch { refresh() }
    }

    fun cancel(pack: ModelPack) {
        downloads.cancel(pack)
        viewModelScope.launch { refresh() }
    }

    fun delete(pack: ModelPack) {
        files.delete(pack)
        viewModelScope.launch { refresh() }
    }

    fun deleteCustom() {
        files.deleteCustom()
        viewModelScope.launch { refresh() }
    }

    fun use(tier: String) {
        files.choose(tier)
        viewModelScope.launch { refresh() }
    }

    fun import(uris: List<Uri>) {
        if (_state.value.importing != null) return
        viewModelScope.launch {
            val kept = mutableListOf<String>()
            try {
                for (uri in uris) {
                    _state.update { it.copy(importing = 0f) }
                    kept += File(downloads.import(uri) { done -> _state.update { it.copy(importing = done) } }).name
                }
                _state.update { it.copy(message = "Imported ${kept.joinToString()}") }
            } catch (e: Exception) {
                report(e.message ?: "The file could not be imported", e)
            }
            _state.update { it.copy(importing = null) }
            refresh()
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun report(message: String, cause: Throwable) {
        Log.e("OptiqEditor", message, cause)
        _state.update { it.copy(message = message) }
    }

    private companion object {
        /** Left free beyond the model itself, so that the phone keeps working. */
        const val SPARE_BYTES = 1L shl 30
    }
}

fun gigabytes(bytes: Long): String =
    if (bytes >= 100_000_000) String.format(java.util.Locale.US, "%.1f GB", bytes / 1e9) else "${bytes / 1_000_000} MB"
