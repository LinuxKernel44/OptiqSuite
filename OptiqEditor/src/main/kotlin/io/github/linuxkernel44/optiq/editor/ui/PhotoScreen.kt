package io.github.linuxkernel44.optiq.editor.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.AiSlider
import io.github.linuxkernel44.optiq.editor.photo.PhotoState
import io.github.linuxkernel44.optiq.editor.photo.PhotoViewModel
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.RoundButton
import io.github.linuxkernel44.optiq.ui.glass
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private enum class Tab(val title: String) {
    AI("AI"), LIGHT("Light"), COLOR("Color"), CURVES("Curves"), MIXER("Mixer"), GRADE("Grade"), EFFECTS("Effects"), GEOMETRY("Geometry"), LOOKS("Looks")
}

private val SidePanel = 330.dp
private val BottomPanel = 344.dp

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
    val tint = if (neutral) OptiqColors.NeutralPanel else OptiqColors.Glass
    val backdrop = rememberLayerBackdrop()
    val safe = WindowInsets.safeDrawing
    val insets = safe.asPaddingValues()
    val direction = LocalLayoutDirection.current

    val stage = Modifier.padding(
        start = insets.calculateStartPadding(direction) + 10.dp,
        end = insets.calculateEndPadding(direction) + if (landscape) SidePanel + 20.dp else 10.dp,
        top = insets.calculateTopPadding() + 64.dp,
        bottom = insets.calculateBottomPadding() + if (landscape) 10.dp else BottomPanel + 20.dp,
    )

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Background(neutral)
            Stage(state, stage)
        }

        // Scopes sit over the top corner of the picture; tapping goes through the three kinds and off.
        Box(stage) {
            val scope = state.scopeImage
            val describe = Modifier
                .padding(4.dp)
                .semantics { contentDescription = "Scope: ${state.scope?.title ?: "off"}. Tap to change." }
            if (scope == null) {
                Pill("Scope", model::cycleScope, describe, selected = state.scope != null)
            } else {
                Image(
                    scope,
                    contentDescription = null,
                    describe
                        .width(150.dp)
                        .height(100.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = model::cycleScope),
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
            // Tight enough for every button to fit on a 360 dp wide screen.
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(OptiqIcons.Back, "Back", leave, size = TopButton)
            Spacer(Modifier.weight(1f))
            RoundButton(
                OptiqIcons.Palette,
                if (neutral) "Gray surround on. Switch to black" else "Black surround on. Switch to gray",
                {
                    neutral = !neutral
                    preferences.edit().putBoolean("neutral", neutral).apply()
                },
                selected = neutral,
                color = androidx.compose.ui.graphics.Color.White,
                ink = OptiqColors.Black,
                size = TopButton,
            )
            CompareButton(model, state.comparing)
            RoundButton(OptiqIcons.Undo, "Undo", model::undo, size = TopButton, enabled = state.canUndo)
            RoundButton(OptiqIcons.Redo, "Redo", model::redo, size = TopButton, enabled = state.canRedo)
            Pill(if (state.exporting) "Saving" else "Export", model::export, selected = true, enabled = !state.exporting && state.preview != null)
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
            panel.glass(backdrop, 34.dp, tint).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Tab.entries.forEach { entry ->
                    Pill(entry.title, { tab = entry }, selected = tab == entry, color = androidx.compose.ui.graphics.Color.White, ink = OptiqColors.Black)
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                key(tab) {
                    when (tab) {
                        Tab.AI -> AiTool(model, state, onModels)
                        Tab.CURVES -> CurveTool(state.adjustments.curves, model)
                        Tab.MIXER -> MixerTool(state.adjustments.mixer, model, backdrop)
                        Tab.GRADE -> GradeTool(model, state, backdrop)
                        Tab.LOOKS -> LooksTool(model, state, backdrop)
                        else -> Controls(tab, state.adjustments, model, backdrop)
                    }
                }
            }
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

/** The photo, with pinch to zoom and double tap to fit. */
@Composable
private fun Stage(state: PhotoState, modifier: Modifier) {
    var zoom by remember(state.uri) { mutableFloatStateOf(1f) }
    var offset by remember(state.uri) { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxSize()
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
                    color = androidx.compose.ui.graphics.Color.White,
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
        RoundButton(OptiqIcons.Compare, "Hold to see the original", {}, size = TopButton, selected = comparing)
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

private val TopButton = 44.dp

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
private fun Controls(tab: Tab, adjustments: Adjustments, model: PhotoViewModel, backdrop: Backdrop) {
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
                backdrop = backdrop,
                onChange = { next -> model.change { slider.write(it, next) } },
                onRelease = model::commit,
                onAuto = AiSlider.entries.firstOrNull { it.name.equals(slider.label, ignoreCase = true) && it != AiSlider.VIGNETTE }
                    ?.let { ai -> { model.autoSlider(ai) } },
            )
        }
    }
    if (tab == Tab.GEOMETRY) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Rotate", { model.apply { it.rotated() } }, icon = OptiqIcons.RotateRight)
            Pill("Mirror", { model.apply { it.flipped() } }, icon = OptiqIcons.Mirror, selected = adjustments.mirrored)
        }
    } else {
        Pill("Reset all", { model.apply { it.geometryOnly() } }, enabled = adjustments != adjustments.geometryOnly())
    }
}
