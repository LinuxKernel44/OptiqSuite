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
    /** The file could not be opened. */
    val failed: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** True while there are changes that were not exported. */
    val dirty: Boolean = false,
    val exporting: Boolean = false,
    val exported: Uri? = null,
    val message: String? = null,
    val luts: List<String> = emptyList(),
    val presets: List<String> = emptyList(),
    val scope: Scope? = null,
    val scopeImage: ImageBitmap? = null,
)

private data class Frame(val adjustments: Adjustments, val scope: Scope?)

class PhotoViewModel(application: Application) : AndroidViewModel(application) {

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "optiq-render") }
    private val renderThread = executor.asCoroutineDispatcher()
    private val previewRenderer = PhotoRenderer()

    /** Two buffers, so a frame is never overwritten while it is being drawn. */
    private val buffers = arrayOfNulls<Bitmap>(2)
    private var next = 0

    /** Only touched on the render thread. */
    private val lutCache = mutableMapOf<String, CubeLut>()

    private var history = History(Adjustments())
    private var exportedAdjustments = Adjustments()
    private val loaded = MutableStateFlow(false)

    private val _state = MutableStateFlow(PhotoState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                _state.map { Frame(if (it.comparing) it.adjustments.geometryOnly() else it.adjustments, it.scope) }
                    .distinctUntilChanged(),
                loaded,
            ) { frame, ready -> frame.takeIf { ready } }
                .conflate()
                .collect { frame -> if (frame != null) draw(frame) }
        }
    }

    fun open(uri: Uri) {
        if (_state.value.uri == uri) return
        loaded.value = false
        history = History(Adjustments())
        exportedAdjustments = Adjustments()
        _state.value = PhotoState(
            uri = uri,
            luts = Looks.luts(getApplication()),
            presets = Looks.presets(getApplication()),
        )
        viewModelScope.launch {
            try {
                withContext(renderThread) { load(previewRenderer, uri, PREVIEW_EDGE) }
                loaded.value = true
            } catch (e: Exception) {
                _state.update { it.copy(failed = true) }
                report("This photo could not be opened", e)
            }
        }
    }

    /** Puts the photo into [renderer], developing it first if it is a RAW file. Render thread only. */
    private fun load(renderer: PhotoRenderer, uri: Uri, maxEdge: Int): Shooting? {
        val context = getApplication<Application>()
        if (RawFiles.isRaw(context, uri)) {
            return RawFiles.develop(context, uri, maxEdge).use {
                renderer.setLinearSource(it.pixels, it.width, it.height)
                it.shooting
            }
        }
        val bitmap = PhotoFiles.decode(context, uri, maxEdge)
        renderer.setSource(bitmap)
        bitmap.recycle()
        return null
    }

    /** Forgets the open photo, so that opening it again starts clean. */
    fun reset() {
        loaded.value = false
        _state.value = PhotoState()
    }

    private suspend fun draw(request: Frame) {
        try {
            val (frame, scope) = withContext(renderThread) {
                val frame = previewRenderer.render(request.adjustments, buffers[next], lut(request.adjustments)).also {
                    buffers[next] = it
                    next = 1 - next
                }
                frame to request.scope?.let { measure(it, frame) }
            }
            _state.update { it.copy(preview = frame.asImageBitmap(), scopeImage = scope) }
            // Give the UI a frame to draw before the older buffer is reused.
            kotlinx.coroutines.delay(16)
        } catch (e: Exception) {
            report("The preview could not be rendered", e)
        }
    }

    private fun lut(adjustments: Adjustments): CubeLut? {
        val name = adjustments.lut ?: return null
        return lutCache[name] ?: Looks.loadLut(getApplication(), name).also { lutCache[name] = it }
    }

    private fun measure(scope: Scope, frame: Bitmap): ImageBitmap {
        val width = 256
        val height = (frame.height * width / frame.width).coerceIn(1, 1024)
        val small = Bitmap.createScaledBitmap(frame, width, height, false)
        val pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
        if (small !== frame) small.recycle()
        val drawn = Scopes.draw(scope, pixels, width, height)
        return Bitmap.createBitmap(drawn, Scopes.WIDTH, Scopes.HEIGHT, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    fun cycleScope() = _state.update {
        val next = when (it.scope) {
            null -> Scope.HISTOGRAM
            Scope.HISTOGRAM -> Scope.WAVEFORM
            Scope.WAVEFORM -> Scope.VECTORSCOPE
            Scope.VECTORSCOPE -> null
        }
        it.copy(scope = next, scopeImage = null)
    }

    /** Takes a .cube LUT or a Lightroom .xmp preset, and applies it straight away. */
    fun importLook(uri: Uri) {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val imported = withContext(Dispatchers.IO) { Looks.import(context, uri) }
                val lut = imported.lut
                if (lut != null) {
                    withContext(renderThread) { lutCache[imported.name] = lut }
                    this@PhotoViewModel.apply { it.copy(lut = imported.name, lutAmount = 100f) }
                    _state.update { it.copy(luts = Looks.luts(context), exported = null, message = "LUT added: ${imported.name}") }
                } else {
                    applyPresetBytes(imported.name, checkNotNull(imported.preset))
                    _state.update { it.copy(presets = Looks.presets(context)) }
                }
            } catch (e: IllegalArgumentException) {
                report(e.message ?: "This file could not be read", e)
            } catch (e: Exception) {
                report("This file could not be read", e)
            }
        }
    }

    fun applyPreset(name: String) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { Looks.loadPreset(getApplication(), name) }
                applyPresetBytes(name, bytes)
            } catch (e: Exception) {
                report("This preset could not be read", e)
            }
        }
    }

    private fun applyPresetBytes(name: String, bytes: ByteArray) {
        val result = XmpPreset.apply(bytes, _state.value.adjustments)
        apply { result.adjustments }
        val skipped = result.ignored.size
        val note = when (skipped) {
            0 -> ""
            1 -> ". 1 setting has no equivalent here yet"
            else -> ". $skipped settings have no equivalent here yet"
        }
        _state.update { it.copy(exported = null, message = "Preset applied: $name$note") }
    }

    fun savePreset() {
        val adjustments = _state.value.adjustments
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val name = withContext(Dispatchers.IO) { Looks.save(context, adjustments) }
                _state.update { it.copy(presets = Looks.presets(context), exported = null, message = "Saved $name in Downloads/OptiqSuite") }
            } catch (e: Exception) {
                report("The preset could not be saved", e)
            }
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
                // A second renderer keeps the preview's source texture untouched.
                var shooting: Shooting? = null
                val rendered = withContext(renderThread) {
                    val renderer = PhotoRenderer()
                    try {
                        shooting = load(renderer, uri, Int.MAX_VALUE)
                        renderer.render(current.adjustments, lut = lut(current.adjustments))
                    } finally {
                        renderer.release()
                        previewRenderer.makeCurrent()
                    }
                }
                val saved = withContext(Dispatchers.IO) { PhotoFiles.export(context, rendered, uri, shooting) }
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
