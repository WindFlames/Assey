package io.savant.assey.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.savant.assey.MainActivity
import io.savant.assey.R
import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus

object Notifications {

    const val CHANNEL_ID = "assay_tasks"
    const val NOTIFICATION_ID = 0x4153

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun build(context: Context, task: TaskRecord, queued: Int = 0): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_OPEN_TASK, task.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            context,
            2,
            Intent(context, TaskService::class.java).apply {
                action = TaskService.ACTION_CANCEL
                putExtra(TaskService.EXTRA_TASK_ID, task.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(
                "Assey · " + task.displayStatus(
                    context.getString(task.status.labelRes),
                    context.getString(R.string.status_translating)
                )
            )
            .setContentText(contentText(context, task, queued))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(contentText(context, task, queued))
            )
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(task.isRunning)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (task.isRunning) {
            builder.addAction(0, context.getString(R.string.action_cancel), cancelIntent)
            val fraction = task.progressFraction
            if (task.status == TaskStatus.TRANSLATING && task.pagesTotal > 0) {
                builder.setProgress(task.pagesTotal, task.pagesDone, false)
            } else if (fraction != null) {
                builder.setProgress(1000, (fraction * 1000).toInt(), false)
            } else {
                builder.setProgress(0, 0, true)
            }
        }
        return builder.build()
    }

    fun update(context: Context, task: TaskRecord, queued: Int = 0) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, build(context, task, queued))
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(NOTIFICATION_ID)
    }

    /** 「任务进度 · 还有 N 个排队」——多选导入时用户能在通知栏看到总量。 */
    private fun contentText(context: Context, task: TaskRecord, queued: Int): String {
        val builder = StringBuilder()
        if (task.stageLabel.isNotBlank()) builder.append(task.stageLabel)
        if (task.pagesTotal > 0) {
            if (builder.isNotEmpty()) builder.append(" · ")
            builder.append(context.getString(R.string.notif_pages, task.pagesDone, task.pagesTotal))
        } else if (task.bytesTotal > 0 && task.status == TaskStatus.UPLOADING) {
            if (builder.isNotEmpty()) builder.append(" · ")
            builder.append("${task.bytesDone * 100 / task.bytesTotal}%")
        }
        if (builder.isEmpty()) builder.append(task.title)
        if (queued > 0) builder.append(context.getString(R.string.notif_queued, queued))
        return builder.toString()
    }

    fun fallback(context: Context, title: String, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
}
