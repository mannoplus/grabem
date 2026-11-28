package com.grabem.core.data.download

import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.ItemStatus

/**
 * Recomputes parent [DownloadBatchEntity] completion counts and aggregate status consistently
 * from current child item states in SQLite.
 */
object DownloadBatchAggregateCalculator {

    suspend fun recompute(
        batchDao: DownloadBatchDao,
        itemDao: DownloadItemDao,
        batchId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): BatchStatus {
        val items = itemDao.getItemsForBatch(batchId)
        val status = computeStatus(items.map { it.status })
        val completedCount = items.count { it.status == ItemStatus.COMPLETED }
        batchDao.updateBatchAggregate(
            batchId = batchId,
            completedItems = completedCount,
            status = status,
            updatedAt = nowMs,
        )
        return status
    }

    internal fun computeStatus(statuses: List<ItemStatus>): BatchStatus {
        if (statuses.isEmpty()) return BatchStatus.FAILED

        val hasRunning = statuses.any {
            it == ItemStatus.PROBING ||
                it == ItemStatus.RESOLVING ||
                it == ItemStatus.DOWNLOADING ||
                it == ItemStatus.MUXING ||
                it == ItemStatus.SAVING
        }
        if (hasRunning) return BatchStatus.RUNNING

        val hasQueued = statuses.any { it == ItemStatus.QUEUED }
        if (hasQueued) {
            return if (statuses.any { it == ItemStatus.COMPLETED }) {
                BatchStatus.RUNNING
            } else {
                BatchStatus.QUEUED
            }
        }

        val completedCount = statuses.count { it == ItemStatus.COMPLETED }
        val failedCount = statuses.count { it == ItemStatus.FAILED }
        val pausedCount = statuses.count { it == ItemStatus.PAUSED }
        val cancelledCount = statuses.count { it == ItemStatus.CANCELLED }

        return when {
            pausedCount > 0 -> BatchStatus.PAUSED
            completedCount == statuses.size -> BatchStatus.COMPLETED
            completedCount > 0 && failedCount > 0 -> BatchStatus.PARTIAL_FAILURE
            completedCount > 0 && cancelledCount > 0 -> BatchStatus.PARTIAL_FAILURE
            cancelledCount == statuses.size -> BatchStatus.CANCELLED
            failedCount > 0 -> BatchStatus.FAILED
            else -> BatchStatus.CANCELLED
        }
    }
}
