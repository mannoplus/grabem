package com.grabem.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.grabem.app.player.PipPlayerActivity
import com.grabem.app.share.BrowserHandoffContract
import com.grabem.app.share.DirectSharedUriInput
import com.grabem.app.share.ShareFallbackNotifier
import com.grabem.app.share.ShareRouteDecision
import com.grabem.app.share.ShareStreamCoordinator
import com.grabem.core.common.ShareTextParser
import com.grabem.core.designsystem.component.ClawProgressBar
import com.grabem.core.designsystem.component.FormatSelectionMode
import com.grabem.core.designsystem.component.GrabFormatBottomSheet
import com.grabem.core.designsystem.component.GrabFormatSheetUiState
import com.grabem.core.designsystem.component.GrabSheetReducer
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.component.buildInitialResolvedSheetState
import com.grabem.core.designsystem.component.toEnqueueBatchRequest
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.MediaProbeException
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.model.VaultEntry
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.domain.repository.MediaExtractorGateway
import com.grabem.core.domain.repository.MediaSaveRequest
import com.grabem.core.domain.repository.MediaStoreRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.repository.VaultRepository
import com.grabem.core.domain.util.PlatformDetector
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.core.media.player.PipAvailabilityGuard
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface ShareIntakeUiState {
    data class ProbingOverlay(
        val platform: Platform,
        val statusLabel: String,
    ) : ShareIntakeUiState

    data object ProcessingBinary : ShareIntakeUiState
    data class UrlSheet(val sheetState: GrabFormatSheetUiState) : ShareIntakeUiState
    data class DirectMediaResult(
        val platform: Platform,
        val savedCount: Int,
        val totalCount: Int,
        val errorMessage: String? = null,
    ) : ShareIntakeUiState

    data class Error(val message: String) : ShareIntakeUiState
}

sealed interface ShareActivityEvent {
    data class EnqueuedAndReturnToCaller(val message: String) : ShareActivityEvent
    data class OpenInBrowser(val url: String) : ShareActivityEvent
    data class LaunchPip(
        val payload: SharedMediaPayload,
        val autoDownload: Boolean,
    ) : ShareActivityEvent

    data class LaunchBrowserFallback(
        val targetUrl: String? = null,
        val payload: SharedMediaPayload? = null,
        val reason: PipFallbackReason,
        val autoDownload: Boolean = false,
    ) : ShareActivityEvent
}

