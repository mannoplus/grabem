package com.grabem.core.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * WorkManager foreground worker executing a single queued download item cleanly across
 * resolving, streaming, muxing, MediaStore saving, and Vault indexing.
 * Guards against Android 15/16 `dataSync` foreground service time-cap and BAL restrictions.
 */
@HiltWorker
class MediaDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val executor: MediaDownloadExecutor,
    private val notificationHelper: MediaDownloadNotificationHelper,
) : CoroutineWorker(appContext, workerParams) {

    private var foregroundPromotionBlocked = false

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val itemId = inputData.getString(KEY_ITEM_ID).orEmpty().ifBlank { id.toString() }
        val title = inputData.getString(KEY_TITLE).orEmpty()
        return notificationHelper.buildForegroundInfo(
            itemId = itemId,
            workId = id,
            title = title,
            stageText = "Preparing download",
            progressPercent = null,
        )
    }

    override suspend fun doWork(): Result {
        val itemId = inputData.getString(KEY_ITEM_ID)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing item_id input"))
        val title = inputData.getString(KEY_TITLE).orEmpty()

        trySetForegroundSafely(
            notificationHelper.buildForegroundInfo(
                itemId = itemId,
                workId = id,
                title = title,
                stageText = "Preparing download",
                progressPercent = null,
            ),
        )

        val outcome = executor.executeItem(
            itemId = itemId,
            runAttemptCount = runAttemptCount,
            isWorkerStopped = { isStopped },
            onNotify = { update ->
                trySetForegroundSafely(
                    notificationHelper.buildForegroundInfo(
                        itemId = itemId,
                        workId = id,
                        title = update.title,
                        stageText = update.stageText,
                        progressPercent = update.progressPercent,
                        speedBytesPerSec = update.speedBytesPerSec,
                    ),
                )
            },
        )

        return when (outcome) {
            is DownloadExecutionOutcome.Completed -> {
                notificationHelper.postDownloadCompletedNotification(
                    itemId = itemId,
                    entryId = outcome.vaultEntryId,
                    title = outcome.title.ifBlank { title },
                    filename = outcome.filename,
                )
                Result.success(
                    workDataOf(KEY_MEDIASTORE_URI to outcome.mediastoreUri),
                )
            }
            DownloadExecutionOutcome.StoppedPaused,
            DownloadExecutionOutcome.StoppedCancelled,
            -> Result.success()
            is DownloadExecutionOutcome.RetryableFailure -> Result.retry()
            is DownloadExecutionOutcome.PermanentFailure -> Result.failure(
                workDataOf(
                    KEY_ERROR to outcome.errorCode,
                    KEY_ERROR_MESSAGE to outcome.message,
                ),
            )
        }
    }

    private suspend fun trySetForegroundSafely(info: ForegroundInfo) {
        if (foregroundPromotionBlocked) return
        try {
            setForeground(info)
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                // Android 15/16 dataSync 6-hour cap or BAL restriction: keep WorkManager job alive without FGS crash
                foregroundPromotionBlocked = true
            } else if (e is SecurityException || e is IllegalStateException) {
                foregroundPromotionBlocked = true
            }
        }
    }

    companion object {
        const val KEY_ITEM_ID = "item_id"
        const val KEY_BATCH_ID = "batch_id"
        const val KEY_TITLE = "title"
        const val KEY_MEDIASTORE_URI = "mediastore_uri"
        const val KEY_ERROR = "error_code"
        const val KEY_ERROR_MESSAGE = "error_message"

        fun batchWorkTag(batchId: String): String = "grabem_batch_$batchId"
        fun itemUniqueWorkName(itemId: String): String = "grabem_item_$itemId"
    }
}
