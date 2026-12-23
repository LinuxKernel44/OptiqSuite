package io.github.linuxkernel44.optiq.editor.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.optiq.editor.photo.PhotoState
import io.github.linuxkernel44.optiq.editor.photo.PhotoViewModel
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.RoundButton
import io.github.linuxkernel44.optiq.ui.ToolButton

private val WISHES = listOf("Cinematic", "Warmer", "Golden hour", "Soft and airy", "Black and white", "More detail in the shadows")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiTool(model: PhotoViewModel, state: PhotoState, onModels: () -> Unit) {
    val ai = state.ai
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { model.refreshAi() }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.speak()
    }
    val speak = {
        focus.clearFocus()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            model.speak()
        } else {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val send = {
        focus.clearFocus()
        model.wish()
    }

    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("Auto grade", model::autoGrade, Modifier.fillMaxWidth(), selected = true, enabled = ai.busy == null, icon = OptiqIcons.Sparkle)

        ai.busy?.let { busy ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(busy, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge, color = OptiqColors.Accent)
                if (ai.listening) {
                    RoundButton(OptiqIcons.Stop, "Done speaking", speak, selected = true, color = OptiqColors.Accent, ink = OptiqColors.OnAccent)
                } else {
                    Pill("Cancel", model::cancelAi)
                }
            }
        }
        ai.reply?.let { reply ->
            Text(reply, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }

        if (ai.tier == null) {
            Text("Add an AI model to describe looks in your own words. Auto grade works without one.", style = MaterialTheme.typography.bodyMedium, color = Color.White)
            Pill("Get an AI model", onModels, icon = OptiqIcons.Sparkle)
        } else if (ai.busy == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(OptiqColors.Raised).padding(horizontal = 16.dp, vertical = 13.dp)) {
                    if (ai.wish.isEmpty()) Text("Describe the look", style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
                    BasicTextField(
                        ai.wish,
                        model::type,
                        Modifier.fillMaxWidth().semantics { contentDescription = "Describe the look" },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                    )
                }
                if (ai.voice) RoundButton(OptiqIcons.Mic, "Speak", speak, size = 46.dp)
                RoundButton(OptiqIcons.Send, "Apply", send, size = 46.dp, enabled = ai.wish.isNotBlank())
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WISHES.forEach { wish -> Pill(wish, { model.wish(wish) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Everything runs on your phone" + if (ai.voice) "." else ". Add the voice model to speak instead of typing.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = OptiqColors.Muted,
                )
                ToolButton(OptiqIcons.Sliders, "AI models", onModels)
            }
        }
    }
}
