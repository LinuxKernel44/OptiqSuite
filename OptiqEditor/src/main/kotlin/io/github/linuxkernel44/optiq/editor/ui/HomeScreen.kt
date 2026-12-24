package io.github.linuxkernel44.optiq.editor.ui

import io.github.linuxkernel44.optiq.ui.OptiqColors
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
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
import io.github.linuxkernel44.optiq.common.SuiteLink
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.widthIn
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.ToolButton
import io.github.linuxkernel44.optiq.update.UpdateActivity
import io.github.linuxkernel44.optiq.update.Updater
import androidx.compose.foundation.shape.CircleShape
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class Export(val uri: Uri, val video: Boolean, val added: Long)

@Composable
fun HomeScreen(onOpen: (Document) -> Unit, onLibrary: () -> Unit, onModels: () -> Unit) {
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

    val updates by remember { Updater.of(context) }.state.collectAsStateWithLifecycle()
    val newVersion = updates.available

    val header: @Composable () -> Unit = {
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("OptiqEditor", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Box(contentAlignment = Alignment.TopEnd) {
                val label = if (newVersion == null) "Updates" else "Update available"
                ToolButton(OptiqIcons.Download, label, { UpdateActivity.open(context) })
                if (newVersion != null) Box(Modifier.padding(8.dp).size(7.dp).clip(CircleShape).background(OptiqColors.Accent))
            }
            ToolButton(OptiqIcons.Sparkle, "AI models", onModels)
            ToolButton(OptiqIcons.Camera, "Open OptiqCamera", {
                if (!SuiteLink.openCamera(context)) Toast.makeText(context, "OptiqCamera is not installed", Toast.LENGTH_LONG).show()
            })
        }
    }
    val actions: @Composable () -> Unit = {
        if (newVersion != null) {
            Pill("Version $newVersion is available", { UpdateActivity.open(context) }, Modifier.fillMaxWidth(), selected = true, icon = OptiqIcons.Download)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenTile("Photo", "Open a photo", OptiqIcons.Photo, Color.White, OptiqColors.Black, Modifier.weight(1f)) {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            OpenTile("Video", "Open a video", OptiqIcons.Video, OptiqColors.Raised, Color.White, Modifier.weight(1f)) {
                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            // Many RAW formats are not listed as photos by the system, hence the file picker.
            OpenTile("RAW", "Open a RAW file", OptiqIcons.Sliders, OptiqColors.Raised, Color.White, Modifier.weight(1f)) {
                rawPicker.launch(arrayOf("*/*"))
            }
        }
    }
    val recent: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your exports", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Color.White)
                Pill("Library", onLibrary, icon = OptiqIcons.Grid)
            }
            if (exports.isEmpty()) {
                Text(
                    "Photos and videos you export appear here. Your originals are never changed.",
                    Modifier.padding(start = 4.dp).widthIn(max = 320.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = OptiqColors.Muted,
                )
            } else {
                // A contact sheet: the pictures close together, with nothing around them.
                LazyVerticalGrid(
                    GridCells.Adaptive(112.dp),
                    Modifier.clip(RoundedCornerShape(12.dp)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(exports, key = { it.uri.toString() }) { item ->
                        Thumbnail(item) { onOpen(Document(item.uri.toString(), item.video)) }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Background(neutral = false)
        val frame = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
        if (isLandscape()) {
            Row(frame, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.width(300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    header()
                    actions()
                }
                recent(Modifier.weight(1f))
            }
        } else {
            Column(frame, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                header()
                actions()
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
            .aspectRatio(1f)
            .background(OptiqColors.Surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (item.video) "Exported video" else "Exported photo" },
        contentAlignment = Alignment.BottomStart,
    ) {
        image?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (item.video) Icon(OptiqIcons.Video, contentDescription = null, Modifier.padding(8.dp), tint = Color.White)
    }
}

@Composable
private fun OpenTile(label: String, description: String, icon: ImageVector, color: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(color)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(26.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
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
