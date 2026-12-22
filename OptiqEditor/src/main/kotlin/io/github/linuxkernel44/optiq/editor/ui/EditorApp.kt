package io.github.linuxkernel44.optiq.editor.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.linuxkernel44.optiq.editor.photo.PhotoViewModel
import io.github.linuxkernel44.optiq.editor.video.VideoViewModel
import java.io.Serializable

data class Document(val uri: String, val video: Boolean) : Serializable

/**
 * [incoming] is what another app asked to edit; leaving it returns to that app.
 * [openLibrary] starts in the library, and leaving the library then closes the editor.
 */
@Composable
fun EditorApp(incoming: Document?, openLibrary: Boolean, openModels: Boolean, onClose: () -> Unit) {
    var document by rememberSaveable { mutableStateOf(incoming) }
    val photo: PhotoViewModel = viewModel()
    val video: VideoViewModel = viewModel()
    val leave = {
        photo.reset()
        video.reset()
        if (incoming != null) onClose() else document = null
    }
    var library by rememberSaveable { mutableStateOf(openLibrary) }
    val current = document
    var models by rememberSaveable { mutableStateOf(openModels) }
    when {
        models -> ModelsScreen(onBack = { if (openModels) onClose() else models = false })
        current == null && library -> LibraryScreen(
            onOpen = { document = it },
            onBack = { if (openLibrary) onClose() else library = false },
        )
        current == null -> HomeScreen(onOpen = { document = it }, onLibrary = { library = true }, onModels = { models = true })
        current.video -> VideoScreen(video, Uri.parse(current.uri), onLeave = leave)
        else -> PhotoScreen(photo, Uri.parse(current.uri), onModels = { models = true }, onLeave = leave)
    }
}

fun share(context: Context, uri: Uri, mimeType: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share"))
}
