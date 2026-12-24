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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import io.github.linuxkernel44.optiq.ui.ToolButton
import io.github.linuxkernel44.optiq.ui.liquid.LiquidToggle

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
    /** The version there is to update to, if any. */
    newVersion: String?,
    onUpdates: () -> Unit,
    onShutter: () -> Unit,
    onOpenEditor: () -> Unit,
    onOpenLibrary: () -> Unit,
    advisor: @Composable () -> Unit,
    voice: @Composable () -> Unit,
) {
    val recording = state.recordingSince != null
    // In landscape the hidden status bar's room is needed: phones are short that way round.
    val base = WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility)
    val safe = if (landscape) base else base.union(WindowInsets.statusBarsIgnoringVisibility)
    val turn = Modifier.rotate(iconRotation)
    var menu by remember { mutableStateOf(false) }
    var choosingQuality by remember { mutableStateOf(false) }

    val flash: @Composable () -> Unit = {
        if (state.flashAvailable) {
            val icon = when (state.flash) {
                FlashMode.OFF -> OptiqIcons.FlashOff
                FlashMode.AUTO -> OptiqIcons.FlashAuto
                FlashMode.ON -> OptiqIcons.FlashOn
            }
            ToolButton(icon, state.flash.label, engine::cycleFlash, selected = state.flash != FlashMode.OFF, rotation = turn)
        } else {
            Spacer(Modifier.size(44.dp))
        }
    }
    val timer: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.BottomEnd) {
            ToolButton(OptiqIcons.Timer, if (timerSeconds == 0) "Self-timer off" else "Self-timer $timerSeconds seconds", onCycleTimer, selected = timerSeconds > 0, rotation = turn)
            if (timerSeconds > 0) {
                Text("$timerSeconds", turn, style = MaterialTheme.typography.labelSmall, color = OptiqColors.Accent)
            }
        }
    }
    // What gets written: the video mode, or the photo format where the camera can do RAW.
    val hasOutputChoice = state.mode == CaptureMode.VIDEO || state.rawAvailable
    val output: @Composable () -> Unit = {
        if (hasOutputChoice) {
            val video = state.mode == CaptureMode.VIDEO
            val label = if (video) state.videoQuality?.label ?: "Video" else if (state.raw) "RAW + JPEG" else "JPEG"
            val on = if (video) choosingQuality else state.raw
            Box(
                Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.1f))
                    .clickable(role = Role.Button, onClickLabel = if (video) "Choose the video quality" else "Switch RAW on or off") {
                        if (video) choosingQuality = !choosingQuality else engine.setRaw(!state.raw)
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) OptiqColors.Accent else Color.White)
            }
        }
    }
    val proButton: @Composable () -> Unit = {
        ToolButton(OptiqIcons.Sliders, "Pro controls", onTogglePro, selected = pro, rotation = turn)
    }
    val more: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.TopEnd) {
            val label = if (newVersion == null) "More options" else "More options, update available"
            ToolButton(OptiqIcons.More, label, { menu = !menu }, selected = menu, rotation = turn)
            if (newVersion != null) Box(Modifier.padding(8.dp).size(7.dp).clip(CircleShape).background(OptiqColors.Accent))
        }
    }

    val lenses = state.lenses.filter { it.front == (state.lens?.front == true) }
    val lensButtons: @Composable () -> Unit = {
        if (lenses.size > 1) {
            lenses.forEach { lens ->
                val selected = lens.cameraId == state.lens?.cameraId && abs(state.zoom - lens.zoom) < 0.05f
                LensButton(lens.label, selected, enabled = !recording || lens.cameraId == state.lens?.cameraId, turn = turn) {
                    engine.selectLens(lens)
                }
            }
        }
        // Zoom reached by pinching that matches none of the buttons.
        if (lenses.none { it.cameraId == state.lens?.cameraId && abs(state.zoom - it.zoom) < 0.05f }) {
            LensButton(Geometry.zoomLabel(state.zoom), selected = true, enabled = true, turn = turn) {
                state.lens?.let(engine::selectLens)
            }
        }
    }
    val lensStrip = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(2.dp)

    val flip: @Composable () -> Unit = {
        RoundButton(OptiqIcons.Flip, "Switch camera", engine::flip, size = 52.dp, enabled = !recording && state.lenses.any { it.front }, rotation = turn)
    }
    val shutterButton: @Composable () -> Unit = {
        ShutterButton(state, onShutter)
    }
    val thumbnail: @Composable () -> Unit = {
        LastShot(state.lastShot, onOpenEditor, onOpenLibrary, turn, enabled = !recording)
    }

    val qualities: @Composable () -> Unit = {
        if (choosingQuality && state.mode == CaptureMode.VIDEO && !recording) {
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.7f))
                    .horizontalScroll(rememberScrollState())
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                state.videoQualities.forEach { quality ->
                    Pill(
                        quality.label,
                        {
                            engine.setVideoQuality(quality)
                            choosingQuality = false
                        },
                        selected = quality == state.videoQuality,
                        color = OptiqColors.Accent,
                        ink = OptiqColors.OnAccent,
                    )
                }
            }
        }
    }

    // The bar along the top: the tools in portrait, only what gets written in landscape.
    Column(
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(safe)
            .padding(start = if (landscape) LeftRail else 8.dp, end = if (landscape) RightRail else 8.dp, top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
            if (recording) {
                RecordingClock(state.recordingSince ?: 0L)
            } else if (landscape) {
                output()
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    flash()
                    timer()
                    output()
                    proButton()
                    more()
                }
            }
        }
        qualities()
        state.message?.let { message ->
            Text(
                message,
                Modifier.widthIn(max = 360.dp).glass(backdrop, 20.dp, OptiqColors.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
        }
    }

    if (landscape) {
        if (pro) {
            ProPanel(
                state, engine, assist, onAssist,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(safe)
                    .padding(start = LeftRail, end = RightRail, bottom = 8.dp)
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(OptiqColors.Surface.copy(alpha = 0.94f))
                    .padding(10.dp),
            )
        }
        if (!recording) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(safe)
                    .fillMaxHeight()
                    .width(LeftRail)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                flash()
                timer()
                proButton()
                more()
            }
        }
        Row(
            Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(safe)
                .fillMaxHeight()
                .width(RightRail)
                .padding(vertical = 10.dp),
        ) {
            // The lenses, between the two AI tools.
            Column(
                Modifier.fillMaxHeight().width(60.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                advisor()
                Column(lensStrip, horizontalAlignment = Alignment.CenterHorizontally) { lensButtons() }
                voice()
            }
            // The shutter stays at mid height, under the thumb, whether or not a recording hides the rest.
            Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.Center) {
                if (!recording) {
                    Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        CaptureMode.entries.forEach { ModeLabel(it, state.mode == it, turn) { engine.setMode(it) } }
                    }
                }
                shutterButton()
                Row(
                    Modifier.align(Alignment.BottomCenter),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    thumbnail()
                    flip()
                }
            }
        }
    } else {
        // Keeps the controls legible where a tall video preview reaches under them.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(230.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(safe)
                .padding(bottom = 6.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (pro) {
                ProPanel(
                    state, engine, assist, onAssist,
                    Modifier
                        .padding(horizontal = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(OptiqColors.Surface.copy(alpha = 0.94f))
                        .padding(10.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                advisor()
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(lensStrip.horizontalScroll(rememberScrollState())) { lensButtons() }
                }
                voice()
            }
            // Hidden while recording but still taking their room, so nothing below moves.
            Box(if (recording) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) {
                ModeTabs(state.mode, { if (!recording) engine.setMode(it) }, backdrop)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 30.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                thumbnail()
                shutterButton()
                flip()
            }
        }
    }

    if (menu && !recording) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { menu = false })
        Column(
            Modifier
                .align(if (landscape) Alignment.CenterStart else Alignment.TopEnd)
                .windowInsetsPadding(safe)
                .padding(start = if (landscape) LeftRail else 12.dp, end = 12.dp, top = if (landscape) 0.dp else 60.dp)
                .width(240.dp)
                .glass(backdrop, 24.dp, OptiqColors.Black.copy(alpha = 0.82f))
                .padding(vertical = 8.dp),
        ) {
            SwitchRow("Thirds grid", showGrid, onToggleGrid, backdrop)
            SwitchRow("Level", showLevel, onToggleLevel, backdrop)
            MenuEntry(if (newVersion == null) "Updates" else "Update to $newVersion") {
                menu = false
                onUpdates()
            }
            MenuEntry("Device report") {
                menu = false
                onReport()
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onToggle: () -> Unit, backdrop: Backdrop) {
    val current by rememberUpdatedState(on)
    val latestToggle by rememberUpdatedState(onToggle)
    val selected = remember { { current } }
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Color.White)
        LiquidToggle(
            selected = selected,
            onSelect = { if (it != current) latestToggle() },
            backdrop = backdrop,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun MenuEntry(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Icon(OptiqIcons.Chevron, contentDescription = null, Modifier.size(16.dp), tint = OptiqColors.Muted)
    }
}

/** Round, so that its label can turn with the phone without being clipped. */
@Composable
private fun LensButton(label: String, selected: Boolean, enabled: Boolean, turn: Modifier, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(if (selected) OptiqColors.Raised else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Zoom $label"
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, turn, style = MaterialTheme.typography.labelLarge, color = if (selected) OptiqColors.Accent else Color.White)
    }
}

/** A capture mode in the landscape rail, marked like the tabs elsewhere. */
@Composable
private fun ModeLabel(mode: CaptureMode, chosen: Boolean, turn: Modifier, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(CircleShape)
            .selectable(selected = chosen, role = Role.Tab, onClick = onClick)
            .size(width = 72.dp, height = 36.dp)
            .then(turn),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(mode.title, style = MaterialTheme.typography.labelLarge, color = if (chosen) OptiqColors.Accent else Color.White.copy(alpha = 0.62f))
        Box(Modifier.size(4.dp).clip(CircleShape).background(if (chosen) OptiqColors.Accent else Color.Transparent))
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
        modifier = Modifier.width(200.dp),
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed || state.capturing) 0.86f else 1f, label = "shutter")
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .border(3.dp, Color.White, CircleShape)
            .clickable(interactionSource = interaction, indication = null, enabled = state.ready && !state.capturing, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val disc = Modifier.scale(press)
        when {
            recording -> Box(disc.size(30.dp).clip(RoundedCornerShape(7.dp)).background(OptiqColors.Record))
            state.mode == CaptureMode.VIDEO -> Box(disc.size(62.dp).clip(CircleShape).background(OptiqColors.Record))
            else -> Box(disc.size(62.dp).clip(CircleShape).background(Color.White))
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
            .size(52.dp)
            .clip(CircleShape)
            .background(OptiqColors.Raised)
            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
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
private fun RecordingClock(since: Long) {
    val seconds by produceState(0L, since) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - since) / 1000
            delay(250)
        }
    }
    val text = String.format(Locale.US, "REC %02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    Text(
        text,
        Modifier.clip(CircleShape).background(OptiqColors.Record).padding(horizontal = 16.dp, vertical = 8.dp),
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
