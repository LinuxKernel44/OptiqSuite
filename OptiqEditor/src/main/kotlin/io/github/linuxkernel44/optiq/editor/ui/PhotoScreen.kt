package io.github.linuxkernel44.optiq.editor.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.AiSlider
import io.github.linuxkernel44.optiq.editor.photo.PhotoState
import io.github.linuxkernel44.optiq.editor.photo.PhotoViewModel
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.TextTabs
import io.github.linuxkernel44.optiq.ui.ToolButton
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class Tab(val title: String) {
    AI("AI"), LIGHT("Light"), COLOR("Color"), CURVES("Curves"), MIXER("Mixer"), GRADE("Grade"), EFFECTS("Effects"), GEOMETRY("Geometry"), LOOKS("Looks")
}

private val BottomPanel = 348.dp

@Composable
fun PhotoScreen(model: PhotoViewModel, uri: Uri, onModels: () -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(uri) { model.open(uri) }

    val preferences = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    var neutral by remember { mutableStateOf(preferences.getBoolean("neutral", false)) }
    var tab by rememberSaveable { mutableStateOf(Tab.LIGHT) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.dirty) confirmLeave = true else onLeave() }
    BackHandler { leave() }

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4000)
            model.consumeMessage()
        }
    }

    val landscape = isLandscape()
    val panelColor = if (neutral) OptiqColors.NeutralPanel else OptiqColors.Surface
    val backdrop = rememberLayerBackdrop()
    val stage = Modifier.padding(stagePadding(landscape, BottomPanel))

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Background(neutral)
            Stage(state, stage)
        }

        // The scope sits over the top corner of the picture; tapping it goes on to the next kind.
        state.scopeImage?.let { scope ->
            Box(stage) {
                Image(
                    scope,
                    contentDescription = "Scope: ${state.scope?.title}. Tap to change.",
                    Modifier
                        .padding(8.dp)
                        .width(150.dp)
                        .height(100.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = model::cycleScope),
                )
            }
        }

        TopBar(landscape, leave) {
            ToolButton(OptiqIcons.Scope, "Scope: ${state.scope?.title ?: "off"}. Tap to change.", model::cycleScope, selected = state.scope != null)
            ToolButton(
                OptiqIcons.Palette,
                if (neutral) "Gray surround on. Switch to black" else "Black surround on. Switch to gray",
                {
                    neutral = !neutral
                    preferences.edit().putBoolean("neutral", neutral).apply()
                },
                selected = neutral,
            )
            CompareButton(model, state.comparing)
            ToolButton(OptiqIcons.Undo, "Undo", model::undo, enabled = state.canUndo)
            ToolButton(OptiqIcons.Redo, "Redo", model::redo, enabled = state.canRedo)
            Pill(
                if (state.exporting) "Saving" else "Export",
                model::export,
                Modifier.padding(start = 4.dp),
                selected = true,
                enabled = !state.exporting && state.preview != null,
            )
        }

        ToolPanel(landscape, BottomPanel, panelColor) {
            // Each tool opens at its top; a fade says when there is more below.
            val scroll = remember(tab) { ScrollState(0) }
            Column(
                Modifier.weight(1f).fadeBelow(scroll, panelColor).verticalScroll(scroll).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                key(tab) {
                    when (tab) {
                        Tab.AI -> AiTool(model, state, onModels)
                        Tab.CURVES -> CurveTool(state.adjustments.curves, model)
                        Tab.MIXER -> MixerTool(state.adjustments.mixer, model)
                        Tab.GRADE -> GradeTool(model, state)
                        Tab.LOOKS -> LooksTool(model, state)
                        else -> Controls(tab, state.adjustments, model)
                    }
                }
            }
            // The tools are at the bottom, nearest the thumb.
            TextTabs(Tab.entries, tab, { it.title }, { tab = it }, Modifier.padding(top = 4.dp))
        }

        state.message?.let { message ->
            val saved = state.exported
            Toast(message, backdrop, action = saved?.let { "Share" }) { saved?.let { share(context, it, "image/jpeg") } }
        }
        if (confirmLeave) {
            DiscardDialog(backdrop, onDiscard = { confirmLeave = false; onLeave() }, onKeep = { confirmLeave = false })
        }
    }
}

private fun Modifier.fadeBelow(scroll: ScrollState, color: Color) = drawWithContent {
    drawContent()
    if (scroll.canScrollForward) {
        val top = size.height - 28.dp.toPx()
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, color), top, size.height), Offset(0f, top))
    }
}

