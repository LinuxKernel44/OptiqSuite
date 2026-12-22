package io.github.linuxkernel44.optiq.editor.video

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import io.github.linuxkernel44.optiq.common.SuiteMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class VideoState(
    val uri: Uri? = null,
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val muted: Boolean = false,
    val playing: Boolean = false,
    /** Width over height as displayed. */
    val aspect: Float = 16f / 9f,
    val exporting: Boolean = false,
    val progress: Int = 0,
    val exported: Uri? = null,
    val message: String? = null,
) {
    val dirty get() = exported == null && (muted || trimStartMs > 0 || (durationMs > 0 && trimEndMs < durationMs))
}

/** Shortest clip the trim handles allow. */
const val MIN_CLIP_MS = 500L

@OptIn(UnstableApi::class)
class VideoViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(VideoState())
    val state = _state.asStateFlow()

    private var ticker: Job? = null
    private var transformer: Transformer? = null

    val player: ExoPlayer = ExoPlayer.Builder(application).build().apply {
        setSeekParameters(SeekParameters.EXACT)
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && _state.value.durationMs == 0L && duration > 0) {
                    _state.update { it.copy(durationMs = duration, trimEndMs = duration) }
                }
                if (playbackState == Player.STATE_ENDED) {
                    pause()
                    seekTo(_state.value.trimStartMs)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) = _state.update { it.copy(playing = isPlaying) }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    _state.update { it.copy(aspect = size.width * size.pixelWidthHeightRatio / size.height) }
                }
            }

            override fun onPlayerError(error: PlaybackException) = report("This video could not be played", error)
        })
    }

    fun open(uri: Uri) {
        if (_state.value.uri == uri) return
        _state.value = VideoState(uri = uri)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.volume = 1f
        player.prepare()
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                val state = _state.value
                val position = player.currentPosition
                // Playback stays inside the trimmed range.
                if (player.isPlaying && state.trimEndMs > 0 && position >= state.trimEndMs) {
                    player.pause()
                    player.seekTo(state.trimStartMs)
                }
                _state.update { it.copy(positionMs = player.currentPosition) }
                delay(50)
            }
        }
    }

    fun reset() {
        cancelExport()
        ticker?.cancel()
        player.stop()
        player.clearMediaItems()
        _state.value = VideoState()
    }

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
        } else {
            val state = _state.value
            if (player.currentPosition < state.trimStartMs || player.currentPosition >= state.trimEndMs - 100) {
                player.seekTo(state.trimStartMs)
            }
            player.play()
        }
    }

    fun pause() = player.pause()

    fun setTrimStart(ms: Long) {
        val start = ms.coerceIn(0, maxOf(0, _state.value.trimEndMs - MIN_CLIP_MS))
        _state.update { it.copy(trimStartMs = start, exported = null) }
        player.pause()
        player.seekTo(start)
    }

    fun setTrimEnd(ms: Long) {
        val state = _state.value
        val end = ms.coerceIn(minOf(state.durationMs, state.trimStartMs + MIN_CLIP_MS), state.durationMs)
        _state.update { it.copy(trimEndMs = end, exported = null) }
        player.pause()
        player.seekTo(end)
    }

    fun toggleMute() {
        val muted = !_state.value.muted
        player.volume = if (muted) 0f else 1f
        _state.update { it.copy(muted = muted, exported = null) }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun export() {
        val state = _state.value
        val uri = state.uri ?: return
        if (state.exporting || state.durationMs == 0L) return
        player.pause()
        val context = getApplication<Application>()
        val temporary = File(context.cacheDir, "export.mp4").apply { delete() }
        val item = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(state.trimStartMs)
                    .setEndPositionMs(state.trimEndMs)
                    .build(),
            )
            .build()
        val active = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) = publish(temporary)

                override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                    temporary.delete()
                    transformer = null
                    report("Video export failed", exception)
                }
            })
            .build()
        transformer = active
        _state.update { it.copy(exporting = true, progress = 0) }
        active.start(EditedMediaItem.Builder(item).setRemoveAudio(state.muted).build(), temporary.absolutePath)
        viewModelScope.launch {
            val holder = ProgressHolder()
            while (isActive && transformer === active) {
                if (active.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _state.update { it.copy(progress = holder.progress) }
                }
                delay(200)
            }
        }
    }

    fun cancelExport() {
        transformer?.cancel()
        transformer = null
        _state.update { it.copy(exporting = false) }
    }

    private fun publish(file: File) {
        transformer = null
        viewModelScope.launch {
            val context = getApplication<Application>()
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val target = SuiteMedia.createExport(context, SuiteMedia.fileName("OQ_edit", "mp4"), "video/mp4")
                    try {
                        checkNotNull(context.contentResolver.openOutputStream(target)).use { output ->
                            file.inputStream().use { it.copyTo(output) }
                        }
                        SuiteMedia.publish(context, target)
                        target
                    } catch (e: Exception) {
                        SuiteMedia.discard(context, target)
                        throw e
                    }
                }.also { file.delete() }
            }
            saved.onSuccess { uri ->
                _state.update { it.copy(exporting = false, exported = uri, message = "Saved in Movies/OptiqSuite") }
            }.onFailure { report("The video could not be saved. Check free storage.", it) }
        }
    }

    private fun report(message: String, cause: Throwable) {
        Log.e("OptiqEditor", message, cause)
        _state.update { it.copy(message = message, exporting = false) }
    }

    override fun onCleared() {
        cancelExport()
        player.release()
    }
}
