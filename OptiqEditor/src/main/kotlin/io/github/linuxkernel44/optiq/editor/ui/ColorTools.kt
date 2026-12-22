package io.github.linuxkernel44.optiq.editor.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.editor.photo.ColorBand
import io.github.linuxkernel44.optiq.editor.photo.Curve
import io.github.linuxkernel44.optiq.editor.photo.CurvePoint
import io.github.linuxkernel44.optiq.editor.photo.Curves
import io.github.linuxkernel44.optiq.editor.photo.Hsl
import io.github.linuxkernel44.optiq.editor.photo.PhotoState
import io.github.linuxkernel44.optiq.editor.photo.PhotoViewModel
import io.github.linuxkernel44.optiq.editor.photo.Wheel
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.Pill
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class Channel(val title: String, val color: Color) {
    ALL("All", Color.White), RED("Red", Color(0xFFFF6B6B)), GREEN("Green", Color(0xFF5FE08A)), BLUE("Blue", Color(0xFF6EA8FF));

    fun read(curves: Curves) = when (this) {
        ALL -> curves.master
        RED -> curves.red
        GREEN -> curves.green
        BLUE -> curves.blue
    }

    fun write(curves: Curves, points: List<CurvePoint>) = when (this) {
        ALL -> curves.copy(master = points)
        RED -> curves.copy(red = points)
        GREEN -> curves.copy(green = points)
        BLUE -> curves.copy(blue = points)
    }
}

