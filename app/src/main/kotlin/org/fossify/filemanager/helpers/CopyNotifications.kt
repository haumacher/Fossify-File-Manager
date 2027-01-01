package org.fossify.filemanager.helpers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.notificationManager
import org.fossify.commons.extensions.toast
import org.fossify.filemanager.R

/** Tells the user about the progress and the result of copying files. */
class CopyNotifications(private val context: Context, private val cancelIntent: PendingIntent) {
    companion object {
        const val PROGRESS_ID = 7301
        private const val FAILURE_ID = 7302
        // the same as used by the commons library
        private const val CHANNEL_ID = "Copy/Move"
        private const val PROGRESS_INTERVAL_MS = 500L
        private const val MAX_PROGRESS = 1000
        private const val MAX_SHOWN_FAILURES = 5
    }

    private val notificationManager = context.notificationManager
    private var lastProgressTime = 0L

    init {
        val name = context.getString(R.string.copying)
        val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW)
        notificationManager.createNotificationChannel(channel)
    }

    fun showProgress(progress: CopyProgress) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProgressTime >= PROGRESS_INTERVAL_MS) {
            lastProgressTime = now
            notificationManager.notify(PROGRESS_ID, getProgressNotification(progress))
        }
    }

    fun getProgressNotification(progress: CopyProgress?): Notification {
        val totalBytes = progress?.totalBytes ?: 0
        val current = if (progress != null && totalBytes > 0) progress.copiedBytes * MAX_PROGRESS / totalBytes else 0
        return getBuilder()
            .setContentTitle(context.getString(R.string.copying))
            .setContentText(progress?.fileName)
            .setProgress(MAX_PROGRESS, current.toInt().coerceAtMost(MAX_PROGRESS), totalBytes <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.cancel), cancelIntent)
            .build()
    }

    fun showResult(result: CopyResult) {
        val message = when {
            result.isCancelled -> context.getString(R.string.copying_cancelled)
            result.failures.isNotEmpty() -> {
                val id = if (result.copiedFiles > 0) R.string.copying_success_partial else R.string.copy_failed
                context.getString(id).also { showFailures(it, result.failures) }
            }

            result.skippedFiles > 0 -> {
                context.getString(R.string.copying_success_skipped, result.copiedFiles, result.skippedFiles)
            }

            result.copiedFiles == 1 -> context.getString(R.string.copying_success_one)
            else -> context.getString(R.string.copying_success)
        }
        context.toast(message)
    }

    private fun showFailures(title: String, failures: List<CopyFailure>) {
        val details = failures
            .take(MAX_SHOWN_FAILURES)
            .joinToString("\n") { if (it.name.isEmpty()) it.reason else "${it.name}: ${it.reason}" }
        val notification = getBuilder()
            .setContentTitle(title)
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setAutoCancel(true)
            .build()
        notificationManager.notify(FAILURE_ID, notification)
    }

    private fun getBuilder(): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(R.drawable.ic_copy_vector)
    }
}
