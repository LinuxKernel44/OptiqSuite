package io.github.linuxkernel44.optiq.camera.ui

import android.os.SystemClock
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import io.github.linuxkernel44.optiq.camera.engine.CameraEngine
import io.github.linuxkernel44.optiq.camera.engine.CameraState
import io.github.linuxkernel44.optiq.camera.engine.CaptureMode
import io.github.linuxkernel44.optiq.camera.engine.FlashMode
import io.github.linuxkernel44.optiq.camera.engine.Geometry
import io.github.linuxkernel44.optiq.camera.engine.Shot
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.RoundButton
import io.github.linuxkernel44.optiq.ui.glass
import io.github.linuxkernel44.optiq.ui.liquid.LiquidBottomTab
import io.github.linuxkernel44.optiq.ui.liquid.LiquidBottomTabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BoxScope.CameraControls(
    state: CameraState,
    engine: CameraEngine,
    backdrop: Backdrop,
    landscape: Boolean,
    iconRotation: Float,
    showGrid: Boolean,
    showLevel: Boolean,
    timerSeconds: Int,
    pro: Boolean,
    assist: AssistOptions,
    onAssist: (AssistOptions) -> Unit,
    onTogglePro: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleLevel: () -> Unit,
    onCycleTimer: () -> Unit,
    onReport: () -> Unit,
    onShutter: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val recording = state.recordingSince != null
    // In landscape the hidden status bar's room is needed: phones are short that way round.
    val base = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    val safe = if (landscape) base else base.union(WindowInsets.statusBarsIgnoringVisibility)
    val turn = Modifier.rotate(iconRotation)

    val tools: @Composable () -> Unit = {
        if (state.flashAvailable) {
            val icon = when (state.flash) {
                FlashMode.OFF -> OptiqIcons.FlashOff
                FlashMode.AUTO -> OptiqIcons.FlashAuto
                FlashMode.ON -> OptiqIcons.FlashOn
            }
            RoundButton(icon, state.flash.label, engine::cycleFlash, selected = state.flash != FlashMode.OFF, color = OptiqColors.Accent, ink = OptiqColors.OnAccent, rotation = turn)
        }
        Box(contentAlignment = Alignment.BottomEnd) {
            RoundButton(OptiqIcons.Timer, if (timerSeconds == 0) "Self-timer off" else "Self-timer $timerSeconds seconds", onCycleTimer, selected = timerSeconds > 0, rotation = turn)
            if (timerSeconds > 0) {
                Text(
                    "$timerSeconds",
                    turn.clip(CircleShape).background(OptiqColors.Black).padding(horizontal = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
        RoundButton(OptiqIcons.Grid, "Thirds grid", onToggleGrid, selected = showGrid, rotation = turn)
        RoundButton(OptiqIcons.Level, "Level", onToggleLevel, selected = showLevel, rotation = turn)
        RoundButton(OptiqIcons.Sliders, "Pro controls", onTogglePro, selected = pro, rotation = turn)
        RoundButton(OptiqIcons.Info, "Device report", onReport, enabled = !recording, rotation = turn)
    }

    val lenses = state.lenses.filter { it.front == (state.lens?.front == true) }
    val lensButtons: @Composable () -> Unit = {
        if (lenses.size > 1) {
            lenses.forEach { lens ->
                val selected = lens.cameraId == state.lens?.cameraId && abs(state.zoom - lens.zoom) < 0.05f
                LensButton(
                    lens.label,
                    selected = selected,
                    enabled = !recording || lens.cameraId == state.lens?.cameraId,
                    color = Color.White,
                    turn = turn,
                ) { engine.selectLens(lens) }
            }
        }
        // Zoom reached by pinching that matches none of the buttons.
        if (lenses.none { it.cameraId == state.lens?.cameraId && abs(state.zoom - it.zoom) < 0.05f }) {
            LensButton(Geometry.zoomLabel(state.zoom), selected = true, enabled = true, color = OptiqColors.Accent, turn = turn) {
                state.lens?.let(engine::selectLens)
            }
        }
    }

    val qualityButtons: @Composable () -> Unit = {
        state.videoQualities.forEach { quality ->
            Pill(quality.label, { engine.setVideoQuality(quality) }, selected = quality == state.videoQuality, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
        }
    }

    val formatButtons: @Composable () -> Unit = {
        Pill("JPEG", { engine.setRaw(false) }, selected = !state.raw, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
        Pill("RAW + JPEG", { engine.setRaw(true) }, selected = state.raw, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
    }
    // What gets written: the video mode, or the photo format where the camera can do RAW.
    val hasOutputChoice = state.mode == CaptureMode.VIDEO || state.rawAvailable
    val outputButtons: @Composable () -> Unit = {
        if (state.mode == CaptureMode.VIDEO) qualityButtons() else formatButtons()
    }

    val flip: @Composable () -> Unit = {
        RoundButton(OptiqIcons.Flip, "Switch camera", engine::flip, size = 56.dp, enabled = !recording && state.lenses.any { it.front }, rotation = turn)
    }
    val shutterButton: @Composable () -> Unit = {
        ShutterButton(state, onShutter)
    }
    val thumbnail: @Composable () -> Unit = {
        LastShot(state.lastShot, onOpenEditor, onOpenLibrary, turn, enabled = !recording)
    }

    // Status line: what will be captured, or the running recording time.
    Column(
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(safe)
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!landscape && !recording) {
            Row(
                Modifier.glass(backdrop, 30.dp).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { tools() }
        }
        if (recording) {
            RecordingClock(state.recordingSince ?: 0L, backdrop)
        }
        if (landscape && !recording && hasOutputChoice) {
            Row(
                Modifier
                    .padding(start = LeftRail, end = RightRail)
                    .glass(backdrop, 30.dp)
                    .padding(6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { outputButtons() }
        }
        state.message?.let { message ->
            Text(
                message,
                Modifier.widthIn(max = 360.dp).glass(backdrop, 20.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
        }
    }

    if (landscape) {
        if (pro) {
            ProPanel(
                state, engine, assist, onAssist, backdrop,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(safe)
                    .padding(start = LeftRail, end = RightRail, bottom = 8.dp)
                    .widthIn(max = 520.dp)
                    .glass(backdrop, 30.dp, OptiqColors.Black.copy(alpha = 0.55f))
                    .padding(8.dp),
            )
        }
        if (!recording) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(safe)
                    .padding(start = 10.dp)
                    .glass(backdrop, 30.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { tools() }
        }
        Row(
            Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(safe)
                .padding(end = 10.dp)
                .glass(backdrop, 34.dp)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { lensButtons() }
            Column(
                Modifier.width(86.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Hidden while recording but still taking their room, so the shutter stays under the thumb.
                CaptureMode.entries.forEach { mode ->
                    Pill(
                        mode.title,
                        { engine.setMode(mode) },
                        Modifier
                            .fillMaxWidth()
                            .then(if (recording) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier),
                        selected = state.mode == mode,
                        color = Color.White,
                        ink = OptiqColors.Black,
                        enabled = !recording,
                    )
                }
                flip()
                shutterButton()
                thumbnail()
            }
        }
    } else {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(safe)
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .fillMaxWidth()
                .glass(backdrop, 36.dp)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (pro) ProPanel(state, engine, assist, onAssist, backdrop, Modifier.fillMaxWidth())
            if (hasOutputChoice && !recording) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) { outputButtons() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { lensButtons() }
            if (!recording) ModeTabs(state.mode, engine::setMode, backdrop)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                thumbnail()
                shutterButton()
                flip()
            }
        }
    }
}

/** Round, so that its label can turn with the phone without being clipped. */
@Composable
private fun LensButton(label: String, selected: Boolean, enabled: Boolean, color: Color, turn: Modifier, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(if (selected) color else Color.White.copy(alpha = 0.16f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Zoom $label" },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, turn, style = MaterialTheme.typography.labelLarge, color = if (selected) OptiqColors.Black else Color.White)
    }
}

private val CaptureMode.title: String
    get() = if (this == CaptureMode.PHOTO) "Photo" else "Video"

@Composable
private fun ModeTabs(mode: CaptureMode, onMode: (CaptureMode) -> Unit, backdrop: Backdrop) {
    val current by rememberUpdatedState(mode)
    val selected = remember { { current.ordinal } }
    LiquidBottomTabs(
        selectedTabIndex = selected,
        onTabSelected = { onMode(CaptureMode.entries[it]) },
        backdrop = backdrop,
        tabsCount = CaptureMode.entries.size,
        modifier = Modifier.width(230.dp),
    ) {
        CaptureMode.entries.forEach { entry ->
            LiquidBottomTab({ onMode(entry) }) {
                Text(entry.title, style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
    }
}

@Composable
private fun ShutterButton(state: CameraState, onClick: () -> Unit) {
    val recording = state.recordingSince != null
    val label = when {
        recording -> "Stop recording"
        state.mode == CaptureMode.VIDEO -> "Start recording"
        else -> "Take photo"
    }
    Box(
        Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White, CircleShape)
            .clickable(enabled = state.ready && !state.capturing, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            recording -> Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(OptiqColors.Record))
            state.mode == CaptureMode.VIDEO -> Box(Modifier.size(62.dp).clip(CircleShape).background(OptiqColors.Record))
            else -> Box(
                Modifier.size(62.dp).clip(CircleShape).background(if (state.capturing) Color.Gray else Color.White),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LastShot(shot: Shot?, onClick: () -> Unit, onLongClick: () -> Unit, turn: Modifier, enabled: Boolean) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, shot) {
        value = shot?.let {
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(it.uri, Size(256, 256), null).asImageBitmap() }.getOrNull()
            }
        }
    }
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .border(2.dp, Color.White, RoundedCornerShape(18.dp))
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "Open the library",
            )
            .semantics { contentDescription = "Open the last shot in OptiqEditor" },
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, Modifier.fillMaxSize().then(turn), contentScale = ContentScale.Crop)
        } else {
            Icon(OptiqIcons.Photo, contentDescription = null, turn, tint = Color.White)
        }
    }
}

@Composable
private fun RecordingClock(since: Long, backdrop: Backdrop) {
    val seconds by produceState(0L, since) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - since) / 1000
            delay(250)
        }
    }
    val text = String.format(Locale.US, "REC %02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    Text(
        text,
        Modifier.glass(backdrop, 24.dp, OptiqColors.Record.copy(alpha = 0.75f)).padding(horizontal = 18.dp, vertical = 10.dp),
        style = MaterialTheme.typography.titleMedium,
        color = Color.White,
    )
}

@Composable
fun BoxScope.ReportDialog(backdrop: Backdrop, onDismiss: () -> Unit, onShare: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onDismiss),
    )
    Column(
        Modifier
            .align(Alignment.Center)
            .padding(24.dp)
            .widthIn(max = 400.dp)
            .glass(backdrop, 32.dp, OptiqColors.Black.copy(alpha = 0.86f))
            .clickable(interactionSource = null, indication = null, onClick = {})
            .verticalScroll(rememberScrollState())
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Device report", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            "Lists what this phone's cameras and video encoders allow other apps to do. It contains no personal data, " +
                "and is saved in Downloads/OptiqSuite. Sending it back helps unlock your phone's lenses and video modes.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Save and share", onShare, selected = true)
            Pill("Cancel", onDismiss)
        }
    }
}
