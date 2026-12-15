package com.grabem.core.data.download

import android.content.Context
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.BulkDownloadWarning
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Coordinates grouped batch/carousel persistence + WorkManager scheduling + pause/resume/cancel/retry.
 * Emits [bulkWarnings] when a user starts a bulk profile download while signed in with Cookie Vault.
 */
@Singleton
class BatchDownloadOrchestratorImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: GrabEmDatabase,
    private val batchDao: DownloadBatchDao,
    private val itemDao: DownloadItemDao,
    private val workManager: WorkManager,
    private val cookieVaultRepository: CookieVaultRepository,
    private val preferencesRepository: UserPreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : BatchDownloadOrchestrator {

    private val _bulkWarnings = MutableSharedFlow<BulkDownloadWarning>(extraBufferCapacity = 8)
    override val bulkWarnings: SharedFlow<BulkDownloadWarning> = _bulkWarnings.asSharedFlow()

    override fun detectBulkProfileUrl(url: String, itemCount: Int): Boolean {
        if (itemCount >= BULK_ITEM_THRESHOLD) return true
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        val path = uri.path?.lowercase(Locale.US).orEmpty().trimEnd('/')
        if (path.isBlank() || path == "/") return false

        val segments = path.split('/').filter { it.isNotBlank() }
        return when {
            "instagram.com" in host -> {
                val root = segments.firstOrNull().orEmpty()
                root !in setOf("p", "reel", "reels", "tv", "stories", "explore") && segments.size <= 2
            }
            "tiktok.com" in host -> {
                segments.size == 1 && segments.first().startsWith("@")
            }
            "x.com" in host || "twitter.com" in host -> {
                "/status/" !in path && "/i/" !in path && segments.size == 1
            }
            "reddit.com" in host -> {
                "/comments/" !in path && (segments.firstOrNull() in setOf("r", "user", "u"))
            }
            "threads.net" in host || "threads.com" in host -> {
                "/post/" !in path && segments.size == 1 && segments.first().startsWith("@")
            }
            "bsky.app" in host -> {
                "/post/" !in path && path.startsWith("/profile/")
            }
            else -> false
        }
    }

    override suspend fun enqueueBatch(request: EnqueueBatchRequest): Result<EnqueueBatchOutcome> =
        withContext(ioDispatcher) {
            runCatching {
                require(request.items.isNotEmpty()) { "Cannot enqueue empty download batch" }

                val isAuthed = cookieVaultRepository.getSession(request.platform)?.isAuthenticated == true
                val isBulk = request.isBulkProfileOrFeed ||
                    detectBulkProfileUrl(request.sourceUrl, request.items.size)

                if (isAuthed && isBulk && !request.bypassCookieWarning) {
                    val warning = BulkDownloadWarning(
                        platform = request.platform,
                        itemCount = request.items.size,
                        sourceUrl = request.sourceUrl,
                        message = "Personal ${request.platform.displayName} cookie session is active. " +
                            "Bulk grabbing ${request.items.size} item(s) may trigger rate limits or account checkpoints.",
                    )
                    _bulkWarnings.tryEmit(warning)
                    return@runCatching EnqueueBatchOutcome.RequiresCookieSafetyConfirmation(warning)
                }

                val now = System.currentTimeMillis()
                val batchId = "batch_${UUID.randomUUID()}"
                val prefs = preferencesRepository.preferences.first()
                val batchEntity = DownloadBatchEntity(
                    batchId = batchId,
                    sourceUrl = request.sourceUrl,
                    platform = request.platform,
                    title = request.title,
                    author = request.author,
                    thumbnailUrl = request.thumbnailUrl,
                    totalItems = request.items.size,
                    completedItems = 0,
                    status = BatchStatus.QUEUED,
                    createdAt = now,
                    updatedAt = now,
                )

                val itemEntities = request.items.mapIndexed { idx, spec ->
                    DownloadItemEntity(
                        itemId = "item_${UUID.randomUUID()}",
                        batchId = batchId,
                        itemIndex = spec.itemIndex,
                        mediaType = spec.mediaType,
                        engineUsed = spec.engineUsed,
                        formatId = spec.formatId,
                        qualityLabel = spec.qualityLabel,
                        mimeType = spec.mimeType,
                        targetUrl = spec.targetUrl,
                        requestHeaders = spec.headers,
                        fileSizeBytes = spec.estimatedBytes,
                        downloadedBytes = 0L,
                        progressPercent = 0f,
                        status = ItemStatus.QUEUED,
                        localFilename = spec.filename,
                        createdAt = now + idx,
                    )
                }

                val workRequests = itemEntities.map { item ->
                    val work = buildWorkRequest(
                        itemId = item.itemId,
                        batchId = batchId,
                        title = request.title,
                        wifiOnly = prefs.wifiOnlyDownloads,
                    )
                    item.copy(workManagerId = work.id.toString()) to work
                }

                database.withTransaction {
                    batchDao.upsertBatch(batchEntity)
                    itemDao.upsertItems(workRequests.map { it.first })
                }

                workRequests.forEach { (entity, workRequest) ->
                    workManager.enqueueUniqueWork(
                        MediaDownloadWorker.itemUniqueWorkName(entity.itemId),
                        ExistingWorkPolicy.REPLACE,
                        workRequest,
                    )
                }

                EnqueueBatchOutcome.Enqueued(
                    batchId = batchId,
                    itemIds = workRequests.map { it.first.itemId },
                )
            }
        }

    override suspend fun pauseBatch(batchId: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val items = itemDao.getItemsForBatch(batchId)
            val pausable = items.filter {
                it.status != ItemStatus.COMPLETED && it.status != ItemStatus.CANCELLED && it.status != ItemStatus.FAILED
            }
            pausable.forEach { item ->
                itemDao.updateStatus(item.itemId, ItemStatus.PAUSED)
                cancelWorkForItem(item)
            }
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batchId)
            Unit
        }
    }

    override suspend fun resumeBatch(batchId: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val batch = batchDao.getBatchById(batchId) ?: error("Batch $batchId not found")
            val prefs = preferencesRepository.preferences.first()
            val pausedItems = itemDao.getItemsForBatch(batchId)
                .filter { it.status == ItemStatus.PAUSED }

            pausedItems.forEach { item ->
                val work = buildWorkRequest(
                    itemId = item.itemId,
                    batchId = batchId,
                    title = batch.title,
                    wifiOnly = prefs.wifiOnlyDownloads,
                )
                itemDao.updateStatusAndWorkId(item.itemId, ItemStatus.QUEUED, work.id.toString())
                workManager.enqueueUniqueWork(
                    MediaDownloadWorker.itemUniqueWorkName(item.itemId),
                    ExistingWorkPolicy.REPLACE,
                    work,
                )
            }
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batchId)
            Unit
        }
    }

    override suspend fun cancelBatch(batchId: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            workManager.cancelAllWorkByTag(MediaDownloadWorker.batchWorkTag(batchId))
            val items = itemDao.getItemsForBatch(batchId)
            items.filter { it.status != ItemStatus.COMPLETED }.forEach { item ->
                itemDao.updateStatus(item.itemId, ItemStatus.CANCELLED)
                MediaDownloadExecutor.tempDirForItem(context, item.itemId).deleteRecursively()
            }
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batchId)
            Unit
        }
    }

    override suspend fun retryFailedOnly(batchId: String): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            val batch = batchDao.getBatchById(batchId) ?: error("Batch $batchId not found")
            val prefs = preferencesRepository.preferences.first()
            val failedItems = itemDao.getItemsForBatch(batchId)
                .filter { it.status == ItemStatus.FAILED }

            failedItems.forEach { item ->
                val work = buildWorkRequest(
                    itemId = item.itemId,
                    batchId = batchId,
                    title = batch.title,
                    wifiOnly = prefs.wifiOnlyDownloads,
                )
                itemDao.updateStatusAndWorkId(item.itemId, ItemStatus.QUEUED, work.id.toString())
                workManager.enqueueUniqueWork(
                    MediaDownloadWorker.itemUniqueWorkName(item.itemId),
                    ExistingWorkPolicy.REPLACE,
                    work,
                )
            }
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batchId)
            failedItems.size
        }
    }

    override suspend fun pauseItem(itemId: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val item = itemDao.getItemById(itemId) ?: return@runCatching
            if (item.status != ItemStatus.COMPLETED && item.status != ItemStatus.CANCELLED) {
                itemDao.updateStatus(itemId, ItemStatus.PAUSED)
                cancelWorkForItem(item)
                DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, item.batchId)
            }
        }
    }

    override suspend fun cancelItem(itemId: String): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val item = itemDao.getItemById(itemId) ?: return@runCatching
            if (item.status != ItemStatus.COMPLETED) {
                itemDao.updateStatus(itemId, ItemStatus.CANCELLED)
                cancelWorkForItem(item)
                MediaDownloadExecutor.tempDirForItem(context, itemId).deleteRecursively()
                DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, item.batchId)
            }
        }
    }

    private fun cancelWorkForItem(item: DownloadItemEntity) {
        workManager.cancelUniqueWork(MediaDownloadWorker.itemUniqueWorkName(item.itemId))
        item.workManagerId?.let { rawUuid ->
            runCatching { workManager.cancelWorkById(UUID.fromString(rawUuid)) }
        }
    }

    private fun buildWorkRequest(
        itemId: String,
        batchId: String,
        title: String,
        wifiOnly: Boolean,
    ) = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build(),
        )
        .setInputData(
            workDataOf(
                MediaDownloadWorker.KEY_ITEM_ID to itemId,
                MediaDownloadWorker.KEY_BATCH_ID to batchId,
                MediaDownloadWorker.KEY_TITLE to title,
            ),
        )
        .addTag(MediaDownloadWorker.batchWorkTag(batchId))
        .setBackoffCriteria(
            BackoffPolicy.EXPONENTIAL,
            WorkRequest.MIN_BACKOFF_MILLIS,
            TimeUnit.MILLISECONDS,
        )
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .build()

    private companion object {
        const val BULK_ITEM_THRESHOLD = 15
    }
}
