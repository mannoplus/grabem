package com.grabem.feature.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.repository.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class QueueFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    FAILED("Failed"),
}

data class QueueUiState(
    val filter: QueueFilter = QueueFilter.ALL,
    val batches: List<BatchWithItems> = emptyList(),
    val expandedBatchIds: Set<String> = emptySet(),
    val activeCount: Int = 0,
)

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val downloadRepository: DownloadRepository,
    private val orchestrator: BatchDownloadOrchestrator,
) : ViewModel() {

    private val _filter = MutableStateFlow(QueueFilter.ALL)
    private val _expandedBatchIds = MutableStateFlow<Set<String>>(emptySet())

    val uiState: StateFlow<QueueUiState> = combine(
        downloadRepository.observeBatchesWithItems(),
        _filter,
        _expandedBatchIds,
    ) { allBatches, filter, expandedIds ->
        val activeCount = allBatches.sumOf { bwi ->
            bwi.items.count {
                it.status == ItemStatus.QUEUED ||
                    it.status == ItemStatus.PROBING ||
                    it.status == ItemStatus.RESOLVING ||
                    it.status == ItemStatus.DOWNLOADING ||
                    it.status == ItemStatus.MUXING ||
                    it.status == ItemStatus.SAVING
            }
        }
        val filtered = when (filter) {
            QueueFilter.ALL -> allBatches
            QueueFilter.ACTIVE -> allBatches.filter {
                it.batch.status == BatchStatus.RUNNING ||
                    it.batch.status == BatchStatus.QUEUED ||
                    it.batch.status == BatchStatus.PAUSED
            }
            QueueFilter.COMPLETED -> allBatches.filter {
                it.batch.status == BatchStatus.COMPLETED
            }
            QueueFilter.FAILED -> allBatches.filter {
                it.batch.status == BatchStatus.FAILED || it.batch.status == BatchStatus.PARTIAL_FAILURE
            }
        }
        QueueUiState(
            filter = filter,
            batches = filtered,
            expandedBatchIds = expandedIds,
            activeCount = activeCount,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = QueueUiState(),
    )

    fun setFilter(filter: QueueFilter) {
        _filter.value = filter
    }

    fun toggleBatchExpanded(batchId: String) {
        _expandedBatchIds.update { current ->
            if (batchId in current) current - batchId else current + batchId
        }
    }

    fun pauseBatch(batchId: String) {
        viewModelScope.launch { orchestrator.pauseBatch(batchId) }
    }

    fun resumeBatch(batchId: String) {
        viewModelScope.launch { orchestrator.resumeBatch(batchId) }
    }

    fun retryFailedOnly(batchId: String) {
        viewModelScope.launch { orchestrator.retryFailedOnly(batchId) }
    }

    fun cancelBatch(batchId: String) {
        viewModelScope.launch { orchestrator.cancelBatch(batchId) }
    }

    /** Cancels in-flight work and removes the batch (and its items) from the queue. */
    fun deleteBatch(batchId: String) {
        viewModelScope.launch {
            orchestrator.cancelBatch(batchId)
            downloadRepository.deleteBatch(batchId)
        }
    }

    fun pauseItem(itemId: String) {
        viewModelScope.launch { orchestrator.pauseItem(itemId) }
    }

    fun cancelItem(itemId: String) {
        viewModelScope.launch { orchestrator.cancelItem(itemId) }
    }
}
