package com.grabem.core.data.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.grabem.core.domain.update.AppReleaseInfo
import com.grabem.core.domain.update.AppUpdateRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers the `grabem_app_updates` notification channel and posts rich Android notifications
 * when a newer GitHub Release APK is available.
 */
@Singleton
class AppUpdateNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    fun ensureChannelCreated() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when a new Grab'em GitHub release APK is available"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyUpdateAvailable(release: AppReleaseInfo): Boolean {
        ensureChannelCreated()
        if (!hasNotificationPermission()) return false

        val launchIntent = buildOpenUpdateIntent(autoStartDownload = false)
        val openPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_UPDATE,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val updateNowIntent = buildOpenUpdateIntent(autoStartDownload = true)
        val updateNowPending = PendingIntent.getActivity(
            context,
            REQ_UPDATE_NOW,
            updateNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val githubPending = if (release.htmlUrl.isNotBlank()) {
            PendingIntent.getActivity(
                context,
                REQ_VIEW_GITHUB,
                Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            null
        }

        val sizeLabel = formatBytes(release.apkSizeBytes)
        val summaryLine = buildString {
            append(release.releaseNotes.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "New release available")
            if (sizeLabel.isNotBlank()) append(" ($sizeLabel)")
        }
        val bigText = buildString {
            append(release.releaseNotes.take(450))
            if (sizeLabel.isNotBlank()) {
                append("\n\nAPK Size: $sizeLabel")
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Grab'em Update Available (v${release.versionName})")
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setColor(IMPACT_ORANGE_ARGB)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                android.R.drawable.stat_sys_download,
                "Update Now",
                updateNowPending,
            )

        if (githubPending != null) {
            builder.addAction(
                android.R.drawable.ic_menu_info_details,
                "View on GitHub",
                githubPending,
            )
        }

        return runCatching {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
            true
        }.getOrDefault(false)
    }

    private fun buildOpenUpdateIntent(autoStartDownload: Boolean): Intent {
        val base = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(AppUpdateRepository.ACTION_OPEN_APP_UPDATE).setPackage(context.packageName)
        return base.apply {
            action = AppUpdateRepository.ACTION_OPEN_APP_UPDATE
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AppUpdateRepository.EXTRA_AUTO_START_DOWNLOAD, autoStartDownload)
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    companion object {
        const val CHANNEL_ID = "grabem_app_updates"
        private const val NOTIFICATION_ID = 79_001
        private const val REQ_OPEN_UPDATE = 79_101
        private const val REQ_UPDATE_NOW = 79_102
        private const val REQ_VIEW_GITHUB = 79_103
        private const val IMPACT_ORANGE_ARGB = 0xFFFF5E13.toInt()
    }
}
