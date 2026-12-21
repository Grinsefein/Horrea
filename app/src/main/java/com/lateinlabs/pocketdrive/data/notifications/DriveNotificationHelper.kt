package com.lateinlabs.pocketdrive.data.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.ServerConfig

object DriveNotificationHelper {
    const val CHANNEL_SYNC_BACKUP = "pocketdrive_sync_backup"
    const val CHANNEL_SHARING = "pocketdrive_sharing"
    const val CHANNEL_STORAGE = "pocketdrive_storage"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_SYNC_BACKUP,
                    "Sync & Automatic Backup",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Uploads, background backups, and sync queue updates"
                },
                NotificationChannel(
                    CHANNEL_SHARING,
                    "Sharing & Guest Links",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Share link creation and file sharing confirmations"
                },
                NotificationChannel(
                    CHANNEL_STORAGE,
                    "Storage & Quota Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Storage quota warnings and cache release confirmations"
                }
            )
            manager.createNotificationChannels(channels)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifySyncCompleted(context: Context, config: ServerConfig, summary: String) {
        if (!config.notifySyncAndBackup) return
        postNotification(context, CHANNEL_SYNC_BACKUP, 1001, "Sync & Backup", summary)
    }

    fun notifySharingEvent(context: Context, config: ServerConfig, summary: String) {
        if (!config.notifySharingActivity) return
        postNotification(context, CHANNEL_SHARING, 1002, "Drive Sharing", summary)
    }

    fun notifyStorageEvent(context: Context, config: ServerConfig, summary: String) {
        if (!config.notifyStorageAlerts) return
        postNotification(context, CHANNEL_STORAGE, 1003, "Drive Storage", summary)
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .build()
            manager.notify(notificationId, notification)
        }
    }
}
