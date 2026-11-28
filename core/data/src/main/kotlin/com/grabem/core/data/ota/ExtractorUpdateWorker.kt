package com.grabem.core.data.ota

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.grabem.core.domain.repository.OtaUpdateManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Periodic 24-hour background worker (Wi-Fi + Battery-Not-Low) checking and staging pure-Python
 * extractor wheel updates via [OtaUpdateManager].
 */
@HiltWorker
class ExtractorUpdateWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val otaUpdateManager: OtaUpdateManager,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val result = otaUpdateManager.applyAvailableUpdates(manualTrigger = false)
        return if (result.isSuccess) Result.success() else Result.retry()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "grabem_ota_extractor_update"
    }
}
