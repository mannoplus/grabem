package com.grabem.feature.grab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grabem.core.common.ShareTextParser
import com.grabem.core.designsystem.component.FormatSelectionMode
import com.grabem.core.designsystem.component.GrabFormatSheetUiState
import com.grabem.core.designsystem.component.GrabSheetReducer
import com.grabem.core.designsystem.component.buildInitialResolvedSheetState
import com.grabem.core.designsystem.component.toEnqueueBatchRequest
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.MediaProbeException
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.MediaExtractorGateway
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.util.PlatformDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ClipboardCandidate(
    val url: String,
    val platform: Platform,
)

data class GrabUiState(
    val urlInput: String = "",
    val inputError: String? = null,
    val isScanning: Boolean = false,
    val clipboardCandidate: ClipboardCandidate? = null,
    val activeCookieCount: Int = 0,
    val recentBatches: List<BatchWithItems> = emptyList(),
    val sheetState: GrabFormatSheetUiState? = null,
)

sealed interface GrabNavigationEvent {
    data object OpenQueue : GrabNavigationEvent
    data class OpenBrowser(val url: String) : GrabNavigationEvent
}

@HiltViewModel
class GrabViewModel @Inject constructor(
    private val mediaExtractorGateway: MediaExtractorGateway,
    private val orchestrator: BatchDownloadOrchestrator,
    private val downloadRepository: DownloadRepository,
    private val cookieVaultRepository: CookieVaultRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val floatingPlayerLauncher: FloatingPlayerLauncher,
) : ViewModel() {

    private val _baseState = MutableStateFlow(GrabBaseState())
    private val _events = MutableSharedFlow<GrabNavigationEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<GrabNavigationEvent> = _events.asSharedFlow()

    private var probeJob: Job? = null
    private var lastDismissedClipboardUrl: String? = null

    val uiState: StateFlow<GrabUiState> = combine(
        _baseState,
        downloadRepository.observeBatchesWithItems(),
        cookieVaultRepository.observeSessions(),
    ) { base, batches, sessions ->
        val activeCookies = sessions.count { it.isAuthenticated && it.cookieStatus == CookieStatus.ACTIVE }
        GrabUiState(
            urlInput = base.urlInput,
            inputError = base.inputError,
            isScanning = base.sheetState is GrabFormatSheetUiState.Loading,
            clipboardCandidate = base.clipboardCandidate,
            activeCookieCount = activeCookies,
            recentBatches = batches.take(6),
            sheetState = base.sheetState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = GrabUiState(),
    )

    fun onUrlInputChange(value: String) {
        _baseState.update { it.copy(urlInput = value, inputError = null) }
    }

    fun inspectClipboardText(rawText: String?) {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.clipboardAutoDetect) {
                _baseState.update { it.copy(clipboardCandidate = null) }
                return@launch
            }
            val url = ShareTextParser.extractFirstUrl(rawText) ?: return@launch
            val normalized = ShareTextParser.normalizeUrl(url)
            if (normalized == lastDismissedClipboardUrl || normalized == _baseState.value.urlInput.trim()) {
                return@launch
            }
            val platform = PlatformDetector.detectFromUrl(normalized)
            if (platform != Platform.GENERIC || rawText?.contains("http") == true) {
                _baseState.update {
                    it.copy(clipboardCandidate = ClipboardCandidate(normalized, platform))
                }
            }
        }
    }

    fun dismissClipboardCandidate() {
        lastDismissedClipboardUrl = _baseState.value.clipboardCandidate?.url
        _baseState.update { it.copy(clipboardCandidate = null) }
    }

    fun acceptClipboardCandidate() {
        val candidate = _baseState.value.clipboardCandidate ?: return
        lastDismissedClipboardUrl = candidate.url
        _baseState.update {
            it.copy(
                urlInput = candidate.url,
                inputError = null,
                clipboardCandidate = null,
            )
        }
        startProbe(candidate.url)
    }

    fun pasteAndProbe(rawClipboardText: String?) {
        val extracted = ShareTextParser.extractFirstUrl(rawClipboardText)
        if (extracted == null) {
            _baseState.update {
                it.copy(inputError = "Clipboard does not contain a valid http(s) URL")
            }
            return
        }
        val normalized = ShareTextParser.normalizeUrl(extracted)
        lastDismissedClipboardUrl = normalized
        _baseState.update {
            it.copy(urlInput = normalized, inputError = null, clipboardCandidate = null)
        }
        startProbe(normalized)
    }

    fun submitCurrentUrl() {
        val raw = _baseState.value.urlInput
        val extracted = ShareTextParser.extractFirstUrl(raw)
        if (extracted == null) {
            _baseState.update { it.copy(inputError = "Enter a valid http(s) media URL") }
            return
        }
        val normalized = ShareTextParser.normalizeUrl(extracted)
        _baseState.update { it.copy(urlInput = normalized, inputError = null, clipboardCandidate = null) }
        startProbe(normalized)
    }

    fun startProbe(url: String) {
        probeJob?.cancel()
        val platform = PlatformDetector.detectFromUrl(url)
        _baseState.update {
            it.copy(sheetState = GrabFormatSheetUiState.Loading(url = url, platform = platform))
        }
        probeJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val result = mediaExtractorGateway.probeUrl(url)
            result.fold(
                onSuccess = { probe ->
                    val resolved = buildInitialResolvedSheetState(probe, prefs)
                    _baseState.update {
                        it.copy(sheetState = resolved)
                    }
                    if (prefs.autoPlayGrabbedVideoInWindow) {
                        maybeAutoPlayResolvedVideo(probe, resolved.selectedFormatId, existingItemId = null)
                    }
                },
                onFailure = { err ->
                    val probeErr = (err as? MediaProbeException)?.error
                    val cobaltConfigured = prefs.cobaltEnabled && prefs.cobaltBaseUrl.isNotBlank()
                    _baseState.update {
                        it.copy(
                            sheetState = GrabFormatSheetUiState.Failed(
                                url = url,
                                platform = probeErr?.platform ?: platform,
                                code = probeErr?.code ?: ProbeFailureCode.NETWORK_ERROR,
                                message = probeErr?.message ?: err.message ?: "Unable to extract stream metadata.",
                                isCobaltConfigured = cobaltConfigured,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun tryCobaltFallback(url: String) {
        probeJob?.cancel()
        val platform = PlatformDetector.detectFromUrl(url)
        _baseState.update {
            it.copy(sheetState = GrabFormatSheetUiState.Loading(url = url, platform = platform))
        }
        probeJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            mediaExtractorGateway.probeWithCobaltFallback(url).fold(
                onSuccess = { probe ->
                    _baseState.update {
                        it.copy(sheetState = buildInitialResolvedSheetState(probe, prefs))
                    }
                },
                onFailure = { err ->
                    val probeErr = (err as? MediaProbeException)?.error
                    _baseState.update {
                        it.copy(
                            sheetState = GrabFormatSheetUiState.Failed(
                                url = url,
                                platform = probeErr?.platform ?: platform,
                                code = probeErr?.code ?: ProbeFailureCode.UNSUPPORTED_URL,
                                message = probeErr?.message ?: err.message ?: "Cobalt fallback extraction failed.",
                                isCobaltConfigured = false,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun dismissSheet() {
        probeJob?.cancel()
        _baseState.update { it.copy(sheetState = null) }
    }

    fun selectMode(mode: FormatSelectionMode) {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _baseState.update { base ->
                val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
                base.copy(sheetState = GrabSheetReducer.selectMode(resolved, mode, prefs))
            }
        }
    }

    fun selectFormat(formatId: String) {
        _baseState.update { base ->
            val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
            base.copy(sheetState = GrabSheetReducer.selectFormat(resolved, formatId))
        }
    }

    fun toggleCarouselItem(itemIndex: Int) {
        _baseState.update { base ->
            val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
            base.copy(sheetState = GrabSheetReducer.toggleCarouselItem(resolved, itemIndex))
        }
    }

    fun toggleSelectAllCarousel() {
        _baseState.update { base ->
            val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
            base.copy(sheetState = GrabSheetReducer.toggleSelectAllCarousel(resolved))
        }
    }

    fun toggleSlideshowAudio(include: Boolean) {
        _baseState.update { base ->
            val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
            base.copy(sheetState = GrabSheetReducer.toggleSlideshowAudio(resolved, include))
        }
    }

    fun dismissBulkWarning() {
        _baseState.update { base ->
            val resolved = base.sheetState as? GrabFormatSheetUiState.Resolved ?: return@update base
            base.copy(sheetState = resolved.copy(bulkWarning = null))
        }
    }

    fun confirmEnqueue(bypassCookieWarning: Boolean) {
        val current = _baseState.value.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        viewModelScope.launch {
            _baseState.update {
                it.copy(sheetState = current.copy(isSubmitting = true, inlineError = null))
            }
            val request = current.toEnqueueBatchRequest(bypassCookieWarning = bypassCookieWarning)
            orchestrator.enqueueBatch(request).fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is EnqueueBatchOutcome.Enqueued -> {
                            val firstItemId = outcome.itemIds.firstOrNull()
                            val prefs = preferencesRepository.preferences.first()
                            if (firstItemId != null) {
                                if (prefs.autoPlayGrabbedVideoInWindow) {
                                    maybeAutoPlayResolvedVideo(
                                        probe = current.probeResult,
                                        preferredFormatId = current.selectedFormatId,
                                        existingItemId = firstItemId,
                                    )
                                } else {
                                    floatingPlayerLauncher.bindDownloadItem(firstItemId)
                                }
                            }
                            _baseState.update {
                                it.copy(sheetState = null, urlInput = "")
                            }
                            _events.tryEmit(GrabNavigationEvent.OpenQueue)
                        }
                        is EnqueueBatchOutcome.RequiresCookieSafetyConfirmation -> {
                            _baseState.update { base ->
                                val latest = base.sheetState as? GrabFormatSheetUiState.Resolved ?: current
                                base.copy(
                                    sheetState = latest.copy(
                                        isSubmitting = false,
                                        bulkWarning = outcome.warning,
                                    ),
                                )
                            }
                        }
                    }
                },
                onFailure = { err ->
                    _baseState.update { base ->
                        val latest = base.sheetState as? GrabFormatSheetUiState.Resolved ?: current
                        base.copy(
                            sheetState = latest.copy(
                                isSubmitting = false,
                                inlineError = err.message ?: "Failed to queue download",
                            ),
                        )
                    }
                },
            )
        }
    }

    /** Cancels in-flight work and removes the batch (and its items) from the queue. */
    fun deleteBatch(batchId: String) {
        viewModelScope.launch {
            orchestrator.cancelBatch(batchId)
            downloadRepository.deleteBatch(batchId)
        }
    }

    private fun maybeAutoPlayResolvedVideo(
        probe: MediaProbeResult,
        preferredFormatId: String?,
        existingItemId: String?,
    ) {
        val videoItem = probe.items.firstOrNull { it.mediaType == MediaType.VIDEO } ?: return
        val selectedFormat = videoItem.formats.firstOrNull { it.formatId == preferredFormatId }
            ?: videoItem.formats.firstOrNull { !it.directUrl.isNullOrBlank() }
            ?: return
        val playableUrl = selectedFormat.directUrl?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: return

        floatingPlayerLauncher.openStream(
            PlayerStreamRequest(
                streamUrl = playableUrl,
                title = probe.title,
                author = probe.author,
                platform = probe.platform,
                qualityLabel = selectedFormat.qualityLabel,
                mimeType = selectedFormat.mimeType,
                canonicalSourceUrl = probe.canonicalUrl,
                engineUsed = probe.engineUsed,
                formatId = selectedFormat.formatId,
                existingItemId = existingItemId,
            ),
        )
    }

    private data class GrabBaseState(
        val urlInput: String = "",
        val inputError: String? = null,
        val clipboardCandidate: ClipboardCandidate? = null,
        val sheetState: GrabFormatSheetUiState? = null,
    )
}
