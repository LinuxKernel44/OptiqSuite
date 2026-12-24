package io.github.linuxkernel44.optiq.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Where the update of one app stands. */
sealed interface Stage {
    data object Idle : Stage
    data object Waiting : Stage
    data class Downloading(val fraction: Float) : Stage

    /** Downloaded, and held back until the user asks: installing it closes the running app. */
    data object Ready : Stage
    data object Installing : Stage
    data object NeedsPermission : Stage
    data object NeedsConfirmation : Stage
    data class Failed(val message: String) : Stage
}

data class UpdateState(
    /** Published releases, newest first, as of the last check. */
    val releases: List<Release> = emptyList(),
    /** The installed version of each app; an app that is not installed is absent. */
    val installed: Map<SuiteApp, Version> = emptyMap(),
    val stages: Map<SuiteApp, Stage> = emptyMap(),
    val checking: Boolean = false,
    val checkedAt: Long = 0,
    val error: String? = null,
    val skipped: Version? = null,
    val checkAutomatically: Boolean = true,
    val notify: Boolean = false,
) {
    val latest: Release? get() = releases.firstOrNull()

    fun stage(app: SuiteApp): Stage = stages[app] ?: Stage.Idle

    /** True when [app] is installed and older than the latest release. */
    fun outdated(app: SuiteApp): Boolean {
        val release = latest ?: return false
        val current = installed[app] ?: return false
        return app in release.apps && current < release.version
    }

    /** The version worth pointing out: newer than an installed app, and not skipped. */
    val available: Version? get() = latest?.version?.takeIf { it != skipped && SuiteApp.entries.any(::outdated) }

    /** What changed for this phone: everything missed, or what the installed version brought. */
    val news: List<Release>
        get() {
            val oldest = installed.values.minOrNull() ?: return releases.take(1)
            return releases.filter { it.version > oldest }.ifEmpty { releases.filter { it.version == oldest } }
        }
}

