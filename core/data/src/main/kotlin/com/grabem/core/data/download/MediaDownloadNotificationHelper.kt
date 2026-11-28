package com.grabem.core.data.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class MediaDownloadNotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    fun ensureChannelCreated() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activeChannel = NotificationChannel(
                CHANNEL_ID,
                "Grab'em Active Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Live progress notifications for queued downloads and muxing"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                COMPLETION_CHANNEL_ID,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts when downloaded media is saved to your Gallery and Vault"
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(activeChannel)
            notificationManager.createNotificationChannel(completeChannel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Posts a dismissible completion notification only after media is confirmed saved to storage
     * and indexed in the Vault. Never includes private URLs, tokens, or credentials.
     */
    fun postDownloadCompletedNotification(
        itemId: String,
        entryId: String,
        title: String,
        filename: String,
    ): Boolean {
        ensureChannelCreated()
        if (!hasNotificationPermission()) return false

        val notificationId = completionNotificationIdFor(itemId)
        val safeBody = sanitizeDisplayText(filename, title)

        val launchIntent = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(ACTION_OPEN_VAULT_ITEM).setPackage(context.packageName)).apply {
            action = ACTION_OPEN_VAULT_ITEM
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_VAULT_ENTRY_ID, entryId)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val smallIconRes = context.applicationInfo.icon.takeIf { it != 0 }
            ?: android.R.drawable.stat_sys_download_done

        val notification = NotificationCompat.Builder(context, COMPLETION_CHANNEL_ID)
            .setSmallIcon(smallIconRes)
            .setContentTitle("Download Complete")
            .setContentText(safeBody)
            .setColor(ACCENT_IMPACT_ORANGE)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        return runCatching {
            notificationManager.notify(notificationId, notification)
            true
        }.getOrDefault(false)
    }

    fun buildForegroundInfo(
        itemId: String,
        workId: UUID,
        title: String,
        stageText: String,
        progressPercent: Int?,
        speedBytesPerSec: Float = 0f,
    ): ForegroundInfo {
        ensureChannelCreated()
        val notificationId = notificationIdFor(itemId)

        val cancelIntent = Intent(context, DownloadCancelReceiver::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_ITEM_ID, itemId)
            putExtra(EXTRA_WORK_ID, workId.toString())
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val detailLine = buildString {
            append(stageText)
            if (progressPercent != null) {
                append(" · $progressPercent%")
            }
            if (speedBytesPerSec > 1024f) {
                val mbPerSec = speedBytesPerSec / (1024f * 1024f)
                if (mbPerSec >= 0.1f) {
                    append(String.format(Locale.US, " · %.1f MB/s", mbPerSec))
                } else {
                    val kbPerSec = speedBytesPerSec / 1024f
                    append(String.format(Locale.US, " · %.0f KB/s", kbPerSec))
                }
            }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title.ifBlank { "Grab'em Download" })
            .setContentText(detailLine)
            .setColor(ACCENT_IMPACT_ORANGE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (progressPercent ?: 0).coerceIn(0, 100), progressPercent == null)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Cancel",
                cancelPendingIntent,
            )
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    fun notificationIdFor(itemId: String): Int =
        10_000 + abs(itemId.hashCode() % 50_000)

    fun completionNotificationIdFor(itemId: String): Int =
        60_000 + abs(itemId.hashCode() % 30_000)

    internal fun sanitizeDisplayText(filename: String, title: String): String {
        val candidate = title.trim().ifBlank { filename.trim() }
        // Never surface raw URLs or query-string tokens in system notifications
        return if (candidate.isBlank() ||
            candidate.contains("://") ||
            candidate.contains("?") && candidate.contains("=")
        ) {
            filename.substringAfterLast('/').substringBefore('?').ifBlank { "Saved to Grab'em Vault" }
        } else {
            candidate.take(96)
        }
    }

    companion object {
        const val CHANNEL_ID = "grabem_downloads"
        const val COMPLETION_CHANNEL_ID = "grabem_downloads_complete"
        const val ACTION_CANCEL_DOWNLOAD = "com.grabem.action.CANCEL_DOWNLOAD"
        const val ACTION_OPEN_VAULT_ITEM = "com.grabem.app.action.OPEN_VAULT_ITEM"
        const val EXTRA_VAULT_ENTRY_ID = "extra_vault_entry_id"
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_WORK_ID = "extra_work_id"
        private const val ACCENT_IMPACT_ORANGE = 0xFFFF5E13.toInt()
    }
}
