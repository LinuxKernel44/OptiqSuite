// From AndroidLiquidGlass by Kyant (Apache-2.0), adapted for Optiq Suite.
package io.github.linuxkernel44.optiq.ui.liquid

import io.github.linuxkernel44.optiq.ui.OptiqColors
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.collectLatest

private const val TICKS = 40
private const val MAJOR_EVERY = 5

/**
 * A graduated scale, like the ring of a lens: the accent marks run from [origin] to the value, and
 * the needle swells into a glass loupe while it is held. [surface] is the color behind the slider,
 * which the loupe needs in order to show what it magnifies.
 */
@Composable
fun LiquidSlider(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    visibilityThreshold: Float,
    modifier: Modifier = Modifier,
    surface: Color = OptiqColors.Surface,
    origin: Float = valueRange.start,
    label: String = "",
    onValueChangeFinished: () -> Unit = {}
) {
    val span = valueRange.endInclusive - valueRange.start
    val originFraction = ((origin - valueRange.start) / span).fastCoerceIn(0f, 1f)

    val trackBackdrop = rememberLayerBackdrop()
    val surfaceBackdrop = rememberCanvasBackdrop { drawRect(surface) }
    val haptics = LocalHapticFeedback.current

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value(), valueRange)
                setProgress { target ->
                    onValueChange(target.coerceIn(valueRange))
                    onValueChangeFinished()
                    true
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val trackWidth = constraints.maxWidth

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var didDrag by remember { mutableStateOf(false) }
        // Rebuilt when the range or width changes, both of which the drag math depends on.
        val dampedDragAnimation = remember(animationScope, valueRange, trackWidth) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = value(),
                valueRange = valueRange,
                visibilityThreshold = visibilityThreshold,
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = {},
                onDragStopped = {
                    if (didDrag) {
                        onValueChange(targetValue)
                        didDrag = false
                        onValueChangeFinished()
                    }
                },
                onDrag = { _, dragAmount ->
                    if (!didDrag) {
                        didDrag = dragAmount.x != 0f
                    }
                    val delta = span * (dragAmount.x / trackWidth)
                    val next = if (isLtr) (targetValue + delta).coerceIn(valueRange) else (targetValue - delta).coerceIn(valueRange)
                    // A click under the finger on passing the neutral value.
                    if ((targetValue - origin) * (next - origin) < 0f) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onValueChange(next)
                }
            )
        }
        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { value() }
                .collectLatest { value ->
                    if (dampedDragAnimation.targetValue != value) {
                        dampedDragAnimation.updateValue(value)
                    }
                }
        }

        Canvas(
            Modifier
                .layerBackdrop(trackBackdrop)
                .fillMaxWidth()
                .height(32.dp)
                .pointerInput(animationScope, dampedDragAnimation) {
                    detectTapGestures { position ->
                        val delta = span * (position.x / trackWidth)
                        val targetValue =
                            (if (isLtr) valueRange.start + delta
                            else valueRange.endInclusive - delta)
                                .coerceIn(valueRange)
                        dampedDragAnimation.animateToValue(targetValue)
                        onValueChange(targetValue)
                        onValueChangeFinished()
                    }
                }
        ) {
            val inset = 1.dp.toPx()
            val progress = dampedDragAnimation.progress
            val from = minOf(originFraction, progress)
            val to = maxOf(originFraction, progress)
            val originIndex = originFraction * TICKS
            for (i in 0..TICKS) {
                val fraction = i / TICKS.toFloat()
                val x = inset + (size.width - 2 * inset) * (if (isLtr) fraction else 1f - fraction)
                val atOrigin = kotlin.math.abs(i - originIndex) < 0.5f
                val major = i % MAJOR_EVERY == 0
                val height = if (atOrigin) 18.dp.toPx() else if (major) 13.dp.toPx() else 7.dp.toPx()
                val color = when {
                    fraction in from..to && to - from > 0.001f -> OptiqColors.Accent
                    atOrigin -> Color.White
                    major -> Color.White.copy(alpha = 0.45f)
                    else -> Color.White.copy(alpha = 0.22f)
                }
                drawLine(color, Offset(x, center.y - height / 2), Offset(x, center.y + height / 2), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }

        Box(
            Modifier
                .graphicsLayer {
                    val inset = 1.dp.toPx()
                    val at = inset + (trackWidth - 2 * inset) * dampedDragAnimation.progress
                    translationX = if (isLtr) at - size.width / 2f else size.width / 2f - at
                }
                .then(dampedDragAnimation.modifier)
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(surfaceBackdrop, trackBackdrop),
                    shape = { Capsule() },
                    effects = {
                        val progress = dampedDragAnimation.pressProgress
                        lens(
                            10f.dp.toPx() * progress,
                            16f.dp.toPx() * progress,
                            chromaticAberration = true
                        )
                    },
                    highlight = { Highlight.Ambient.copy(alpha = dampedDragAnimation.pressProgress) },
                    shadow = {
                        Shadow(
                            radius = 6f.dp,
                            color = Color.Black.copy(alpha = 0.3f * dampedDragAnimation.pressProgress)
                        )
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = 4f.dp * progress,
                            alpha = progress
                        )
                    },
                    layerBlock = {
                        scaleX = dampedDragAnimation.scaleX
                        scaleY = dampedDragAnimation.scaleY
                        val velocity = dampedDragAnimation.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val moved = kotlin.math.abs(value() - origin) > span / 2000f
                        val width = 3.dp.toPx()
                        val height = 24.dp.toPx()
                        drawRect(Color.White.copy(alpha = 0.08f * dampedDragAnimation.pressProgress))
                        drawRoundRect(
                            if (moved) OptiqColors.Accent else Color.White,
                            Offset((size.width - width) / 2, (size.height - height) / 2),
                            Size(width, height),
                            CornerRadius(width / 2),
                        )
                    }
                )
                .size(34f.dp, 28f.dp)
        )
    }
}
