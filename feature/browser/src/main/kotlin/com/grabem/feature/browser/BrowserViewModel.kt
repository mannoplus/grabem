package com.grabem.feature.browser

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockSessionStats
import com.grabem.core.domain.adblock.AdBlockStats
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.BrowserBookmark
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.SniffedMedia
import com.grabem.core.domain.media.ResolutionCandidate
import com.grabem.core.domain.media.ResolutionOption
import com.grabem.core.domain.media.ResolutionPickerModel
import com.grabem.core.domain.media.VideoResolutionCatalog
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.BatchEnqueueItemSpec
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.player.BrowserHandoffPayload
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.domain.player.withoutVideoPosters
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.util.PlatformCookieRegistry
import com.grabem.core.domain.util.PlatformDetector
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.feature.browser.adblock.AdBlockEngine
import com.grabem.feature.browser.cookie.WebViewCookieBridge
import com.grabem.feature.browser.sniffer.MediaTrafficSniffer
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowserTabState(
    val id: String,
    val url: String = DEFAULT_BROWSER_URL,
    val title: String = "New Tab",
)

data class BlockedPopUpPrompt(
    val reason: String,
    val targetUrl: String?,
)

/** What a resolution prompt will queue once the person confirms a quality. */
sealed interface PendingGrabTarget {
    val items: List<SniffedMedia>

    data class Single(val media: SniffedMedia) : PendingGrabTarget {
        override val items: List<SniffedMedia> get() = listOf(media)
    }

    data class Batch(override val items: List<SniffedMedia>) : PendingGrabTarget
}

/** Resolution picker shown before sniffed media is queued. */
data class ResolutionPromptState(
    val model: ResolutionPickerModel,
    val target: PendingGrabTarget,
)

data class BrowserUiState(
    val activeUrl: String = DEFAULT_BROWSER_URL,
    val addressInput: String = DEFAULT_BROWSER_URL,
    val pageTitle: String = "",
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val detectedPlatform: Platform? = null,
    val sessions: Map<Platform, PlatformSession> = emptyMap(),
    val bookmarks: List<BrowserBookmark> = emptyList(),
    val tabs: List<BrowserTabState> = listOf(BrowserTabState(id = INITIAL_TAB_ID, url = DEFAULT_BROWSER_URL, title = "Start")),
    val activeTabId: String = INITIAL_TAB_ID,
    val sniffedMedia: List<SniffedMedia> = emptyList(),
    val isSyncingCookies: Boolean = false,
    val statusBanner: String? = null,
    val showDetectedMediaSheet: Boolean = false,
    val showShieldSheet: Boolean = false,
    val showTabsSheet: Boolean = false,
    val showToolsSheet: Boolean = false,
    val showBookmarkDialog: Boolean = false,
    val editingBookmark: BrowserBookmark? = null,
    val showManageBookmarksSheet: Boolean = false,
    val navigationNonce: Long = 0L,
    val adBlockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val cosmeticFilterEnabled: Boolean = true,
    val isCurrentDomainPaused: Boolean = false,
    val sessionStats: AdBlockSessionStats = AdBlockSessionStats(),
    val todayStats: AdBlockStats = AdBlockStats(dateKey = ""),
    val blockedPopUpPrompt: BlockedPopUpPrompt? = null,
    val dockedPayload: SharedMediaPayload? = null,
    val dockedSlideIndex: Int = 0,
    val dockedBatchId: String? = null,
    val dockedDownloadState: PlayerDownloadHudState = PlayerDownloadHudState.Idle,
    val fallbackBannerReason: PipFallbackReason? = null,
    val selectedSniffedMediaIds: Set<String> = emptySet(),
    val resolutionPrompt: ResolutionPromptState? = null,
) {
    val selectedSniffedMedia: List<SniffedMedia>
        get() = sniffedMedia.filter { it.id in selectedSniffedMediaIds }

    val activePlatformSession: PlatformSession?
        get() = detectedPlatform?.let { sessions[it] }

    val isCurrentPlatformAuthenticated: Boolean
        get() = activePlatformSession?.isAuthenticated == true &&
            activePlatformSession?.cookieStatus == CookieStatus.ACTIVE

    val currentHost: String
        get() = runCatching { AdBlockEngine.normalizeHost(URI(activeUrl).host.orEmpty()) }.getOrDefault("")

    val isCurrentUrlBookmarked: Boolean
        get() = bookmarks.any { BrowserViewModel.urlsMatchForBookmark(it.url, activeUrl) }
}

private const val INITIAL_TAB_ID = "tab-1"
internal const val DEFAULT_BROWSER_URL = "https://duckduckgo.com/"

