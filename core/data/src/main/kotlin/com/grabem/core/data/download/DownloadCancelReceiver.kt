package com.grabem.core.data.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles "Cancel" notification actions directly from Android's foreground download notification.
 */
class DownloadCancelReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun batchDownloadOrchestrator(): BatchDownloadOrchestrator
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MediaDownloadNotificationHelper.ACTION_CANCEL_DOWNLOAD) return
        val itemId = intent.getStringExtra(MediaDownloadNotificationHelper.EXTRA_ITEM_ID).orEmpty()
        val workIdStr = intent.getStringExtra(MediaDownloadNotificationHelper.EXTRA_WORK_ID)

        if (!workIdStr.isNullOrBlank()) {
            runCatching {
                WorkManager.getInstance(context).cancelWorkById(UUID.fromString(workIdStr))
            }
        }
        if (itemId.isBlank()) return

        val pendingResult = goAsync()
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, ReceiverEntryPoint::class.java)
        }.getOrNull()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                entryPoint?.batchDownloadOrchestrator()?.cancelItem(itemId)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
