package io.github.linuxkernel44.optiq.editor.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.ai.ModelCatalog
import io.github.linuxkernel44.optiq.editor.ai.ModelsViewModel
import io.github.linuxkernel44.optiq.editor.ai.PackState
import io.github.linuxkernel44.optiq.editor.ai.gigabytes
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.glass
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import io.github.linuxkernel44.optiq.ui.ToolButton

/** Where the on-device AI models are downloaded, imported, chosen and removed. */
@Composable
fun ModelsScreen(onBack: () -> Unit) {
    val model: ModelsViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(5000)
            model.consumeMessage()
        }
    }
    var askMetered by remember { mutableStateOf<PackState?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.import(uris)
    }

    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) { Background(neutral = false) }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolButton(OptiqIcons.Back, "Back", onBack)
                Text("AI models", style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
            Text(
                "The AI runs on this phone: nothing you shoot or say is sent anywhere. ${gigabytes(state.freeBytes)} of storage free.",
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = OptiqColors.Muted,
            )
            // Side by side on a phone held sideways or a tablet.
            LazyVerticalStaggeredGrid(
                StaggeredGridCells.Adaptive(300.dp),
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalItemSpacing = 10.dp,
            ) {
                items(state.packs, key = { it.pack.id }) { item ->
                    val tight = item.pack.id == ModelCatalog.MAX.id && state.memoryGigabytes < 12
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.pack.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Text(gigabytes(item.pack.bytes), style = MaterialTheme.typography.labelLarge, color = OptiqColors.Muted)
                        }
                        Text("${item.pack.summary} License: ${item.pack.license}.", style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
                        if (tight && !item.installed) {
                            Text("This phone has ${state.memoryGigabytes} GB: this model may not fit in memory.", style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Accent)
                        }
                        when {
                            item.installed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (item.pack.id == ModelCatalog.VOICE.id) {
                                    Pill("Installed", {}, selected = true, enabled = false)
                                } else {
                                    Pill(if (state.active == item.pack.id) "In use" else "Use", { model.use(item.pack.id) }, selected = state.active == item.pack.id)
                                }
                                Pill("Delete", { model.delete(item.pack) })
                            }

                            item.downloading -> {
                                LinearProgressIndicator(
                                    progress = { item.downloaded.toFloat() / item.pack.bytes },
                                    Modifier.fillMaxWidth(),
                                    color = OptiqColors.Accent,
                                )
                                Text(
                                    when {
                                        item.verifying -> "Checking the file"
                                        item.waiting -> "Waiting for the network"
                                        else -> "${gigabytes(item.downloaded)} of ${gigabytes(item.pack.bytes)}. You can leave this screen."
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                                Pill("Cancel", { model.cancel(item.pack) })
                            }

                            else -> Pill("Download", { if (model.metered()) askMetered = item else model.download(item.pack, allowMetered = false) }, selected = true)
                        }
                    }
                }
                item {
                    Card {
                        Text("Your own files", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        Text(
                            "Import the files above if you already have them, or another vision model as two GGUF files: the model and its mmproj file.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OptiqColors.Muted,
                        )
                        val importing = state.importing
                        if (importing != null) {
                            LinearProgressIndicator(progress = { importing }, Modifier.fillMaxWidth(), color = OptiqColors.Accent)
                        } else {
                            Pill("Import files", { picker.launch(arrayOf("*/*")) })
                        }
                        if (state.custom) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(if (state.active == ModelCatalog.CUSTOM) "In use" else "Use mine", { model.use(ModelCatalog.CUSTOM) }, selected = state.active == ModelCatalog.CUSTOM)
                                Pill("Delete", model::deleteCustom)
                            }
                        }
                    }
                }
            }
        }

        askMetered?.let { item ->
            BackHandler { askMetered = null }
            Box(Modifier.fillMaxSize().glass(backdrop, 0.dp, OptiqColors.Black.copy(alpha = 0.7f)))
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 380.dp).glass(backdrop, 32.dp, OptiqColors.Surface.copy(alpha = 0.97f)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Use mobile data?", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("This connection is metered and the download is ${gigabytes(item.pack.bytes)}.", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Wait for Wi-Fi", { askMetered = null; model.download(item.pack, allowMetered = false) }, selected = true)
                    Pill("Download now", { askMetered = null; model.download(item.pack, allowMetered = true) })
                }
            }
        }
        state.message?.let { Toast(it, backdrop) }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(OptiqColors.Surface).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)
