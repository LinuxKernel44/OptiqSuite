package io.github.linuxkernel44.optiq.editor

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import io.github.linuxkernel44.optiq.common.SuiteLink
import io.github.linuxkernel44.optiq.editor.ai.ModelDownloads
import io.github.linuxkernel44.optiq.editor.ai.ModelJob
import io.github.linuxkernel44.optiq.editor.ui.Document
import io.github.linuxkernel44.optiq.editor.ui.EditorApp
import io.github.linuxkernel44.optiq.ui.OptiqTheme
import io.github.linuxkernel44.optiq.update.Updater

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        // In case a download finished without the app hearing of it, after a force stop for instance.
        if (savedInstanceState == null && ModelDownloads(this).anyPending()) ModelJob.schedule(this, 0)
        if (savedInstanceState == null) Updater.of(this).onAppStart()
        val incoming = documentFrom(intent)
        val openLibrary = intent.action == SuiteLink.ACTION_LIBRARY
        val openModels = intent.action == SuiteLink.ACTION_MODELS
        setContent { OptiqTheme { EditorApp(incoming, openLibrary, openModels, onClose = ::finish) } }
    }

    /** A photo or video handed over by OptiqCamera, a gallery or a share sheet. */
    private fun documentFrom(intent: Intent): Document? {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return null
        // Only content uris are accepted, so no other app can point the editor at a private file.
        if (uri.scheme != "content") return null
        val type = intent.type ?: contentResolver.getType(uri) ?: return null
        return Document(uri.toString(), video = type.startsWith("video/"))
    }
}
