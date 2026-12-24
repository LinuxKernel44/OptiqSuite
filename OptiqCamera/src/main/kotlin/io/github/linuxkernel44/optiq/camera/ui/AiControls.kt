package io.github.linuxkernel44.optiq.camera.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.camera.ai.Advisor
import io.github.linuxkernel44.optiq.camera.ai.CameraAi
import io.github.linuxkernel44.optiq.camera.ai.CameraAiState
import io.github.linuxkernel44.optiq.camera.ai.Possible
import io.github.linuxkernel44.optiq.camera.engine.CameraEngine
import io.github.linuxkernel44.optiq.camera.engine.CameraState
import io.github.linuxkernel44.optiq.common.SuiteLink
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.RoundButton
import io.github.linuxkernel44.optiq.ui.glass
import io.github.linuxkernel44.optiq.ui.ToolButton

/** The long edge of the frame the model is shown. Larger is slower and tells it little more. */
private const val FRAME_EDGE = 384

/** What the viewfinder shows, turned so that up in the picture is up in the world. */
fun uprightFrame(preview: PreviewView, degrees: Int): Bitmap? {
    if (!preview.isAvailable || preview.width == 0 || preview.height == 0) return null
    val scale = FRAME_EDGE.toFloat() / maxOf(preview.width, preview.height)
    val width = (preview.width * scale).toInt()
    val height = (preview.height * scale).toInt()
    val raw = preview.getBitmap(width, height) ?: return null
    // getBitmap leaves out the view's transform, which is what turns and crops the camera's picture.
    val shown = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(shown).apply {
        scale(scale, scale)
        concat(preview.getTransform(Matrix()))
        drawBitmap(raw, null, RectF(0f, 0f, preview.width.toFloat(), preview.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    raw.recycle()
    if (degrees % 360 == 0) return shown
    val turned = Bitmap.createBitmap(shown, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    if (turned !== shown) shown.recycle()
    return turned
}

/** Starts or ends voice setup, asking for the microphone the first time. */
@Composable
private fun rememberSpeak(ai: CameraAi): () -> Unit {
    val context = LocalContext.current
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ai.speak()
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ai.speak()
        } else {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** These two sit over the picture, so they carry their own backing to stay visible on a bright one. */
private val OverPicture = Modifier.background(Color.Black.copy(alpha = 0.4f), CircleShape)

@Composable
fun AdvisorButton(state: CameraAiState, ready: Boolean, ai: CameraAi, iconRotation: Float, frame: () -> Bitmap?) {
    ToolButton(OptiqIcons.Sparkle, "Scene advisor", { frame()?.let(ai::advise) }, OverPicture, enabled = state.busy == null && ready, rotation = Modifier.rotate(iconRotation))
}

@Composable
fun VoiceButton(state: CameraAiState, ai: CameraAi, iconRotation: Float) {
    val speak = rememberSpeak(ai)
    if (state.listening) {
        RoundButton(OptiqIcons.Stop, "Done speaking", speak, size = 44.dp, selected = true, color = OptiqColors.Accent, ink = OptiqColors.OnAccent, rotation = Modifier.rotate(iconRotation))
    } else {
        ToolButton(OptiqIcons.Mic, "Voice setup", speak, OverPicture, enabled = state.busy == null, rotation = Modifier.rotate(iconRotation))
    }
}

/** What came of the scene advisor or of voice setup. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.AiCard(
    state: CameraAiState,
    camera: CameraState,
    ai: CameraAi,
    engine: CameraEngine,
    backdrop: Backdrop,
    landscape: Boolean,
) {
    if (camera.recordingSince != null) return
    val context = LocalContext.current
    val base = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    val safe = if (landscape) base else base.union(WindowInsets.statusBarsIgnoringVisibility)
    val advice = state.advice
    val text = state.busy ?: state.message
    if (text == null && advice == null) return

    Column(
        Modifier
            // Below the tool row in portrait; along the bottom when the phone is held sideways.
            .align(if (landscape) Alignment.BottomCenter else Alignment.TopCenter)
            .windowInsetsPadding(safe)
            .padding(
                top = if (landscape) 0.dp else 68.dp,
                bottom = if (landscape) 10.dp else 0.dp,
                start = if (landscape) LeftRail else 16.dp,
                end = if (landscape) RightRail else 16.dp,
            )
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .glass(backdrop, 24.dp, OptiqColors.Black.copy(alpha = 0.74f))
            .heightIn(max = if (landscape) 220.dp else 320.dp)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (advice != null) {
            val suggestions = Advisor.suggestions(
                advice,
                Possible(
                    mode = camera.mode,
                    front = camera.lens?.front == true,
                    hasTwo = camera.lenses.any { !it.front && it.isTwo },
                    hasWide = camera.lenses.any { !it.front && it.ratio < 0.9f },
                    raw = camera.rawAvailable && !camera.raw,
                ),
            )
            Column {
                if (advice.subject.any(Char::isLetter)) {
                    Text(advice.subject.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
                Text("${advice.scene.replaceFirstChar(Char::uppercase)}, ${advice.light}", style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
            }
            Text(advice.tip, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            if (suggestions.isNotEmpty()) {
                // What "Apply" will change, in the color of things that are set.
                Text(suggestions.joinToString("\n") { it.label }, style = MaterialTheme.typography.labelLarge, color = OptiqColors.Accent)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (suggestions.isNotEmpty()) {
                    Pill("Apply", {
                        engine.apply(Advisor.combine(suggestions))
                        ai.dismiss()
                    }, selected = true)
                }
                Pill("Close", ai::dismiss)
            }
        } else if (text != null) {
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.needsModel) Pill("AI models", { SuiteLink.openModels(context); ai.dismiss() }, selected = true)
                Pill(if (state.busy != null) "Cancel" else "Close", ai::dismiss)
            }
        }
    }
}
