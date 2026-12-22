package io.github.linuxkernel44.optiq.editor.ui

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.common.SuiteLink
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Export(val uri: Uri, val video: Boolean, val added: Long)

@Composable
fun HomeScreen(onOpen: (Document) -> Unit, onLibrary: () -> Unit) {
    val context = LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onOpen(Document(uri.toString(), video = false))
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onOpen(Document(uri.toString(), video = true))
    }

    val rawPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpen(Document(uri.toString(), video = false))
    }

    var visits by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visits++ }
    val exports by produceState(emptyList<Export>(), visits) {
        value = withContext(Dispatchers.IO) { ownExports(context) }
    }

    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) { Background(neutral = false) }

        val actions: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.glass(backdrop, 34.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("OptiqEditor", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                Text("Your originals are never changed. Every export is a new file.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                Pill("Open a photo", { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth(), selected = true, icon = OptiqIcons.Photo)
                // Many RAW formats are not listed as photos by the system, hence the file picker.
                Pill("Open a RAW file", { rawPicker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth())
                Pill("Library", onLibrary, Modifier.fillMaxWidth())
                Pill("Open a video", { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }, Modifier.fillMaxWidth(), icon = OptiqIcons.Video)
                Pill("Open OptiqCamera", {
                    if (!SuiteLink.openCamera(context)) Toast.makeText(context, "OptiqCamera is not installed", Toast.LENGTH_LONG).show()
                }, Modifier.fillMaxWidth())
            }
        }
        val recent: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your exports", style = MaterialTheme.typography.titleLarge, color = Color.White)
                if (exports.isEmpty()) {
                    Text("Exported photos and videos appear here.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(104.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(exports, key = { it.uri.toString() }) { item ->
                            Thumbnail(item) { onOpen(Document(item.uri.toString(), item.video)) }
                        }
                    }
                }
            }
        }

        val frame = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
        if (isLandscape()) {
            Row(frame, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                actions(Modifier.width(320.dp).verticalScroll(rememberScrollState()))
                recent(Modifier.weight(1f).padding(top = 8.dp))
            }
        } else {
            Column(frame, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                actions(Modifier.fillMaxWidth())
                recent(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Thumbnail(item: Export, onClick: () -> Unit) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(item.uri, Size(320, 320), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        Modifier
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (item.video) "Exported video" else "Exported photo" },
        contentAlignment = Alignment.BottomStart,
    ) {
        image?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (item.video) Icon(OptiqIcons.Video, contentDescription = null, Modifier.padding(8.dp), tint = Color.White)
    }
}

/** Files this app wrote itself, which needs no media permission. */
private fun ownExports(context: Context): List<Export> {
    fun query(collection: Uri, video: Boolean): List<Export> {
        val found = mutableListOf<Export>()
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
            arrayOf(context.packageName),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )?.use { cursor ->
            while (cursor.moveToNext() && found.size < 60) {
                found += Export(ContentUris.withAppendedId(collection, cursor.getLong(0)), video, cursor.getLong(1))
            }
        }
        return found
    }
    return (
        query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), video = false) +
            query(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), video = true)
        ).sortedByDescending { it.added }
}
