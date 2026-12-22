package io.github.linuxkernel44.optiq.ai

import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.util.Log
import io.github.linuxkernel44.optiq.common.AiContract
import io.github.linuxkernel44.optiq.common.IAiListener
import io.github.linuxkernel44.optiq.common.IAiService
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Runs the models in a process of its own, so that a crash or a shortage of memory there leaves
 * the apps standing. It answers the two Optiq apps only, which share a signing key.
 */
class AiService : Service() {

    private val worker = Executors.newSingleThreadScheduledExecutor()

    // Everything below is used on the worker thread only, except the fields marked volatile.
    private var model = 0L
    private var loadedTier: String? = null
    private var unload: ScheduledFuture<*>? = null
    private var initialized = false

    @Volatile private var running: IBinder? = null
    @Volatile private var runningModel = 0L
    private val cancelled = ConcurrentHashMap.newKeySet<IBinder>()

    private val files by lazy { ModelFiles(checkNotNull(getExternalFilesDir("models"))) }

    private val binder = object : IAiService.Stub() {
        override fun status(): Bundle {
            checkCaller()
            return Bundle().apply {
                putString(AiContract.TIER, files.activeTier())
                putBoolean(AiContract.VOICE, files.installed(ModelCatalog.VOICE))
            }
        }

        override fun generate(request: Bundle, listener: IAiListener) {
            checkCaller()
            submit(listener) { answer(request, listener) }
        }

        override fun transcribe(pcm: ByteArray, listener: IAiListener) {
            checkCaller()
            submit(listener) { listen(pcm, listener) }
        }

        override fun cancel(listener: IAiListener) {
            checkCaller()
            val key = listener.asBinder()
            cancelled.add(key)
            synchronized(this@AiService) {
                if (running == key && runningModel != 0L) NativeLlm.setAbort(runningModel, true)
            }
        }
    }

    private fun checkCaller() {
        if (packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Only the Optiq apps may use this service")
        }
    }

    private fun submit(listener: IAiListener, task: () -> String) {
        val key = listener.asBinder()
        worker.execute {
            unload?.cancel(false)
            running = key
            try {
                if (key !in cancelled) listener.onResult(task())
            } catch (e: Exception) {
                Log.w(TAG, "The request failed", e)
                report(listener, e.message ?: "The AI could not do this")
            } catch (e: OutOfMemoryError) {
                release()
                report(listener, "Not enough memory to do this")
            } finally {
                running = null
                cancelled.remove(key)
                // The model holds gigabytes: give them back when nobody has asked for a while.
                unload = worker.schedule(::release, IDLE_SECONDS, TimeUnit.SECONDS)
            }
        }
    }

    private fun report(listener: IAiListener, message: String) {
        try {
            listener.onError(message)
        } catch (_: RemoteException) {
            // The app that asked is gone.
        }
    }

    private fun answer(request: Bundle, listener: IAiListener): String {
        val tier = files.activeTier() ?: throw IOException("No AI model is installed. Add one in OptiqEditor.")
        if (tier != loadedTier) {
            release()
            listener.onStage(AiContract.STAGE_LOADING)
            prepare()
            val (weights, vision) = files.visionModel(tier)
            val handle = NativeLlm.load(weights.bytes(), vision.bytes(), CONTEXT, threads(), if (tier == ModelCatalog.MAX.id) 768 else 384)
            synchronized(this) { model = handle }
            loadedTier = tier
        }
        val image = request.getByteArray(AiContract.IMAGE)?.let(::decode)
        listener.onStage(if (image != null) AiContract.STAGE_SEEING else AiContract.STAGE_THINKING)
        synchronized(this) {
            NativeLlm.setAbort(model, listener.asBinder() in cancelled)
            runningModel = model
        }
        try {
            return NativeLlm.generate(
                model,
                request.getString(AiContract.SYSTEM).orEmpty().toByteArray(),
                request.getString(AiContract.USER).orEmpty().toByteArray(),
                image?.pixels, image?.width ?: 0, image?.height ?: 0,
                request.getString(AiContract.GRAMMAR).orEmpty().toByteArray(),
                request.getInt(AiContract.MAX_TOKENS, 256).coerceIn(1, 1024),
            ).decodeToString()
        } finally {
            synchronized(this) { runningModel = 0 }
        }
    }

    private fun listen(pcm: ByteArray, listener: IAiListener): String {
        if (!files.installed(ModelCatalog.VOICE)) throw IOException("The voice model is not installed. Add it in OptiqEditor.")
        listener.onStage(AiContract.STAGE_LISTENING)
        prepare()
        val samples = ShortArray(pcm.size / 2)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        val heard = NativeSpeech.transcribe(files.voiceModel.bytes(), samples, threads()).decodeToString()
        // Silence and noises come back as notes such as [BLANK_AUDIO] or (wind).
        return heard.replace(NOT_SPEECH, " ").trim()
    }

    private class Picture(val pixels: ByteArray, val width: Int, val height: Int)

    private fun decode(jpeg: ByteArray): Picture {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: throw IOException("The picture could not be read")
        val argb = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val rgb = ByteArray(argb.size * 3)
        for (i in argb.indices) {
            rgb[i * 3] = (argb[i] shr 16).toByte()
            rgb[i * 3 + 1] = (argb[i] shr 8).toByte()
            rgb[i * 3 + 2] = argb[i].toByte()
        }
        return Picture(rgb, bitmap.width, bitmap.height).also { bitmap.recycle() }
    }

    private fun prepare() {
        if (initialized) return
        NativeLlm.init(applicationInfo.nativeLibraryDir.toByteArray())
        initialized = true
    }

    private fun release() {
        synchronized(this) {
            if (model != 0L) NativeLlm.free(model)
            model = 0
        }
        loadedTier = null
    }

    private fun File.bytes() = absolutePath.toByteArray()

    /** As many threads as there are fast cores: slow ones would hold the others back. */
    private fun threads(): Int {
        val speeds = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { core ->
            runCatching { File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull()
        }
        val slowest = speeds.minOrNull() ?: return 4
        return speeds.count { it > slowest }.takeIf { it >= 2 }?.coerceAtMost(6) ?: 4
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Only ever unload between requests, on the thread that owns the model.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) worker.execute(::release)
    }

    override fun onDestroy() {
        worker.execute(::release)
        worker.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "OptiqAi"
        val NOT_SPEECH = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*""")
        const val CONTEXT = 4096
        const val IDLE_SECONDS = 120L
    }
}
