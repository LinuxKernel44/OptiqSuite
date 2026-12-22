package io.github.linuxkernel44.optiq.camera.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import io.github.linuxkernel44.optiq.camera.engine.Geometry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

private fun degrees(rotation: Int) = when (rotation) {
    Surface.ROTATION_90 -> 90
    Surface.ROTATION_180 -> 180
    Surface.ROTATION_270 -> 270
    else -> 0
}

/** Rotation of the screen content. Also catches the landscape to reverse-landscape flip. */
@Composable
fun rememberDisplayDegrees(): State<Int> {
    val view = LocalView.current
    val context = LocalContext.current
    val state = remember { mutableIntStateOf(degrees(context.display.rotation)) }
    DisposableEffect(view) {
        val manager = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                state.intValue = degrees(context.display.rotation)
            }
        }
        manager.registerDisplayListener(listener, null)
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return state
}

/**
 * How the phone is physically held, in quarter turns, even when screen rotation is locked.
 * A phone lying flat gives no reading, so it starts from (and after a screen rotation returns to)
 * the orientation that matches the screen.
 */
@Composable
fun rememberDeviceOrientation(displayDegrees: Int): State<Int> {
    val context = LocalContext.current
    val state = remember(displayDegrees) { mutableIntStateOf((360 - displayDegrees) % 360) }
    DisposableEffect(context, displayDegrees) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation != ORIENTATION_UNKNOWN) {
                    state.intValue = Geometry.snapOrientation(orientation, state.intValue)
                }
            }
        }
        listener.enable()
        onDispose { listener.disable() }
    }
    return state
}

/** Angle of the horizon line on screen, or null when the phone lies flat. */
@Composable
fun rememberHorizon(displayDegrees: Int): State<Float?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<Float?>(null) }
    DisposableEffect(displayDegrees) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            var smoothed: Float? = null
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y) = event.values
                if (x * x + y * y < 12f) {
                    smoothed = null
                    state.value = null
                    return
                }
                val up = Math.toDegrees(atan2(x, y).toDouble()).toFloat()
                var target = up - displayDegrees
                target -= 360f * (target / 360f).roundToInt()
                val previous = smoothed
                val next = if (previous == null || abs(target - previous) > 90f) target else previous + (target - previous) * 0.25f
                smoothed = next
                state.value = next
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    return state
}
