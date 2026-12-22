package io.github.linuxkernel44.optiq.camera.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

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

/** Calls [onGravity] with the upward direction in device coordinates until the returned function runs. */
private fun Context.watchGravity(onGravity: (x: Float, y: Float, z: Float) -> Unit): () -> Unit {
    val manager = getSystemService(SensorManager::class.java)
    val sensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            onGravity(x, y, z)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    return { manager.unregisterListener(listener) }
}

/**
 * How the phone is physically held, in quarter turns, even when screen rotation is locked.
 * Aimed down or up it keeps the last upright reading, and a screen rotation resets it to match
 * the screen.
 */
@Composable
fun rememberDeviceOrientation(displayDegrees: Int): State<Int> {
    val context = LocalContext.current
    val state = remember(displayDegrees) { mutableIntStateOf((360 - displayDegrees) % 360) }
    DisposableEffect(context, displayDegrees) {
        val stop = context.watchGravity { x, y, z ->
            // Always the strict limit: on the way down to a top-down shot, readings below it
            // already swing with the slightest lean.
            if (Geometry.isUpright(x, y, z, wasUpright = false)) {
                state.intValue = Geometry.snapOrientation(Geometry.gravityOrientation(x, y), state.intValue)
            }
        }
        onDispose { stop() }
    }
    return state
}

sealed interface Level {
    /** The phone faces forward: [angle] of the horizon line on screen. */
    data class Horizon(val angle: Float) : Level

    /** The phone is aimed down or up: how far it is from flat, as the sine of the lean on each screen axis. */
    data class TopDown(val x: Float, val y: Float) : Level
}

@Composable
fun rememberLevel(displayDegrees: Int): State<Level?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<Level?>(null) }
    DisposableEffect(displayDegrees) {
        var upright = false
        val stop = context.watchGravity { x, y, z ->
            upright = Geometry.isUpright(x, y, z, upright)
            val previous = state.value
            // Direction of "up" on the screen, clockwise from the top.
            val up = Math.toDegrees(atan2(x, y).toDouble()).toFloat() - displayDegrees
            state.value = if (upright) {
                var target = up
                target -= 360f * (target / 360f).roundToInt()
                val from = (previous as? Level.Horizon)?.angle
                Level.Horizon(if (from == null || abs(target - from) > 90f) target else from + (target - from) * 0.25f)
            } else {
                val lean = hypot(x, y) / hypot(hypot(x, y), z).coerceAtLeast(0.1f)
                val radians = Math.toRadians(up.toDouble())
                val targetX = lean * sin(radians).toFloat()
                val targetY = -lean * cos(radians).toFloat()
                val from = previous as? Level.TopDown
                if (from == null) {
                    Level.TopDown(targetX, targetY)
                } else {
                    Level.TopDown(from.x + (targetX - from.x) * 0.25f, from.y + (targetY - from.y) * 0.25f)
                }
            }
        }
        onDispose { stop() }
    }
    return state
}
