package com.grabem.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.VaultEntry
import com.grabem.core.domain.repository.VaultRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class VaultMediaTab(val label: String, val filterType: MediaType?) {
    ALL("All", null),
    VIDEOS("Videos", MediaType.VIDEO),
    PHOTOS("Photos", MediaType.IMAGE),
    AUDIO("Audio", MediaType.AUDIO),
}

data class VaultUiState(
    val query: String = "",
    val selectedTab: VaultMediaTab = VaultMediaTab.ALL,
    val entries: List<VaultEntry> = emptyList(),
    val activeEntry: VaultEntry? = null,
    val missingFilesDetected: Int = 0,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModel @Inject constructor(
    private val vaultRepository: VaultRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    private val _selectedTab = MutableStateFlow(VaultMediaTab.ALL)
    private val _activeEntry = MutableStateFlow<VaultEntry?>(null)
    private val _missingFilesCount = MutableStateFlow(0)

    private val entriesFlow = combine(
        _selectedTab,
        _query,
    ) { tab, query ->
        tab.filterType to query
    }.flatMapLatest { (mediaType, query) ->
        vaultRepository.observeEntries(
            mediaType = mediaType,
            query = query,
        )
    }

    val uiState: StateFlow<VaultUiState> = combine(
        _query,
        _selectedTab,
        entriesFlow,
        _activeEntry,
        _missingFilesCount,
    ) { query, tab, entries, active, missing ->
        val syncedActive = active?.let { current ->
            entries.firstOrNull { it.entryId == current.entryId } ?: current
        }
        VaultUiState(
            query = query,
            selectedTab = tab,
            entries = entries,
            activeEntry = syncedActive,
            missingFilesDetected = missing,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = VaultUiState(),
    )

    fun onQueryChange(value: String) {
        _query.value = value
    }

    fun selectTab(tab: VaultMediaTab) {
        _selectedTab.value = tab
    }

    fun openEntry(entry: VaultEntry) {
        _activeEntry.value = entry
    }

    fun openEntryById(entryId: String): Boolean {
        val match = uiState.value.entries.firstOrNull { it.entryId == entryId } ?: return false
        _activeEntry.value = match
        return true
    }

    fun closePlayer() {
        _activeEntry.value = null
    }

    fun toggleFavorite(entry: VaultEntry) {
        viewModelScope.launch {
            vaultRepository.setFavorite(entry.entryId, !entry.isFavorite)
            if (_activeEntry.value?.entryId == entry.entryId) {
                _activeEntry.value = entry.copy(isFavorite = !entry.isFavorite)
            }
        }
    }

    fun deleteEntry(entry: VaultEntry) {
        viewModelScope.launch {
            if (_activeEntry.value?.entryId == entry.entryId) {
                _activeEntry.value = null
            }
            vaultRepository.softDelete(entry.entryId)
        }
    }

    fun syncIntegrity() {
        viewModelScope.launch {
            _missingFilesCount.value = vaultRepository.syncVaultIntegrity()
        }
    }
}