/** The photo, with pinch to zoom and double tap to fit. */
@Composable
private fun Stage(state: PhotoState, modifier: Modifier) {
    var zoom by remember(state.uri) { mutableFloatStateOf(1f) }
    var offset by remember(state.uri) { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxSize()
            // A zoomed photo stays in its own area instead of running under the buttons.
            .clipToBounds()
            .pointerInput(state.uri) {
                detectTransformGestures { _, pan, change, _ ->
                    zoom = (zoom * change).coerceIn(1f, 8f)
                    val limit = Offset(size.width * (zoom - 1f) / 2f, size.height * (zoom - 1f) / 2f)
                    offset = Offset((offset.x + pan.x).coerceIn(-limit.x, limit.x), (offset.y + pan.y).coerceIn(-limit.y, limit.y))
                }
            }
            .pointerInput(state.uri) {
                detectTapGestures(onDoubleTap = {
                    zoom = 1f
                    offset = Offset.Zero
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        val preview = state.preview
        if (preview == null) {
            if (state.failed) {
                Text(
                    "This photo could not be opened. It may be damaged, or in a format that is not supported.",
                    Modifier.padding(24.dp),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            } else {
                CircularProgressIndicator()
            }
        } else {
            Image(
                preview,
                contentDescription = if (state.comparing) "Original photo" else "Edited photo",
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                },
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** Shows the original while held. */
@Composable
private fun CompareButton(model: PhotoViewModel, comparing: Boolean) {
    Box {
        ToolButton(OptiqIcons.Compare, "Hold to see the original", {}, selected = comparing)
        Box(
            Modifier
                .matchParentSize()
                .semantics { onClick(label = "Toggle original") { model.compare(!comparing); true } }
                .pointerInput(model) {
                    detectTapGestures(onPress = {
                        model.compare(true)
                        tryAwaitRelease()
                        model.compare(false)
                    })
                },
        )
    }
}

private class Slider(val label: String, val read: (Adjustments) -> Float, val write: (Adjustments, Float) -> Adjustments)

private val LIGHT = listOf(
    Slider("Exposure", { it.exposure }) { a, v -> a.copy(exposure = v) },
    Slider("Contrast", { it.contrast }) { a, v -> a.copy(contrast = v) },
    Slider("Highlights", { it.highlights }) { a, v -> a.copy(highlights = v) },
    Slider("Shadows", { it.shadows }) { a, v -> a.copy(shadows = v) },
)
private val COLOR = listOf(
    Slider("Temperature", { it.temperature }) { a, v -> a.copy(temperature = v) },
    Slider("Tint", { it.tint }) { a, v -> a.copy(tint = v) },
    Slider("Saturation", { it.saturation }) { a, v -> a.copy(saturation = v) },
)
private val EFFECTS = listOf(
    Slider("Vignette", { it.vignette }) { a, v -> a.copy(vignette = v) },
)

@Composable
private fun Controls(tab: Tab, adjustments: Adjustments, model: PhotoViewModel) {
    val sliders = when (tab) {
        Tab.LIGHT -> LIGHT
        Tab.COLOR -> COLOR
        Tab.EFFECTS -> EFFECTS
        else -> emptyList()
    }
    sliders.forEach { slider ->
        key(slider.label) {
            val value = slider.read(adjustments)
            val text = if (slider.label == "Exposure") {
                String.format(Locale.US, "%+.2f EV", value / 50f)
            } else {
                val whole = value.roundToInt()
                if (whole > 0) "+$whole" else "$whole"
            }
            LabeledSlider(
                label = slider.label,
                value = value,
                valueText = text,
                range = -100f..100f,
                origin = 0f,
                onChange = { next -> model.change { slider.write(it, next) } },
                onRelease = model::commit,
                onAuto = AiSlider.entries.firstOrNull { it.name.equals(slider.label, ignoreCase = true) && it != AiSlider.VIGNETTE }
                    ?.let { ai -> { model.autoSlider(ai) } },
            )
        }
    }
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tab == Tab.GEOMETRY) {
            Pill("Rotate", { model.apply { it.rotated() } }, icon = OptiqIcons.RotateRight)
            Pill("Mirror", { model.apply { it.flipped() } }, icon = OptiqIcons.Mirror, selected = adjustments.mirrored)
        } else {
            Pill("Reset all", { model.apply { it.geometryOnly() } }, enabled = adjustments != adjustments.geometryOnly())
        }
    }
}
