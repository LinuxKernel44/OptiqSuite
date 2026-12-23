package io.github.linuxkernel44.optiq.editor.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.editor.library.Kind
import io.github.linuxkernel44.optiq.editor.library.Library
import io.github.linuxkernel44.optiq.editor.library.LibraryItem
import io.github.linuxkernel44.optiq.editor.library.Ratings
import io.github.linuxkernel44.optiq.editor.library.filter
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.TextTabs
import io.github.linuxkernel44.optiq.ui.ToolButton

private enum class Access { ALL, SELECTED, NONE }

private val PERMISSIONS = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun access(context: Context): Access {
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return when {
        PERMISSIONS.filterNot { Build.VERSION.SDK_INT >= 34 && it == Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED }
            .all(::granted) -> Access.ALL
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SELECTED
        else -> Access.NONE
    }
}

@Composable
fun LibraryScreen(onOpen: (Document) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    var refresh by remember { mutableIntStateOf(0) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = access(context) == Access.NONE
        refresh++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val access = remember(refresh) { access(context) }
    val items by produceState<List<LibraryItem>?>(null, refresh) {
        value = withContext(Dispatchers.IO) { Library.load(context) }
    }

    val store = remember { Ratings(context) }
    var ratings by remember { mutableStateOf(store.all()) }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var minRating by rememberSaveable { mutableIntStateOf(0) }
    var chosenKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = items?.let { filter(it, ratings, kind, minRating) }
    val chosen = items?.firstOrNull { it.key == chosenKey }

    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) { Background(neutral = false) }

        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val heading: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToolButton(OptiqIcons.Back, "Back", onBack)
                    Text("Library", style = MaterialTheme.typography.titleLarge, color = Color.White)
                }
            }
            val filters: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextTabs(
                        listOf(null, Kind.PHOTO, Kind.VIDEO, Kind.RAW),
                        kind,
                        { if (it == null) "All" else if (it == Kind.PHOTO) "Photos" else if (it == Kind.VIDEO) "Videos" else "RAW" },
                        { kind = it },
                        Modifier.weight(1f, fill = false),
                    )
                    Pill(
                        if (minRating == 0) "Any rating" else "$minRating★ and up",
                        { minRating = (minRating + 1) % 6 },
                        selected = minRating > 0,
                        color = OptiqColors.Accent,
                        ink = OptiqColors.OnAccent,
                    )
                }
            }
            // A phone on its side is short, so the heading and the filters share one line there.
            if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    heading()
                    filters()
                }
            } else {
                heading()
                filters()
            }
            if (access != Access.ALL) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(OptiqColors.Surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (access == Access.SELECTED) {
                            "Only the items you selected are shown, besides this app's exports."
                        } else {
                            "Only this app's exports are shown. Allow access to photos and videos to see your camera shots."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                    Pill(
                        when {
                            denied -> "Open app settings"
                            access == Access.SELECTED -> "Change selection"
                            else -> "Allow access"
                        },
                        { if (denied) openSettings(context) else permission.launch(PERMISSIONS) },
                        selected = true,
                    )
                }
            }
            when {
                shown == null -> {}
                shown.isEmpty() -> Text(
                    if (items.isNullOrEmpty()) "Shots and exports appear here." else "Nothing matches these filters.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                )
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(112.dp),
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(shown, key = { it.uri }) { item ->
                        Tile(
                            item,
                            ratings[item.key] ?: 0,
                            onClick = { onOpen(Document(item.uri, item.kind == Kind.VIDEO)) },
                            onLongClick = { chosenKey = item.key },
                        )
                    }
                }
            }
        }

        if (chosen != null) {
            BackHandler { chosenKey = null }
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable { chosenKey = null },
                contentAlignment = Alignment.Center,
            ) {
                val rating = ratings[chosen.key] ?: 0
                Column(
                    Modifier.padding(16.dp).widthIn(max = 420.dp).glass(backdrop, 30.dp).clickable(enabled = false) {}.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(chosen.key.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (star in 1..5) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.Button) {
                                        // Tapping the current rating again removes it.
                                        store.set(chosen.key, if (star == rating) 0 else star)
                                        ratings = store.all()
                                    }
                                    .semantics { contentDescription = "$star stars" }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(if (star <= rating) "★" else "☆", style = MaterialTheme.typography.headlineMedium, color = if (star <= rating) OptiqColors.Accent else Color.White)
                            }
                        }
                    }
                    Pill(
                        "Share",
                        {
                            val uri = Uri.parse(chosen.uri)
                            share(context, uri, context.contentResolver.getType(uri) ?: "*/*")
                        },
                        selected = true,
                    )
                }
            }
        }
    }
}

private fun openSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(item: LibraryItem, rating: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(Uri.parse(item.uri), Size(320, 320), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        Modifier
            .aspectRatio(1f)
            .background(OptiqColors.Surface)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Rate or share")
            .semantics { contentDescription = "${item.kind.title}, $rating stars" },
    ) {
        image?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (item.kind != Kind.PHOTO) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                if (item.kind == Kind.VIDEO) {
                    Icon(OptiqIcons.Video, contentDescription = null, tint = Color.White)
                } else {
                    Text("RAW", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
        }
        if (rating > 0) {
            Text(
                "★".repeat(rating),
                Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
        }
    }
}
