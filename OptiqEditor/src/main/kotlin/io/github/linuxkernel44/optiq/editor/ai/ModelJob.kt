package io.github.linuxkernel44.optiq.editor.ai

import android.app.DownloadManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Checks and keeps a model that finished downloading while its screen was closed. It is a job
 * because hashing gigabytes takes longer than a broadcast receiver is allowed to run.
 */
class ModelJob : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val downloads = ModelDownloads(applicationContext)
            try {
                downloads.update { _, _ -> }
            } catch (e: IOException) {
                Log.w("OptiqEditor", "A model download failed", e)
                downloads.rememberFailure(e.message ?: "The download failed")
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return true
    }

    companion object {
        /** Each download has its own [id]: scheduling one id twice would stop the first. */
        fun schedule(context: Context, id: Int) {
            val job = JobInfo.Builder(id, ComponentName(context, ModelJob::class.java)).setExpedited(true).build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}

class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        ModelJob.schedule(context, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, 0).toInt())
    }
}
