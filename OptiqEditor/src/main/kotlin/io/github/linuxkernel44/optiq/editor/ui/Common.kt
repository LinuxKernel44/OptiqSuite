package io.github.linuxkernel44.optiq.editor.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.glass
import io.github.linuxkernel44.optiq.ui.liquid.LiquidSlider

@Composable
fun isLandscape() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** Colorful light behind the glass, or flat mid gray while judging color. */
@Composable
fun Background(neutral: Boolean) {
    val modifier = if (neutral) {
        Modifier.background(OptiqColors.NeutralSurround)
    } else {
        Modifier
            .background(Brush.verticalGradient(listOf(OptiqColors.Violet, OptiqColors.Ink)))
            .background(Brush.radialGradient(listOf(Color(0xCCFF5F7A), Color.Transparent), Offset(0f, 2000f), 1100f))
            .background(Brush.radialGradient(listOf(Color(0x992EF2D0), Color.Transparent), Offset(2000f, 500f), 1000f))
    }
    Box(Modifier.fillMaxSize().then(modifier))
}

/** A slider with its name and value. Safe against the slider keeping its first callbacks. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    origin: Float,
    backdrop: Backdrop,
    onChange: (Float) -> Unit,
    onRelease: () -> Unit = {},
) {
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onChange)
    val latestRelease by rememberUpdatedState(onRelease)
    val read = remember { { latestValue } }
    Column(Modifier.padding(horizontal = 8.dp)) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Color.White)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
        Box(Modifier.padding(vertical = 4.dp)) {
            LiquidSlider(
                value = read,
                onValueChange = { latestChange(it) },
                valueRange = range,
                visibilityThreshold = (range.endInclusive - range.start) / 1000f,
                backdrop = backdrop,
                origin = origin,
                label = label,
                onValueChangeFinished = { latestRelease() },
            )
        }
    }
}

/** A short message above everything, with an optional action. */
@Composable
fun BoxScope.Toast(message: String, backdrop: Backdrop, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = 68.dp, start = 16.dp, end = 16.dp)
            .widthIn(max = 420.dp)
            .glass(backdrop, 26.dp, OptiqColors.Ink.copy(alpha = 0.82f))
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, Modifier.weight(1f, fill = false).padding(vertical = 10.dp), style = MaterialTheme.typography.labelLarge, color = Color.White)
        if (action != null) Pill(action, onAction, selected = true)
    }
}

/** Asks before unsaved work is thrown away. */
@Composable
fun BoxScope.DiscardDialog(backdrop: Backdrop, onDiscard: () -> Unit, onKeep: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
    Column(
        Modifier
            .align(Alignment.Center)
            .padding(24.dp)
            .widthIn(max = 380.dp)
            .glass(backdrop, 32.dp, OptiqColors.Ink.copy(alpha = 0.9f))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Discard this edit?", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text("It has not been exported. The original file stays as it was.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Keep editing", onKeep, selected = true)
            Pill("Discard", onDiscard)
        }
    }
}
