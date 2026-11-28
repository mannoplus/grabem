package com.grabem.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.grabem.app.share.DirectShareShortcutPublisher
import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.download.DownloadBatchAggregateCalculator
import com.grabem.core.data.download.MediaDownloadNotificationHelper
import com.grabem.core.domain.repository.OtaUpdateManager
import com.grabem.core.domain.update.AppUpdateRepository
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class GrabemApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var batchDao: DownloadBatchDao

    @Inject
    lateinit var itemDao: DownloadItemDao

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    @Inject
    lateinit var otaUpdateManager: OtaUpdateManager

    @Inject
    lateinit var appUpdateRepository: AppUpdateRepository

    @Inject
    lateinit var downloadNotificationHelper: MediaDownloadNotificationHelper

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        downloadNotificationHelper.ensureChannelCreated()
        DirectShareShortcutPublisher.publish(this)
        reconcileInterruptedWorkAsync()
        otaUpdateManager.schedulePeriodicUpdates()
        appUpdateRepository.schedulePeriodicChecks()
        appUpdateRepository.triggerThrottledLaunchCheck()
    }

    private fun reconcileInterruptedWorkAsync() {
        CoroutineScope(SupervisorJob() + ioDispatcher).launch {
            runCatching {
                otaUpdateManager.verifyActiveOrRollback()
                val interrupted = itemDao.getInFlightItems()
                if (interrupted.isNotEmpty()) {
                    itemDao.pauseAllInFlightItems()
                    interrupted.map { it.batchId }.distinct().forEach { batchId ->
                        DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batchId)
                    }
                }
                val cutoffMs = System.currentTimeMillis() - ORPHAN_CACHE_TTL_MS
                File(cacheDir, "ephemeral_cookies").listFiles()?.forEach { file ->
                    if (file.isFile && file.lastModified() < cutoffMs) {
                        file.delete()
                    }
                }
            }
        }
    }

    private companion object {
        const val ORPHAN_CACHE_TTL_MS = 2L * 60L * 60L * 1000L
    }
}
