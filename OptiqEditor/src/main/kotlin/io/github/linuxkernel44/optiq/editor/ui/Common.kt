package io.github.linuxkernel44.optiq.editor.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.glass
import io.github.linuxkernel44.optiq.ui.liquid.LiquidSlider
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.ToolButton
import kotlin.math.abs

@Composable
fun isLandscape() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** Black, or flat mid gray while judging color. */
@Composable
fun Background(neutral: Boolean) {
    Box(Modifier.fillMaxSize().background(if (neutral) OptiqColors.NeutralSurround else OptiqColors.Black))
}

/** The color of the panel the controls are on. */
val LocalPanel = staticCompositionLocalOf { OptiqColors.Surface }

/** A scale with its name and value. Safe against the slider keeping its first callbacks. */
@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    origin: Float,
    onChange: (Float) -> Unit,
    onRelease: () -> Unit = {},
    /** Offers to set the value from the photo itself. */
    onAuto: (() -> Unit)? = null,
) {
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onChange)
    val latestRelease by rememberUpdatedState(onRelease)
    val read = remember { { latestValue } }
    val changed = abs(value - origin) > (range.endInclusive - range.start) / 2000f
    Column(Modifier.padding(horizontal = 4.dp)) {
        Row(Modifier.height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
            if (onAuto != null) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onAuto)
                        .semantics { contentDescription = "Set $label automatically" },
                    contentAlignment = Alignment.Center,
                ) { Icon(OptiqIcons.Sparkle, contentDescription = null, Modifier.size(16.dp), tint = OptiqColors.Muted) }
            }
            Spacer(Modifier.weight(1f))
            // Tapping a changed value puts it back.
            Box(
                Modifier
                    .fillMaxHeight()
                    .widthIn(min = 56.dp)
                    .clip(CircleShape)
                    .clickable(enabled = changed, role = Role.Button, onClickLabel = "Reset $label") {
                        latestChange(origin)
                        latestRelease()
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(valueText, style = MaterialTheme.typography.labelLarge, color = if (changed) OptiqColors.Accent else OptiqColors.Muted)
            }
        }
        LiquidSlider(
            value = read,
            onValueChange = { latestChange(it) },
            valueRange = range,
            visibilityThreshold = (range.endInclusive - range.start) / 1000f,
            surface = LocalPanel.current,
            origin = origin,
            label = label,
            onValueChangeFinished = { latestRelease() },
        )
    }
}

/**
 * Where the tools of a document go: along the bottom, or down the side on a phone held sideways.
 * It reaches the edges of the screen, keeping its content clear of the system's bars.
 */
@Composable
fun BoxScope.ToolPanel(landscape: Boolean, height: Dp, color: Color, content: @Composable ColumnScope.() -> Unit) {
    val safe = WindowInsets.safeDrawing
    val shape = if (landscape) {
        RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    } else {
        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    }
    val placed = if (landscape) {
        Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .clip(shape)
            .background(color)
            .windowInsetsPadding(safe.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
            .width(SidePanel)
    } else {
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .clip(shape)
            .background(color)
            .windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .height(height)
    }
    CompositionLocalProvider(LocalPanel provides color) {
        Column(placed.padding(horizontal = 12.dp, vertical = 8.dp), content = content)
    }
}

/** The room left for a picture beside the panel and under the top bar. */
@Composable
fun stagePadding(landscape: Boolean, panelHeight: Dp): PaddingValues {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = insets.calculateStartPadding(direction) + 8.dp,
        end = insets.calculateEndPadding(direction) + if (landscape) SidePanel + 8.dp else 8.dp,
        top = insets.calculateTopPadding() + 60.dp,
        bottom = if (landscape) insets.calculateBottomPadding() + 8.dp else insets.calculateBottomPadding() + panelHeight + 8.dp,
    )
}

/** The bar over a picture: a way back on one side, what can be done with it on the other. */
@Composable
fun BoxScope.TopBar(landscape: Boolean, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val safe = WindowInsets.safeDrawing
    Row(
        Modifier
            .align(Alignment.TopStart)
            .windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(end = if (landscape) SidePanel else 0.dp)
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        // Tight enough for every button to fit on a 360 dp wide screen.
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolButton(OptiqIcons.Back, "Back", onBack)
        Spacer(Modifier.weight(1f))
        actions()
    }
}

val SidePanel = 336.dp

/** A short message above everything, with an optional action. */
@Composable
fun BoxScope.Toast(message: String, backdrop: Backdrop, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = 68.dp, start = 16.dp, end = 16.dp)
            .widthIn(max = 420.dp)
            .glass(backdrop, 26.dp, OptiqColors.Surface.copy(alpha = 0.95f))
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
            .glass(backdrop, 32.dp, OptiqColors.Surface.copy(alpha = 0.97f))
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
