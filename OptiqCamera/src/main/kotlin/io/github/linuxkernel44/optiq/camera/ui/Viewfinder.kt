package io.github.linuxkernel44.optiq.camera.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.linuxkernel44.optiq.camera.engine.CameraEngine
import io.github.linuxkernel44.optiq.camera.engine.CameraState
import io.github.linuxkernel44.optiq.ui.OptiqColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Space kept for the tool rail and the shutter rail in landscape. */
val LeftRail = 64.dp
val RightRail = 184.dp

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun Viewfinder(
    engine: CameraEngine,
    state: CameraState,
    landscape: Boolean,
    displayDegrees: Int,
    showGrid: Boolean,
    showLevel: Boolean,
    assist: AssistOptions,
    onPreview: (PreviewView) -> Unit,
) {
    val level by rememberLevel(displayDegrees)
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    val degrees by rememberUpdatedState(displayDegrees)
    var preview by remember { mutableStateOf<PreviewView?>(null) }
    val aids = rememberAssistFrame(preview, assist)
    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1200)
            focusPoint = null
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val buffer = state.previewSize
        val ratio = if (landscape) buffer.width.toFloat() / buffer.height else buffer.height.toFloat() / buffer.width
        var width = maxWidth
        var height = width / ratio
        if (height > maxHeight) {
            height = maxHeight
            width = height * ratio
        }
        val top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() + 60.dp
        val x = if (landscape) {
            val free = maxWidth - LeftRail - RightRail - width
            if (free >= 0.dp) LeftRail + free / 2 else (maxWidth - width) / 2
        } else {
            (maxWidth - width) / 2
        }
        val y = if (landscape) (maxHeight - height) / 2 else minOf(top, maxHeight - height)

        // In landscape the histogram has to clear the left rail and the row of output choices.
        val cutout = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
            .asPaddingValues().calculateLeftPadding(LocalLayoutDirection.current)
        val histogramX = if (landscape) maxOf(10.dp, cutout + LeftRail + 8.dp - x) else 10.dp
        val histogramY = if (landscape) 64.dp else 10.dp

        // The same call site in both orientations keeps one surface alive while rotating.
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x, y)
                .requiredSize(width, height)
                .semantics { contentDescription = "Viewfinder. Tap to focus, pinch to zoom." }
                .pointerInput(engine) {
                    detectTapGestures { tap ->
                        focusPoint = tap
                        engine.focusAt(tap.x / size.width, tap.y / size.height, degrees)
                    }
                }
                .pointerInput(engine) {
                    detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) engine.zoomBy(zoom) }
                },
        ) {
            AndroidView(
                factory = { context ->
                    PreviewView(context) { engine.attach(it) }.also {
                        preview = it
                        onPreview(it)
                    }
                },
                update = { it.update(buffer, displayDegrees) },
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                if (aids != null) drawAssist(aids, assist, Offset(histogramX.toPx(), histogramY.toPx()))
                if (showGrid) {
                    val line = Color.White.copy(alpha = 0.28f)
                    for (i in 1..2) {
                        drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
                        drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
                    }
                }
                when (val reading = level.takeIf { showLevel }) {
                    is Level.Horizon -> {
                        val tilt = reading.angle - (reading.angle / 90f).roundToInt() * 90f
                        val level = abs(tilt) < 0.8f
                        val color = if (level) OptiqColors.Accent else Color.White
                        val half = size.minDimension * 0.16f
                        val tick = 14.dp.toPx()
                        val gap = 6.dp.toPx()
                        // Two fixed marks show level; the line between them follows the horizon.
                        val fixed = if (level) OptiqColors.Accent else Color.White.copy(alpha = 0.55f)
                        val across = (reading.angle / 90f).roundToInt() * 90f
                        rotate(across) {
                            drawLine(fixed, Offset(center.x - half - gap - tick, center.y), Offset(center.x - half - gap, center.y), 1.5.dp.toPx())
                            drawLine(fixed, Offset(center.x + half + gap, center.y), Offset(center.x + half + gap + tick, center.y), 1.5.dp.toPx())
                        }
                        rotate(reading.angle) {
                            drawLine(color, Offset(center.x - half, center.y), Offset(center.x + half, center.y), 1.5.dp.toPx())
                        }
                    }
                    is Level.TopDown -> {
                        // A bubble that sits in the ring when the sensor is parallel to the ground.
                        val bubble = center + Offset(reading.x, reading.y) * (size.minDimension * 0.5f)
                        val flat = hypot(reading.x, reading.y) < 0.02f
                        drawCircle(if (flat) OptiqColors.Accent else Color.White.copy(alpha = 0.6f), 13.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                        drawCircle(if (flat) OptiqColors.Accent else Color.White, 7.dp.toPx(), bubble)
                    }
                    null -> Unit
                }
                focusPoint?.let {
                    drawCircle(OptiqColors.Accent, radius = 34.dp.toPx(), center = it, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}