@HiltViewModel
class ShareReceiverViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaStoreRepository: MediaStoreRepository,
    private val vaultRepository: VaultRepository,
    private val mediaExtractorGateway: MediaExtractorGateway,
    private val orchestrator: BatchDownloadOrchestrator,
    private val preferencesRepository: UserPreferencesRepository,
    private val floatingPlayerLauncher: FloatingPlayerLauncher,
) : ViewModel() {

    private val _state = MutableStateFlow<ShareIntakeUiState>(
        ShareIntakeUiState.ProbingOverlay(Platform.GENERIC, "Preparing Grab'em..."),
    )
    val state: StateFlow<ShareIntakeUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ShareActivityEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ShareActivityEvent> = _events.asSharedFlow()

    private var probeJob: Job? = null

    fun handleIntent(intent: Intent, referrerPackage: String?) {
        probeJob?.cancel()
        val action = intent.action
        val type = intent.type.orEmpty()

        if ((action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) &&
            type.startsWith("text/")
        ) {
            val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ?: intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.joinToString(" ")
            val url = ShareTextParser.extractFirstUrl(rawText)
            if (url == null) {
                _state.value = ShareIntakeUiState.Error("No valid http(s) URL found in shared text.")
            } else {
                val normalized = ShareTextParser.normalizeUrl(url)
                startUrlProbe(normalized)
            }
            return
        }

        if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) {
            probeJob = viewModelScope.launch {
                val platform = inferPlatformFromReferrer(referrerPackage)
                val uris = extractStreamUris(intent, action)
                if (uris.isEmpty()) {
                    _state.value = ShareIntakeUiState.Error("No readable media URI received.")
                    return@launch
                }

                val prefs = preferencesRepository.preferences.first()
                if (prefs.shareToPipBehavior == ShareToPiPBehavior.BOTTOM_SHEET_ONLY) {
                    _state.value = ShareIntakeUiState.ProcessingBinary
                    ingestDirectMediaUris(uris, referrerPackage)
                    return@launch
                }

                _state.value = ShareIntakeUiState.ProbingOverlay(
                    platform = platform,
                    statusLabel = if (uris.size > 1) "Preparing ${uris.size} shared items..." else "Preparing shared media...",
                )
                val inputs = uris.map { uri ->
                    DirectSharedUriInput(
                        uriString = uri.toString(),
                        mimeType = context.contentResolver.getType(uri) ?: "image/jpeg",
                    )
                }
                val payload = ShareStreamCoordinator.buildPayloadFromDirectUris(inputs, platform)
                if (payload == null) {
                    _state.value = ShareIntakeUiState.Error("Unable to open shared media URI.")
                    return@launch
                }
                val pipStatus = PipAvailabilityGuard.canEnterPip(context)
                dispatchRouteDecision(
                    ShareStreamCoordinator.decideRouteForPayload(
                        payload = payload,
                        behavior = prefs.shareToPipBehavior,
                        pipStatus = pipStatus,
                    ),
                )
            }
            return
        }

        _state.value = ShareIntakeUiState.Error("Unsupported share action.")
    }

    fun startUrlProbe(url: String) {
        probeJob?.cancel()
        val platform = PlatformDetector.detectFromUrl(url)
        probeJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val behavior = prefs.shareToPipBehavior

            if (behavior == ShareToPiPBehavior.BOTTOM_SHEET_ONLY) {
                _state.value = ShareIntakeUiState.UrlSheet(GrabFormatSheetUiState.Loading(url, platform))
            } else {
                _state.value = ShareIntakeUiState.ProbingOverlay(
                    platform = platform,
                    statusLabel = "Extracting ${platform.displayName} media...",
                )
            }

            mediaExtractorGateway.probeUrl(url).fold(
                onSuccess = { probe ->
                    if (behavior == ShareToPiPBehavior.BOTTOM_SHEET_ONLY) {
                        _state.value = ShareIntakeUiState.UrlSheet(
                            buildInitialResolvedSheetState(probe, prefs),
                        )
                        return@fold
                    }

                    val headers = buildAuthenticatedHeaders(probe.canonicalUrl)
                    val payload = ShareStreamCoordinator.buildPayloadFromProbe(
                        probe = probe,
                        preferredResolution = prefs.defaultVideoResolution,
                        httpHeaders = headers,
                    )
                    val pipStatus = PipAvailabilityGuard.canEnterPip(context)
                    dispatchRouteDecision(
                        ShareStreamCoordinator.decideRouteForProbeSuccess(
                            probe = probe,
                            payload = payload,
                            behavior = behavior,
                            pipStatus = pipStatus,
                        ),
                    )
                },
                onFailure = { err ->
                    val probeErr = (err as? MediaProbeException)?.error
                    val failureCode = probeErr?.code ?: ProbeFailureCode.NETWORK_ERROR
                    val message = probeErr?.message ?: err.message ?: "Unable to extract stream metadata."

                    if (behavior == ShareToPiPBehavior.BOTTOM_SHEET_ONLY) {
                        val cobaltConfigured = prefs.cobaltEnabled && prefs.cobaltBaseUrl.isNotBlank()
                        _state.value = ShareIntakeUiState.UrlSheet(
                            GrabFormatSheetUiState.Failed(
                                url = url,
                                platform = probeErr?.platform ?: platform,
                                code = failureCode,
                                message = message,
                                isCobaltConfigured = cobaltConfigured,
                            ),
                        )
                    } else {
                        dispatchRouteDecision(
                            ShareStreamCoordinator.decideRouteForProbeFailure(
                                sourceUrl = url,
                                failureCode = failureCode,
                                errorMessage = message,
                                behavior = behavior,
                            ),
                        )
                    }
                },
            )
        }
    }

    private suspend fun dispatchRouteDecision(decision: ShareRouteDecision) {
        when (decision) {
            is ShareRouteDecision.OpenPip -> {
                _events.emit(
                    ShareActivityEvent.LaunchPip(
                        payload = decision.payload,
                        autoDownload = decision.autoDownload,
                    ),
                )
            }
            is ShareRouteDecision.OpenBrowserMediaStage -> {
                _events.emit(
                    ShareActivityEvent.LaunchBrowserFallback(
                        payload = decision.payload,
                        reason = decision.reason,
                        autoDownload = decision.autoDownload,
                    ),
                )
            }
            is ShareRouteDecision.OpenBrowserUrl -> {
                _events.emit(
                    ShareActivityEvent.LaunchBrowserFallback(
                        targetUrl = decision.url,
                        reason = decision.reason,
                    ),
                )
            }
            is ShareRouteDecision.ShowBottomSheet -> {
                val prefs = preferencesRepository.preferences.first()
                _state.value = ShareIntakeUiState.UrlSheet(
                    buildInitialResolvedSheetState(decision.probe, prefs),
                )
            }
            is ShareRouteDecision.ShowError -> {
                _state.value = ShareIntakeUiState.Error(decision.message)
            }
        }
    }

    private fun buildAuthenticatedHeaders(canonicalUrl: String): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to GrabPlayerController.DEFAULT_MOBILE_USER_AGENT,
        )
        if (canonicalUrl.startsWith("http://", ignoreCase = true) ||
            canonicalUrl.startsWith("https://", ignoreCase = true)
        ) {
            headers["Referer"] = canonicalUrl
            val cookie = runCatching { CookieManager.getInstance().getCookie(canonicalUrl) }.getOrNull()
            if (!cookie.isNullOrBlank()) {
                headers["Cookie"] = cookie
            }
        }
        return headers
    }

    fun tryCobaltFallback(url: String) {
        probeJob?.cancel()
        val platform = PlatformDetector.detectFromUrl(url)
        _state.value = ShareIntakeUiState.UrlSheet(GrabFormatSheetUiState.Loading(url, platform))
        probeJob = viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            mediaExtractorGateway.probeWithCobaltFallback(url).fold(
                onSuccess = { probe ->
                    _state.value = ShareIntakeUiState.UrlSheet(
                        buildInitialResolvedSheetState(probe, prefs),
                    )
                },
                onFailure = { err ->
                    val probeErr = (err as? MediaProbeException)?.error
                    _state.value = ShareIntakeUiState.UrlSheet(
                        GrabFormatSheetUiState.Failed(
                            url = url,
                            platform = probeErr?.platform ?: platform,
                            code = probeErr?.code ?: ProbeFailureCode.UNSUPPORTED_URL,
                            message = probeErr?.message ?: err.message ?: "Cobalt fallback failed.",
                            isCobaltConfigured = false,
                        ),
                    )
                },
            )
        }
    }

    fun selectMode(mode: FormatSelectionMode) {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return@launch
            val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return@launch
            _state.value = ShareIntakeUiState.UrlSheet(
                GrabSheetReducer.selectMode(resolved, mode, prefs),
            )
        }
    }

    fun selectFormat(formatId: String) {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        _state.value = ShareIntakeUiState.UrlSheet(
            GrabSheetReducer.selectFormat(resolved, formatId),
        )
    }

    fun toggleCarouselItem(itemIndex: Int) {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        _state.value = ShareIntakeUiState.UrlSheet(
            GrabSheetReducer.toggleCarouselItem(resolved, itemIndex),
        )
    }

    fun toggleSelectAllCarousel() {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        _state.value = ShareIntakeUiState.UrlSheet(
            GrabSheetReducer.toggleSelectAllCarousel(resolved),
        )
    }

    fun toggleSlideshowAudio(include: Boolean) {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        _state.value = ShareIntakeUiState.UrlSheet(
            GrabSheetReducer.toggleSlideshowAudio(resolved, include),
        )
    }

    fun dismissBulkWarning() {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val resolved = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        _state.value = ShareIntakeUiState.UrlSheet(resolved.copy(bulkWarning = null))
    }

    fun confirmEnqueue(bypassCookieWarning: Boolean) {
        val sheetWrapper = _state.value as? ShareIntakeUiState.UrlSheet ?: return
        val current = sheetWrapper.sheetState as? GrabFormatSheetUiState.Resolved ?: return
        viewModelScope.launch {
            _state.value = ShareIntakeUiState.UrlSheet(
                current.copy(isSubmitting = true, inlineError = null),
            )
            val request = current.toEnqueueBatchRequest(bypassCookieWarning = bypassCookieWarning)
            orchestrator.enqueueBatch(request).fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is EnqueueBatchOutcome.Enqueued -> {
                            val firstItemId = outcome.itemIds.firstOrNull()
                            val prefs = preferencesRepository.preferences.first()
                            if (prefs.autoPlayGrabbedVideoInWindow && firstItemId != null) {
                                val probe = current.probeResult
                                val videoItem = probe.items.firstOrNull { it.mediaType == MediaType.VIDEO }
                                val fmt = videoItem?.formats?.firstOrNull { it.formatId == current.selectedFormatId }
                                    ?: videoItem?.formats?.firstOrNull { !it.directUrl.isNullOrBlank() }
                                val streamUrl = fmt?.directUrl?.takeIf {
                                    it.startsWith("http://", ignoreCase = true) ||
                                        it.startsWith("https://", ignoreCase = true)
                                }
                                if (streamUrl != null && fmt != null) {
                                    floatingPlayerLauncher.openStream(
                                        PlayerStreamRequest(
                                            streamUrl = streamUrl,
                                            title = probe.title,
                                            author = probe.author,
                                            platform = probe.platform,
                                            qualityLabel = fmt.qualityLabel,
                                            mimeType = fmt.mimeType,
                                            canonicalSourceUrl = probe.canonicalUrl,
                                            engineUsed = probe.engineUsed,
                                            formatId = fmt.formatId,
                                            existingItemId = firstItemId,
                                        ),
                                    )
                                }
                            }
                            val count = outcome.itemIds.size
                            val msg = if (count > 1) {
                                "Grabbing $count items in background"
                            } else {
                                "Grabbing in background"
                            }
                            _events.tryEmit(ShareActivityEvent.EnqueuedAndReturnToCaller(msg))
                        }
                        is EnqueueBatchOutcome.RequiresCookieSafetyConfirmation -> {
                            _state.value = ShareIntakeUiState.UrlSheet(
                                current.copy(isSubmitting = false, bulkWarning = outcome.warning),
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _state.value = ShareIntakeUiState.UrlSheet(
                        current.copy(
                            isSubmitting = false,
                            inlineError = err.message ?: "Failed to queue download",
                        ),
                    )
                },
            )
        }
    }

    fun cancelOngoingWork() {
        probeJob?.cancel()
    }

    private suspend fun ingestDirectMediaUris(uris: List<Uri>, referrerPackage: String?) {
        val platform = inferPlatformFromReferrer(referrerPackage)
        val prefs = preferencesRepository.preferences.first()
        val customTree = prefs.safOutputTreeUri.takeIf { it.isNotBlank() }

        var saved = 0
        val createdEntries = mutableListOf<VaultEntry>()
        val now = System.currentTimeMillis()

        uris.forEachIndexed { index, uri ->
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val mediaType = when {
                mime.startsWith("video/") -> MediaType.VIDEO
                mime.startsWith("audio/") -> MediaType.AUDIO
                else -> MediaType.IMAGE
            }
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?: when (mediaType) {
                    MediaType.VIDEO -> "mp4"
                    MediaType.AUDIO -> "m4a"
                    MediaType.IMAGE -> "jpg"
                }
            val filename = "grabem_${platform.shortCode.lowercase()}_${now}_$index.$ext"
            val result = mediaStoreRepository.saveFromUri(
                sourceUriString = uri.toString(),
                request = MediaSaveRequest(
                    filename = filename,
                    mimeType = mime,
                    mediaType = mediaType,
                    customTreeUri = customTree,
                ),
            )
            result.onSuccess { savedFile ->
                saved++
                createdEntries += VaultEntry(
                    entryId = UUID.randomUUID().toString(),
                    itemId = null,
                    platform = platform,
                    mediaType = mediaType,
                    title = "${platform.displayName} Media",
                    author = null,
                    tags = listOf("share-sheet", platform.displayName.lowercase()),
                    isFavorite = false,
                    durationMs = null,
                    resolutionLabel = null,
                    fileSizeBytes = savedFile.fileSizeBytes,
                    mimeType = mime,
                    mediastoreUri = savedFile.uriString,
                    localFilename = filename,
                    isMissingOnDisk = false,
                    isDeleted = false,
                    createdAt = now + index,
                )
            }
        }

        if (createdEntries.isNotEmpty()) {
            vaultRepository.upsertEntries(createdEntries)
        }

        _state.value = ShareIntakeUiState.DirectMediaResult(
            platform = platform,
            savedCount = saved,
            totalCount = uris.size,
            errorMessage = if (saved == 0) "Unable to save shared media to Gallery." else null,
        )
    }

    private fun extractStreamUris(intent: Intent, action: String?): List<Uri> {
        val result = linkedSetOf<Uri>()
        if (action == Intent.ACTION_SEND) {
            val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (single != null) result += single
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val multi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            multi?.let { result.addAll(it) }
        }
        val clip = intent.clipData
        if (result.isEmpty() && clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { result += it }
            }
        }
        return result.toList()
    }

    private fun inferPlatformFromReferrer(pkg: String?): Platform {
        val p = pkg?.lowercase().orEmpty()
        return when {
            p.contains("line") -> Platform.LINE
            p.contains("discord") -> Platform.DISCORD
            p.contains("instagram") -> Platform.INSTAGRAM
            p.contains("twitter") || p.contains("com.twitter") -> Platform.X
            p.contains("tiktok") || p.contains("musically") -> Platform.TIKTOK
            p.contains("reddit") -> Platform.REDDIT
            p.contains("threads") || p.contains("barcelona") -> Platform.THREADS
            p.contains("bsky") -> Platform.BLUESKY
            else -> Platform.GENERIC
        }
    }
}

