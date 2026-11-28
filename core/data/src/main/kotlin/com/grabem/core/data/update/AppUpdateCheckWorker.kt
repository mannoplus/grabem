package com.grabem.core.data.update

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.update.AppUpdateCheckResult
import com.grabem.core.domain.update.AppUpdateRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * Periodic WorkManager task checking GitHub Releases (`mannoplus/grabem`) every 12 hours
 * and firing a deduplicated Android notification when a newer APK version is published.
 */
@HiltWorker
class AppUpdateCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val updateRepository: AppUpdateRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val notifier: AppUpdateNotifier,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = preferencesRepository.preferences.first()
        if (!prefs.autoCheckAppUpdates) return Result.success()

        return when (val result = updateRepository.checkForUpdate(force = false)) {
            is AppUpdateCheckResult.UpdateAvailable -> {
                val latestVersion = result.release.versionName
                if (shouldNotifyForRelease(
                        latestVersion = latestVersion,
                        lastNotifiedVersion = prefs.lastNotifiedAppVersion,
                        autoCheckEnabled = prefs.autoCheckAppUpdates,
                    )
                ) {
                    val posted = notifier.notifyUpdateAvailable(result.release)
                    if (posted) {
                        preferencesRepository.setLastNotifiedAppVersion(latestVersion)
                    }
                }
                Result.success()
            }
            is AppUpdateCheckResult.UpToDate -> Result.success()
            is AppUpdateCheckResult.Error -> {
                if (result.isRateLimited) Result.success() else Result.retry()
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "grabem_app_update_periodic_check"

        fun shouldNotifyForRelease(
            latestVersion: String,
            lastNotifiedVersion: String,
            autoCheckEnabled: Boolean,
        ): Boolean {
            if (!autoCheckEnabled) return false
            if (latestVersion.isBlank()) return false
            return !latestVersion.trim().equals(lastNotifiedVersion.trim(), ignoreCase = true)
        }
    }
}
