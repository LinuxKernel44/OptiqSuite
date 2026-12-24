package io.github.linuxkernel44.optiq.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import java.io.File

/** Opens a session for a checked APK. Once it is committed, the result arrives at [InstallReceiver]. */
internal fun createSession(context: Context, app: SuiteApp, apk: File): Int {
    val installer = context.packageManager.packageInstaller
    // Sessions left over from attempts that were never finished.
    installer.mySessions.filter { it.appPackageName == app.packageName }.forEach {
        runCatching { installer.abandonSession(it.sessionId) }
    }
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(app.packageName)
        setSize(apk.length())
        // Android may then skip the question, for an app that installed the last version itself.
        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }
    return installer.createSession(params)
}

/** Copies the APK into the session. This takes a moment. */
internal fun writeSession(context: Context, id: Int, apk: File) {
    context.packageManager.packageInstaller.openSession(id).use { session ->
        session.openWrite("base.apk", 0, apk.length()).use { output ->
            apk.inputStream().use { it.copyTo(output) }
            session.fsync(output)
        }
    }
}

/** Hands the session over to Android. */
internal fun commitSession(context: Context, app: SuiteApp, id: Int) {
    // Mutable, because Android writes the outcome into it. It names our receiver only.
    val result = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, InstallReceiver::class.java).putExtra(EXTRA_PACKAGE, app.packageName),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    context.packageManager.packageInstaller.openSession(id).use { it.commit(result.intentSender) }
}

private const val EXTRA_PACKAGE = "optiq.package"

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = SuiteApp.of(intent.getStringExtra(EXTRA_PACKAGE)) ?: return
        Updater.of(context).onInstallResult(
            app = app,
            session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
            status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
            confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java),
        )
    }
}
