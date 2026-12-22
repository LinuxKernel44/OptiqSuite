package io.github.linuxkernel44.optiq.editor.photo

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

data class PhotoState(
    val uri: Uri? = null,
    val adjustments: Adjustments = Adjustments(),
    val comparing: Boolean = false,
    val preview: ImageBitmap? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** True while there are changes that were not exported. */
    val dirty: Boolean = false,
    val exporting: Boolean = false,
    val exported: Uri? = null,
    val message: String? = null,
)

class PhotoViewModel(application: Application) : AndroidViewModel(application) {

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "optiq-render") }
    private val renderThread = executor.asCoroutineDispatcher()
    private val previewRenderer = PhotoRenderer()

    /** Two buffers, so a frame is never overwritten while it is being drawn. */
    private val buffers = arrayOfNulls<Bitmap>(2)
    private var next = 0

    private var history = History(Adjustments())
    private var exportedAdjustments = Adjustments()
    private val loaded = MutableStateFlow(false)

    private val _state = MutableStateFlow(PhotoState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                _state.map { if (it.comparing) it.adjustments.geometryOnly() else it.adjustments }.distinctUntilChanged(),
                loaded,
            ) { adjustments, ready -> adjustments.takeIf { ready } }
                .conflate()
                .collect { adjustments -> if (adjustments != null) draw(adjustments) }
        }
    }

    fun open(uri: Uri) {
        if (_state.value.uri == uri) return
        loaded.value = false
        history = History(Adjustments())
        exportedAdjustments = Adjustments()
        _state.value = PhotoState(uri = uri)
        viewModelScope.launch {
            try {
                withContext(renderThread) {
                    val bitmap = PhotoFiles.decode(getApplication(), uri, PREVIEW_EDGE)
                    previewRenderer.setSource(bitmap)
                    bitmap.recycle()
                }
                loaded.value = true
            } catch (e: Exception) {
                report("This photo could not be opened", e)
            }
        }
    }

    /** Forgets the open photo, so that opening it again starts clean. */
    fun reset() {
        loaded.value = false
        _state.value = PhotoState()
    }

    private suspend fun draw(adjustments: Adjustments) {
        try {
            val frame = withContext(renderThread) {
                previewRenderer.render(adjustments, buffers[next]).also {
                    buffers[next] = it
                    next = 1 - next
                }
            }
            _state.update { it.copy(preview = frame.asImageBitmap()) }
            // Give the UI a frame to draw before the older buffer is reused.
            kotlinx.coroutines.delay(16)
        } catch (e: Exception) {
            report("The preview could not be rendered", e)
        }
    }

    /** Live change while a slider moves. Call [commit] when it is released. */
    fun change(transform: (Adjustments) -> Adjustments) {
        _state.update {
            val adjustments = transform(it.adjustments)
            it.copy(adjustments = adjustments, dirty = adjustments != exportedAdjustments)
        }
    }

    fun commit() {
        history.commit(_state.value.adjustments)
        publishHistory()
    }

    fun apply(transform: (Adjustments) -> Adjustments) {
        change(transform)
        commit()
    }

    fun undo() {
        commit()
        val previous = history.undo()
        change { previous }
        publishHistory()
    }

    fun redo() {
        val following = history.redo()
        change { following }
        publishHistory()
    }

    fun compare(active: Boolean) = _state.update { it.copy(comparing = active) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun export() {
        val current = _state.value
        val uri = current.uri ?: return
        if (current.exporting || !loaded.value) return
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val full = withContext(Dispatchers.IO) { PhotoFiles.decode(context, uri) }
                // A second renderer keeps the preview's source texture untouched.
                val rendered = withContext(renderThread) {
                    val renderer = PhotoRenderer()
                    try {
                        renderer.setSource(full)
                        full.recycle()
                        renderer.render(current.adjustments)
                    } finally {
                        renderer.release()
                        previewRenderer.makeCurrent()
                    }
                }
                val saved = withContext(Dispatchers.IO) { PhotoFiles.export(context, rendered, uri) }
                rendered.recycle()
                exportedAdjustments = current.adjustments
                _state.update {
                    it.copy(
                        exporting = false,
                        exported = saved,
                        dirty = it.adjustments != exportedAdjustments,
                        message = "Saved in Pictures/OptiqSuite",
                    )
                }
            } catch (e: Exception) {
                report("Export failed. Check free storage.", e)
            } catch (e: OutOfMemoryError) {
                report("Not enough memory to export this photo", e)
            }
        }
    }

    private fun publishHistory() = _state.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }

    private fun report(message: String, cause: Throwable) {
        Log.e("OptiqEditor", message, cause)
        _state.update { it.copy(message = message, exporting = false) }
    }

    override fun onCleared() {
        executor.execute { previewRenderer.release() }
        executor.shutdown()
    }

    private companion object {
        const val PREVIEW_EDGE = 1600
    }
}
