package io.github.linuxkernel44.optiq.camera.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.camera.CameraViewModel
import io.github.linuxkernel44.optiq.camera.engine.CaptureMode
import io.github.linuxkernel44.optiq.camera.engine.DeviceReport
import io.github.linuxkernel44.optiq.common.SuiteLink
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.update.UpdateActivity
import io.github.linuxkernel44.optiq.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size

@Composable
fun CameraApp(model: CameraViewModel) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        asked = true
        model.engine.resume()
    }
    val permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    LaunchedEffect(Unit) { if (!granted) request.launch(permissions) }

    if (granted) {
        CameraScreen(model)
    } else {
        PermissionScreen(
            onAllow = { request.launch(permissions) },
            onSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                )
            },
            showSettings = asked,
        )
    }
}

@Composable
private fun PermissionScreen(onAllow: () -> Unit, onSettings: () -> Unit, showSettings: Boolean) {
    Box(
        Modifier.fillMaxSize().background(OptiqColors.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(32.dp).widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("OptiqCamera", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(
                "The camera permission is needed for the viewfinder. The microphone is used only to record sound with video.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Pill("Allow camera", onAllow, selected = true)
            if (showSettings) Pill("Open app settings", onSettings)
        }
    }
}

@Composable
private fun CameraScreen(model: CameraViewModel) {
    val context = LocalContext.current
    val engine = model.engine
    val state by engine.state.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val displayDegrees by rememberDisplayDegrees()
    val deviceOrientation by rememberDeviceOrientation(displayDegrees)
    val scope = rememberCoroutineScope()

    // These stay as they were left, from one launch to the next.
    val preferences = remember { context.getSharedPreferences("screen", Context.MODE_PRIVATE) }
    var showGrid by remember { mutableStateOf(preferences.getBoolean("grid", true)) }
    var showLevel by remember { mutableStateOf(preferences.getBoolean("level", true)) }
    var timerSeconds by remember { mutableIntStateOf(preferences.getInt("timer", 0)) }
    LaunchedEffect(showGrid, showLevel, timerSeconds) {
        preferences.edit().putBoolean("grid", showGrid).putBoolean("level", showLevel).putInt("timer", timerSeconds).apply()
    }
    var pro by rememberSaveable { mutableStateOf(false) }
    var peaking by rememberSaveable { mutableStateOf(false) }
    var zebras by rememberSaveable { mutableStateOf(false) }
    var histogram by rememberSaveable { mutableStateOf(false) }
    val assist = AssistOptions(peaking, zebras, histogram)
    var countdown by remember { mutableIntStateOf(0) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }
    var showReport by remember { mutableStateOf(false) }
    var viewfinder by remember { mutableStateOf<PreviewView?>(null) }
    val aiState by model.ai.state.collectAsStateWithLifecycle()
    val updater = remember { Updater.of(context) }
    val updateState by updater.state.collectAsStateWithLifecycle()
    val newVersion = updateState.available
    // Said once for each version; the menu keeps a mark after that.
    LaunchedEffect(newVersion) {
        if (newVersion != null && updater.announce(newVersion, "camera")) {
            Toast.makeText(context, "Version $newVersion is available under More options", Toast.LENGTH_LONG).show()
        }
    }
    // Settings asked for out loud are applied as soon as they are understood.
    LaunchedEffect(aiState.spoken) {
        aiState.spoken?.let { spoken ->
            engine.apply(spoken.setup)
            spoken.timerSeconds?.let { timerSeconds = it }
            spoken.grid?.let { showGrid = it }
            model.ai.consumeSpoken()
        }
    }

    // Icons turn to stay upright when the screen itself does not rotate.
    val target = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(deviceOrientation, displayDegrees) {
        var wanted = -((deviceOrientation + displayDegrees) % 360).toFloat()
        // Take the short way round from where the icons are now.
        while (wanted - target.floatValue > 180f) wanted -= 360f
        while (wanted - target.floatValue < -180f) wanted += 360f
        target.floatValue = wanted
    }
    val iconRotation by animateFloatAsState(target.floatValue, label = "iconRotation")

    val orientation by rememberUpdatedState(deviceOrientation)
    val shutter = {
        val current = engine.state.value
        when {
            countdownJob?.isActive == true -> {
                countdownJob?.cancel()
                countdown = 0
            }
            current.recordingSince != null -> engine.stopRecording()
            else -> countdownJob = scope.launch {
                for (second in timerSeconds downTo 1) {
                    countdown = second
                    delay(1000)
                }
                countdown = 0
                if (current.mode == CaptureMode.PHOTO) engine.takePhoto(orientation) else engine.startRecording(orientation)
            }
        }
        Unit
    }
    val latestShutter by rememberUpdatedState(shutter)
    LaunchedEffect(model) { model.shutterPresses.collect { latestShutter() } }

    var blink by remember { mutableStateOf(false) }
    LaunchedEffect(state.shutterCount) {
        if (state.shutterCount > 0) {
            blink = true
            delay(80)
            blink = false
        }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(3500)
            engine.consumeMessage()
        }
    }

    val openEditor = {
        val shot = engine.state.value.lastShot
        if (shot == null) {
            Toast.makeText(context, "Take a shot first", Toast.LENGTH_SHORT).show()
        } else if (!SuiteLink.openInEditor(context, shot.uri, shot.mimeType)) {
            Toast.makeText(context, "Install OptiqEditor to edit this shot", Toast.LENGTH_LONG).show()
        }
    }

    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(OptiqColors.Black)) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(OptiqColors.Black),
        ) {
            Viewfinder(engine, state, landscape, displayDegrees, showGrid, showLevel, assist) { viewfinder = it }
        }
        if (blink) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))

        CameraControls(
            state = state,
            engine = engine,
            backdrop = backdrop,
            landscape = landscape,
            iconRotation = iconRotation,
            showGrid = showGrid,
            showLevel = showLevel,
            timerSeconds = timerSeconds,
            pro = pro,
            assist = assist,
            onAssist = {
                peaking = it.peaking
                zebras = it.zebras
                histogram = it.histogram
            },
            onTogglePro = { pro = !pro },
            onToggleGrid = { showGrid = !showGrid },
            onToggleLevel = { showLevel = !showLevel },
            onCycleTimer = { timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 } },
            onReport = { showReport = true },
            newVersion = newVersion?.toString(),
            onUpdates = { UpdateActivity.open(context) },
            onShutter = shutter,
            onOpenEditor = openEditor,
            onOpenLibrary = {
                if (!SuiteLink.openLibrary(context)) {
                    Toast.makeText(context, "Install the latest OptiqEditor to see your library", Toast.LENGTH_LONG).show()
                }
            },
            advisor = {
                if (state.recordingSince == null) {
                    AdvisorButton(aiState, state.ready, model.ai, iconRotation) {
                        viewfinder?.let { uprightFrame(it, (orientation + displayDegrees) % 360) }
                    }
                } else {
                    Spacer(Modifier.size(44.dp))
                }
            },
            voice = {
                if (state.recordingSince == null) VoiceButton(aiState, model.ai, iconRotation) else Spacer(Modifier.size(44.dp))
            },
        )

        AiCard(aiState, state, model.ai, engine, backdrop, landscape)

        if (countdown > 0) {
            Text(
                "$countdown",
                Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 96.sp, lineHeight = 104.sp),
                color = Color.White,
            )
        }
        if (showReport) {
            ReportDialog(
                backdrop = backdrop,
                onDismiss = { showReport = false },
                onShare = {
                    showReport = false
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { DeviceReport.save(context) } }
                        result.onSuccess { uri ->
                            val send = Intent(Intent.ACTION_SEND)
                                .setType("application/json")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, "Share device report"))
                        }.onFailure {
                            Toast.makeText(context, "The report could not be saved", Toast.LENGTH_LONG).show()
                        }
                    }
                },
            )
        }
    }
}
