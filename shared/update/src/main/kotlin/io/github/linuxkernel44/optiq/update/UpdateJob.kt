package io.github.linuxkernel44.optiq.update

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/** Looks for a new release once a day, when asked to tell about them. */
class UpdateJob : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val updater = Updater.of(applicationContext)
            updater.checkNow()
            val version = updater.state.value.available
            if (version != null && updater.announce(version, "notification")) UpdateNotices.available(applicationContext, version)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return true
    }

    companion object {
        // Far from the small numbers OptiqEditor uses for its model downloads.
        private const val ID = 0x55504454

        fun schedule(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!on) {
                scheduler.cancel(ID)
            } else if (scheduler.getPendingJob(ID) == null) {
                scheduler.schedule(
                    JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java))
                        .setPeriodic(24 * 60 * 60 * 1000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}

internal object UpdateNotices {
    private const val CHANNEL = "updates"

    fun available(context: Context, version: Version) =
        show(context, 1, "Optiq Suite $version is available", "Tap to see what changed and update.")

    fun ready(context: Context, app: SuiteApp) =
        show(context, 2, "${app.title} is ready to update", "Tap to install it. The app closes while it updates.")

    fun confirm(context: Context, app: SuiteApp) =
        show(context, 2, "Finish updating ${app.title}", "Android is waiting for you to confirm.")

    @SuppressLint("MissingPermission") // Nothing is shown unless notifications are allowed.
    private fun show(context: Context, id: Int, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, UpdateActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
    }
}
