package io.github.linuxkernel44.optiq.camera.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import io.github.linuxkernel44.optiq.common.AiClient
import io.github.linuxkernel44.optiq.common.AiContract
import io.github.linuxkernel44.optiq.common.AiException
import io.github.linuxkernel44.optiq.common.AiRequest
import io.github.linuxkernel44.optiq.common.VoiceRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class CameraAiState(
    /** What the AI is doing right now. */
    val busy: String? = null,
    val listening: Boolean = false,
    /** What the advisor saw. */
    val advice: Scene? = null,
    /** A plain answer or a problem. */
    val message: String? = null,
    /** True when the message can be solved by adding a model in OptiqEditor. */
    val needsModel: Boolean = false,
    /** A spoken setup waiting to be applied by the screen. */
    val spoken: SpokenSetup? = null,
)

/** The camera's side of the AI: it sends a frame or a few seconds of speech to OptiqEditor. */
class CameraAi(context: Context, private val scope: CoroutineScope) {

    private val client = AiClient(context)
    private val recorder = VoiceRecorder()
    private var job: Job? = null

    private val _state = MutableStateFlow(CameraAiState())
    val state = _state.asStateFlow()

    /** [frame] is what the viewfinder shows, upright. It is recycled here. */
    fun advise(frame: Bitmap) = run {
        if (!ready(voice = false)) {
            frame.recycle()
            return@run
        }
        _state.update { it.copy(busy = "Looking") }
        if (withContext(Dispatchers.Default) { isBlack(frame) }) {
            frame.recycle()
            throw AiException("It is too dark to see anything. Point the camera at your subject.")
        }
        val jpeg = withContext(Dispatchers.Default) {
            ByteArrayOutputStream().also { frame.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray().also { frame.recycle() }
        }
        val request = AiRequest(Advisor.SCENE_SYSTEM, Advisor.SCENE_QUESTION, jpeg, Advisor.SCENE_GRAMMAR, 120)
        val scene = Advisor.scene(client.generate(request, ::stage)) ?: throw AiException("No advice this time")
        _state.update { it.copy(advice = scene) }
    }

    /** A covered lens or a dark room: the model would only make something up. */
    private fun isBlack(frame: Bitmap): Boolean {
        val pixels = IntArray(frame.width * frame.height)
        frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        // Fewer than one pixel in a hundred is brighter than a tenth of white.
        return pixels.count { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) > 75 } < pixels.size / 100
    }

    /** Starts listening, or ends the recording so that it gets understood. */
    fun speak() {
        if (_state.value.listening) {
            recorder.stop()
            return
        }
        run {
            if (!ready(voice = true)) return@run
            _state.update { it.copy(listening = true, busy = "Listening") }
            val sound = try {
                recorder.record(maxSeconds = 8)
            } finally {
                _state.update { it.copy(listening = false) }
            } ?: throw AiException("The microphone is not available")
            _state.update { it.copy(busy = "Listening back") }
            val words = client.transcribe(sound, ::stage)
            if (words.isBlank()) throw AiException("No words were heard")
            follow(words)
        }
    }

    /** Turns what was said into settings. */
    private suspend fun follow(words: String) {
        _state.update { it.copy(busy = "“$words”") }
        val answer = client.generate(AiRequest(Advisor.SETUP_SYSTEM, "request: ${words.take(300)}", grammar = Advisor.SETUP_GRAMMAR, maxTokens = 200))
        val spoken = Advisor.spoken(answer)
        _state.update {
            it.copy(
                spoken = spoken.takeIf { setup -> setup.changes },
                message = "“$words” · " + spoken.reply.ifEmpty { if (spoken.changes) "Done." else "Nothing to change for that." },
            )
        }
    }

    private suspend fun ready(voice: Boolean): Boolean {
        val status = client.status()
        val problem = when {
            status == null -> "Install OptiqEditor to use the AI tools" to false
            status.tier == null -> "Add an AI model in OptiqEditor first" to true
            voice && !status.voice -> "Add the voice model in OptiqEditor first" to true
            else -> return true
        }
        _state.update { it.copy(message = problem.first, needsModel = problem.second) }
        return false
    }

    private fun run(task: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = CameraAiState()
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                _state.update { it.copy(message = e.message) }
            } catch (e: Exception) {
                Log.e("OptiqCamera", "The AI tool failed", e)
                _state.update { it.copy(message = "That did not work") }
            }
            _state.update { it.copy(busy = null, listening = false) }
        }
    }

    private fun stage(stage: Int) = _state.update {
        it.copy(
            busy = when (stage) {
                AiContract.STAGE_LOADING -> "Loading the model. The first time takes a while."
                AiContract.STAGE_SEEING -> "Looking"
                AiContract.STAGE_LISTENING -> "Listening back"
                else -> "Thinking"
            },
        )
    }

    fun consumeSpoken() = _state.update { it.copy(spoken = null) }

    /** Stops what is running and clears what is shown. */
    fun dismiss() {
        recorder.stop()
        job?.cancel()
        job = null
        _state.value = CameraAiState()
    }

    fun close() {
        recorder.stop()
        client.close()
    }
}
