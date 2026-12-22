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

/** [incoming] is what another app asked to edit; leaving it returns to that app. */
@Composable
fun EditorApp(incoming: Document?, onClose: () -> Unit) {
    var document by rememberSaveable { mutableStateOf(incoming) }
    val photo: PhotoViewModel = viewModel()
    val video: VideoViewModel = viewModel()
    val leave = {
        photo.reset()
        video.reset()
        if (incoming != null) onClose() else document = null
    }
    val current = document
    when {
        current == null -> HomeScreen(onOpen = { document = it })
        current.video -> VideoScreen(video, Uri.parse(current.uri), onLeave = leave)
        else -> PhotoScreen(photo, Uri.parse(current.uri), onLeave = leave)
    }
}

fun share(context: Context, uri: Uri, mimeType: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share"))
}
