package com.example.workers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import com.example.R
import java.util.UUID

object NotificationHelper {
    const val CHANNEL_SYNC = "driveshelf_sync"
    const val CHANNEL_METADATA = "driveshelf_metadata"
    const val CHANNEL_DOWNLOADS = "driveshelf_downloads"

    const val NOTIF_ID_SYNC = 1001
    const val NOTIF_ID_METADATA = 1002
    const val NOTIF_ID_BOOK_BATCH = 1003
    const val NOTIF_ID_COMIC_BATCH = 1004
    const val NOTIF_ID_DOWNLOAD_BASE = 2000

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(
                CHANNEL_SYNC,
                context.getString(R.string.notif_channel_sync_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_sync_desc)
            },
            NotificationChannel(
                CHANNEL_METADATA,
                context.getString(R.string.notif_channel_metadata_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_metadata_desc)
            },
            NotificationChannel(
                CHANNEL_DOWNLOADS,
                context.getString(R.string.notif_channel_downloads_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_downloads_desc)
            }
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun buildDataSyncForegroundInfo(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        content: String,
        workId: UUID,
        progress: Int = 0,
        max: Int = 0,
        indeterminate: Boolean = true
    ): ForegroundInfo {
        ensureChannels(context)
        val cancelIntent = WorkManager.getInstance(context).createCancelPendingIntent(workId)
        val notification: Notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, indeterminate)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.action_cancel),
                cancelIntent
            )
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}
