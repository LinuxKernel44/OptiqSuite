package io.github.linuxkernel44.optiq.update

import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

/** A failure with a sentence that can be shown as it is. */
class UpdateException(message: String) : IOException(message)

internal object GitHub {
    private const val RELEASES = "https://api.github.com/repos/LinuxKernel44/OptiqSuite/releases?per_page=20"

    /** [body] is null when nothing changed since [etag]. */
    class Answer(val body: String?, val etag: String?)

    fun releases(etag: String?): Answer = readable {
        val connection = open(RELEASES)
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (etag != null) connection.setRequestProperty("If-None-Match", etag)
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> Answer(null, etag)
                HttpURLConnection.HTTP_OK -> Answer(connection.inputStream.bufferedReader().readText(), connection.getHeaderField("ETag"))
                403, 429 -> throw UpdateException("GitHub asks to wait before checking again. Try later.")
                else -> throw UpdateException("GitHub answered with an error ($code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    fun text(url: String): String = readable {
        val connection = open(url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw UpdateException("The checksums could not be downloaded.")
            connection.inputStream.bufferedReader().readText()
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads to [into], carrying on from what an earlier attempt left there. */
    suspend fun download(url: String, size: Long, into: File, progress: (Long) -> Unit) = readable {
        if (into.length() > size) into.delete()
        var done = into.length()
        if (done == size) return@readable
        val connection = open(url)
        try {
            if (done > 0) connection.setRequestProperty("Range", "bytes=$done-")
            val append = when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> true
                HttpURLConnection.HTTP_OK -> false
                else -> {
                    into.delete()
                    throw UpdateException("The download failed ($code). Try again.")
                }
            }
            if (!append) done = 0
            connection.inputStream.use { input ->
                FileOutputStream(into, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        // After the read, so that a canceled download writes nothing more.
                        coroutineContext.ensureActive()
                        if (read < 0) break
                        done += read
                        if (done > size) throw UpdateException("The download is not the size GitHub announced.")
                        output.write(buffer, 0, read)
                        progress(done)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (done < size) throw UpdateException("The download was cut short. Try again to finish it.")
    }

    private fun open(url: String): HttpURLConnection {
        if (!url.startsWith("https://")) throw UpdateException("Refusing a download that is not secure.")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "OptiqSuite")
        return connection
    }

    private inline fun <T> readable(work: () -> T): T = try {
        work()
    } catch (e: UpdateException) {
        throw e
    } catch (_: UnknownHostException) {
        throw UpdateException("No internet connection.")
    } catch (_: SocketTimeoutException) {
        throw UpdateException("The connection timed out. Try again.")
    } catch (_: SocketException) {
        throw UpdateException("The connection was lost. Try again.")
    } catch (_: SSLException) {
        throw UpdateException("A secure connection to GitHub could not be made.")
    }
}