@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val cookieVaultRepository: CookieVaultRepository,
    private val webViewCookieBridge: WebViewCookieBridge,
    private val orchestrator: BatchDownloadOrchestrator,
    private val downloadRepository: DownloadRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val floatingPlayerLauncher: FloatingPlayerLauncher,
    val playerController: GrabPlayerController,
    val adBlockEngine: AdBlockEngine,
    val adBlockRepository: AdBlockRepository,
    val sniffer: MediaTrafficSniffer,
) : ViewModel() {

    private val _state = MutableStateFlow(BrowserUiState())
    private var lastAutoPlayedSniffedId: String? = null
    private var modeBAutoGrabPending: Boolean = false
    private var lastAutoGrabbedSniffedId: String? = null

    @Volatile
    var adBlockEnabledSnapshot: Boolean = true
        private set

    @Volatile
    var popupBlockerEnabledSnapshot: Boolean = true
        private set

    @Volatile
    var cosmeticFilterEnabledSnapshot: Boolean = true
        private set

    init {
        viewModelScope.launch {
            combine(
                sniffer.sniffedMedia,
                preferencesRepository.preferences,
            ) { mediaList, prefs ->
                adBlockEnabledSnapshot = prefs.adblockEnabled
                popupBlockerEnabledSnapshot = prefs.popupBlockerEnabled
                cosmeticFilterEnabledSnapshot = prefs.cosmeticFilterEnabled
                mediaList to prefs.autoPlayGrabbedVideoInWindow
            }.collect { (mediaList, autoPlayEnabled) ->
                if (modeBAutoGrabPending && mediaList.isNotEmpty()) {
                    val autoTarget = mediaList.firstOrNull { !it.isDrmProtected }
                    if (autoTarget != null && autoTarget.id != lastAutoGrabbedSniffedId) {
                        lastAutoGrabbedSniffedId = autoTarget.id
                        modeBAutoGrabPending = false
                        grabSniffedMedia(autoTarget)
                    }
                }
                if (!autoPlayEnabled) return@collect
                val candidate = mediaList.firstOrNull {
                    it.mediaType == MediaType.VIDEO && !it.isDrmProtected
                } ?: return@collect
                if (candidate.id != lastAutoPlayedSniffedId) {
                    lastAutoPlayedSniffedId = candidate.id
                    launchSniffedVideoInFloatingPlayer(candidate, existingItemId = null)
                }
            }
        }

        viewModelScope.launch {
            downloadRepository.observeBatchesWithItems().collect { batches ->
                val batchId = _state.value.dockedBatchId ?: return@collect
                val matched = batches.firstOrNull { it.batch.batchId == batchId } ?: return@collect
                val items = matched.items
                val nextDownload = when {
                    matched.batch.status == BatchStatus.COMPLETED ||
                        (items.isNotEmpty() && items.all { it.status == ItemStatus.COMPLETED }) -> {
                        PlayerDownloadHudState.Saved(
                            mediastoreUri = items.firstOrNull()?.mediastoreUri,
                            itemId = items.firstOrNull()?.itemId.orEmpty(),
                        )
                    }
                    matched.batch.status == BatchStatus.FAILED -> {
                        PlayerDownloadHudState.Failed(
                            message = items.firstOrNull { it.status == ItemStatus.FAILED }?.errorMessage
                                ?: "Download failed",
                            itemId = items.firstOrNull()?.itemId,
                        )
                    }
                    else -> {
                        val avgPct = if (items.isEmpty()) 0 else {
                            items.map { it.progressPercent.coerceIn(0f, 100f) }.average().toInt()
                        }
                        PlayerDownloadHudState.Downloading(
                            progressPercent = avgPct.coerceIn(0, 100),
                            itemId = items.firstOrNull()?.itemId.orEmpty(),
                        )
                    }
                }
                _state.update { it.copy(dockedDownloadState = nextDownload) }
            }
        }
    }

    private val adBlockOverlayFlow = combine(
        preferencesRepository.preferences,
        adBlockRepository.observeWhitelist(),
        adBlockRepository.observeSessionStats(),
        adBlockRepository.observeTodayStats(),
    ) { prefs, whitelist, session, today ->
        AdBlockOverlayBundle(
            adBlockEnabled = prefs.adblockEnabled,
            popupBlockerEnabled = prefs.popupBlockerEnabled,
            cosmeticFilterEnabled = prefs.cosmeticFilterEnabled,
            bookmarks = prefs.browserBookmarks,
            pausedDomains = whitelist.filter { it.isPaused }.map { AdBlockEngine.normalizeHost(it.domain) }.toSet(),
            sessionStats = session,
            todayStats = today,
        )
    }

    val uiState: StateFlow<BrowserUiState> = combine(
        _state,
        cookieVaultRepository.observeSessions(),
        sniffer.sniffedMedia,
        adBlockOverlayFlow,
    ) { base, sessionList, mediaList, shield ->
        val host = runCatching { AdBlockEngine.normalizeHost(URI(base.activeUrl).host.orEmpty()) }.getOrDefault("")
        val isPaused = host.isNotBlank() && (
            host in shield.pausedDomains || adBlockRepository.isDomainWhitelistedSync(host)
        )
        base.copy(
            sessions = sessionList.associateBy { it.platform },
            bookmarks = shield.bookmarks,
            sniffedMedia = mediaList,
            adBlockEnabled = shield.adBlockEnabled,
            popupBlockerEnabled = shield.popupBlockerEnabled,
            cosmeticFilterEnabled = shield.cosmeticFilterEnabled,
            isCurrentDomainPaused = isPaused,
            sessionStats = shield.sessionStats,
            todayStats = shield.todayStats,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BrowserUiState(),
    )

    fun onAddressInputChange(value: String) {
        _state.update { it.copy(addressInput = value) }
    }

    // --- Share-to-PiP Browser Fallback Modes (Mode A: Docked Media Stage, Mode B: Live WebView Sniffer) ---

    fun handleBrowserHandoff(handoff: BrowserHandoffPayload) {
        val payload = handoff.mediaPayload
        if (payload != null && payload.slides.isNotEmpty()) {
            // Mode A — Direct Extracted Media Stage
            val safeSlideIdx = handoff.initialSlideIndex.coerceIn(0, payload.slides.lastIndex)
            val activeSlide = payload.slides[safeSlideIdx]
            modeBAutoGrabPending = false
            _state.update {
                it.copy(
                    dockedPayload = payload,
                    dockedSlideIndex = safeSlideIdx,
                    dockedBatchId = payload.existingBatchId,
                    dockedDownloadState = PlayerDownloadHudState.Idle,
                    fallbackBannerReason = handoff.fallbackReason,
                )
            }
            if (activeSlide.mediaType == MediaType.VIDEO) {
                openDockedVideoSlide(payload, activeSlide, handoff.initialPositionMs)
            }
            viewModelScope.launch {
                val prefs = preferencesRepository.preferences.first()
                val shouldAutoDownload = handoff.autoDownload ||
                    prefs.shareToPipBehavior == ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD
                if (shouldAutoDownload && payload.existingBatchId == null) {
                    grabDockedPayload()
                }
            }
            return
        }

        val targetUrl = handoff.targetUrl
        if (!targetUrl.isNullOrBlank()) {
            // Mode B — Live WebView Page + Sniffer Mode
            _state.update {
                it.copy(
                    dockedPayload = null,
                    fallbackBannerReason = handoff.fallbackReason,
                )
            }
            viewModelScope.launch {
                val prefs = preferencesRepository.preferences.first()
                modeBAutoGrabPending = prefs.shareToPipBehavior == ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD
            }
            navigateTo(targetUrl)
        }
    }

    fun selectDockedSlide(index: Int) {
        val current = _state.value
        val payload = current.dockedPayload ?: return
        if (payload.slides.isEmpty()) return
        val safeIdx = index.coerceIn(0, payload.slides.lastIndex)
        if (safeIdx == current.dockedSlideIndex) return
        val slide = payload.slides[safeIdx]
        _state.update { it.copy(dockedSlideIndex = safeIdx) }
        if (slide.mediaType == MediaType.VIDEO) {
            openDockedVideoSlide(payload, slide, 0L)
        } else {
            playerController.pause()
        }
    }

    fun grabDockedPayload() {
        val current = _state.value
        val payload = current.dockedPayload ?: return
        if (payload.slides.isEmpty()) return
        if (current.dockedDownloadState is PlayerDownloadHudState.Downloading ||
            current.dockedDownloadState is PlayerDownloadHudState.Saved
        ) {
            return
        }
        viewModelScope.launch {
            val slides = payload.slides.withoutVideoPosters()
            val request = EnqueueBatchRequest(
                sourceUrl = payload.sourceUrl,
                platform = payload.platform,
                title = payload.batchTitle.ifBlank { "${payload.platform.displayName} Media" },
                author = payload.author,
                bypassCookieWarning = true,
                items = slides.mapIndexed { idx, slide ->
                    BatchEnqueueItemSpec(
                        itemIndex = idx,
                        mediaType = slide.mediaType,
                        engineUsed = slide.engineUsed,
                        formatId = slide.formatId,
                        qualityLabel = slide.qualityLabel.ifBlank {
                            if (slide.mediaType == MediaType.VIDEO) "Video" else "Photo"
                        },
                        mimeType = slide.mimeType.ifBlank {
                            if (slide.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
                        },
                        filename = slide.filename
                            ?: "grabem_${System.currentTimeMillis()}_$idx.${if (slide.mediaType == MediaType.VIDEO) "mp4" else "jpg"}",
                        targetUrl = slide.mediaUrl,
                        headers = slide.httpHeaders,
                    )
                },
            )
            orchestrator.enqueueBatch(request).fold(
                onSuccess = { outcome ->
                    if (outcome is EnqueueBatchOutcome.Enqueued) {
                        _state.update {
                            it.copy(
                                dockedBatchId = outcome.batchId,
                                dockedDownloadState = PlayerDownloadHudState.Downloading(
                                    progressPercent = 0,
                                    itemId = outcome.itemIds.firstOrNull().orEmpty(),
                                ),
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(
                            dockedDownloadState = PlayerDownloadHudState.Failed(
                                message = err.message ?: "Unable to queue media",
                                itemId = null,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun closeDockedMediaStage() {
        playerController.pause()
        _state.update {
            it.copy(
                dockedPayload = null,
                dockedSlideIndex = 0,
                dockedBatchId = null,
                dockedDownloadState = PlayerDownloadHudState.Idle,
            )
        }
    }

    fun dismissFallbackBanner() {
        _state.update { it.copy(fallbackBannerReason = null) }
    }

    private fun openDockedVideoSlide(
        payload: SharedMediaPayload,
        slide: com.grabem.core.domain.player.MediaSlideItem,
        initialPositionMs: Long,
    ) {
        playerController.openStream(
            PlayerStreamRequest(
                streamUrl = slide.mediaUrl,
                title = payload.batchTitle,
                author = payload.author,
                platform = payload.platform,
                qualityLabel = slide.qualityLabel.ifBlank { "HD" },
                mimeType = slide.mimeType.ifBlank { "video/mp4" },
                canonicalSourceUrl = payload.sourceUrl,
                engineUsed = slide.engineUsed,
                formatId = slide.formatId,
                filename = slide.filename,
                headers = slide.httpHeaders,
                audioUrl = slide.audioUrl,
                initialPositionMs = initialPositionMs,
            ),
        )
    }

    fun navigateTo(rawInput: String) {
        val normalizedUrl = normalizeUserInputToUrl(rawInput)
        val platform = PlatformCookieRegistry.detectAuthPlatformForUrl(normalizedUrl)
        sniffer.resetForPage(normalizedUrl)
        _state.update { current ->
            current.copy(
                activeUrl = normalizedUrl,
                addressInput = normalizedUrl,
                detectedPlatform = platform,
                isLoading = true,
                statusBanner = null,
                tabs = updateTabInList(current.tabs, current.activeTabId, url = normalizedUrl, title = current.pageTitle.ifBlank { hostOrTitle(normalizedUrl) }),
                navigationNonce = current.navigationNonce + 1L,
            )
        }
    }

    fun onPageStarted(url: String, canGoBack: Boolean, canGoForward: Boolean) {
        val resolved = url.ifBlank { _state.value.activeUrl }
        val platform = PlatformCookieRegistry.detectAuthPlatformForUrl(resolved)
        _state.update { current ->
            current.copy(
                activeUrl = resolved,
                addressInput = resolved,
                detectedPlatform = platform,
                isLoading = true,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                tabs = updateTabInList(current.tabs, current.activeTabId, url = resolved, title = null),
            )
        }
    }

    fun onPageFinished(url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) {
        val resolved = url.ifBlank { _state.value.activeUrl }
        val platform = PlatformCookieRegistry.detectAuthPlatformForUrl(resolved)
        _state.update { current ->
            current.copy(
                activeUrl = resolved,
                addressInput = resolved,
                pageTitle = title,
                detectedPlatform = platform,
                isLoading = false,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                tabs = updateTabInList(
                    current.tabs,
                    current.activeTabId,
                    url = resolved,
                    title = title.ifBlank { hostOrTitle(resolved) },
                ),
            )
        }
        // Automatically sync when on a supported auth domain so fresh login cookies are captured immediately.
        if (platform != null) {
            syncCookiesForPlatform(platform, activeUrl = resolved, userInitiated = false)
        }
    }

    // --- Bookmarks Management ---

    fun openAddBookmarkDialog() {
        val current = uiState.value
        val existing = current.bookmarks.firstOrNull { urlsMatchForBookmark(it.url, current.activeUrl) }
        val prefill = existing ?: BrowserBookmark(
            id = "",
            title = current.pageTitle.ifBlank { hostOrTitle(current.activeUrl) },
            url = current.activeUrl,
            createdAt = System.currentTimeMillis(),
        )
        _state.update {
            it.copy(
                showBookmarkDialog = true,
                editingBookmark = prefill,
                showToolsSheet = false,
            )
        }
    }

    fun openBlankBookmarkDialog() {
        _state.update {
            it.copy(
                showBookmarkDialog = true,
                editingBookmark = BrowserBookmark(
                    id = "",
                    title = "",
                    url = "https://",
                    createdAt = System.currentTimeMillis(),
                ),
                showManageBookmarksSheet = false,
                showToolsSheet = false,
            )
        }
    }

    fun openEditBookmarkDialog(bookmark: BrowserBookmark) {
        _state.update {
            it.copy(
                showBookmarkDialog = true,
                editingBookmark = bookmark,
                showManageBookmarksSheet = false,
            )
        }
    }

    fun dismissBookmarkDialog() {
        _state.update { it.copy(showBookmarkDialog = false, editingBookmark = null) }
    }

    fun saveBookmark(title: String, rawUrl: String) {
        val normalizedUrl = normalizeBookmarkUrl(rawUrl) ?: run {
            _state.update { it.copy(statusBanner = "Enter a valid website URL for the bookmark") }
            return
        }
        val cleanTitle = title.trim().ifBlank { hostOrTitle(normalizedUrl) }
        val editingId = _state.value.editingBookmark?.id.orEmpty()

        viewModelScope.launch {
            val currentList = uiState.value.bookmarks.toMutableList()
            val matchIndex = if (editingId.isNotBlank()) {
                currentList.indexOfFirst { it.id == editingId }
            } else {
                currentList.indexOfFirst { urlsMatchForBookmark(it.url, normalizedUrl) }
            }

            if (matchIndex >= 0) {
                val prev = currentList[matchIndex]
                currentList[matchIndex] = prev.copy(title = cleanTitle, url = normalizedUrl)
            } else {
                currentList.add(
                    0,
                    BrowserBookmark(
                        id = UUID.randomUUID().toString(),
                        title = cleanTitle,
                        url = normalizedUrl,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }

            preferencesRepository.saveBrowserBookmarks(currentList)
            _state.update {
                it.copy(
                    showBookmarkDialog = false,
                    editingBookmark = null,
                    statusBanner = "Saved bookmark \"$cleanTitle\"",
                )
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        viewModelScope.launch {
            val updated = uiState.value.bookmarks.filterNot { it.id == bookmarkId }
            preferencesRepository.saveBrowserBookmarks(updated)
            _state.update { it.copy(statusBanner = "Removed bookmark") }
        }
    }

    fun setShowManageBookmarksSheet(show: Boolean) {
        _state.update {
            it.copy(
                showManageBookmarksSheet = show,
                showToolsSheet = if (show) false else it.showToolsSheet,
            )
        }
    }

    // --- Tabs & Browser Tools ---

    fun setShowTabsSheet(show: Boolean) {
        _state.update { it.copy(showTabsSheet = show) }
    }

    fun setShowToolsSheet(show: Boolean) {
        _state.update { it.copy(showToolsSheet = show) }
    }

    fun openNewTab(initialUrl: String = DEFAULT_BROWSER_URL) {
        val normalized = normalizeUserInputToUrl(initialUrl)
        val newTab = BrowserTabState(
            id = UUID.randomUUID().toString(),
            url = normalized,
            title = hostOrTitle(normalized),
        )
        sniffer.resetForPage(normalized)
        val platform = PlatformCookieRegistry.detectAuthPlatformForUrl(normalized)
        _state.update { current ->
            current.copy(
                tabs = current.tabs + newTab,
                activeTabId = newTab.id,
                activeUrl = normalized,
                addressInput = normalized,
                pageTitle = newTab.title,
                detectedPlatform = platform,
                isLoading = true,
                showTabsSheet = false,
                showToolsSheet = false,
                navigationNonce = current.navigationNonce + 1L,
            )
        }
    }

    fun switchToTab(tabId: String) {
        val current = _state.value
        if (tabId == current.activeTabId) {
            _state.update { it.copy(showTabsSheet = false) }
            return
        }
        val target = current.tabs.firstOrNull { it.id == tabId } ?: return
        sniffer.resetForPage(target.url)
        val platform = PlatformCookieRegistry.detectAuthPlatformForUrl(target.url)
        _state.update {
            it.copy(
                activeTabId = target.id,
                activeUrl = target.url,
                addressInput = target.url,
                pageTitle = target.title,
                detectedPlatform = platform,
                isLoading = true,
                showTabsSheet = false,
                navigationNonce = it.navigationNonce + 1L,
            )
        }
    }

    fun closeTab(tabId: String) {
        val current = _state.value
        val remaining = current.tabs.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val replacement = BrowserTabState(
                id = UUID.randomUUID().toString(),
                url = DEFAULT_BROWSER_URL,
                title = hostOrTitle(DEFAULT_BROWSER_URL),
            )
            sniffer.resetForPage(replacement.url)
            _state.update {
                it.copy(
                    tabs = listOf(replacement),
                    activeTabId = replacement.id,
                    activeUrl = replacement.url,
                    addressInput = replacement.url,
                    pageTitle = replacement.title,
                    detectedPlatform = PlatformCookieRegistry.detectAuthPlatformForUrl(replacement.url),
                    isLoading = true,
                    showTabsSheet = false,
                    navigationNonce = it.navigationNonce + 1L,
                )
            }
            return
        }

        if (tabId != current.activeTabId) {
            _state.update { it.copy(tabs = remaining) }
            return
        }

        val nextActive = remaining.last()
        sniffer.resetForPage(nextActive.url)
        _state.update {
            it.copy(
                tabs = remaining,
                activeTabId = nextActive.id,
                activeUrl = nextActive.url,
                addressInput = nextActive.url,
                pageTitle = nextActive.title,
                detectedPlatform = PlatformCookieRegistry.detectAuthPlatformForUrl(nextActive.url),
                isLoading = true,
                navigationNonce = it.navigationNonce + 1L,
            )
        }
    }

    fun toggleDesktopMode(): Boolean {
        val next = !_state.value.isDesktopMode
        _state.update {
            it.copy(
                isDesktopMode = next,
                showToolsSheet = false,
                statusBanner = if (next) "Desktop site mode enabled" else "Mobile site mode enabled",
            )
        }
        return next
    }

    fun syncCurrentPlatformCookies() {
        val resolvedPlatform = _state.value.detectedPlatform
            ?: PlatformDetector.detectFromUrl(_state.value.activeUrl)
        if (resolvedPlatform == Platform.GENERIC) {
            _state.update {
                it.copy(
                    showToolsSheet = false,
                    statusBanner = "No account session required for this site",
                )
            }
            return
        }
        _state.update { it.copy(showToolsSheet = false) }
        syncCookiesForPlatform(
            platform = resolvedPlatform,
            activeUrl = _state.value.activeUrl,
            userInitiated = true,
        )
    }

    private fun syncCookiesForPlatform(
        platform: Platform,
        activeUrl: String,
        userInitiated: Boolean,
    ) {
        viewModelScope.launch {
            if (userInitiated) {
                _state.update { it.copy(isSyncingCookies = true, statusBanner = null) }
            }
            val result = webViewCookieBridge.syncFromWebView(platform, activeUrl)
            _state.update { current ->
                val banner = when {
                    result.isSuccess && result.getOrNull()?.isAuthenticated == true ->
                        "${platform.displayName} session encrypted & synced"
                    userInitiated && result.isSuccess ->
                        "Saved public ${platform.displayName} cookies (sign in for private media)"
                    userInitiated ->
                        "No cookies found yet for ${platform.displayName}"
                    else -> current.statusBanner
                }
                current.copy(
                    isSyncingCookies = false,
                    statusBanner = banner,
                )
            }
        }
    }

    fun clearSession(platform: Platform) {
        viewModelScope.launch {
            webViewCookieBridge.clearSessionAndWebViewCookies(platform)
            _state.update {
                it.copy(statusBanner = "Cleared encrypted ${platform.displayName} cookies")
            }
        }
    }

    fun setShowDetectedMediaSheet(show: Boolean) {
        _state.update { it.copy(showDetectedMediaSheet = show) }
    }

    fun setShowShieldSheet(show: Boolean) {
        _state.update {
            it.copy(
                showShieldSheet = show,
                showToolsSheet = if (show) false else it.showToolsSheet,
            )
        }
    }

    fun toggleCurrentDomainPaused(paused: Boolean) {
        val host = uiState.value.currentHost
        if (host.isBlank()) return
        viewModelScope.launch {
            adBlockRepository.setDomainPaused(host, paused)
        }
    }

    fun onRequestBlocked(category: AdBlockCategory) {
        adBlockRepository.recordBlocked(category)
    }

    fun onPopUpBlocked(reason: String, targetUrl: String?) {
        _state.update {
            it.copy(blockedPopUpPrompt = BlockedPopUpPrompt(reason = reason, targetUrl = targetUrl))
        }
    }

    fun dismissBlockedPopUpPrompt() {
        _state.update { it.copy(blockedPopUpPrompt = null) }
    }

    fun allowBlockedPopUpOnce() {
        val url = _state.value.blockedPopUpPrompt?.targetUrl
        _state.update { it.copy(blockedPopUpPrompt = null) }
        if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
            navigateTo(url)
        }
    }

    fun dismissStatusBanner() {
        _state.update { it.copy(statusBanner = null) }
    }

    fun notifyStatus(message: String) {
        _state.update { it.copy(statusBanner = message, showToolsSheet = false) }
    }

    fun clearSniffedMedia() {
        sniffer.clear()
    }

    fun toggleSniffedMediaSelection(id: String) {
        _state.update { current ->
            val next = if (id in current.selectedSniffedMediaIds) {
                current.selectedSniffedMediaIds - id
            } else {
                current.selectedSniffedMediaIds + id
            }
            current.copy(selectedSniffedMediaIds = next)
        }
    }

    fun selectAllSniffedMedia() {
        _state.update { current ->
            current.copy(
                selectedSniffedMediaIds = current.sniffedMedia
                    .filterNot { it.isDrmProtected }
                    .map { it.id }
                    .toSet(),
            )
        }
    }

    fun clearSniffedMediaSelection() {
        _state.update { it.copy(selectedSniffedMediaIds = emptySet()) }
    }

    /** Opens the resolution picker for a single detected item (images queue immediately). */
    fun requestGrabSniffedMedia(media: SniffedMedia, onEnqueued: () -> Unit = {}) {
        openResolutionPrompt(PendingGrabTarget.Single(media), onEnqueued)
    }

    /** Opens the resolution picker for the checked items, falling back to every item when none are checked. */
    fun requestGrabSelectedSniffedMedia(onEnqueued: () -> Unit = {}) {
        val current = _state.value
        val selected = current.selectedSniffedMedia.ifEmpty { current.sniffedMedia }
        if (selected.isEmpty()) return
        openResolutionPrompt(PendingGrabTarget.Batch(selected), onEnqueued)
    }

    fun requestGrabAllSniffedMedia(onEnqueued: () -> Unit = {}) {
        val all = _state.value.sniffedMedia
        if (all.isEmpty()) return
        openResolutionPrompt(PendingGrabTarget.Batch(all), onEnqueued)
    }

    fun selectResolutionOption(index: Int) {
        _state.update { current ->
            val prompt = current.resolutionPrompt ?: return@update current
            current.copy(
                resolutionPrompt = prompt.copy(model = VideoResolutionCatalog.select(prompt.model, index)),
            )
        }
    }

    fun dismissResolutionPrompt() {
        _state.update { it.copy(resolutionPrompt = null) }
    }

    fun confirmResolutionGrab(onEnqueued: () -> Unit = {}) {
        val prompt = _state.value.resolutionPrompt ?: return
        val option = prompt.model.selectedOption ?: return
        _state.update { it.copy(resolutionPrompt = null) }
        enqueueSniffedMedia(prompt.target.items, option, onEnqueued)
    }

    /** Immediate grab used by auto-grab flows: no picker, `Best Available` semantics. */
    fun grabSniffedMedia(media: SniffedMedia, onEnqueued: () -> Unit = {}) {
        enqueueSniffedMedia(listOf(media), option = null, onEnqueued = onEnqueued)
    }

    private fun openResolutionPrompt(target: PendingGrabTarget, onEnqueued: () -> Unit = {}) {
        val grabbable = target.items.filterNot { it.isDrmProtected }
        if (grabbable.isEmpty()) {
            _state.update {
                it.copy(statusBanner = "Detected media is DRM-protected and cannot be grabbed")
            }
            return
        }
        val videos = grabbable.filter { it.mediaType == MediaType.VIDEO }
        if (videos.isEmpty()) {
            // Images have no quality choice: queue straight away instead of showing a dead picker.
            enqueueSniffedMedia(grabbable, option = null, onEnqueued = onEnqueued)
            return
        }
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val heights = videos
                .flatMap(::variantCandidates)
                .mapNotNull { VideoResolutionCatalog.inferHeight(it.url, it.filenameHint) }
                .toSet()
            val options = VideoResolutionCatalog.buildOptions(heights, prefs.defaultVideoResolution)
            val model = ResolutionPickerModel(
                title = buildPromptTitle(grabbable, videos.size),
                options = options,
                selectedIndex = VideoResolutionCatalog.defaultSelectedIndex(options),
            )
            _state.update {
                it.copy(resolutionPrompt = ResolutionPromptState(model, PendingGrabTarget.Batch(grabbable)))
            }
        }
    }

    private fun buildPromptTitle(items: List<SniffedMedia>, videoCount: Int): String = when {
        items.size == 1 -> items.first().filenameHint
        else -> "$videoCount video(s) · ${items.size} item(s) selected"
    }

    private fun enqueueSniffedMedia(
        items: List<SniffedMedia>,
        option: ResolutionOption?,
        onEnqueued: () -> Unit = {},
    ) {
        val grabbable = collapseVariantDuplicates(items.filterNot { it.isDrmProtected })
        if (grabbable.isEmpty()) return
        viewModelScope.launch {
            val canonicalPage = grabbable.first().pageUrl.ifBlank { _state.value.activeUrl }
            val platform = PlatformDetector.detectFromUrl(canonicalPage)
            val specs = grabbable.mapIndexed { index, media ->
                buildSniffedSpec(index, media, option)
            }
            val request = EnqueueBatchRequest(
                sourceUrl = canonicalPage,
                platform = platform,
                title = _state.value.pageTitle.ifBlank { grabbable.first().filenameHint },
                bypassCookieWarning = true,
                items = specs,
            )
            orchestrator.enqueueBatch(request).fold(
                onSuccess = { outcome ->
                    if (outcome is EnqueueBatchOutcome.Enqueued) {
                        val firstItemId = outcome.itemIds.firstOrNull()
                        val primarySpec = specs.firstOrNull { it.mediaType == MediaType.VIDEO }
                        val autoPlay = preferencesRepository.preferences.first().autoPlayGrabbedVideoInWindow
                        if (primarySpec != null && autoPlay) {
                            val sourceMedia = grabbable.first { it.mediaType == MediaType.VIDEO }
                            launchSniffedVideoInFloatingPlayer(
                                media = sourceMedia.copy(
                                    url = primarySpec.targetUrl ?: sourceMedia.url,
                                    mimeType = primarySpec.mimeType,
                                    filenameHint = primarySpec.filename,
                                    headers = primarySpec.headers,
                                    isHlsManifest = primarySpec.engineUsed == EngineUsed.WEBVIEW,
                                ),
                                existingItemId = firstItemId,
                                qualityLabel = primarySpec.qualityLabel,
                            )
                        } else if (firstItemId != null) {
                            floatingPlayerLauncher.bindDownloadItem(firstItemId)
                        }
                        val grabbedIds = items.map { it.id }.toSet()
                        _state.update { current ->
                            current.copy(
                                statusBanner = if (grabbable.size == 1) {
                                    "Queued ${grabbable.first().filenameHint} for background grab"
                                } else {
                                    "Queued ${grabbable.size} detected items for background grab"
                                },
                                selectedSniffedMediaIds = current.selectedSniffedMediaIds - grabbedIds,
                            )
                        }
                        onEnqueued()
                    }
                },
                onFailure = { err ->
                    _state.update {
                        it.copy(statusBanner = err.message ?: "Unable to queue detected media")
                    }
                },
            )
        }
    }

    /**
     * Resolves a sniffed item to the concrete URL matching the chosen quality.
     *
     * Detected variants of the same asset are grouped by [VideoResolutionCatalog.contentKey], so
     * picking `720p` downloads the 720p CDN asset rather than only relabelling the 1080p file.
     */
    private fun buildSniffedSpec(
        index: Int,
        media: SniffedMedia,
        option: ResolutionOption?,
    ): BatchEnqueueItemSpec {
        val isVideo = media.mediaType == MediaType.VIDEO
        val variants = if (isVideo) variantCandidates(media) else emptyList()
        val candidate = if (isVideo) {
            VideoResolutionCatalog.selectCandidate(
                variants.map {
                    ResolutionCandidate(
                        url = it.url,
                        height = VideoResolutionCatalog.inferHeight(it.url, it.filenameHint),
                    )
                },
                option,
            )
        } else {
            null
        }
        val chosen = candidate?.let { picked -> variants.firstOrNull { it.url == picked.url } } ?: media
        val height = candidate?.height
            ?: VideoResolutionCatalog.inferHeight(chosen.url, chosen.filenameHint)

        return BatchEnqueueItemSpec(
            itemIndex = index,
            mediaType = chosen.mediaType,
            engineUsed = if (chosen.isHlsManifest) EngineUsed.WEBVIEW else EngineUsed.DIRECT,
            formatId = chosen.id,
            qualityLabel = if (isVideo) {
                VideoResolutionCatalog.qualityLabelFor(option, height)
            } else {
                height?.let { "${it}p" } ?: "Photo"
            },
            mimeType = if (isVideo) {
                chosen.mimeType.takeIf { it.startsWith("video/", ignoreCase = true) } ?: "video/mp4"
            } else {
                chosen.mimeType.ifBlank { "image/jpeg" }
            },
            filename = chosen.filenameHint.ifBlank { media.filenameHint },
            targetUrl = chosen.url,
            headers = chosen.headers,
        )
    }

    /** Detected variants of the same asset on the same page (sniffer can expose several heights). */
    private fun variantCandidates(media: SniffedMedia): List<SniffedMedia> {
        val key = VideoResolutionCatalog.contentKey(media.url)
        val page = media.pageUrl
        val variants = _state.value.sniffedMedia.filter { other ->
            other.mediaType == MediaType.VIDEO &&
                other.pageUrl == page &&
                VideoResolutionCatalog.contentKey(other.url) == key
        }
        return (variants + media).distinctBy { it.id }
    }

    /**
     * Collapses sibling quality variants of the same asset into a single queue entry.
     *
     * The sniffer can surface `clip_1080.mp4` and `clip_720.mp4` as separate rows; selecting both
     * and picking a quality would otherwise enqueue the same file twice (and write duplicates to
     * the Gallery).
     */
    private fun collapseVariantDuplicates(items: List<SniffedMedia>): List<SniffedMedia> =
        items.distinctBy { item ->
            if (item.mediaType == MediaType.VIDEO) {
                "${item.pageUrl}|${VideoResolutionCatalog.contentKey(item.url)}"
            } else {
                "${item.pageUrl}|${item.url}"
            }
        }

    private fun launchSniffedVideoInFloatingPlayer(
        media: SniffedMedia,
        existingItemId: String?,
        qualityLabel: String? = null,
    ) {
        val canonicalPage = media.pageUrl.ifBlank { _state.value.activeUrl }
        val platform = PlatformDetector.detectFromUrl(canonicalPage)
        floatingPlayerLauncher.openStream(
            PlayerStreamRequest(
                streamUrl = media.url,
                title = _state.value.pageTitle.ifBlank { media.filenameHint },
                platform = platform,
                qualityLabel = qualityLabel ?: if (media.isHlsManifest) "HLS" else "HD MP4",
                mimeType = media.mimeType,
                canonicalSourceUrl = canonicalPage,
                engineUsed = if (media.isHlsManifest) EngineUsed.WEBVIEW else EngineUsed.DIRECT,
                formatId = media.id,
                filename = media.filenameHint,
                headers = media.headers,
                existingItemId = existingItemId,
            ),
        )
    }

    private fun updateTabInList(
        tabs: List<BrowserTabState>,
        tabId: String,
        url: String,
        title: String?,
    ): List<BrowserTabState> = tabs.map { tab ->
        if (tab.id == tabId) {
            tab.copy(
                url = url,
                title = title?.takeIf { it.isNotBlank() } ?: tab.title,
            )
        } else {
            tab
        }
    }

    private data class AdBlockOverlayBundle(
        val adBlockEnabled: Boolean,
        val popupBlockerEnabled: Boolean,
        val cosmeticFilterEnabled: Boolean,
        val bookmarks: List<BrowserBookmark>,
        val pausedDomains: Set<String>,
        val sessionStats: AdBlockSessionStats,
        val todayStats: AdBlockStats,
    )

    internal companion object {
        fun normalizeUserInputToUrl(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return DEFAULT_BROWSER_URL
            if (trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true)
            ) {
                return trimmed
            }
            if (!trimmed.contains(" ") && trimmed.contains(".")) {
                return "https://$trimmed"
            }
            val query = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            return Uri.parse("https://duckduckgo.com/?q=$query").toString()
        }

        fun normalizeBookmarkUrl(rawInput: String): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty() || trimmed.equals("https://", ignoreCase = true) || trimmed.equals("http://", ignoreCase = true)) {
                return null
            }
            val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else if (!trimmed.contains(" ") && trimmed.contains(".")) {
                "https://$trimmed"
            } else {
                return null
            }
            val parsed = runCatching { URI(candidate) }.getOrNull() ?: return null
            val host = parsed.host
            return if (!host.isNullOrBlank()) candidate else null
        }

        fun hostOrTitle(url: String): String =
            runCatching { URI(url).host?.removePrefix("www.")?.takeIf { it.isNotBlank() } }
                .getOrNull()
                ?: "Bookmark"

        fun urlsMatchForBookmark(urlA: String, urlB: String): Boolean {
            val cleanA = urlA.trim().trimEnd('/')
            val cleanB = urlB.trim().trimEnd('/')
            return cleanA.equals(cleanB, ignoreCase = true)
        }
    }
}
