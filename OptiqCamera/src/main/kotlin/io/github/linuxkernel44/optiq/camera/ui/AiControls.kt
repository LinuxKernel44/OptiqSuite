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

/** The scene advisor and voice setup: two buttons at the side, and a card with what came of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.AiControls(
    state: CameraAiState,
    camera: CameraState,
    ai: CameraAi,
    engine: CameraEngine,
    backdrop: Backdrop,
    landscape: Boolean,
    iconRotation: Float,
    frame: () -> Bitmap?,
) {
    if (camera.recordingSince != null) return
    val context = LocalContext.current
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ai.speak()
    }
    val speak = {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ai.speak()
        } else {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val base = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    val safe = if (landscape) base else base.union(WindowInsets.statusBarsIgnoringVisibility)
    val turn = Modifier.rotate(iconRotation)
    val idle = state.busy == null

    Column(
        Modifier
            .align(Alignment.CenterEnd)
            .windowInsetsPadding(safe)
            // Clear of the shutter rail in landscape.
            .padding(end = if (landscape) RightRail else 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoundButton(OptiqIcons.Sparkle, "Scene advisor", { frame()?.let(ai::advise) }, enabled = idle && camera.ready, rotation = turn)
        if (state.listening) {
            RoundButton(OptiqIcons.Stop, "Done speaking", speak, selected = true, color = OptiqColors.Accent, ink = OptiqColors.OnAccent, rotation = turn)
        } else {
            RoundButton(OptiqIcons.Mic, "Voice setup", speak, enabled = idle, rotation = turn)
        }
    }

    val advice = state.advice
    val text = state.busy ?: state.message
    if (text == null && advice == null) return

    Column(
        Modifier
            // Below the tool row in portrait; along the bottom when the phone is held sideways.
            .align(if (landscape) Alignment.BottomCenter else Alignment.TopCenter)
            .windowInsetsPadding(safe)
            .padding(top = if (landscape) 0.dp else 76.dp, bottom = if (landscape) 10.dp else 0.dp, start = 16.dp, end = 16.dp)
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .glass(backdrop, 24.dp, OptiqColors.Black.copy(alpha = 0.7f))
            .heightIn(max = if (landscape) 220.dp else 320.dp)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (advice != null) {
            val suggestions = Advisor.suggestions(
                advice,
                Possible(
                    mode = camera.mode,
                    front = camera.lens?.front == true,
                    hasTwo = camera.lenses.any { !it.front && it.ratio >= 1.9f },
                    hasWide = camera.lenses.any { !it.front && it.ratio < 0.9f },
                    raw = camera.rawAvailable && !camera.raw,
                ),
            )
            if (advice.subject.any(Char::isLetter)) {
                Text(advice.subject.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text("${advice.scene.replaceFirstChar(Char::uppercase)} · ${advice.light}", style = MaterialTheme.typography.labelMedium, color = OptiqColors.Accent)
            Text(advice.tip, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            if (suggestions.isNotEmpty()) {
                Text(suggestions.joinToString("\n") { it.label }, style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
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
