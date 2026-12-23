package io.github.linuxkernel44.optiq.editor.ui

import android.net.Uri
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.editor.video.VideoViewModel
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.RoundButton
import kotlinx.coroutines.delay
import java.util.Locale
import io.github.linuxkernel44.optiq.ui.ToolButton

private val BottomPanel = 250.dp

private fun clock(ms: Long): String =
    String.format(Locale.US, "%d:%02d.%d", ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

@Composable
fun VideoScreen(model: VideoViewModel, uri: Uri, onLeave: () -> Unit) {
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(uri) { model.open(uri) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.pause() }

    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.dirty) confirmLeave = true else onLeave() }
    BackHandler { leave() }

    // Keep the screen on while an export is running.
    val view = LocalView.current
    DisposableEffect(state.exporting) {
        view.keepScreenOn = state.exporting || state.playing
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4000)
            model.consumeMessage()
        }
    }

    val landscape = isLandscape()
    val backdrop = rememberLayerBackdrop()

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Background(neutral = false)
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(stagePadding(landscape, BottomPanel)),
                contentAlignment = Alignment.Center,
            ) {
                var width = maxWidth
                var height = width / state.aspect
                if (height > maxHeight) {
                    height = maxHeight
                    width = height * state.aspect
                }
                AndroidView(
                    factory = { TextureView(it).also(model.player::setVideoTextureView) },
                    onRelease = model.player::clearVideoTextureView,
                    modifier = Modifier.size(width, height).semantics { contentDescription = "Video preview" },
                )
            }
        }

        TopBar(landscape, leave) {
            ToolButton(
                if (state.muted) OptiqIcons.Muted else OptiqIcons.Sound,
                if (state.muted) "Sound removed. Keep sound" else "Sound kept. Remove sound",
                model::toggleMute,
                selected = state.muted,
            )
            if (state.exporting) {
                Pill("Cancel ${state.progress}%", model::cancelExport, Modifier.padding(start = 4.dp))
            } else {
                Pill("Export", model::export, Modifier.padding(start = 4.dp), selected = true, enabled = state.durationMs > 0)
            }
        }

        ToolPanel(landscape, BottomPanel, OptiqColors.Surface) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(
                        if (state.playing) OptiqIcons.Pause else OptiqIcons.Play,
                        if (state.playing) "Pause" else "Play",
                        model::togglePlay,
                    )
                    Text(
                        clock(state.positionMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Clip ${clock(state.trimEndMs - state.trimStartMs)} of ${clock(state.durationMs)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OptiqColors.Muted,
                    )
                }
                // The accent marks what is cut off: before the start, and after the end.
                val length = state.durationMs.coerceAtLeast(1).toFloat()
                LabeledSlider(
                    label = "Start",
                    value = state.trimStartMs.toFloat(),
                    valueText = clock(state.trimStartMs),
                    range = 0f..length,
                    origin = 0f,
                    onChange = { model.setTrimStart(it.toLong()) },
                )
                LabeledSlider(
                    label = "End",
                    value = state.trimEndMs.toFloat(),
                    valueText = clock(state.trimEndMs),
                    range = 0f..length,
                    origin = length,
                    onChange = { model.setTrimEnd(it.toLong()) },
                )
            }
        }

        state.message?.let { message ->
            val saved = state.exported
            Toast(message, backdrop, action = saved?.let { "Share" }) { saved?.let { share(context, it, "video/mp4") } }
        }
        if (confirmLeave) {
            DiscardDialog(backdrop, onDiscard = { confirmLeave = false; onLeave() }, onKeep = { confirmLeave = false })
        }
    }
}