@Composable
private fun PillRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** Drag on the curve to bend it; dragging away from a point adds one. */
@Composable
fun CurveTool(curves: Curves, model: PhotoViewModel) {
    var channel by rememberSaveable { mutableStateOf(Channel.ALL) }
    var selected by remember(channel) { mutableIntStateOf(-1) }
    val points = channel.read(curves)
    val latest by rememberUpdatedState(points)

    fun publish(next: List<CurvePoint>) {
        val target = channel
        model.change { it.copy(curves = target.write(it.curves, next)) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillRow {
            Channel.entries.forEach {
                Pill(it.title, { channel = it }, selected = channel == it, color = it.color, ink = OptiqColors.Black)
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .padding(8.dp)
                .semantics { contentDescription = "${channel.title} tone curve. Drag to change it." }
                .pointerInput(channel) {
                    awaitEachGesture {
                        fun toPoint(at: Offset) = CurvePoint(at.x / size.width, 1f - at.y / size.height)
                        val down = awaitFirstDown()
                        // Taken at once, so that the panel does not scroll while the curve is bent.
                        down.consume()
                        val grabbed = Curve.grab(latest, toPoint(down.position), 24.dp.toPx() / size.width)
                        var current = grabbed.first
                        val index = grabbed.second
                        selected = index
                        publish(current)
                        drag(down.id) { change ->
                            change.consume()
                            current = Curve.move(current, index, toPoint(change.position))
                            publish(current)
                        }
                        model.commit()
                    }
                },
        ) {
            drawRect(Color.Black.copy(alpha = 0.4f))
            val guide = Color.White.copy(alpha = 0.18f)
            for (i in 1..3) {
                drawLine(guide, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
                drawLine(guide, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
            }
            drawLine(guide, Offset(0f, size.height), Offset(size.width, 0f))
            val values = Curve.sample(points, 96)
            val path = Path()
            values.forEachIndexed { i, value ->
                val x = size.width * i / (values.size - 1)
                val y = size.height * (1f - value)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, channel.color, style = Stroke(2.5.dp.toPx()))
            points.forEachIndexed { i, point ->
                val at = Offset(point.x * size.width, (1f - point.y) * size.height)
                drawCircle(channel.color, (if (i == selected) 8 else 6).dp.toPx(), at)
                if (i == selected) drawCircle(OptiqColors.Black, 3.dp.toPx(), at)
            }
        }
        PillRow {
            Pill(
                "Delete point",
                {
                    publish(points.filterIndexed { i, _ -> i != selected })
                    model.commit()
                    selected = -1
                },
                enabled = selected in 1 until points.lastIndex,
            )
            Pill(
                "Reset curve",
                {
                    publish(Curve.IDENTITY)
                    model.commit()
                    selected = -1
                },
                enabled = points != Curve.IDENTITY,
            )
        }
    }
}

/** Hue, saturation and luminance of eight color ranges. */
@Composable
fun MixerTool(mixer: List<Hsl>, model: PhotoViewModel, backdrop: Backdrop) {
    var band by rememberSaveable { mutableStateOf(ColorBand.RED) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // All eight share the width, so none is hidden off the edge on a narrow phone.
        Row(Modifier.fillMaxWidth()) {
            ColorBand.entries.forEach { entry ->
                val color = Color.hsv(entry.hue, 0.75f, 0.95f)
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.RadioButton) { band = entry }
                        .semantics {
                            contentDescription = entry.title
                            selected = band == entry
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(if (band == entry) 34.dp else 24.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(if (band == entry) 3.dp else 0.dp, Color.White, CircleShape),
                    )
                }
            }
        }
        Text(band.title, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
        val current = mixer[band.ordinal]
        key(band) {
            val target = band.ordinal
            fun set(change: (Hsl) -> Hsl) = model.change { a ->
                a.copy(mixer = a.mixer.mapIndexed { i, value -> if (i == target) change(value) else value })
            }
            AmountSlider("Hue", current.hue, backdrop, model) { v -> set { it.copy(hue = v) } }
            AmountSlider("Saturation", current.saturation, backdrop, model) { v -> set { it.copy(saturation = v) } }
            AmountSlider("Luminance", current.luminance, backdrop, model) { v -> set { it.copy(luminance = v) } }
        }
    }
}

@Composable
private fun AmountSlider(label: String, value: Float, backdrop: Backdrop, model: PhotoViewModel, onChange: (Float) -> Unit) {
    val whole = value.roundToInt()
    LabeledSlider(
        label = label,
        value = value,
        valueText = if (whole > 0) "+$whole" else "$whole",
        range = -100f..100f,
        origin = 0f,
        backdrop = backdrop,
        onChange = onChange,
        onRelease = model::commit,
    )
}

private enum class Tones(val title: String) { SHADOWS("Shadows"), MIDTONES("Midtones"), HIGHLIGHTS("Highlights") }

/** Color wheels for the dark, middle and bright parts of the picture. */
@Composable
fun GradeTool(model: PhotoViewModel, state: PhotoState, backdrop: Backdrop) {
    var tones by rememberSaveable { mutableStateOf(Tones.SHADOWS) }
    val grade = state.adjustments.grade
    val wheel = when (tones) {
        Tones.SHADOWS -> grade.shadows
        Tones.MIDTONES -> grade.midtones
        Tones.HIGHLIGHTS -> grade.highlights
    }

    fun set(target: Tones, change: (Wheel) -> Wheel) = model.change { a ->
        a.copy(
            grade = when (target) {
                Tones.SHADOWS -> a.grade.copy(shadows = change(a.grade.shadows))
                Tones.MIDTONES -> a.grade.copy(midtones = change(a.grade.midtones))
                Tones.HIGHLIGHTS -> a.grade.copy(highlights = change(a.grade.highlights))
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PillRow {
            Tones.entries.forEach {
                Pill(it.title, { tones = it }, selected = tones == it, color = Color.White, ink = OptiqColors.Black)
            }
        }
        Canvas(
            Modifier
                .size(130.dp)
                .semantics {
                    contentDescription = "${tones.title} color wheel, hue ${wheel.hue.roundToInt()}, amount ${wheel.amount.roundToInt()}"
                }
                .pointerInput(tones) {
                    awaitEachGesture {
                        val target = tones
                        fun pick(at: Offset) {
                            val dx = at.x - size.width / 2f
                            val dy = at.y - size.height / 2f
                            val hue = (atan2(dy, dx) * 180f / PI.toFloat() + 360f) % 360f
                            val amount = min(1f, hypot(dx, dy) / (size.width / 2f)) * 100f
                            set(target) { it.copy(hue = hue, amount = amount) }
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        pick(down.position)
                        drag(down.id) {
                            it.consume()
                            pick(it.position)
                        }
                        model.commit()
                    }
                },
        ) {
            val radius = size.minDimension / 2
            // Drawn clockwise from the right, which matches the angle read from the finger.
            drawCircle(Brush.sweepGradient((0..6).map { Color.hsv((it * 60f) % 360f, 1f, 1f) }), radius)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF808080), Color(0x00808080)), radius = radius), radius)
            val angle = wheel.hue * PI.toFloat() / 180f
            val reach = radius * wheel.amount / 100f
            val handle = center + Offset(cos(angle) * reach, sin(angle) * reach)
            drawCircle(Color.White, 9.dp.toPx(), handle, style = Stroke(3.dp.toPx()))
        }
        key(tones) {
            val target = tones
            AmountSlider("Luminance", wheel.luminance, backdrop, model) { v -> set(target) { it.copy(luminance = v) } }
        }
        Pill(
            "Reset wheel",
            {
                set(tones) { Wheel() }
                model.commit()
            },
            enabled = wheel != Wheel(),
        )
    }
}

/** LUTs and Lightroom presets. */
@Composable
fun LooksTool(model: PhotoViewModel, state: PhotoState, backdrop: Backdrop) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importLook(uri)
    }
    val adjustments = state.adjustments
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PillRow {
            Pill("Import .cube or .xmp", { importer.launch(arrayOf("*/*")) }, selected = true)
            Pill("Save preset", model::savePreset)
        }
        Heading("Lookup tables")
        if (state.luts.isEmpty()) {
            Hint("Import a .cube file to apply a film or video look.")
        } else {
            PillRow {
                Pill("None", { model.apply { it.copy(lut = null) } }, selected = adjustments.lut == null)
                state.luts.forEach { name ->
                    Pill(name, { model.apply { it.copy(lut = name) } }, selected = adjustments.lut == name)
                }
            }
        }
        if (adjustments.lut != null) {
            LabeledSlider(
                label = "LUT amount",
                value = adjustments.lutAmount,
                valueText = "${adjustments.lutAmount.roundToInt()}%",
                range = 0f..100f,
                origin = 0f,
                backdrop = backdrop,
                onChange = { v -> model.change { it.copy(lutAmount = v) } },
                onRelease = model::commit,
            )
        }
        Heading("Presets")
        if (state.presets.isEmpty()) {
            Hint("Import a Lightroom .xmp preset, or save this look as one.")
        } else {
            PillRow { state.presets.forEach { name -> Pill(name, { model.applyPreset(name) }) } }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White)
