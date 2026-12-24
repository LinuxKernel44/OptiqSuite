package io.github.linuxkernel44.optiq.update

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.optiq.ui.OptiqColors
import io.github.linuxkernel44.optiq.ui.OptiqIcons
import io.github.linuxkernel44.optiq.ui.Pill
import io.github.linuxkernel44.optiq.ui.ToolButton
import io.github.linuxkernel44.optiq.ui.liquid.LiquidToggle
import java.util.Locale

@Composable
internal fun UpdateScreen(updater: Updater, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by updater.state.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val backdrop = rememberLayerBackdrop()

    // Counts refusals: the switch has then moved while what it shows has not, so it is redrawn.
    var refused by remember { mutableIntStateOf(0) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        updater.setNotify(granted)
        if (!granted) refused++
    }
    val notificationsOff = !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    val setNotify = { on: Boolean ->
        if (on && notificationsOff && Build.VERSION.SDK_INT >= 33) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            updater.setNotify(on)
        }
    }

    val bar: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(OptiqIcons.Back, "Back", onBack)
            Text("Updates", style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
    }
    val status: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(headline(state), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            val detail = state.error ?: if (state.checking) "Asking GitHub" else "Last checked ${ago(state.checkedAt)}"
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (state.error != null) OptiqColors.Record else OptiqColors.Muted)
        }
    }
    val apps: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Nothing more can be started once the running app is being replaced.
            val closing = SuiteApp.entries.any { it.packageName == context.packageName && state.stage(it) == Stage.Installing }
            SuiteApp.entries.forEach { AppRow(it, state, updater, context, closing) }
            val outdated = SuiteApp.entries.filter { !closing && state.outdated(it) && state.stage(it).canStart }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (outdated.size > 1) Pill("Update both", { updater.update(outdated) }, selected = true)
                Pill(if (state.checking) "Checking" else "Check now", updater::check, enabled = !state.checking)
                val version = state.available
                if (version != null) Pill("Skip $version", { updater.skip(version) })
            }
            if (SuiteApp.entries.any(state::outdated) && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
                Note("You are on a metered connection, such as mobile data.")
            }
        }
    }
    val options: @Composable () -> Unit = {
        Column {
            Option("Check when the app opens", state.checkAutomatically, updater::setCheckAutomatically, backdrop)
            key(refused) { Option("Notify me about new versions", state.notify, setNotify, backdrop) }
            if (notificationsOff && (refused > 0 || state.notify)) {
                Note("Notifications are off for this app. You can allow them in Android settings.", Modifier.padding(horizontal = 8.dp))
            }
            Note("Versions come from the OptiqSuite releases on GitHub. No photos or personal details are sent; GitHub sees your IP address, as any website does.", Modifier.padding(horizontal = 8.dp))
        }
    }
    val news: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.news.forEach { release ->
                Text(
                    "What's new in ${release.version}",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                readableNotes(release.notes).forEach { line -> NoteText(line) }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(OptiqColors.Black)) {
        // What the glass of the switches looks through.
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(OptiqColors.Black))
        val frame = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp)
        if (landscape) {
            Row(frame, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(
                    Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    bar()
                    status()
                    apps()
                    options()
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) { news() }
            }
        } else {
            Column(
                frame.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                bar()
                status()
                apps()
                news()
                options()
            }
        }
    }
}

private val Stage.canStart get() = this == Stage.Idle || this == Stage.Ready || this is Stage.Failed

private fun headline(state: UpdateState): String {
    val version = state.latest?.version
    return when {
        version == null -> if (state.checking) "Checking" else "Not checked yet"
        SuiteApp.entries.any(state::outdated) -> "Version $version is available"
        else -> "You are up to date"
    }
}

private fun ago(time: Long): String {
    if (time <= 0) return "never"
    val minutes = (System.currentTimeMillis() - time) / 60_000
    fun count(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> count(minutes, "minute")
        minutes < 24 * 60 -> count(minutes / 60, "hour")
        else -> count(minutes / (24 * 60), "day")
    }
}

private fun megabytes(bytes: Long) = String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)

@Composable
private fun AppRow(app: SuiteApp, state: UpdateState, updater: Updater, context: Context, closing: Boolean) {
    val current = state.installed[app]
    val release = state.latest
    val asset = release?.apps?.get(app)
    val stage = state.stage(app)
    val running = app.packageName == context.packageName
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(OptiqColors.Surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(app.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                val line = when {
                    current == null -> if (asset == null) "Not installed" else "Not installed, ${megabytes(asset.size)}"
                    release != null && asset != null && state.outdated(app) -> "$current to ${release.version}, ${megabytes(asset.size)}"
                    else -> "Version $current"
                }
                Text(line, style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
            }
            when (stage) {
                Stage.Idle, is Stage.Failed -> when {
                    asset == null || closing -> {}
                    current == null -> Pill("Install", { updater.update(listOf(app)) })
                    state.outdated(app) -> Pill("Update", { updater.update(listOf(app)) }, selected = true)
                }
                Stage.NeedsPermission -> Pill("Allow installs", { updater.askPermission(context) }, selected = true)
                Stage.NeedsConfirmation -> Pill("Confirm", { updater.confirm(context) }, selected = true)
                Stage.Ready -> Pill("Install", { updater.update(listOf(app)) }, selected = true)
                else -> {}
            }
            if (!stage.canStart && stage != Stage.Installing) {
                Pill("Cancel", { updater.cancel(app) })
            }
        }
        when (stage) {
            is Stage.Downloading -> {
                ProgressLine(stage.fraction)
                Note("Downloading ${(stage.fraction * 100).toInt()}%")
            }
            Stage.Waiting -> Note("Waiting for its turn")
            Stage.Ready -> Note("Downloaded. ${app.title} closes while it installs.")
            Stage.Installing -> Note(if (running) "Installing. ${app.title} closes when it is done." else "Installing")
            Stage.NeedsPermission -> Note("Android needs your permission for this app to install updates.")
            Stage.NeedsConfirmation -> Note("Android asks you to confirm the installation.")
            is Stage.Failed -> Text(stage.message, style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Record)
            Stage.Idle -> {}
        }
    }
}

@Composable
private fun ProgressLine(fraction: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(OptiqColors.Raised)
            .semantics { contentDescription = "Download ${(fraction * 100).toInt()} percent" },
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(OptiqColors.Accent))
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = OptiqColors.Muted)
}

@Composable
private fun NoteText(line: NoteLine) {
    when {
        line.heading -> Text(line.text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
        line.bullet -> Row {
            Box(Modifier.padding(top = 8.dp, end = 10.dp).size(4.dp).clip(CircleShape).background(OptiqColors.Muted))
            Text(line.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
        }
        else -> Text(line.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
    }
}

@Composable
private fun Option(
    label: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    backdrop: com.kyant.backdrop.Backdrop,
) {
    val current by rememberUpdatedState(on)
    val latestChange by rememberUpdatedState(onChange)
    val selected = remember { { current } }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Color.White)
        Spacer(Modifier.width(12.dp))
        LiquidToggle(
            selected = selected,
            onSelect = { if (it != current) latestChange(it) },
            backdrop = backdrop,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}
