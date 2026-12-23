package io.github.linuxkernel44.optiq.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.RoundedRectangle

/**
 * A Liquid Glass surface over [backdrop]. Below Android 13 the library skips the refraction
 * shader, which leaves blur and vibrancy.
 */
fun Modifier.glass(
    backdrop: Backdrop,
    corner: Dp = 28.dp,
    tint: Color = OptiqColors.Glass,
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { RoundedRectangle(corner) },
    effects = {
        vibrancy()
        blur(14.dp.toPx())
        lens(12.dp.toPx(), 22.dp.toPx())
    },
    onDrawSurface = { drawRect(tint) },
)

/**
 * A pill-shaped button. Selected, it fills with [color]: white for the main action, the accent for
 * a setting that is on. The touch target is at least 44 dp.
 */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    color: Color = Color.White,
    ink: Color = OptiqColors.Black,
    icon: ImageVector? = null,
) {
    val background = if (selected) color else OptiqColors.Raised
    val content = if (selected) ink else Color.White
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            if (icon != null) Icon(icon, contentDescription = null, Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** A round button with a filled background, for the few actions that need to stand out. */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    selected: Boolean = false,
    enabled: Boolean = true,
    color: Color = Color.White,
    ink: Color = OptiqColors.Black,
    rotation: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(if (selected) color else OptiqColors.Raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, rotation.size(22.dp), tint = if (selected) ink else Color.White)
    }
}

/** A bare icon for toolbars. It turns to the accent color while what it stands for is on. */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    rotation: Modifier = Modifier,
) {
    Box(
        modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, rotation.size(23.dp), tint = if (selected) OptiqColors.Accent else Color.White)
    }
}

/**
 * A row of words to pick one from, the picked one marked by a dot. It scrolls when it does not
 * fit, fading at the side where there is more.
 */
@Composable
fun <T> TextTabs(
    entries: List<T>,
    selected: T,
    title: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    color: (T) -> Color = { OptiqColors.Accent },
) {
    val scroll = rememberScrollState()
    Row(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = 32.dp.toPx()
                if (scroll.canScrollForward) {
                    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - fade, size.width), blendMode = BlendMode.DstIn)
                }
                if (scroll.canScrollBackward) {
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = BlendMode.DstIn)
                }
            }
            .horizontalScroll(scroll),
    ) {
        entries.forEach { entry ->
            val chosen = entry == selected
            Column(
                Modifier
                    .clip(CircleShape)
                    .selectable(selected = chosen, role = Role.Tab) { onSelect(entry) }
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Text(
                    title(entry),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (chosen) color(entry) else Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                )
                Box(Modifier.size(4.dp).clip(CircleShape).background(if (chosen) color(entry) else Color.Transparent))
            }
        }
    }
}
