package io.github.linuxkernel44.optiq.camera.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.media.MediaActionSound
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.media.ExifInterface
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

    private val _state = MutableStateFlow(restoreState())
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
    private var rawReader: ImageReader? = null
    private var info: CameraCharacteristics? = null

    /** Heeds the phone's temperature, only while recording. */
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    private var normalLenses = emptyList<Lens>()
    private var rawLenses = emptyList<Lens>()
    private var highSpeedLenses = emptyList<Lens>()

    /** The last automatic choices, the starting point when a setting is made manual. */
    private var metered = Metered()
    private var meteredColors: ColorSpaceTransform? = null
    private val qualityByFacing = listOfNotNull(
        decodeVideoQuality(prefs.getString(QUALITY_BACK, null))?.let { false to it },
        decodeVideoQuality(prefs.getString(QUALITY_FRONT, null))?.let { true to it },
    ).toMap(mutableMapOf())
    private var frames = 0

    private var pendingRawImage: Image? = null
    private var pendingRawResult: TotalCaptureResult? = null
    private var pendingName = 0L
    /** Files of the current shot still to be written. */
    private var outstanding = 0

    private var recorder: MediaRecorder? = null
    private var recordingFile: ParcelFileDescriptor? = null
    private var recordingUri: Uri? = null

    private var onPreviewResult: ((TotalCaptureResult) -> Unit)? = null

    private var framesSeen = 0L

    /** Attempts left when the camera is still held, usually by our own session closing. */
    private var openRetries = OPEN_RETRIES

    private val previewCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
            framesSeen++
            openRetries = OPEN_RETRIES
            observe(result)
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

    private fun observe(result: TotalCaptureResult) {
        val manual = _state.value.manual
        // Only automatic values are remembered, so that returning to manual starts from the scene.
        if (!manual.manualExposure) {
            metered = metered.copy(
                iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: metered.iso,
                shutterNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: metered.shutterNs,
            )
        }
        if (manual.focus == null) {
            metered = metered.copy(focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: metered.focus)
        }
        if (manual.kelvin == null) {
            meteredColors = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM) ?: meteredColors
        }
        // A few times a second is enough for the readout.
        if (frames++ % 8 == 0 && _state.value.metered != metered) _state.update { it.copy(metered = metered) }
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
        var quality = state.videoQuality
        // Each side of the phone keeps its own video mode, as they do not offer the same ones.
        val previous = state.lens
        if (previous != null && previous.front != lens.front) {
            quality?.let { qualityByFacing[previous.front] = it }
            quality = qualityByFacing[lens.front] ?: quality
        }
        _state.update { it.copy(lens = lens, zoom = lens.zoom, videoQuality = quality) }
        useLensList()
        keepSetup()
        val chosen = _state.value.lens ?: return@post
        if (chosen.cameraId == state.lens?.cameraId && device != null) applyZoom(chosen.zoom) else restart()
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
        useLensList()
        keepSetup()
        restart()
    }

    fun setRaw(raw: Boolean) = post {
        if (_state.value.raw == raw || _state.value.recordingSince != null) return@post
        _state.update { it.copy(raw = raw) }
        useLensList()
        keepSetup()
        restart()
    }

    /** RAW, high speed and normal shooting offer different lenses; keeps the closest one selected. */
    private fun useLensList() {
        val state = _state.value
        val list = when {
            state.raw && state.mode == CaptureMode.PHOTO -> rawLenses
            state.highSpeed && state.lens?.front != true -> highSpeedLenses
            else -> normalLenses
        }
        if (list.isEmpty() || list == state.lenses) return
        val front = state.lens?.front == true
        val ratio = state.lens?.ratio ?: 1f
        val closest = list.filter { it.front == front }.ifEmpty { list }.minBy { abs(it.ratio - ratio) }
        _state.update { it.copy(lenses = list, lens = closest, zoom = closest.zoom) }
    }

    fun setVideoQuality(quality: VideoQuality) = post {
        val state = _state.value
        if (state.recordingSince != null || quality == state.videoQuality) return@post
        _state.update { it.copy(videoQuality = quality) }
        useLensList()
        keepSetup()
        if (_state.value.lens?.cameraId != state.lens?.cameraId) return@post restart()
        // High speed leaves exposure, focus and white balance to the camera.
        request?.let {
            applyCommon(it)
            repeat()
        }
    }

    fun setManual(change: (Manual, Metered) -> Manual) = post {
        val next = change(_state.value.manual, metered)
        _state.update { it.copy(manual = next) }
        request?.let {
            applyCommon(it)
            repeat()
        }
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
            applyCommon(it)
            repeat()
        }
    }

    fun zoomBy(factor: Float) = post { applyZoom(_state.value.zoom * factor) }

    /** A video mode asked for, chosen once the camera that will record has said what it offers. */
    private var pendingVideo: VideoChoice? = null

    /** Set when flash was asked for, until the camera that opens says whether it has one. */
    private var flashAsked = false

    /** Changes several settings and reopens the camera once. Not while recording. */
    fun apply(setup: Setup) = post {
        if (setup.isEmpty) return@post
        val before = _state.value
        if (before.recordingSince != null || before.startingRecording) return@post
        val mode = setup.mode ?: before.mode
        val flash = setup.flash ?: if (mode != before.mode) FlashMode.OFF else before.flash
        _state.update {
            // Video has no automatic flash, only a light that is on or off.
            it.copy(mode = mode, raw = setup.raw ?: it.raw, flash = if (mode == CaptureMode.VIDEO && flash == FlashMode.AUTO) FlashMode.OFF else flash)
        }
        useLensList()
        val wasFront = before.lens?.front == true
        val front = setup.front ?: wasFront
        val state = _state.value
        val zoom = setup.zoom ?: ZoomChoice.ONE.takeIf { front != wasFront }
        if (zoom != null) {
            Setup.pickLens(state.lenses, front, zoom)?.let { lens ->
                val missing = if (zoom == ZoomChoice.TWO && !lens.isTwo) {
                    if (state.raw && mode == CaptureMode.PHOTO) "No 2× lens while saving RAW" else "No 2× lens here"
                } else {
                    null
                }
                _state.update { it.copy(lens = lens, zoom = lens.zoom, message = missing ?: it.message) }
            }
        }
        setup.stops?.let { stops ->
            val step = state.limits.evStep
            if (step > 0f) {
                val ev = Math.round(stops / step).coerceIn(state.limits.ev.first, state.limits.ev.last)
                // Compensation only works while exposure is automatic.
                _state.update { it.copy(manual = it.manual.copy(iso = null, shutterNs = null, ev = ev)) }
            }
        }
        setup.shutterNs?.let { wanted ->
            val limits = state.limits
            // Only worth it when the camera is exposing longer.
            if (limits.exposure && metered.iso > 0 && metered.shutterNs > wanted) {
                // The metered values already hold the compensation in force: trade it for the one asked for.
                val inForce = if (before.manual.manualExposure) 0f else before.manual.ev * before.limits.evStep
                val exposure = Setup.fasterExposure(metered, wanted, setup.stops?.let { it - inForce } ?: 0f, limits)
                if (exposure == null) {
                    _state.update { it.copy(message = "Not bright enough for a faster shutter") }
                } else {
                    val (iso, shutter) = exposure
                    val short = if (shutter > wanted) {
                        "Not bright enough for ${Exposure.shutterLabel(wanted)} s, using ${Exposure.shutterLabel(shutter).removeSuffix("s")} s"
                    } else {
                        null
                    }
                    _state.update {
                        it.copy(manual = it.manual.copy(iso = iso, shutterNs = shutter, ev = 0), message = short ?: it.message)
                    }
                }
            }
        }
        flashAsked = setup.flash != null && setup.flash != FlashMode.OFF
        pendingVideo = setup.video.takeIf { mode == CaptureMode.VIDEO }
        keepSetup()
        restart()
    }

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
        if (normalLenses.isEmpty()) {
            normalLenses = LensCatalog.load(manager)
            rawLenses = LensCatalog.loadRaw(manager, normalLenses)
            highSpeedLenses = LensCatalog.loadHighSpeed(manager, normalLenses)
            val main = normalLenses.firstOrNull { !it.front && it.ratio == 1f } ?: normalLenses.firstOrNull()
            _state.update { it.copy(lenses = normalLenses, lens = main, zoom = main?.zoom ?: 1f) }
            // A restored RAW or high speed setting has its own set of lenses.
            useLensList()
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
                    if (gen != generation) return
                    close()
                    // The camera may still be closing, or its system service restarting after a crash.
                    val busy = error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE ||
                        error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
                    if (!busy) fail("Camera error $error", null)
                    if (openRetries-- > 0) {
                        val closed = generation
                        handler.postDelayed({ if (closed == generation) restart() }, OPEN_RETRY_MS)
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
        dropRawFrame()
        rawReader?.close()
        rawReader = null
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
        val standard = map.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val allJpeg = standard + map.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val jpegSize = allJpeg
            .filter { !video || abs(it.width.toFloat() / it.height - 16f / 9f) < 0.02f }
            .ifEmpty { allJpeg }
            .maxBy { it.width.toLong() * it.height }
        val qualities = videoQualities(map, characteristics)
        val quality = _state.value.videoQuality?.takeIf { it in qualities }
            ?: qualities.firstOrNull { it.height == 2160 && it.fps == 30 }
            ?: qualities.firstOrNull { !it.highSpeed }
        val highSpeed = video && quality?.highSpeed == true
        // High speed modes preview in a normal session too: some cameras deliver no frame to a high
        // speed session that only previews. See startRecording.
        val previewSize = choosePreviewSize(map, if (video) 16f / 9f else 4f / 3f)
        val rawSize = map.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width.toLong() * it.height }
        val rawAvailable = rawSize != null && hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val limits = manualLimits(characteristics)
        val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val noFlash = flashAsked && !hasFlash
        flashAsked = false
        _state.update {
            it.copy(
                previewSize = previewSize,
                sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
                flashAvailable = hasFlash,
                photoMegapixels = jpegSize.width * jpegSize.height / 1_000_000f,
                videoQualities = qualities,
                videoQuality = quality,
                rawAvailable = rawAvailable && rawLenses.isNotEmpty(),
                limits = limits,
                manual = fit(it.manual, limits),
                // The flash cannot meter in a high speed session.
                flash = if (noFlash || (highSpeed && it.flash == FlashMode.AUTO)) FlashMode.OFF else it.flash,
                message = if (noFlash) "This camera has no flash" else it.message,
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
            if (_state.value.raw && rawAvailable) {
                val raw = rawReader ?: ImageReader.newInstance(rawSize!!.width, rawSize.height, ImageFormat.RAW_SENSOR, 2)
                    .also { rawReader = it }
                raw.setOnImageAvailableListener({
                    pendingRawImage = it.acquireNextImage()
                    saveRaw()
                }, handler)
                outputs += raw.surface
            }
        }
        createSession(outputs, highSpeed = false) {
            val builder = checkNotNull(device).createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            request = builder
            applyCommon(builder)
            repeat()
            _state.update { it.copy(ready = true) }
            pendingVideo?.let { choice ->
                pendingVideo = null
                Setup.pickQuality(_state.value.videoQualities, choice)?.let(::setVideoQuality)
                    ?: _state.update { it.copy(message = "This camera has no such video mode") }
            }
        }
    }

    /**
     * [parameters] tells the camera what the session is for before it is set up. A high speed session
     * needs its frame rate there, or the sensor may be left in a slow mode.
     */
    private fun createSession(outputs: List<Surface>, highSpeed: Boolean, onReady: () -> Unit) {
        val camera = device ?: return
        val gen = generation
        session?.close()
        session = null
        val configuration =
            SessionConfiguration(
                if (highSpeed) SessionConfiguration.SESSION_HIGH_SPEED else SessionConfiguration.SESSION_REGULAR,
                outputs.map(::OutputConfiguration),
                executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (gen != generation) return
                        session = s
                        try {
                            onReady()
                        } catch (e: Exception) {
                            abandonRecording()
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
            )
        camera.createCaptureSession(configuration)
    }

    private fun hasCapability(capability: Int): Boolean =
        info?.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(capability) == true

    private fun manualLimits(c: CameraCharacteristics): ManualLimits {
        val sensor = hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val shutter = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val ev = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val canFocus = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true
        return ManualLimits(
            iso = if (sensor && iso != null) iso.lower..iso.upper else IntRange.EMPTY,
            shutterNs = if (sensor && shutter != null) shutter.lower..shutter.upper else LongRange.EMPTY,
            maxFocus = if (sensor && canFocus) c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f else 0f,
            ev = if (ev != null) ev.lower..ev.upper else 0..0,
            evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0f,
            whiteBalance = hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING) &&
                c.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1) != null,
        )
    }

    /** Keeps manual values meaningful after switching to a camera with other limits. */
    private fun fit(manual: Manual, limits: ManualLimits): Manual = manual.copy(
        iso = manual.iso?.takeIf { limits.exposure }?.coerceIn(limits.iso),
        shutterNs = manual.shutterNs?.takeIf { limits.exposure }?.coerceIn(limits.shutterNs),
        kelvin = manual.kelvin?.takeIf { limits.whiteBalance },
        focus = manual.focus?.takeIf { limits.maxFocus > 0f }?.coerceAtMost(limits.maxFocus),
        ev = if (limits.ev.isEmpty()) 0 else manual.ev.coerceIn(limits.ev),
    )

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
        val regular = listOf(Size(3840, 2160), Size(1920, 1080), Size(1280, 720))
            .filter { it in sizes }
            .flatMap { size ->
                val shortestFrame = map.getOutputMinFrameDuration(MediaRecorder::class.java, size)
                listOf(60, 30)
                    .filter { fps ->
                        fps == 30 || (ranges.any { it.lower == fps && it.upper == fps } && shortestFrame <= 1_000_000_000L / fps + 100_000)
                    }
                    .map { fps -> VideoQuality(size.width, size.height, fps) }
            }
        // Largest and fastest first, so that 4K 120 is not hidden at the end of the row.
        return (regular + highSpeedQualities(map))
            .sortedWith(compareByDescending<VideoQuality> { it.height }.thenByDescending { it.fps })
    }

    private fun highSpeedQualities(map: StreamConfigurationMap): List<VideoQuality> {
        if (!hasCapability(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)) return emptyList()
        val available = map.highSpeedVideoSizes.toSet()
        fun at(size: Size): List<VideoQuality> {
            if (size !in available) return emptyList()
            // 240 fps is not offered: on the test phone only a little over half the frames arrived.
            val offered = map.getHighSpeedVideoFpsRangesFor(size).any { it.lower == 120 && it.upper == 120 }
            return if (offered && encodes(size, 120)) listOf(VideoQuality(size.width, size.height, 120, highSpeed = true)) else emptyList()
        }
        // 720p is only worth offering on phones with nothing better at high speed.
        val large = at(Size(3840, 2160)) + at(Size(1920, 1080))
        return large.ifEmpty { at(Size(1280, 720)) }
    }

    private fun encodes(size: Size, fps: Int): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            codec.isEncoder && codec.isHardwareAccelerated && MediaFormat.MIMETYPE_VIDEO_HEVC in codec.supportedTypes &&
                codec.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities
                    ?.areSizeAndRateSupported(size.width, size.height, fps.toDouble()) == true
        }

    // endregion
    // region requests

    /** Writes every user setting, so it can also be used to undo one. */
    private fun applyCommon(builder: CaptureRequest.Builder) {
        val state = _state.value
        val manual = if (state.highSpeed) Manual() else state.manual
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, state.zoom)

        builder.set(CaptureRequest.CONTROL_AF_MODE, if (manual.focus != null) CameraMetadata.CONTROL_AF_MODE_OFF else continuousFocusMode())
        manual.focus?.let { builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, it) }

        if (manual.manualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val video = state.mode == CaptureMode.VIDEO
            val wanted = manual.shutterNs!!
            // Video cannot expose longer than a frame, and the preview would crawl on long exposures:
            // it trades shutter time for sensitivity to keep the same brightness.
            val longest = if (video) 1_000_000_000L / (state.videoQuality?.fps ?: 30) else PREVIEW_LONGEST_NS
            val shutter = wanted.coerceAtMost(longest)
            val iso = (manual.iso!!.toDouble() * wanted / shutter).toInt()
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, if (video) manual.iso else iso.coerceIn(state.limits.iso))
            builder.set(CaptureRequest.SENSOR_FRAME_DURATION, if (video) longest else maxOf(shutter, 33_333_333L))
        } else {
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, manual.ev)
        }
        applyWhiteBalance(builder, manual.kelvin)
        applyFlash(builder)
    }

    private fun applyWhiteBalance(builder: CaptureRequest.Builder, kelvin: Int?) {
        // Where the camera converts kelvins itself, its own calibration is better than ours.
        if (kelvin != null && Build.VERSION.SDK_INT >= 36) {
            val range = info?.get(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)
            val modes = info?.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)
            if (range != null && modes?.contains(CameraMetadata.COLOR_CORRECTION_MODE_CCT) == true) {
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
                builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_CCT)
                builder.set(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, range.clamp(kelvin))
                builder.set(CaptureRequest.COLOR_CORRECTION_COLOR_TINT, 0)
                return
            }
        }
        val gains = kelvin?.let(::gainsFor)
        if (gains == null) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_FAST)
            return
        }
        builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
        builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
        builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(gains[0], gains[1], gains[1], gains[2]))
        builder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, meteredColors ?: IDENTITY)
    }

    private fun gainsFor(kelvin: Int): FloatArray? {
        val characteristics = LensCatalog.mainSensor(manager, info ?: return null)
        fun matrix(transform: ColorSpaceTransform?) =
            transform?.let { t -> DoubleArray(9) { t.getElement(it % 3, it / 3).toDouble() } }
        val first = matrix(characteristics.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)) ?: return null
        val second = matrix(characteristics.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2))
        val illuminant1 = characteristics.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1) ?: 21
        val illuminant2 = characteristics.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt() ?: illuminant1
        return ColorScience.whiteBalanceGains(
            kelvin, first, ColorScience.illuminantKelvin(illuminant1), second, ColorScience.illuminantKelvin(illuminant2),
        )
    }

    private fun applyFlash(builder: CaptureRequest.Builder) {
        val state = _state.value
        val video = state.mode == CaptureMode.VIDEO
        // With manual exposure the AE mode stays off; the flash is then fired by the still request.
        if (state.highSpeed || !state.manual.manualExposure) {
            builder.set(
                CaptureRequest.CONTROL_AE_MODE,
                when {
                    video || state.flash == FlashMode.OFF -> CameraMetadata.CONTROL_AE_MODE_ON
                    state.flash == FlashMode.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                    else -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                },
            )
        }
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
        val current = session ?: return
        runCatching {
            if (current is CameraConstrainedHighSpeedCaptureSession) {
                current.setRepeatingBurst(current.createHighSpeedRequestList(builder.build()), previewCallback, handler)
            } else {
                current.setRepeatingRequest(builder.build(), previewCallback, handler)
            }
        }.onFailure { Log.w(TAG, "Repeating request failed", it) }
    }

    private fun applyZoom(target: Float) {
        // A RAW frame is always the whole sensor, so zooming would only mislead.
        if (rawReader != null) return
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
        // High speed sessions take no single captures, and manual focus must not be overridden.
        if (state.highSpeed || state.manual.focus != null) return@post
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
        if (canMeter && !state.manual.manualExposure) builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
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
        if (_state.value.manual.focus != null) return@Runnable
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
        pendingName = System.currentTimeMillis()
        val meterFlash = state.flash != FlashMode.OFF && state.flashAvailable && !state.manual.manualExposure
        if (meterFlash) meterThenCapture() else capture()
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
            val state = _state.value
            still.set(CaptureRequest.CONTROL_AF_MODE, preview.get(CaptureRequest.CONTROL_AF_MODE))
            preview.get(CaptureRequest.CONTROL_AF_REGIONS)?.let { still.set(CaptureRequest.CONTROL_AF_REGIONS, it) }
            preview.get(CaptureRequest.CONTROL_AE_REGIONS)?.let { still.set(CaptureRequest.CONTROL_AE_REGIONS, it) }
            if (state.manual.manualExposure) {
                // The preview shortens long exposures; the photo gets the real one.
                val shutter = state.manual.shutterNs!!
                still.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
                still.set(CaptureRequest.SENSOR_SENSITIVITY, state.manual.iso!!)
                still.set(CaptureRequest.SENSOR_FRAME_DURATION, shutter)
                if (state.flash == FlashMode.ON) still.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_SINGLE)
            }
            still.set(CaptureRequest.JPEG_ORIENTATION, pendingOrientation)
            still.set(CaptureRequest.JPEG_QUALITY, 97.toByte())
            val raw = rawReader
            dropRawFrame()
            outstanding = if (raw != null) 2 else 1
            if (raw != null) {
                still.addTarget(raw.surface)
                // Needed for the lens shading data stored in the DNG.
                still.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON)
                // The DNG records this value, and some cameras only report it when it was requested.
                if (info?.get(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE) != null) {
                    still.set(CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST, 100)
                }
            }
            current.capture(
                still.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureStarted(s: CameraCaptureSession, r: CaptureRequest, timestamp: Long, frame: Long) {
                        sound.play(MediaActionSound.SHUTTER_CLICK)
                        _state.update { it.copy(shutterCount = it.shutterCount + 1) }
                    }

                    override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                        if (raw != null) {
                            pendingRawResult = result
                            saveRaw()
                        }
                    }

                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                        dropRawFrame()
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
            uri = SuiteMedia.createCapture(context, SuiteMedia.fileName("OQ", "jpg", pendingName), "image/jpeg")
            checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
            SuiteMedia.publish(context, uri)
            remember(Shot(uri, "image/jpeg"))
        } catch (e: Exception) {
            uri?.let { SuiteMedia.discard(context, it) }
            fail("The photo could not be saved. Check free storage.", e)
        } finally {
            image.close()
            outputDone()
        }
    }

    /** Runs once both the RAW frame and its capture result have arrived. */
    private fun saveRaw() {
        val image = pendingRawImage ?: return
        val result = pendingRawResult ?: return
        val logical = info ?: return
        pendingRawImage = null
        pendingRawResult = null
        var uri: Uri? = null
        try {
            // On a camera made of several, describe the one that actually produced the frame.
            val physical = result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
            val frame = physical?.let { result.physicalCameraTotalResults[it] }
            val characteristics = if (frame != null) manager.getCameraCharacteristics(physical) else logical
            uri = SuiteMedia.createCapture(context, SuiteMedia.fileName("OQ", "dng", pendingName), "image/x-adobe-dng")
            DngCreator(characteristics, frame ?: result).use { creator ->
                creator.setOrientation(
                    when (pendingOrientation) {
                        90 -> ExifInterface.ORIENTATION_ROTATE_90
                        180 -> ExifInterface.ORIENTATION_ROTATE_180
                        270 -> ExifInterface.ORIENTATION_ROTATE_270
                        else -> ExifInterface.ORIENTATION_NORMAL
                    },
                )
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { creator.writeImage(it, image) }
            }
            SuiteMedia.publish(context, uri)
        } catch (e: Exception) {
            uri?.let { SuiteMedia.discard(context, it) }
            fail("The RAW file could not be saved", e)
        } finally {
            image.close()
            outputDone()
        }
    }

    private fun outputDone() {
        if (--outstanding <= 0) _state.update { it.copy(capturing = false) }
    }

    private fun dropRawFrame() {
        pendingRawImage?.close()
        pendingRawImage = null
        pendingRawResult = null
    }

    // endregion
    // region video

    fun startRecording(deviceOrientation: Int) = post {
        val state = _state.value
        val quality = state.videoQuality ?: return@post
        val preview = previewSurface ?: return@post
        if (!state.ready || state.startingRecording || recorder != null) return@post
        val room = freeBytes() - STORAGE_RESERVE
        if (room < SMALLEST_CLIP) {
            _state.update { it.copy(message = "Not enough free storage to record") }
            return@post
        }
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
                // Stops the clip while there is still room to close it properly.
                setMaxFileSize(room)
                setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
                setVideoSize(quality.width, quality.height)
                setVideoFrameRate(quality.fps)
                // Tells the encoder the real speed, so that it runs fast enough to keep every frame.
                if (quality.highSpeed) setCaptureRate(quality.fps.toDouble())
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
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "Recorder error $what, $extra")
                    endRecording(media, "Recording stopped after an error. The clip was saved.")
                }
                setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                        val full = freeBytes() < 2 * STORAGE_RESERVE
                        endRecording(media, if (full) "Storage is almost full. The clip was saved." else "The clip reached its largest size and was saved.")
                    }
                }
                prepare()
            }
            val recordSurface = media.surface
            // Every output of a high speed session has the video's size.
            if (quality.highSpeed) texture?.setDefaultBufferSize(quality.width, quality.height)
            val builder = checkNotNull(device).createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(quality.fps, quality.fps))
            createSession(listOf(preview, recordSurface), quality.highSpeed) {
                builder.addTarget(preview)
                builder.addTarget(recordSurface)
                applyCommon(builder)
                val stabilization = info?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                if (!quality.highSpeed && stabilization?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true) {
                    builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }
                request = builder
                repeat()
                sound.play(MediaActionSound.START_VIDEO_RECORDING)
                media.start()
                _state.update { it.copy(startingRecording = false, recordingSince = SystemClock.elapsedRealtime()) }
                watchForFrames(media, quality)
                watchRecording(media)
            }
        } catch (e: Exception) {
            abandonRecording()
            fail("Recording could not start at ${quality.label}", e)
            restart()
        }
    }

    /** A camera may accept a mode and then never deliver a picture: better to say so than to record nothing. */
    private fun watchForFrames(media: MediaRecorder, quality: VideoQuality) {
        val before = framesSeen
        handler.postDelayed({
            if (recorder === media && framesSeen == before) {
                abandonRecording()
                fail("The camera sent no picture at ${quality.label}. Try another quality.", null)
                restart()
            }
        }, FRAMES_TIMEOUT_MS)
    }

    /** Ends a clip that would otherwise go on unnoticed with nothing, or too much, going into it. */
    private fun watchRecording(media: MediaRecorder) {
        val power = context.getSystemService(PowerManager::class.java)
        var warned = false
        val heat = PowerManager.OnThermalStatusChangedListener { status ->
            if (status >= PowerManager.THERMAL_STATUS_CRITICAL) {
                endRecording(media, "The phone got too hot. The clip was saved.")
            } else if (status >= PowerManager.THERMAL_STATUS_SEVERE && !warned && recorder === media) {
                warned = true
                _state.update { it.copy(message = "The phone is getting hot") }
            }
        }
        thermalListener = heat
        power.addThermalStatusListener(executor, heat)

        var seen = framesSeen
        val check = object : Runnable {
            override fun run() {
                if (recorder !== media) return
                if (framesSeen == seen) return endRecording(media, "The camera stopped sending pictures. The clip was saved.")
                seen = framesSeen
                // Something else may be filling the storage.
                if (freeBytes() < STORAGE_RESERVE / 2) return endRecording(media, "Storage is almost full. The clip was saved.")
                handler.postDelayed(this, CHECK_MS)
            }
        }
        handler.postDelayed(check, CHECK_MS)
    }

    private fun endRecording(media: MediaRecorder, reason: String) {
        if (recorder !== media || _state.value.recordingSince == null) return
        finishRecording(reason)
        restart()
    }

    private fun freeBytes(): Long = context.getExternalFilesDir(null)?.usableSpace ?: Long.MAX_VALUE

    private fun stopWatchingHeat() {
        thermalListener?.let { context.getSystemService(PowerManager::class.java).removeThermalStatusListener(it) }
        thermalListener = null
    }

    fun stopRecording() = post {
        if (_state.value.recordingSince == null) return@post
        finishRecording()
        restart()
    }

    private fun bitRate(quality: VideoQuality): Int {
        if (quality.highSpeed) {
            return when (quality.height) {
                2160 -> 140_000_000
                1080 -> 50_000_000
                else -> 25_000_000
            }
        }
        val base = when (quality.height) {
            2160 -> 60_000_000
            1080 -> 20_000_000
            else -> 10_000_000
        }
        return if (quality.fps > 30) base * 3 / 2 else base
    }

    /** [reason] says why the clip ended, when it was not the user who ended it. */
    private fun finishRecording(reason: String? = null) {
        val media = recorder ?: return
        val uri = recordingUri
        val since = _state.value.recordingSince
        val recorded = since != null
        val stopped = recorded && runCatching { media.stop() }.isSuccess
        // A long clip that would not close is kept: it can still be repaired, but not once deleted.
        val damaged = since != null && !stopped && SystemClock.elapsedRealtime() - since > KEEP_AFTER_MS
        val saved = stopped || damaged
        stopWatchingHeat()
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
                val message = if (damaged) "The clip did not close properly. It was kept but may not play." else reason
                if (message != null) _state.update { it.copy(message = message) }
            } else {
                SuiteMedia.discard(context, uri)
                if (recorded) _state.update { it.copy(message = if (reason == null) "The clip was too short to save" else "The clip could not be saved") }
            }
        }
        _state.update { it.copy(recordingSince = null, startingRecording = false) }
    }

    private fun abandonRecording() {
        stopWatchingHeat()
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

    /** The setup the camera was left in. */
    private fun restoreState() = CameraState(
        lastShot = restoreLastShot(),
        mode = if (prefs.getBoolean("video", false)) CaptureMode.VIDEO else CaptureMode.PHOTO,
        raw = prefs.getBoolean("raw", false),
        videoQuality = decodeVideoQuality(prefs.getString(QUALITY_BACK, null)),
    )

    private fun keepSetup() {
        val state = _state.value
        prefs.edit().apply {
            putBoolean("video", state.mode == CaptureMode.VIDEO)
            putBoolean("raw", state.raw)
            val quality = state.videoQuality
            val lens = state.lens
            if (quality != null && lens != null) putString(if (lens.front) QUALITY_FRONT else QUALITY_BACK, quality.encode())
        }.apply()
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

    private companion object {
        const val PREVIEW_LONGEST_NS = 100_000_000L
        const val FRAMES_TIMEOUT_MS = 2_500L
        const val OPEN_RETRIES = 3
        const val OPEN_RETRY_MS = 2_000L
        const val STORAGE_RESERVE = 500_000_000L
        const val SMALLEST_CLIP = 200_000_000L
        const val CHECK_MS = 3_000L
        const val KEEP_AFTER_MS = 5_000L
        const val QUALITY_BACK = "quality.back"
        const val QUALITY_FRONT = "quality.front"

        val IDENTITY = ColorSpaceTransform(intArrayOf(1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1))
    }
}
