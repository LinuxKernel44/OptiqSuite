package io.github.linuxkernel44.optiq.camera.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.camera.engine.CameraEngine
import io.github.linuxkernel44.optiq.camera.engine.CameraState
import io.github.linuxkernel44.optiq.camera.engine.Exposure
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.liquid.LiquidSlider
import java.util.Locale
import kotlin.math.roundToInt

private enum class Dial { NONE, ISO, SHUTTER, WHITE_BALANCE, FOCUS, COMPENSATION }

private const val KELVIN_FROM = 2500
private const val KELVIN_TO = 10_000

/** Manual exposure, white balance and focus, plus the preview aids. */
@Composable
fun ProPanel(
    state: CameraState,
    engine: CameraEngine,
    assist: AssistOptions,
    onAssist: (AssistOptions) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    var dial by rememberSaveable { mutableStateOf(Dial.NONE) }
    val manual = state.manual
    val limits = state.limits

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            @Composable
            fun chip(target: Dial, label: String, set: Boolean) {
                Pill(
                    label,
                    { dial = if (dial == target) Dial.NONE else target },
                    selected = dial == target,
                    color = if (set) OptiqColors.Accent else Color.White,
                    ink = OptiqColors.Black,
                )
            }
            if (!state.highSpeed) {
                if (limits.exposure) {
                    chip(Dial.ISO, "ISO ${manual.iso ?: "A"}", manual.iso != null)
                    chip(Dial.SHUTTER, manual.shutterNs?.let(Exposure::shutterLabel) ?: "Shutter A", manual.shutterNs != null)
                }
                if (limits.whiteBalance) chip(Dial.WHITE_BALANCE, manual.kelvin?.let { "${it}K" } ?: "WB A", manual.kelvin != null)
                if (limits.maxFocus > 0f) chip(Dial.FOCUS, if (manual.focus != null) "MF" else "AF", manual.focus != null)
                if (limits.ev.first != limits.ev.last) chip(Dial.COMPENSATION, "EV ${compensation(manual.ev, limits.evStep)}", manual.ev != 0)
            }
            Pill("Peaking", { onAssist(assist.copy(peaking = !assist.peaking)) }, selected = assist.peaking, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
            Pill("Zebras", { onAssist(assist.copy(zebras = !assist.zebras)) }, selected = assist.zebras, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
            Pill("Histogram", { onAssist(assist.copy(histogram = !assist.histogram)) }, selected = assist.histogram, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
        }

        if (state.highSpeed) {
            Text(
                "At ${state.videoQuality?.fps} fps the camera sets exposure, focus and white balance.",
                Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
            return@Column
        }

        key(dial) {
            when (dial) {
                Dial.NONE -> Unit
                Dial.ISO -> if (limits.exposure) {
                    val stops = remember(limits.iso) { Exposure.isoStops(limits.iso) }
                    val current = manual.iso ?: state.metered.iso
                    val index = stops.indices.minBy { kotlin.math.abs(stops[it] - current) }
                    DialRow(
                        value = index.toFloat(),
                        range = 0f..(stops.size - 1).toFloat(),
                        text = if (manual.iso != null) "ISO ${manual.iso}" else "Auto, ISO ${state.metered.iso}",
                        label = "ISO",
                        backdrop = backdrop,
                        onAuto = { engine.setManual { m, _ -> m.copy(iso = null, shutterNs = null) } },
                        auto = manual.iso == null,
                    ) { position ->
                        val iso = stops[position.roundToInt()]
                        engine.setManual { m, seen ->
                            m.copy(iso = iso, shutterNs = m.shutterNs ?: seen.shutterNs.coerceIn(limits.shutterNs))
                        }
                    }
                }
                Dial.SHUTTER -> if (limits.exposure) {
                    val stops = remember(limits.shutterNs) { Exposure.shutterStops(limits.shutterNs) }
                    val current = manual.shutterNs ?: state.metered.shutterNs
                    DialRow(
                        value = Exposure.nearest(stops, current).toFloat(),
                        range = 0f..(stops.size - 1).toFloat(),
                        text = manual.shutterNs?.let(Exposure::shutterLabel) ?: "Auto, ${Exposure.shutterLabel(state.metered.shutterNs)}",
                        label = "Shutter speed",
                        backdrop = backdrop,
                        onAuto = { engine.setManual { m, _ -> m.copy(iso = null, shutterNs = null) } },
                        auto = manual.shutterNs == null,
                    ) { position ->
                        val shutter = stops[position.roundToInt()]
                        engine.setManual { m, seen -> m.copy(shutterNs = shutter, iso = m.iso ?: seen.iso.coerceIn(limits.iso)) }
                    }
                }
                Dial.WHITE_BALANCE -> if (limits.whiteBalance) DialRow(
                    value = (manual.kelvin ?: 5500).toFloat(),
                    range = KELVIN_FROM.toFloat()..KELVIN_TO.toFloat(),
                    text = manual.kelvin?.let { "$it K" } ?: "Auto",
                    label = "White balance",
                    backdrop = backdrop,
                    onAuto = { engine.setManual { m, _ -> m.copy(kelvin = null) } },
                    auto = manual.kelvin == null,
                ) { position ->
                    val kelvin = (position / 100f).roundToInt() * 100
                    engine.setManual { m, _ -> m.copy(kelvin = kelvin) }
                }
                Dial.FOCUS -> if (limits.maxFocus > 0f) {
                    val current = manual.focus ?: state.metered.focus
                    DialRow(
                        value = current,
                        range = 0f..limits.maxFocus,
                        text = (if (manual.focus == null) "Auto, " else "") + distance(current),
                        label = "Focus, infinity to closest",
                        backdrop = backdrop,
                        onAuto = { engine.setManual { m, _ -> m.copy(focus = null) } },
                        auto = manual.focus == null,
                    ) { position -> engine.setManual { m, _ -> m.copy(focus = position) } }
                }
                Dial.COMPENSATION -> DialRow(
                    value = manual.ev.toFloat(),
                    range = limits.ev.first.toFloat()..limits.ev.last.toFloat(),
                    text = if (manual.manualExposure) "Needs automatic exposure" else "${compensation(manual.ev, limits.evStep)} EV",
                    label = "Exposure compensation",
                    backdrop = backdrop,
                    onAuto = { engine.setManual { m, _ -> m.copy(ev = 0) } },
                    auto = manual.ev == 0,
                    autoLabel = "Reset",
                ) { position -> engine.setManual { m, _ -> m.copy(ev = position.roundToInt()) } }
            }
        }
    }
}

private fun compensation(steps: Int, stepSize: Float) = String.format(Locale.US, "%+.1f", steps * stepSize)

private fun distance(diopters: Float) = when {
    diopters < 0.05f -> "infinity"
    diopters > 1f -> "${(100f / diopters).roundToInt()} cm"
    else -> String.format(Locale.US, "%.1f m", 1f / diopters)
}

@Composable
private fun DialRow(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    text: String,
    label: String,
    backdrop: Backdrop,
    onAuto: () -> Unit,
    auto: Boolean,
    autoLabel: String = "Auto",
    onChange: (Float) -> Unit,
) {
    // A combined camera can report values beyond this lens's limits, such as macro focus.
    val latestValue by rememberUpdatedState(value.coerceIn(range))
    val latestChange by rememberUpdatedState(onChange)
    val read = remember { { latestValue } }
    Row(
        Modifier.padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White)
            Box(Modifier.padding(vertical = 4.dp)) {
                LiquidSlider(
                    value = read,
                    onValueChange = { latestChange(it) },
                    valueRange = range,
                    visibilityThreshold = (range.endInclusive - range.start) / 1000f,
                    backdrop = backdrop,
                    label = label,
                )
            }
        }
        Pill(autoLabel, onAuto, selected = auto)
    }
}
