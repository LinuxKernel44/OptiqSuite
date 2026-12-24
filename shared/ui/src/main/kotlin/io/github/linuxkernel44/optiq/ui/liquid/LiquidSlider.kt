// From AndroidLiquidGlass by Kyant (Apache-2.0), adapted for Optiq Suite.
package io.github.linuxkernel44.optiq.ui.liquid

import io.github.linuxkernel44.optiq.ui.OptiqColors
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.pointer.positionChange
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
import kotlin.math.abs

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
    // The gestures outlive a composition, so they read the latest of everything.
    val latestValue by rememberUpdatedState(value)
    val latestChange by rememberUpdatedState(onValueChange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOrigin by rememberUpdatedState(origin)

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
        // Draws and moves the needle; the gestures are on the whole scale, below.
        val dampedDragAnimation = remember(animationScope, valueRange) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = value(),
                valueRange = valueRange,
                visibilityThreshold = visibilityThreshold,
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = {},
                onDragStopped = {},
                onDrag = { _, _ -> },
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
                // A sideways drag anywhere on the scale turns it, like a lens ring. A vertical one
                // is left to the panel, so that scrolling never changes a value.
                .pointerInput(dampedDragAnimation, trackWidth, isLtr) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var first = 0f
                        awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            change.consume()
                            first = over
                        } ?: return@awaitEachGesture
                        var at = latestValue()
                        fun move(pixels: Float) {
                            val delta = span * (pixels / trackWidth)
                            val next = (if (isLtr) at + delta else at - delta).coerceIn(valueRange)
                            // A click under the finger on passing the neutral value.
                            if ((at - latestOrigin) * (next - latestOrigin) < 0f) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            at = next
                            latestChange(next)
                        }
                        dampedDragAnimation.press()
                        try {
                            move(first)
                            horizontalDrag(down.id) {
                                move(it.positionChange().x)
                                it.consume()
                            }
                        } finally {
                            dampedDragAnimation.release()
                            latestFinished()
                        }
                    }
                }
                .pointerInput(dampedDragAnimation, trackWidth, isLtr) {
                    detectTapGestures { position ->
                        val needle = trackWidth * dampedDragAnimation.progress
                        val from = if (isLtr) position.x else trackWidth - position.x
                        // A touch on the needle that never moved must not nudge the value.
                        if (abs(from - needle) <= 17.dp.toPx()) return@detectTapGestures
                        val target = (valueRange.start + span * (from / trackWidth)).coerceIn(valueRange)
                        dampedDragAnimation.animateToValue(target)
                        latestChange(target)
                        latestFinished()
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
                val atOrigin = abs(i - originIndex) < 0.5f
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
                        val moved = abs(value() - origin) > span / 2000f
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
