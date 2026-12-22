package io.github.linuxkernel44.optiq.camera.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.optiq.camera.engine.FrameAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Which exposure and focus aids are drawn over the preview. */
data class AssistOptions(val peaking: Boolean = false, val zebras: Boolean = false, val histogram: Boolean = false) {
    val any get() = peaking || zebras || histogram
}

class AssistFrame(val mask: Bitmap?, val histogram: IntArray, val transform: Matrix, val width: Int, val height: Int)

/** Samples the preview several times a second while an aid is on. */
@Composable
fun rememberAssistFrame(preview: PreviewView?, options: AssistOptions): AssistFrame? {
    val frame by produceState<AssistFrame?>(null, preview, options) {
        value = null
        if (preview == null || !options.any) return@produceState
        while (true) {
            if (preview.isAvailable && preview.width > 0 && preview.height > 0) {
                val width = preview.width / 3
                val height = preview.height / 3
                val small = preview.getBitmap(width, height)
                if (small != null) {
                    val transform = preview.getTransform(Matrix())
                    value = withContext(Dispatchers.Default) {
                        val pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
                        small.recycle()
                        val histogram = IntArray(FrameAnalysis.BINS)
                        val mask = IntArray(pixels.size)
                        FrameAnalysis.analyze(pixels, width, height, options.zebras, options.peaking, histogram, mask)
                        val overlay = if (options.zebras || options.peaking) {
                            Bitmap.createBitmap(mask, width, height, Bitmap.Config.ARGB_8888)
                        } else {
                            null
                        }
                        AssistFrame(overlay, histogram, transform, preview.width, preview.height)
                    }
                }
            }
            delay(120)
        }
    }
    return frame
}

fun DrawScope.drawAssist(frame: AssistFrame, options: AssistOptions, histogramAt: Offset) {
    frame.mask?.let { mask ->
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            // The copy of the preview is taken before the view rotates it, so the same rotation applies.
            native.concat(frame.transform)
            native.drawBitmap(mask, null, RectF(0f, 0f, frame.width.toFloat(), frame.height.toFloat()), null)
            native.restore()
        }
    }
    if (options.histogram) {
        val box = Size(128.dp.toPx(), 56.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.55f), histogramAt, box)
        // Scaled to the tallest bar, ignoring the two ends so that clipping does not flatten the rest.
        val peak = (1 until frame.histogram.size - 1).maxOf { frame.histogram[it] }.coerceAtLeast(1)
        val bar = box.width / frame.histogram.size
        frame.histogram.forEachIndexed { index, count ->
            val height = box.height * (count.toFloat() / peak).coerceAtMost(1f)
            drawRect(Color.White, Offset(histogramAt.x + index * bar, histogramAt.y + box.height - height), Size(bar, height))
        }
    }
}
