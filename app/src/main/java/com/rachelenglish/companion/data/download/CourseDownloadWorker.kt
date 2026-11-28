package com.rachelenglish.companion.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.rachelenglish.companion.domain.DownloadTask
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class CourseDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = coroutineScope {
        val taskId = inputData.getString(TASK_ID) ?: return@coroutineScope Result.failure()
        val accountId = inputData.getString(ACCOUNT_ID) ?: return@coroutineScope Result.failure()
        val manager = (applicationContext as? DownloadHost)?.courseDownloads ?: return@coroutineScope Result.failure()
        withTimeout(30_000) { manager.repository.state.first { it.initialised } }
        if (manager.repository.state.value.library.accountId != accountId || !manager.repository.state.value.signedIn) {
            return@coroutineScope Result.failure()
        }
        setForeground(notification(manager.repository.state.value.local.downloads.find { it.id == taskId }))
        val notifications = launch {
            manager.repository.state.map { it.local.downloads.find { task -> task.id == taskId } }
                .distinctUntilChanged().collect { task -> if (task != null) setForeground(notification(task)) }
        }
        try {
            when (manager.perform(taskId, accountId, runAttemptCount)) {
                DownloadOutcome.COMPLETE, DownloadOutcome.STOPPED -> Result.success()
                DownloadOutcome.RETRY -> Result.retry()
                DownloadOutcome.FAILED -> Result.failure()
            }
        } finally {
            notifications.cancelAndJoin()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = notification(null)

    private fun notification(task: DownloadTask?): ForegroundInfo {
        val notifications = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Course downloads", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading course materials")
            .setContentText(task?.currentLabel?.takeIf { it.isNotBlank() } ?: "Preparing your selected materials")
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, task?.totalBytes?.takeIf { it > 0 }?.let { ((task.bytes.toDouble() / it) * 100).toInt().coerceIn(0, 100) } ?: 0, task?.totalBytes == null)
            .apply {
                applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let { intent ->
                    setContentIntent(PendingIntent.getActivity(applicationContext, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                }
            }
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(6000 + id.hashCode().and(0x7fff), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(6000 + id.hashCode().and(0x7fff), notification)
    }

    companion object {
        const val TASK_ID = "taskId"
        const val ACCOUNT_ID = "accountId"
        private const val CHANNEL = "academy-course-downloads"
    }
}