/** Finds, downloads, checks and installs new releases. One per process. */
class Updater private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val cached = File(context.filesDir, "releases.json")
    private val downloads = File(context.cacheDir, "updates")
    private val checking = Mutex()

    private val queue = ArrayDeque<SuiteApp>()
    private var work: Job? = null
    private var session = -1
    private var committed = false
    private var confirmation: Intent? = null

    /** Set by the update screen while it is in front, so that Android's question can be shown. */
    var screenVisible = false

    private val mutableState = MutableStateFlow(
        UpdateState(
            releases = if (cached.isFile) parseReleases(cached.readText()) else emptyList(),
            installed = installedVersions(),
            checkedAt = preferences.getLong("checkedAt", 0),
            skipped = Version.parse(preferences.getString("skipped", null)),
            checkAutomatically = preferences.getBoolean("automatic", true),
            notify = preferences.getBoolean("notify", false),
        ),
    )
    val state = mutableState.asStateFlow()

    init {
        removeSpentDownloads()
    }

    /** Called when an app opens. */
    fun onAppStart() {
        refreshInstalled()
        UpdateJob.schedule(context, state.value.notify)
        val current = state.value
        if (current.checkAutomatically && System.currentTimeMillis() - current.checkedAt !in 0 until CHECK_EVERY_MS) check()
    }

    fun check() {
        scope.launch { checkNow() }
    }

    suspend fun checkNow() = checking.withLock {
        // Another process may have installed something since this one last looked.
        refreshInstalled()
        mutableState.update { it.copy(checking = true, error = null) }
        try {
            val releases = withContext(Dispatchers.IO) {
                val etag = preferences.getString("etag", null).takeIf { cached.isFile }
                val answer = GitHub.releases(etag)
                val body = answer.body
                if (body != null) {
                    cached.writeText(body)
                    preferences.edit().putString("etag", answer.etag).apply()
                }
                parseReleases(cached.readText())
            }
            val now = System.currentTimeMillis()
            preferences.edit().putLong("checkedAt", now).apply()
            mutableState.update { it.copy(releases = releases, checkedAt = now) }
            if (queue.isEmpty()) removeSpentDownloads()
        } catch (e: IOException) {
            Log.w(TAG, "Checking for updates failed", e)
            mutableState.update { it.copy(error = e.message ?: "Checking for updates failed.") }
        } finally {
            mutableState.update { it.copy(checking = false) }
        }
    }

    /** Updates or installs [apps] one after the other. The running app goes last: it closes. */
    fun update(apps: List<SuiteApp>) {
        // Android has the running app's update and can close it at any moment, forgetting the queue.
        if (committed && queue.firstOrNull()?.let(::isRunning) == true && state.value.stage(queue.first()) == Stage.Installing) return
        apps.forEach {
            if (it !in queue) {
                queue.addLast(it)
                setStage(it, Stage.Waiting)
            }
        }
        putRunningAppLast()
        startNext()
    }

    /** Installing the running app closes it, so it gives up its turn to whatever else is queued. */
    private fun putRunningAppLast() {
        val running = queue.find(::isRunning) ?: return
        if (queue.last() == running) return
        if (queue.first() == running) {
            // What it has downloaded so far is kept.
            work?.cancel()
            work = null
            abandon()
            setStage(running, Stage.Waiting)
        }
        queue.remove(running)
        queue.addLast(running)
    }

    private fun isRunning(app: SuiteApp) = app.packageName == context.packageName

    /** Back from another screen: permission may have been given, or apps installed or removed. */
    fun resume() {
        refreshInstalled()
        val app = queue.firstOrNull() ?: return
        if (state.value.stage(app) == Stage.NeedsPermission && mayInstall()) {
            setStage(app, Stage.Waiting)
            startNext()
        }
    }

    /** Opens the Android setting that lets this app install apps. */
    fun askPermission(from: Context) {
        from.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
    }

    /** Shows Android's own question again. */
    fun confirm(from: Context) {
        // Without clearing its task, Android can bring back the question of an attempt that was given up.
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        confirmation?.let { from.startActivity(Intent(it).addFlags(flags)) }
    }

    fun cancel(app: SuiteApp) {
        val current = queue.firstOrNull() == app
        queue.remove(app)
        setStage(app, Stage.Idle)
        if (!current) return
        work?.cancel()
        work = null
        abandon()
        startNext()
    }

    fun skip(version: Version) {
        preferences.edit().putString("skipped", version.toString()).apply()
        mutableState.update { it.copy(skipped = version) }
    }

    fun setCheckAutomatically(on: Boolean) {
        preferences.edit().putBoolean("automatic", on).apply()
        mutableState.update { it.copy(checkAutomatically = on) }
    }

    fun setNotify(on: Boolean) {
        preferences.edit().putBoolean("notify", on).apply()
        mutableState.update { it.copy(notify = on) }
        UpdateJob.schedule(context, on)
    }

    /** True the first time it is asked about a version, so that it is announced only once. */
    fun announce(version: Version, how: String): Boolean {
        val key = "announced.$how"
        if (preferences.getString(key, null) == version.toString()) return false
        preferences.edit().putString(key, version.toString()).apply()
        return true
    }

    private fun startNext() {
        val app = queue.firstOrNull() ?: return
        if (work?.isActive == true || session >= 0) return
        val release = state.value.latest
        val asset = release?.apps?.get(app)
        if (asset == null) {
            finish(app, Stage.Failed("There is no release of ${app.title} to install."))
            return
        }
        if (!mayInstall()) {
            setStage(app, Stage.NeedsPermission)
            return
        }
        work = scope.launch {
            try {
                setStage(app, Stage.Downloading(0f))
                val apk = withContext(Dispatchers.IO) {
                    fetch(app, release, asset).also { apk ->
                        refusalFor(context, apk, app)?.let {
                            apk.delete()
                            throw UpdateException(it)
                        }
                    }
                }
                if (heldBack(app)) return@launch
                setStage(app, Stage.Installing)
                // Noted before anything else can report, so that no other session's result is taken for this one's.
                val id = createSession(context, app, apk)
                session = id
                withContext(Dispatchers.IO) { writeSession(context, id, apk) }
                if (heldBack(app)) return@launch
                commitSession(context, app, id)
                committed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                fail(app, e, e.message ?: "The update failed.")
            } catch (e: SecurityException) {
                fail(app, e, "Android refused the installation.")
            } catch (e: IllegalStateException) {
                fail(app, e, "Android could not install the update.")
            }
        }
    }

    private fun CoroutineScope.fail(app: SuiteApp, cause: Exception, message: String) {
        // A cancelled download can still time out much later. It must not touch what runs by then.
        ensureActive()
        Log.w(TAG, "Updating ${app.title} failed", cause)
        abandon()
        finish(app, Stage.Failed(message))
    }

    /** The running app is only replaced while its update screen is in front, never behind the user's back. */
    private fun heldBack(app: SuiteApp): Boolean {
        if (!isRunning(app) || screenVisible) return false
        abandon()
        UpdateNotices.ready(context, app)
        finish(app, Stage.Ready)
        return true
    }

    /** Downloads the APK, unless it is already there, and checks it against its checksum. */
    private suspend fun fetch(app: SuiteApp, release: Release, asset: Asset): File {
        val name = "${app.title}-${release.version}.apk"
        val apk = File(downloads, name)
        val expected = asset.sha256
            ?: release.sumsUrl?.let { checksumIn(GitHub.text(it), name) }
            ?: throw UpdateException("This release has no checksum, so it was not installed.")
        if (apk.isFile && sha256(apk) == expected) return apk
        downloads.mkdirs()
        val part = File(downloads, "$name.part")
        if (downloads.usableSpace < asset.size * 3) throw UpdateException("Not enough free storage to update.")
        var shown = -1
        GitHub.download(asset.url, asset.size, part) { done ->
            val percent = (done * 100 / asset.size).toInt()
            if (percent != shown) {
                shown = percent
                mutableState.update { it.copy(stages = it.stages + (app to Stage.Downloading(percent / 100f))) }
            }
        }
        if (sha256(part) != expected) {
            part.delete()
            throw UpdateException("The download does not match its checksum. Try again.")
        }
        if (!part.renameTo(apk)) throw UpdateException("The download could not be saved.")
        return apk
    }

    internal fun onInstallResult(app: SuiteApp, session: Int, status: Int, confirm: Intent?) {
        // A session that was given up on still reports; that is no longer of interest.
        if (queue.firstOrNull() != app || session != this.session) return
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmation = confirm
                setStage(app, Stage.NeedsConfirmation)
                if (screenVisible) confirm(context) else UpdateNotices.confirm(context, app)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                refreshInstalled()
                removeSpentDownloads()
                finish(app, Stage.Idle)
            }
            else -> finish(app, Stage.Failed(failure(status)))
        }
    }

    private fun failure(status: Int) = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "The installation was canceled."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free storage to install."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "The phone blocked the installation."
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Another copy of this app is in the way. Uninstall it first."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This release does not run on this phone."
        else -> "Android could not install the update."
    }

    private fun finish(app: SuiteApp, stage: Stage) {
        queue.remove(app)
        session = -1
        committed = false
        confirmation = null
        work = null
        setStage(app, stage)
        startNext()
    }

    private fun abandon() {
        if (session >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(session) }
        session = -1
        committed = false
        confirmation = null
    }

    private fun mayInstall() = context.packageManager.canRequestPackageInstalls()

    private fun setStage(app: SuiteApp, stage: Stage) {
        mutableState.update { it.copy(stages = it.stages + (app to stage)) }
    }

    private fun refreshInstalled() {
        mutableState.update { it.copy(installed = installedVersions()) }
    }

    private fun installedVersions(): Map<SuiteApp, Version> = SuiteApp.entries.mapNotNull { app ->
        Version.parse(installedInfo(context, app.packageName)?.versionName)?.let { app to it }
    }.toMap()

    /** APKs that have been installed, or overtaken, are of no more use. */
    private fun removeSpentDownloads() {
        val installed = installedVersions()
        val latest = state.value.latest?.version
        downloads.listFiles()?.forEach { file ->
            val app = SuiteApp.entries.find { file.name.startsWith("${it.title}-") } ?: return@forEach
            val version = Version.parse(file.name.removePrefix("${app.title}-").substringBefore(".apk")) ?: return@forEach
            if (isSpent(version, installed[app], latest)) file.delete()
        }
    }

    companion object {
        private const val TAG = "OptiqUpdate"
        private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

        @SuppressLint("StaticFieldLeak") // It holds the application context only.
        private var instance: Updater? = null

        @Synchronized
        fun of(context: Context): Updater = instance ?: Updater(context.applicationContext).also { instance = it }
    }
}
