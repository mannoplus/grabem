package com.grabem.app.share

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Android 14–16+ Background Activity Launch (BAL) guard notifier.
 * Whenever [com.grabem.app.ShareReceiverActivity] finishes media extraction after losing
 * foreground focus or being dismissed, posts a high-priority notification whose PendingIntent
 * launches the resolved PiP or Grab'em Browser screen safely on tap.
 */
interface ShareFallbackNotifier {
    fun notifyReadyToOpen(
        title: String,
        subtitle: String,
        targetIntent: Intent,
    )
}

@Singleton
class AndroidShareFallbackNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : ShareFallbackNotifier {

    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun notifyReadyToOpen(
        title: String,
        subtitle: String,
        targetIntent: Intent,
    ) {
        ensureChannel()
        val notificationId = 70_000 + abs(System.nanoTime().toInt() % 10_000)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title.ifBlank { "Grab'em Media Ready" })
            .setContentText(subtitle)
            .setColor(IMPACT_ORANGE_ARGB)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            notificationManager.notify(notificationId, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Grab'em Shared Media Ready",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Tap to open extracted media in PiP or Grab'em Browser when backgrounded"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "grabem_share_fallback"
        private const val IMPACT_ORANGE_ARGB = 0xFFFF5E13.toInt()
    }
}
