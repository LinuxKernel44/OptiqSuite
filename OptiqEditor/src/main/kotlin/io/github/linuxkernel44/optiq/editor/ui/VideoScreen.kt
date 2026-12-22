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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.platform.LocalLayoutDirection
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
import io.github.linuxkernel44.optiq.ui.glass
import kotlinx.coroutines.delay
import java.util.Locale

private val SidePanel = 330.dp
private val BottomPanel = 268.dp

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
    val safe = WindowInsets.safeDrawing
    val insets = safe.asPaddingValues()
    val direction = LocalLayoutDirection.current

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Background(neutral = false)
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = insets.calculateStartPadding(direction) + 10.dp,
                        end = insets.calculateEndPadding(direction) + if (landscape) SidePanel + 20.dp else 10.dp,
                        top = insets.calculateTopPadding() + 64.dp,
                        bottom = insets.calculateBottomPadding() + if (landscape) 10.dp else BottomPanel + 20.dp,
                    ),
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

        Row(
            Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(end = if (landscape) SidePanel + 20.dp else 0.dp)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(OptiqIcons.Back, "Back", leave)
            Spacer(Modifier.weight(1f))
            RoundButton(
                if (state.muted) OptiqIcons.Muted else OptiqIcons.Sound,
                if (state.muted) "Sound removed. Keep sound" else "Sound kept. Remove sound",
                model::toggleMute,
                selected = state.muted,
                color = OptiqColors.Accent,
                ink = OptiqColors.OnAccent,
            )
            if (state.exporting) {
                Pill("Cancel ${state.progress}%", model::cancelExport)
            } else {
                Pill("Export", model::export, selected = true, enabled = state.durationMs > 0)
            }
        }

        val panel = if (landscape) {
            Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(safe.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .padding(10.dp)
                .width(SidePanel)
                .fillMaxHeight()
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(10.dp)
                .fillMaxWidth()
                .height(BottomPanel)
        }
        Column(
            panel.glass(backdrop, 34.dp).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(
                    if (state.playing) OptiqIcons.Pause else OptiqIcons.Play,
                    if (state.playing) "Pause" else "Play",
                    model::togglePlay,
                )
                Text(
                    "${clock(state.positionMs)} / ${clock(state.durationMs)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
            val length = state.durationMs.coerceAtLeast(1).toFloat()
            LabeledSlider(
                label = "Start",
                value = state.trimStartMs.toFloat(),
                valueText = clock(state.trimStartMs),
                range = 0f..length,
                origin = 0f,
                backdrop = backdrop,
                onChange = { model.setTrimStart(it.toLong()) },
            )
            LabeledSlider(
                label = "End",
                value = state.trimEndMs.toFloat(),
                valueText = clock(state.trimEndMs),
                range = 0f..length,
                origin = 0f,
                backdrop = backdrop,
                onChange = { model.setTrimEnd(it.toLong()) },
            )
            Text(
                "Clip length ${clock(state.trimEndMs - state.trimStartMs)}",
                Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
            )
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
