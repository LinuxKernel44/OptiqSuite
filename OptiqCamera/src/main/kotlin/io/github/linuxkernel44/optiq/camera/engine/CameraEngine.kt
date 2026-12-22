package io.github.linuxkernel44.optiq.camera.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.ImageReader
import android.media.MediaActionSound
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import io.github.linuxkernel44.optiq.common.SuiteMedia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor
import kotlin.math.abs

private const val TAG = "OptiqCamera"

/** Owns the Camera2 device. Every camera object is touched only on the engine's own thread. */
class CameraEngine(private val context: Context) {

    private val manager = context.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("optiq-camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val sound = MediaActionSound()
    private val prefs = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(CameraState(lastShot = restoreLastShot()))
    val state: StateFlow<CameraState> = _state.asStateFlow()

    private var texture: SurfaceTexture? = null
    private var resumed = false

    /** Bumped on every close so that late callbacks from an old camera are ignored. */
    private var generation = 0
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var request: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var reader: ImageReader? = null
    private var info: CameraCharacteristics? = null

    private var recorder: MediaRecorder? = null
    private var recordingFile: ParcelFileDescriptor? = null
    private var recordingUri: Uri? = null

    private var onPreviewResult: ((TotalCaptureResult) -> Unit)? = null

    private val previewCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
            onPreviewResult?.invoke(result)
        }
    }

    // region lifecycle

    fun attach(surfaceTexture: SurfaceTexture?) = post {
        if (texture === surfaceTexture) return@post
        texture = surfaceTexture
        restart()
    }

    fun resume() = post {
        resumed = true
        restart()
    }

    fun pause() = post {
        resumed = false
        close()
    }

    fun release() = post {
        close()
        sound.release()
        thread.quitSafely()
    }

    // endregion
    // region settings

    fun selectLens(lens: Lens) = post {
        val state = _state.value
        if (state.recordingSince != null || state.startingRecording) {
            // While recording the camera cannot be reopened, only zoomed.
            if (lens.cameraId == state.lens?.cameraId) {
                _state.update { it.copy(lens = lens) }
                applyZoom(lens.zoom)
            }
            return@post
        }
        val sameCamera = lens.cameraId == state.lens?.cameraId && device != null
        _state.update { it.copy(lens = lens, zoom = lens.zoom) }
        if (sameCamera) applyZoom(lens.zoom) else restart()
    }

    fun flip() {
        val state = _state.value
        val front = state.lens?.front == true
        val target = state.lenses.firstOrNull { it.front != front && (!front || it.ratio == 1f) } ?: return
        selectLens(target)
    }

    fun setMode(mode: CaptureMode) = post {
        if (_state.value.mode == mode || _state.value.recordingSince != null) return@post
        _state.update { it.copy(mode = mode, flash = FlashMode.OFF) }
        restart()
    }

    fun setVideoQuality(quality: VideoQuality) = post {
        if (_state.value.recordingSince == null) _state.update { it.copy(videoQuality = quality) }
    }

    fun cycleFlash() = post {
        val state = _state.value
        if (!state.flashAvailable) return@post
        val next = if (state.mode == CaptureMode.VIDEO) {
            if (state.flash == FlashMode.OFF) FlashMode.ON else FlashMode.OFF
        } else {
            FlashMode.entries[(state.flash.ordinal + 1) % FlashMode.entries.size]
        }
        _state.update { it.copy(flash = next) }
        request?.let {
            applyFlash(it)
            repeat()
        }
    }

    fun zoomBy(factor: Float) = post { applyZoom(_state.value.zoom * factor) }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // endregion
    // region open and close

    private fun restart() {
        close()
        if (!resumed || texture == null || !granted(Manifest.permission.CAMERA)) return
        try {
            open()
        } catch (e: Exception) {
            fail("The camera could not be opened", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        if (_state.value.lenses.isEmpty()) {
            val lenses = LensCatalog.load(manager)
            val main = lenses.firstOrNull { !it.front && it.ratio == 1f } ?: lenses.firstOrNull()
            _state.update { it.copy(lenses = lenses, lens = main, zoom = main?.zoom ?: 1f) }
        }
        val lens = _state.value.lens ?: return fail("No camera found on this device", null)
        val characteristics = manager.getCameraCharacteristics(lens.cameraId)
        info = characteristics
        val gen = generation
        manager.openCamera(
            lens.cameraId,
            executor,
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (gen != generation) return camera.close()
                    device = camera
                    try {
                        configurePreview()
                    } catch (e: Exception) {
                        fail("The preview could not start", e)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (gen == generation) close()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (gen == generation) {
                        close()
                        fail("Camera error $error", null)
                    }
                }
            },
        )
    }

    private fun close() {
        if (recorder != null) finishRecording()
        generation++
        onPreviewResult = null
        session?.close()
        session = null
        device?.close()
        device = null
        reader?.close()
        reader = null
        previewSurface?.release()
        previewSurface = null
        request = null
        _state.update { it.copy(ready = false, capturing = false, startingRecording = false) }
    }

    private fun streamMap(): StreamConfigurationMap =
        checkNotNull(info?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))

    private fun configurePreview() {
        val characteristics = checkNotNull(info)
        val map = streamMap()
        val video = _state.value.mode == CaptureMode.VIDEO
        val previewSize = choosePreviewSize(map, if (video) 16f / 9f else 4f / 3f)
        val standard = map.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val allJpeg = standard + map.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val jpegSize = allJpeg
            .filter { !video || abs(it.width.toFloat() / it.height - 16f / 9f) < 0.02f }
            .ifEmpty { allJpeg }
            .maxBy { it.width.toLong() * it.height }
        val qualities = videoQualities(map, characteristics)
        _state.update {
            it.copy(
                previewSize = previewSize,
                sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
                flashAvailable = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
                photoMegapixels = jpegSize.width * jpegSize.height / 1_000_000f,
                videoQualities = qualities,
                videoQuality = it.videoQuality?.takeIf { q -> q in qualities }
                    ?: qualities.firstOrNull { q -> q.height == 2160 && q.fps == 30 }
                    ?: qualities.firstOrNull(),
            )
        }

        val surfaceTexture = checkNotNull(texture)
        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val surface = previewSurface ?: Surface(surfaceTexture).also { previewSurface = it }
        val outputs = mutableListOf(surface)
        if (!video) {
            val imageReader = reader ?: ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2)
                .also { reader = it }
            imageReader.setOnImageAvailableListener(::save, handler)
            outputs += imageReader.surface
        }
        createSession(outputs) {
            val builder = checkNotNull(device).createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            request = builder
            applyCommon(builder)
            repeat()
            _state.update { it.copy(ready = true) }
        }
    }

    private fun createSession(outputs: List<Surface>, onReady: () -> Unit) {
        val camera = device ?: return
        val gen = generation
        session?.close()
        session = null
        camera.createCaptureSession(
            SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                outputs.map(::OutputConfiguration),
                executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (gen != generation) return
                        session = s
                        try {
                            onReady()
                        } catch (e: Exception) {
                            fail("The camera session failed", e)
                        }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        if (gen == generation) {
                            abandonRecording()
                            fail("This camera mode is not supported", null)
                        }
                    }
                },
            ),
        )
    }

    private fun choosePreviewSize(map: StreamConfigurationMap, aspect: Float): Size {
        val sizes = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
        return sizes
            .filter { it.width <= 1920 && it.height <= 1440 && abs(it.width.toFloat() / it.height - aspect) < 0.02f }
            .maxByOrNull { it.width * it.height }
            ?: sizes.first()
    }

    private fun videoQualities(map: StreamConfigurationMap, characteristics: CameraCharacteristics): List<VideoQuality> {
        val sizes = map.getOutputSizes(MediaRecorder::class.java).orEmpty().toSet()
        val ranges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        return listOf(Size(3840, 2160), Size(1920, 1080), Size(1280, 720))
            .filter { it in sizes }
            .flatMap { size ->
                val shortestFrame = map.getOutputMinFrameDuration(MediaRecorder::class.java, size)
                listOf(60, 30)
                    .filter { fps ->
                        fps == 30 || (ranges.any { it.lower == fps && it.upper == fps } && shortestFrame <= 1_000_000_000L / fps + 100_000)
                    }
                    .map { fps -> VideoQuality(size.width, size.height, fps) }
            }
    }

    // endregion
    // region requests

    private fun applyCommon(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_AF_MODE, continuousFocusMode())
        builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, _state.value.zoom)
        applyFlash(builder)
    }

    private fun applyFlash(builder: CaptureRequest.Builder) {
        val state = _state.value
        val video = state.mode == CaptureMode.VIDEO
        builder.set(
            CaptureRequest.CONTROL_AE_MODE,
            when {
                video || state.flash == FlashMode.OFF -> CameraMetadata.CONTROL_AE_MODE_ON
                state.flash == FlashMode.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
            },
        )
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (video && state.flash == FlashMode.ON) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF,
        )
    }

    private fun continuousFocusMode(): Int {
        val wanted = if (_state.value.mode == CaptureMode.VIDEO) {
            CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
        } else {
            CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        }
        val available = info?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        return if (available != null && wanted in available) wanted else CameraMetadata.CONTROL_AF_MODE_OFF
    }

    private fun repeat() {
        val builder = request ?: return
        runCatching { session?.setRepeatingRequest(builder.build(), previewCallback, handler) }
            .onFailure { Log.w(TAG, "Repeating request failed", it) }
    }

    private fun applyZoom(target: Float) {
        val range = info?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) ?: return
        val zoom = target.coerceIn(range.lower, range.upper)
        _state.update { it.copy(zoom = zoom) }
        request?.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        repeat()
    }

    /** Focuses and meters at a point of the upright preview, given as fractions of its size. */
    fun focusAt(u: Float, v: Float, displayDegrees: Int) = post {
        val builder = request ?: return@post
        val characteristics = info ?: return@post
        val state = _state.value
        val active = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
        val front = state.lens?.front == true
        val rotation = if (front) {
            (state.sensorOrientation + displayDegrees) % 360
        } else {
            (state.sensorOrientation - displayDegrees + 360) % 360
        }
        val (x, y) = Geometry.viewToSensor(u, v, rotation, mirrored = front)
        val region = meteringRegion(active, state.previewSize, x, y)
        val canFocus = (characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0
        val canMeter = (characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0
        if (canMeter) builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
        if (canFocus) {
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
            runCatching { session?.capture(builder.build(), null, handler) }
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            runCatching { session?.capture(builder.build(), null, handler) }
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
        }
        repeat()
        handler.removeCallbacks(resumeContinuousFocus)
        handler.postDelayed(resumeContinuousFocus, 5_000)
    }

    private val resumeContinuousFocus = Runnable {
        val builder = request ?: return@Runnable
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, null)
        builder.set(CaptureRequest.CONTROL_AE_REGIONS, null)
        builder.set(CaptureRequest.CONTROL_AF_MODE, continuousFocusMode())
        repeat()
    }

    /** The preview shows a centered crop of the sensor, so the tap is mapped into that crop. */
    private fun meteringRegion(active: Rect, preview: Size, x: Float, y: Float): MeteringRectangle {
        val aspect = preview.width.toFloat() / preview.height
        var width = active.width().toFloat()
        var height = active.height().toFloat()
        if (width / height > aspect) width = height * aspect else height = width / aspect
        val left = (active.width() - width) / 2f
        val top = (active.height() - height) / 2f
        val side = (width * 0.1f).toInt()
        val rx = (left + x * width - side / 2f).toInt().coerceIn(0, active.width() - side)
        val ry = (top + y * height - side / 2f).toInt().coerceIn(0, active.height() - side)
        return MeteringRectangle(rx, ry, side, side, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    // endregion
    // region stills

    private var pendingOrientation = 0

    fun takePhoto(deviceOrientation: Int) = post {
        val state = _state.value
        if (!state.ready || state.capturing || reader == null) return@post
        _state.update { it.copy(capturing = true) }
        pendingOrientation = Geometry.outputRotation(state.sensorOrientation, deviceOrientation, state.lens?.front == true)
        if (state.flash != FlashMode.OFF && state.flashAvailable) meterThenCapture() else capture()
    }

    /** Runs the auto-exposure precapture sequence so the flash is metered before the shot. */
    private fun meterThenCapture() {
        val builder = request ?: return capture()
        var started = false
        var frames = 0
        val gen = generation
        val timeout = Runnable {
            if (gen == generation && onPreviewResult != null) {
                onPreviewResult = null
                capture()
            }
        }
        onPreviewResult = { result ->
            val ae = result.get(CaptureResult.CONTROL_AE_STATE)
            frames++
            if (ae == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE) started = true
            val done = ae != CameraMetadata.CONTROL_AE_STATE_PRECAPTURE && (started || frames > 12)
            if (done) {
                onPreviewResult = null
                handler.removeCallbacks(timeout)
                capture()
            }
        }
        builder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START)
        runCatching { session?.capture(builder.build(), previewCallback, handler) }
        builder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE)
        handler.postDelayed(timeout, 2_500)
    }

    private fun capture() {
        val camera = device
        val current = session
        val imageReader = reader
        val preview = request
        if (camera == null || current == null || imageReader == null || preview == null) {
            _state.update { it.copy(capturing = false) }
            return
        }
        try {
            val still = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            still.addTarget(imageReader.surface)
            applyCommon(still)
            still.set(CaptureRequest.CONTROL_AF_MODE, preview.get(CaptureRequest.CONTROL_AF_MODE))
            preview.get(CaptureRequest.CONTROL_AF_REGIONS)?.let { still.set(CaptureRequest.CONTROL_AF_REGIONS, it) }
            preview.get(CaptureRequest.CONTROL_AE_REGIONS)?.let { still.set(CaptureRequest.CONTROL_AE_REGIONS, it) }
            still.set(CaptureRequest.JPEG_ORIENTATION, pendingOrientation)
            still.set(CaptureRequest.JPEG_QUALITY, 97.toByte())
            current.capture(
                still.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureStarted(s: CameraCaptureSession, r: CaptureRequest, timestamp: Long, frame: Long) {
                        sound.play(MediaActionSound.SHUTTER_CLICK)
                        _state.update { it.copy(shutterCount = it.shutterCount + 1) }
                    }

                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                        _state.update { it.copy(capturing = false, message = "The photo was not captured") }
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            _state.update { it.copy(capturing = false) }
            fail("The photo was not captured", e)
        }
    }

    private fun save(source: ImageReader) {
        val image = source.acquireNextImage() ?: return
        var uri: Uri? = null
        try {
            val buffer = image.planes[0].buffer
            val bytes = ByteArray(buffer.remaining()).also(buffer::get)
            uri = SuiteMedia.createCapture(context, SuiteMedia.fileName("OQ", "jpg"), "image/jpeg")
            checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
            SuiteMedia.publish(context, uri)
            remember(Shot(uri, "image/jpeg"))
        } catch (e: Exception) {
            uri?.let { SuiteMedia.discard(context, it) }
            fail("The photo could not be saved. Check free storage.", e)
        } finally {
            image.close()
            _state.update { it.copy(capturing = false) }
        }
    }

    // endregion
    // region video

    fun startRecording(deviceOrientation: Int) = post {
        val state = _state.value
        val quality = state.videoQuality ?: return@post
        val preview = previewSurface ?: return@post
        if (!state.ready || state.startingRecording || recorder != null) return@post
        _state.update { it.copy(startingRecording = true) }
        try {
            val uri = SuiteMedia.createCapture(context, SuiteMedia.fileName("OQ", "mp4"), "video/mp4")
            recordingUri = uri
            val file = checkNotNull(context.contentResolver.openFileDescriptor(uri, "rw"))
            recordingFile = file
            val withAudio = granted(Manifest.permission.RECORD_AUDIO)
            val media = MediaRecorder(context)
            recorder = media
            media.apply {
                if (withAudio) setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(file.fileDescriptor)
                setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
                setVideoSize(quality.width, quality.height)
                setVideoFrameRate(quality.fps)
                setVideoEncodingBitRate(bitRate(quality))
                if (withAudio) {
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(48_000)
                    setAudioChannels(2)
                    setAudioEncodingBitRate(256_000)
                }
                setOrientationHint(
                    Geometry.outputRotation(state.sensorOrientation, deviceOrientation, state.lens?.front == true),
                )
                prepare()
            }
            val recordSurface = media.surface
            createSession(listOf(preview, recordSurface)) {
                val builder = checkNotNull(device).createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                builder.addTarget(preview)
                builder.addTarget(recordSurface)
                applyCommon(builder)
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(quality.fps, quality.fps))
                val stabilization = info?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                if (stabilization?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true) {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }
                request = builder
                repeat()
                sound.play(MediaActionSound.START_VIDEO_RECORDING)
                media.start()
                _state.update { it.copy(startingRecording = false, recordingSince = SystemClock.elapsedRealtime()) }
            }
        } catch (e: Exception) {
            abandonRecording()
            fail("Recording could not start at ${quality.label}", e)
            restart()
        }
    }

    fun stopRecording() = post {
        if (_state.value.recordingSince == null) return@post
        finishRecording()
        restart()
    }

    private fun bitRate(quality: VideoQuality): Int {
        val base = when (quality.height) {
            2160 -> 60_000_000
            1080 -> 20_000_000
            else -> 10_000_000
        }
        return if (quality.fps > 30) base * 3 / 2 else base
    }

    private fun finishRecording() {
        val media = recorder ?: return
        val uri = recordingUri
        val recorded = _state.value.recordingSince != null
        val saved = recorded && runCatching { media.stop() }.isSuccess
        media.release()
        recorder = null
        recordingFile?.close()
        recordingFile = null
        recordingUri = null
        if (uri != null) {
            if (saved) {
                SuiteMedia.publish(context, uri)
                remember(Shot(uri, "video/mp4"))
                sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
            } else {
                SuiteMedia.discard(context, uri)
                if (recorded) _state.update { it.copy(message = "The clip was too short to save") }
            }
        }
        _state.update { it.copy(recordingSince = null, startingRecording = false) }
    }

    private fun abandonRecording() {
        recorder?.release()
        recorder = null
        recordingFile?.close()
        recordingFile = null
        recordingUri?.let { SuiteMedia.discard(context, it) }
        recordingUri = null
        _state.update { it.copy(recordingSince = null, startingRecording = false) }
    }

    // endregion

    private fun remember(shot: Shot) {
        prefs.edit().putString("lastUri", shot.uri.toString()).putString("lastType", shot.mimeType).apply()
        _state.update { it.copy(lastShot = shot) }
    }

    private fun restoreLastShot(): Shot? {
        val uri = prefs.getString("lastUri", null) ?: return null
        return Shot(Uri.parse(uri), prefs.getString("lastType", null) ?: "image/jpeg")
    }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun fail(message: String, cause: Throwable?) {
        Log.e(TAG, message, cause)
        _state.update { it.copy(message = message) }
    }

    private fun post(block: () -> Unit) {
        if (thread.isAlive) handler.post(block)
    }
}
