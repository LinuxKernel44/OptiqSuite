package io.github.linuxkernel44.optiq.editor.photo

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.linuxkernel44.optiq.common.AiClient
import io.github.linuxkernel44.optiq.common.AiContract
import io.github.linuxkernel44.optiq.common.AiException
import io.github.linuxkernel44.optiq.common.AiRequest
import io.github.linuxkernel44.optiq.common.VoiceRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import java.io.ByteArrayOutputStream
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
    val exporting: Boolean = false,
    val exported: Uri? = null,
    val message: String? = null,
    val luts: List<String> = emptyList(),
    val presets: List<String> = emptyList(),
    val scope: Scope? = null,
    val scopeImage: ImageBitmap? = null,
    val ai: AiPanel = AiPanel(),
)

/** The state of the AI tools. [tier] is null while no vision model is installed. */
data class AiPanel(
    val tier: String? = null,
    val voice: Boolean = false,
    /** What the AI is doing, shown with a way to stop it. */
    val busy: String? = null,
    val reply: String? = null,
    /** The typed or spoken request. */
    val wish: String = "",
    val listening: Boolean = false,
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

    private val ai = AiClient(application, host = application.packageName)
    private val recorder = VoiceRecorder()
    private var aiJob: Job? = null

    private var history = History(Adjustments())
    private val edits = Edits(application)
    /** Where the open photo's edit is kept, once known. */
    private var editKey: String? = null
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
        cancelAi()
        loaded.value = false
        history = History(Adjustments())
        editKey = null
        _state.value = PhotoState(
            uri = uri,
            luts = Looks.luts(getApplication()),
            presets = Looks.presets(getApplication()),
        )
        viewModelScope.launch {
            try {
                restore(uri)
                withContext(renderThread) { load(previewRenderer, uri, PREVIEW_EDGE) }
                loaded.value = true
            } catch (e: Exception) {
                _state.update { it.copy(failed = true) }
                report("This photo could not be opened", e)
            }
        }
    }

    /** Brings back the edit this photo was left with. */
    private suspend fun restore(uri: Uri) {
        val (key, saved) = withContext(Dispatchers.IO) { edits.key(uri).let { it to edits.load(it) } }
        // Another photo may have been opened, or this one already edited, in the meantime.
        if (_state.value.uri != uri) return
        editKey = key
        if (saved == null || _state.value.adjustments != Adjustments()) return
        // A lookup table removed since then is left out.
        val usable = saved.copy(lut = saved.lut?.takeIf { it in _state.value.luts })
        history.commit(usable)
        _state.update { it.copy(adjustments = usable, message = "Your earlier edit is back. Undo shows the original.") }
        publishHistory()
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
        cancelAi()
        loaded.value = false
        editKey = null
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
        _state.update { it.copy(adjustments = transform(it.adjustments)) }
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
                _state.update { it.copy(exporting = false, exported = saved, message = "Saved in Pictures/OptiqSuite") }
            } catch (e: Exception) {
                report("Export failed. Check free storage.", e)
            } catch (e: OutOfMemoryError) {
                report("Not enough memory to export this photo", e)
            }
        }
    }

    /** Models can be added or removed while the editor is open. */
    fun refreshAi() {
        viewModelScope.launch {
            val status = ai.status()
            updateAi { it.copy(tier = status?.tier, voice = status?.voice == true) }
        }
    }

    fun type(wish: String) = updateAi { it.copy(wish = wish) }

    /**
     * Balances tone and color from the photo itself, at once. A model, when there is one, then says
     * what the scene is, and the balance is refined for scenes that should keep their mood.
     */
    fun autoGrade() = runAi {
        val original = original() ?: return@runAi
        val before = _state.value.adjustments
        val auto = withContext(Dispatchers.Default) { AutoAdjust.measure(original.pixels) }
        val graded = balanced(before, auto)
        apply { graded }
        val done = if (auto == Adjustments()) "This one is already well balanced." else "Balanced light and color."
        updateAi { it.copy(reply = done) }
        if (_state.value.ai.tier == null) return@runAi

        updateAi { it.copy(busy = "Looking at the photo to refine") }
        val scene = try {
            AiEdit.scene(
                ai.generate(
                    AiRequest(AiEdit.SCENE_SYSTEM, "Which scene is this?", original.jpeg, AiEdit.SCENE_GRAMMAR, 20),
                    ::stage,
                ),
            )
        } catch (e: AiException) {
            updateAi { it.copy(reply = "$done The AI could not refine it: ${e.message}") }
            return@runAi
        }
        // Whatever was changed by hand in the meantime wins.
        if (_state.value.adjustments != graded) return@runAi
        val mood = AiEdit.mood(scene)
        if (mood != Mood.NEUTRAL) {
            val refined = balanced(before, withContext(Dispatchers.Default) { AutoAdjust.measure(original.pixels, mood) })
            if (_state.value.adjustments != graded) return@runAi
            // One step to undo, not two.
            if (graded == before) history.commit(refined) else history.amend(refined)
            change { refined }
            publishHistory()
        }
        if (scene != null && scene != "other") {
            val told = if (_state.value.adjustments == before) "This $scene photo is already well balanced." else "Balanced light and color for this $scene photo."
            updateAi { it.copy(reply = told) }
        }
    }

    private fun balanced(onto: Adjustments, auto: Adjustments) =
        AiSlider.entries.filter { it != AiSlider.VIGNETTE }.fold(onto) { edited, slider -> slider.write(edited, slider.read(auto)) }

    /** Sets one slider to what measuring the photo suggests. No model is involved, so none is waited for. */
    fun autoSlider(slider: AiSlider) {
        val uri = _state.value.uri
        viewModelScope.launch {
            try {
                val original = original() ?: return@launch
                val auto = withContext(Dispatchers.Default) { AutoAdjust.measure(original.pixels) }
                if (_state.value.uri != uri) return@launch
                this@PhotoViewModel.apply { slider.write(it, slider.read(auto)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("That did not work", e)
            }
        }
    }

    /** Edits the photo the way the words ask. */
    fun wish(words: String = _state.value.ai.wish) {
        if (words.isBlank()) return
        runAi { follow(words.trim()) }
    }

    private suspend fun follow(words: String) {
        updateAi { it.copy(busy = "Thinking", wish = words) }
        val answer = AiEdit.parse(ai.generate(AiRequest(AiEdit.SYSTEM, "request: ${words.take(300)}", grammar = AiEdit.GRAMMAR, maxTokens = 220), ::stage))
        apply { answer.applyTo(it) }
        updateAi { it.copy(reply = answer.reply.ifEmpty { if (answer.moves.isEmpty()) "Nothing to change for that." else "Done." }) }
    }

    /** Starts listening, or ends the recording so that it gets understood. */
    fun speak() {
        if (_state.value.ai.listening) {
            recorder.stop()
            return
        }
        runAi {
            updateAi { it.copy(listening = true, busy = "Listening. Tap the microphone when done.") }
            val sound = try {
                recorder.record()
            } finally {
                updateAi { it.copy(listening = false) }
            } ?: throw AiException("The microphone is not available")
            updateAi { it.copy(busy = "Listening back") }
            val words = ai.transcribe(sound, ::stage)
            if (words.isBlank()) throw AiException("No words were heard")
            follow(words)
        }
    }

    fun cancelAi() {
        recorder.stop()
        aiJob?.cancel()
        aiJob = null
        updateAi { it.copy(busy = null, listening = false) }
    }

    private fun runAi(task: suspend () -> Unit) {
        if (aiJob?.isActive == true || !loaded.value) return
        aiJob = viewModelScope.launch {
            updateAi { it.copy(reply = null) }
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                updateAi { it.copy(reply = e.message) }
            } catch (e: Exception) {
                Log.e("OptiqEditor", "The AI tool failed", e)
                updateAi { it.copy(reply = "That did not work") }
            }
            updateAi { it.copy(busy = null, listening = false) }
        }
    }

    private fun stage(stage: Int) = updateAi {
        it.copy(
            busy = when (stage) {
                AiContract.STAGE_LOADING -> "Loading the model. The first time takes a while."
                AiContract.STAGE_SEEING -> "Looking at the photo"
                AiContract.STAGE_LISTENING -> "Listening back"
                else -> "Thinking"
            },
        )
    }

    private fun updateAi(change: (AiPanel) -> AiPanel) = _state.update { it.copy(ai = change(it.ai)) }

    private class Original(val pixels: IntArray, val jpeg: ByteArray)

    /** The photo without any edit but its framing, small: enough to measure and to show the model. */
    private suspend fun original(): Original? {
        if (!loaded.value) return null
        val framing = _state.value.adjustments.geometryOnly()
        val full = withContext(renderThread) { previewRenderer.render(framing) }
        return withContext(Dispatchers.Default) {
            val scale = AI_EDGE.toFloat() / maxOf(full.width, full.height)
            val small = Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1), (full.height * scale).toInt().coerceAtLeast(1), true)
            val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
            val jpeg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
            Original(pixels, jpeg)
        }
    }

    private fun publishHistory() {
        editKey?.let { edits.save(it, history.committed) }
        _state.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }
    }

    private fun report(message: String, cause: Throwable) {
        Log.e("OptiqEditor", message, cause)
        _state.update { it.copy(message = message, exporting = false) }
    }

    override fun onCleared() {
        recorder.stop()
        ai.close()
        executor.execute { previewRenderer.release() }
        executor.shutdown()
    }

    private companion object {
        const val PREVIEW_EDGE = 1600
        const val AI_EDGE = 448
    }
}
