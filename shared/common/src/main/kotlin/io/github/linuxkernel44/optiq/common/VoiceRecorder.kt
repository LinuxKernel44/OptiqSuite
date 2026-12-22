package io.github.linuxkernel44.optiq.common

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Records a short spoken request as 16 kHz mono samples. The microphone permission is the caller's job. */
class VoiceRecorder {

    @Volatile private var stopped = false

    fun stop() {
        stopped = true
    }

    /** Listens until [stop] or for [maxSeconds]. Null when the microphone cannot be opened. */
    @SuppressLint("MissingPermission")
    suspend fun record(maxSeconds: Int = 10): ByteArray? = withContext(Dispatchers.IO) {
        stopped = false
        val rate = AiContract.SAMPLE_RATE
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return@withContext null
        val recorder = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minimum * 4)
        }.getOrNull() ?: return@withContext null
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) return@withContext null
            val recorded = ByteArrayOutputStream()
            val chunk = ByteArray(rate / 5)
            val limit = rate * 2 * maxSeconds
            recorder.startRecording()
            while (!stopped && recorded.size() < limit) {
                val count = recorder.read(chunk, 0, chunk.size)
                if (count <= 0) break
                recorded.write(chunk, 0, count)
            }
            recorder.stop()
            recorded.toByteArray()
        } finally {
            recorder.release()
        }
    }
}