@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    private val viewModel: ShareReceiverViewModel by viewModels()

    @Inject
    lateinit var fallbackNotifier: ShareFallbackNotifier

    @Volatile
    private var isActivityInForeground: Boolean = false

    override fun onResume() {
        super.onResume()
        isActivityInForeground = true
    }

    override fun onPause() {
        isActivityInForeground = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        viewModel.handleIntent(intent, referrer?.host)

        setContent {
            GrabemTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()

                LaunchedEffect(viewModel) {
                    viewModel.events.collect { event ->
                        when (event) {
                            is ShareActivityEvent.EnqueuedAndReturnToCaller -> {
                                Toast.makeText(this@ShareReceiverActivity, event.message, Toast.LENGTH_SHORT).show()
                                finishAndRemoveTask()
                            }
                            is ShareActivityEvent.OpenInBrowser -> {
                                launchMainBrowser(event.url)
                            }
                            is ShareActivityEvent.LaunchPip -> {
                                val targetIntent = PipPlayerActivity.createPayloadIntent(
                                    context = this@ShareReceiverActivity,
                                    payload = event.payload,
                                    autoEnterPip = true,
                                    autoDownload = event.autoDownload,
                                )
                                launchOrNotifyBalSafe(
                                    targetIntent = targetIntent,
                                    notifyTitle = event.payload.batchTitle,
                                    notifySubtitle = "Tap to open in Grab'em PiP",
                                )
                            }
                            is ShareActivityEvent.LaunchBrowserFallback -> {
                                val targetIntent = BrowserHandoffContract.createBrowserFallbackIntent(
                                    context = this@ShareReceiverActivity,
                                    targetUrl = event.targetUrl,
                                    mediaPayload = event.payload,
                                    fallbackReason = event.reason,
                                    autoDownload = event.autoDownload,
                                )
                                launchOrNotifyBalSafe(
                                    targetIntent = targetIntent,
                                    notifyTitle = event.payload?.batchTitle ?: "Open in Grab'em Browser",
                                    notifySubtitle = "Tap to view and grab media in Grab'em Browser",
                                )
                            }
                        }
                    }
                }

                when (val current = state) {
                    is ShareIntakeUiState.ProbingOverlay -> {
                        ShareProbingOverlayCard(
                            platform = current.platform,
                            statusLabel = current.statusLabel,
                            onCancel = {
                                viewModel.cancelOngoingWork()
                                finish()
                            },
                        )
                    }

                    is ShareIntakeUiState.UrlSheet -> {
                        GrabFormatBottomSheet(
                            state = current.sheetState,
                            transparentScrim = true,
                            onDismiss = {
                                viewModel.cancelOngoingWork()
                                finishAndRemoveTask()
                            },
                            onSelectMode = viewModel::selectMode,
                            onSelectFormat = viewModel::selectFormat,
                            onToggleCarouselItem = viewModel::toggleCarouselItem,
                            onToggleSelectAllCarousel = viewModel::toggleSelectAllCarousel,
                            onToggleSlideshowAudio = viewModel::toggleSlideshowAudio,
                            onConfirmGrab = viewModel::confirmEnqueue,
                            onDismissBulkWarning = viewModel::dismissBulkWarning,
                            onRetryProbe = {
                                val retryUrl = when (val s = current.sheetState) {
                                    is GrabFormatSheetUiState.Failed -> s.url
                                    is GrabFormatSheetUiState.Loading -> s.url
                                    is GrabFormatSheetUiState.Resolved -> s.probeResult.canonicalUrl
                                }
                                viewModel.startUrlProbe(retryUrl)
                            },
                            onOpenInBrowser = { targetUrl ->
                                launchMainBrowser(targetUrl)
                            },
                            onTryCobaltFallback = viewModel::tryCobaltFallback,
                        )
                    }

                    else -> {
                        DirectBinaryOrErrorOverlay(
                            state = current,
                            onOpenVault = {
                                startActivity(
                                    Intent(this@ShareReceiverActivity, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra(EXTRA_OPEN_VAULT, true)
                                    },
                                )
                                finishAndRemoveTask()
                            },
                            onDismiss = { finishAndRemoveTask() },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(intent, referrer?.host)
    }

    private fun launchOrNotifyBalSafe(
        targetIntent: Intent,
        notifyTitle: String,
        notifySubtitle: String,
    ) {
        if (ShareStreamCoordinator.shouldUseFallbackNotification(isActivityInForeground) || isFinishing || isDestroyed) {
            fallbackNotifier.notifyReadyToOpen(
                title = notifyTitle,
                subtitle = notifySubtitle,
                targetIntent = targetIntent,
            )
            if (!isFinishing && !isDestroyed) finish()
            return
        }
        val launched = runCatching {
            startActivity(targetIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            fallbackNotifier.notifyReadyToOpen(
                title = notifyTitle,
                subtitle = notifySubtitle,
                targetIntent = targetIntent,
            )
        }
        finish()
    }

    private fun launchMainBrowser(url: String) {
        val intent = BrowserHandoffContract.createBrowserFallbackIntent(
            context = this,
            targetUrl = url,
            fallbackReason = PipFallbackReason.EXTRACTION_REQUIRES_BROWSER,
        )
        launchOrNotifyBalSafe(
            targetIntent = intent,
            notifyTitle = "Open in Grab'em Browser",
            notifySubtitle = url,
        )
    }

    companion object {
        const val EXTRA_OPEN_BROWSER_URL = "extra_open_browser_url"
        const val EXTRA_OPEN_VAULT = "extra_open_vault"
    }
}

@Composable
private fun ShareProbingOverlayCard(
    platform: Platform,
    statusLabel: String,
    onCancel: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(GrabemSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceElevated,
            border = BorderStroke(1.dp, colors.primaryAction),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.5.dp,
                    color = colors.primaryAction,
                    trackColor = colors.borderGraphite,
                    modifier = Modifier.size(28.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    PlatformBadge(platform = platform)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = colors.textSecondary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DirectBinaryOrErrorOverlay(
    state: ShareIntakeUiState,
    onOpenVault: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Box(modifier = Modifier.fillMaxSize()) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = colors.surfaceElevated,
            scrimColor = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
                verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
            ) {
                when (state) {
                    is ShareIntakeUiState.ProcessingBinary -> {
                        Text(
                            text = "Saving Shared Media to Vault...",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        ClawProgressBar(progress = 0.5f, isIndeterminate = true)
                    }

                    is ShareIntakeUiState.DirectMediaResult -> {
                        val tone = when {
                            state.savedCount == 0 -> StatusTone.ERROR
                            state.savedCount < state.totalCount -> StatusTone.WARNING
                            else -> StatusTone.COMPLETED
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformBadge(platform = state.platform)
                            ImpactStatusPill(
                                label = "${state.savedCount} of ${state.totalCount} saved",
                                tone = tone,
                            )
                        }
                        Text(
                            text = state.errorMessage
                                ?: "Saved ${state.savedCount} of ${state.totalCount} items directly to Gallery & Vault (zero network traffic).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                border = BorderStroke(1.dp, colors.borderGraphite),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                            ) {
                                Text("Done", color = colors.textSecondary)
                            }
                            Button(
                                onClick = onOpenVault,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.primaryAction,
                                    contentColor = colors.onPrimaryAction,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                            ) {
                                Text("Open Vault")
                            }
                        }
                    }

                    is ShareIntakeUiState.Error -> {
                        ImpactStatusPill(label = "Intake Error", tone = StatusTone.ERROR)
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                        )
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.surfaceElevatedAlt,
                                contentColor = colors.textPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Dismiss")
                        }
                    }

                    is ShareIntakeUiState.ProbingOverlay,
                    is ShareIntakeUiState.UrlSheet,
                    -> Unit
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
