package io.github.linuxkernel44.optiq.common

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What the two apps and the AI service agree on. */
object AiContract {
    const val SERVICE = "io.github.linuxkernel44.optiq.ai.AiService"

    const val TIER = "tier"
    const val VOICE = "voice"

    const val SYSTEM = "system"
    const val USER = "user"
    const val IMAGE = "image"
    const val GRAMMAR = "grammar"
    const val MAX_TOKENS = "maxTokens"

    const val STAGE_LOADING = 1
    const val STAGE_SEEING = 2
    const val STAGE_THINKING = 3
    const val STAGE_LISTENING = 4

    /** Speech is sent as 16-bit mono samples at this rate, little endian. */
    const val SAMPLE_RATE = 16_000
}

/** [tier] names the vision language model in use, or is null when none is installed. */
data class AiStatus(val tier: String?, val voice: Boolean)

/** [image] is a JPEG; [grammar] is a GBNF grammar that the answer must follow. */
class AiRequest(val system: String, val user: String, val image: ByteArray? = null, val grammar: String = "", val maxTokens: Int = 256)

class AiException(message: String) : Exception(message)

/**
 * A connection to the AI service in OptiqEditor. [host] is the package that runs it, which is the
 * editor itself when the editor is the one asking.
 */
class AiClient(context: Context, private val host: String = SuiteLink.EDITOR_PACKAGE) : AutoCloseable {
    private val context = context.applicationContext
    private var connected: CompletableDeferred<IAiService>? = null
    private var connection: ServiceConnection? = null

    /** Null when OptiqEditor is not installed or too old to have the service. */
    private suspend fun service(): IAiService? {
        val pending = synchronized(this) {
            connected ?: CompletableDeferred<IAiService>().also { deferred ->
                val link = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                        deferred.complete(IAiService.Stub.asInterface(binder))
                    }

                    // The service's process died, for example from lack of memory: bind again next time.
                    override fun onServiceDisconnected(name: ComponentName) = close()

                    override fun onBindingDied(name: ComponentName) = close()
                }
                val intent = Intent().setClassName(host, AiContract.SERVICE)
                if (!context.bindService(intent, link, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) {
                    context.unbindService(link)
                    return null
                }
                connection = link
                connected = deferred
            }
        }
        return withTimeoutOrNull(BIND_TIMEOUT_MS) { pending.await() }
    }

    suspend fun status(): AiStatus? = try {
        service()?.status()?.let { AiStatus(it.getString(AiContract.TIER), it.getBoolean(AiContract.VOICE)) }
    } catch (_: RemoteException) {
        null
    } catch (_: SecurityException) {
        null
    }

    suspend fun generate(request: AiRequest, onStage: (Int) -> Unit = {}): String {
        val bundle = Bundle().apply {
            putString(AiContract.SYSTEM, request.system)
            putString(AiContract.USER, request.user)
            putByteArray(AiContract.IMAGE, request.image)
            putString(AiContract.GRAMMAR, request.grammar)
            putInt(AiContract.MAX_TOKENS, request.maxTokens)
        }
        return call(onStage) { service, listener -> service.generate(bundle, listener) }
    }

    suspend fun transcribe(pcm: ByteArray, onStage: (Int) -> Unit = {}): String =
        call(onStage) { service, listener -> service.transcribe(pcm, listener) }

    private suspend fun call(onStage: (Int) -> Unit, start: (IAiService, IAiListener) -> Unit): String {
        val service = service() ?: throw AiException("OptiqEditor is needed for this and could not be reached")
        return suspendCancellableCoroutine { continuation ->
            val binder = service.asBinder()
            val death = IBinder.DeathRecipient {
                if (continuation.isActive) continuation.resumeWithException(AiException("The AI stopped, most likely for lack of memory"))
            }
            val listener = object : IAiListener.Stub() {
                override fun onStage(stage: Int) {
                    // The service may still be loading for a request that has been cancelled.
                    if (continuation.isActive) onStage(stage)
                }

                override fun onResult(text: String) {
                    runCatching { binder.unlinkToDeath(death, 0) }
                    if (continuation.isActive) continuation.resume(text)
                }

                override fun onError(message: String) {
                    runCatching { binder.unlinkToDeath(death, 0) }
                    if (continuation.isActive) continuation.resumeWithException(AiException(message))
                }
            }
            continuation.invokeOnCancellation { runCatching { service.cancel(listener) } }
            try {
                binder.linkToDeath(death, 0)
                start(service, listener)
            } catch (e: RemoteException) {
                if (continuation.isActive) continuation.resumeWithException(AiException("The AI could not be reached"))
            }
        }
    }

    override fun close() {
        synchronized(this) {
            connection?.let { runCatching { context.unbindService(it) } }
            connection = null
            connected?.cancel()
            connected = null
        }
    }

    private companion object {
        const val BIND_TIMEOUT_MS = 10_000L
    }
}
