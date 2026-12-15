package com.grabem.core.domain.orchestrator

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import kotlinx.coroutines.flow.SharedFlow

data class BulkDownloadWarning(
    val platform: Platform,
    val itemCount: Int,
    val sourceUrl: String,
    val message: String,
)

data class BatchEnqueueItemSpec(
    val itemIndex: Int = 0,
    val mediaType: MediaType,
    val engineUsed: EngineUsed,
    val formatId: String? = null,
    val qualityLabel: String = "Best",
    val mimeType: String = "video/mp4",
    val filename: String,
    val targetUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val estimatedBytes: Long = 0L,
)

data class EnqueueBatchRequest(
    val sourceUrl: String,
    val platform: Platform,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val isBulkProfileOrFeed: Boolean = false,
    val bypassCookieWarning: Boolean = false,
    val items: List<BatchEnqueueItemSpec>,
)

sealed interface EnqueueBatchOutcome {
    data class Enqueued(
        val batchId: String,
        val itemIds: List<String>,
    ) : EnqueueBatchOutcome

    data class RequiresCookieSafetyConfirmation(
        val warning: BulkDownloadWarning,
    ) : EnqueueBatchOutcome
}

interface BatchDownloadOrchestrator {
    val bulkWarnings: SharedFlow<BulkDownloadWarning>

    fun detectBulkProfileUrl(url: String, itemCount: Int): Boolean

    suspend fun enqueueBatch(request: EnqueueBatchRequest): Result<EnqueueBatchOutcome>
    suspend fun pauseBatch(batchId: String): Result<Unit>
    suspend fun resumeBatch(batchId: String): Result<Unit>
    suspend fun cancelBatch(batchId: String): Result<Unit>
    suspend fun retryFailedOnly(batchId: String): Result<Int>
    suspend fun pauseItem(itemId: String): Result<Unit>
    suspend fun cancelItem(itemId: String): Result<Unit>
}
