package io.github.linuxkernel44.optiq.camera

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import io.github.linuxkernel44.optiq.camera.engine.CameraEngine
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    val engine = CameraEngine(application)

    private val shutter = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Presses of the hardware volume keys. */
    val shutterPresses = shutter.asSharedFlow()

    fun pressShutter() {
        shutter.tryEmit(Unit)
    }

    override fun onCleared() = engine.release()
}
