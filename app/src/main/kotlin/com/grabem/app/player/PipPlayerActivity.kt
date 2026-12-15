package com.grabem.app.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.grabem.app.share.BrowserHandoffContract
import com.grabem.core.designsystem.component.GrabResolutionBottomSheet
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.BatchEnqueueItemSpec
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.player.MediaSlideItem
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.domain.player.withoutVideoPosters
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.core.media.player.GrabPlayerUiState
import com.grabem.core.media.player.PipAvailabilityGuard
import com.grabem.core.media.player.PipSupportStatus
import com.grabem.core.media.player.VideoDimensionAnalyzer
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class PipStageState(
    val payload: SharedMediaPayload? = null,
    val activeSlideIndex: Int = 0,
    val selectedSlideIndices: Set<Int> = emptySet(),
    val isImageCropped: Boolean = false,
    val isInPipMode: Boolean = false,
    val activeWidth: Int = 0,
    val activeHeight: Int = 0,
    val activeBatchId: String? = null,
    val batchDownloadState: PlayerDownloadHudState = PlayerDownloadHudState.Idle,
)

/**
 * Dedicated `singleTask` Activity providing Android System Picture-in-Picture (PiP) and
 * expanded full-screen playback for videos, single photos, multi-photo carousels, and
 * mixed-media posts.
 *
 * Enforces:
 * - SingleTask `onNewIntent` hot-swap without duplicate windows
 * - Strict `[0.4184f, 2.39f]` aspect ratio clamping for both photos and videos
 * - Dynamic max-3 PiP `RemoteAction` buttons
 * - Runtime PiP-rejected fallback handoff to `MainActivity` (`ACTION_OPEN_IN_GRAB_BROWSER`)
 * - Independent `WorkManager` concurrent downloads surviving PiP dismissal
 */
@AndroidEntryPoint
class PipPlayerActivity : ComponentActivity() {

    @Inject
    lateinit var playerController: GrabPlayerController

    @Inject
    lateinit var orchestrator: BatchDownloadOrchestrator

    @Inject
    lateinit var downloadRepository: DownloadRepository

    private val stageState = MutableStateFlow(PipStageState())
    private val enqueueInFlight = AtomicBoolean(false)
    private var hasEnteredPip = false
    private var autoEnterPipRequestedAtMs: Long = 0L
    private var autoPipFlowActive: Boolean = false
    private var fallbackDispatched: Boolean = false

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PLAY_PAUSE, ACTION_PIP_TOGGLE_PLAY -> playerController.togglePlayPause()
                ACTION_TOGGLE_IMAGE_FIT -> stageState.update { it.copy(isImageCropped = !it.isImageCropped) }
                ACTION_PREV_SLIDE -> moveCarouselSlide(delta = -1)
                ACTION_NEXT_SLIDE -> moveCarouselSlide(delta = +1)
                ACTION_GRAB_MEDIA, ACTION_PIP_TRIGGER_GRAB -> enqueueAllOrActive()
                ACTION_EXPAND_PLAYER -> expandFromPip()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        super.onCreate(savedInstanceState)

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter().apply {
                addAction(ACTION_PLAY_PAUSE)
                addAction(ACTION_PIP_TOGGLE_PLAY)
                addAction(ACTION_TOGGLE_IMAGE_FIT)
                addAction(ACTION_PREV_SLIDE)
                addAction(ACTION_NEXT_SLIDE)
                addAction(ACTION_GRAB_MEDIA)
                addAction(ACTION_PIP_TRIGGER_GRAB)
                addAction(ACTION_EXPAND_PLAYER)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        observeBatchProgress()
        applyIncomingIntent(intent)

        setContent {
            val playerUi by playerController.uiState.collectAsStateWithLifecycle()
            val stage by stageState.collectAsStateWithLifecycle()
            val resolutionPrompt by playerController.resolutionPrompt.collectAsStateWithLifecycle()
            val effectiveDownloadState = resolveDownloadHudState(stage, playerUi)

            LaunchedEffect(
                stage.payload,
                stage.activeSlideIndex,
                stage.isImageCropped,
                stage.activeWidth,
                stage.activeHeight,
                playerUi.geometry,
                playerUi.isPlaying,
                effectiveDownloadState,
                playerUi.autoEnterPipEnabled,
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        setPictureInPictureParams(buildPipParams(stage, playerUi, effectiveDownloadState))
                    }
                }
            }

            // Legacy floating-player mode closes if dismissed externally
            LaunchedEffect(stage.payload, playerUi.isVisible) {
                if (stage.payload == null && !playerUi.isVisible) {
                    finish()
                }
            }

            GrabemTheme {
                PipUnifiedMediaStage(
                    stage = stage,
                    playerUi = playerUi,
                    downloadState = effectiveDownloadState,
                    playerController = playerController,
                    onSelectSlide = ::selectSlide,
                    onToggleSlideChecked = ::toggleSlideSelection,
                    onToggleImageFit = { stageState.update { it.copy(isImageCropped = !it.isImageCropped) } },
                    onImageDimensionsResolved = { w, h ->
                        stageState.update { it.copy(activeWidth = w, activeHeight = h) }
                        playerController.updateImageDimensions(w, h)
                    },
                    onGrabSelected = ::enqueueSelectedSlides,
                    onGrabAll = ::enqueueAllOrActive,
                    onReenterPip = { tryEnterPip(isAutoShareEntry = false) },
                    onClose = { finish() },
                )

                if (!stage.isInPipMode) {
                    resolutionPrompt?.let { prompt ->
                        GrabResolutionBottomSheet(
                            model = prompt.model,
                            onSelect = playerController::selectResolution,
                            onConfirm = playerController::confirmResolutionDownload,
                            onDismiss = playerController::dismissResolutionPrompt,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        fallbackDispatched = false
        applyIncomingIntent(intent)
    }

    private fun applyIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val payload = BrowserHandoffContract.decodePayload(intent.getStringExtra(EXTRA_MEDIA_PAYLOAD))
        val autoEnterPip = intent.getBooleanExtra(EXTRA_AUTO_ENTER_PIP, intent.getBooleanExtra(EXTRA_ENTER_PIP_IMMEDIATELY, true))
        val autoDownload = intent.getBooleanExtra(EXTRA_AUTO_DOWNLOAD, false)

        if (payload != null && payload.slides.isNotEmpty()) {
            val initialIdx = payload.initialSlideIndex.coerceIn(0, payload.slides.lastIndex)
            val initialSlide = payload.slides[initialIdx]
            stageState.value = PipStageState(
                payload = payload,
                activeSlideIndex = initialIdx,
                selectedSlideIndices = payload.slides.indices.toSet(),
                isImageCropped = false,
                isInPipMode = isInPictureInPictureMode,
                activeWidth = initialSlide.width,
                activeHeight = initialSlide.height,
                activeBatchId = payload.existingBatchId,
                batchDownloadState = PlayerDownloadHudState.Idle,
            )
            activateSlidePlayback(payload, initialSlide, payload.initialPositionMs)
            if (autoDownload && payload.existingBatchId == null) {
                enqueueAllOrActive()
            }
        } else {
            playerController.setPipActive(true)
        }

        if (autoEnterPip) {
            tryEnterPip(isAutoShareEntry = payload != null)
        }
    }

    private fun tryEnterPip(isAutoShareEntry: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            if (isAutoShareEntry) fallbackToBrowser(PipFallbackReason.PIP_DISABLED)
            return
        }
        val pipSupport = PipAvailabilityGuard.canEnterPip(this)
        if (pipSupport != PipSupportStatus.Supported) {
            if (isAutoShareEntry) {
                fallbackToBrowser(PipFallbackReason.PIP_DISABLED)
            } else {
                Toast.makeText(this, "Picture-in-Picture is disabled in system settings", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val stage = stageState.value
        val playerUi = playerController.uiState.value
        val params = buildPipParams(stage, playerUi, resolveDownloadHudState(stage, playerUi))
        autoPipFlowActive = isAutoShareEntry
        autoEnterPipRequestedAtMs = SystemClock.elapsedRealtime()

        val entered = runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
        if (!entered && isAutoShareEntry) {
            fallbackToBrowser(PipFallbackReason.PIP_REJECTED_BY_SYSTEM)
        }
    }

    private fun fallbackToBrowser(reason: PipFallbackReason) {
        if (fallbackDispatched) return
        fallbackDispatched = true
        val stage = stageState.value
        val payload = stage.payload ?: return
        val positionMs = playerController.currentPositionMs()
        val intent = BrowserHandoffContract.createBrowserFallbackIntent(
            context = this,
            mediaPayload = payload.copy(
                initialSlideIndex = stage.activeSlideIndex,
                initialPositionMs = positionMs,
                existingBatchId = stage.activeBatchId,
            ),
            initialPositionMs = positionMs,
            initialSlideIndex = stage.activeSlideIndex,
            fallbackReason = reason,
            autoDownload = false,
        )
        runCatching { startActivity(intent) }
        finish()
    }

    private fun activateSlidePlayback(
        payload: SharedMediaPayload,
        slide: MediaSlideItem,
        initialPositionMs: Long = 0L,
    ) {
        if (slide.mediaType == MediaType.VIDEO) {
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
            playerController.setPipActive(true)
        } else {
            playerController.pause()
            if (slide.width > 0 && slide.height > 0) {
                playerController.updateImageDimensions(slide.width, slide.height)
            }
        }
    }

    private fun selectSlide(index: Int) {
        val current = stageState.value
        val payload = current.payload ?: return
        if (payload.slides.isEmpty()) return
        val clamped = index.coerceIn(0, payload.slides.lastIndex)
        if (clamped == current.activeSlideIndex) return
        val slide = payload.slides[clamped]
        stageState.update {
            it.copy(
                activeSlideIndex = clamped,
                activeWidth = slide.width,
                activeHeight = slide.height,
            )
        }
        activateSlidePlayback(payload, slide)
    }

    private fun moveCarouselSlide(delta: Int) {
        val current = stageState.value
        val total = current.payload?.slides?.size ?: return
        if (total <= 1) return
        val nextIdx = if (delta >= 0) {
            PipRemoteActionPlanner.nextSlideIndex(current.activeSlideIndex, total)
        } else {
            PipRemoteActionPlanner.prevSlideIndex(current.activeSlideIndex, total)
        }
        selectSlide(nextIdx)
    }

    private fun toggleSlideSelection(index: Int) {
        stageState.update { current ->
            val next = current.selectedSlideIndices.toMutableSet()
            if (!next.add(index)) next.remove(index)
            current.copy(selectedSlideIndices = next)
        }
    }

    private fun enqueueSelectedSlides() {
        val stage = stageState.value
        val payload = stage.payload ?: return
        val chosen = payload.slides.filterIndexed { idx, _ -> idx in stage.selectedSlideIndices }
        if (chosen.isEmpty()) return
        enqueueSlides(payload, chosen)
    }

    private fun enqueueAllOrActive() {
        val stage = stageState.value
        val payload = stage.payload
        if (payload == null) {
            // A sheet cannot be rendered inside a compact PiP window, so notification grabs use
            // the saved default quality while expanded grabs still offer the picker.
            if (isInPictureInPictureMode) {
                playerController.triggerImmediateDownloadFromPlayer()
            } else {
                playerController.triggerDownloadFromPlayer()
            }
            return
        }
        enqueueSlides(payload, payload.slides.withoutVideoPosters())
    }

    private fun enqueueSlides(payload: SharedMediaPayload, slides: List<MediaSlideItem>) {
        if (slides.isEmpty()) return
        val currentDl = stageState.value.batchDownloadState
        if (currentDl is PlayerDownloadHudState.Downloading || currentDl is PlayerDownloadHudState.Saved) {
            return
        }
        if (!enqueueInFlight.compareAndSet(false, true)) {
            return
        }
        lifecycleScope.launch {
            try {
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
                            filename = slide.filename ?: "grabem_${System.currentTimeMillis()}_$idx.${if (slide.mediaType == MediaType.VIDEO) "mp4" else "jpg"}",
                            targetUrl = slide.mediaUrl,
                            headers = slide.httpHeaders,
                        )
                    },
                )
                orchestrator.enqueueBatch(request).fold(
                    onSuccess = { outcome ->
                        if (outcome is EnqueueBatchOutcome.Enqueued) {
                            stageState.update {
                                it.copy(
                                    activeBatchId = outcome.batchId,
                                    batchDownloadState = PlayerDownloadHudState.Downloading(
                                        progressPercent = 0,
                                        itemId = outcome.itemIds.firstOrNull().orEmpty(),
                                    ),
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        stageState.update {
                            it.copy(
                                batchDownloadState = PlayerDownloadHudState.Failed(
                                    message = err.message ?: "Unable to queue media",
                                    itemId = null,
                                ),
                            )
                        }
                    },
                )
            } finally {
                enqueueInFlight.set(false)
            }
        }
    }

    private fun observeBatchProgress() {
        lifecycleScope.launch {
            downloadRepository.observeBatchesWithItems().collect { batches ->
                val batchId = stageState.value.activeBatchId ?: return@collect
                val matched = batches.firstOrNull { it.batch.batchId == batchId } ?: return@collect
                val items = matched.items
                val nextState = when {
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
                stageState.update { it.copy(batchDownloadState = nextState) }
            }
        }
    }

    private fun expandFromPip() {
        val intent = Intent(this, PipPlayerActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_AUTO_ENTER_PIP, false)
        }
        runCatching { startActivity(intent) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = playerController.uiState.value
        val hasPayload = stageState.value.payload != null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !isInPictureInPictureMode &&
            (hasPayload || (state.autoEnterPipEnabled && state.isPlaying))
        ) {
            tryEnterPip(isAutoShareEntry = false)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        stageState.update { it.copy(isInPipMode = isInPictureInPictureMode) }
        if (isInPictureInPictureMode) {
            hasEnteredPip = true
            playerController.setPipActive(true)
        } else {
            val elapsedSinceAutoRequest = SystemClock.elapsedRealtime() - autoEnterPipRequestedAtMs
            val unexpectedEarlyRejection = autoPipFlowActive &&
                stageState.value.payload != null &&
                elapsedSinceAutoRequest in 0L until EARLY_PIP_REJECTION_WINDOW_MS
            if (unexpectedEarlyRejection) {
                fallbackToBrowser(PipFallbackReason.PIP_REJECTED_BY_SYSTEM)
                return
            }
            if (hasEnteredPip && stageState.value.payload == null) {
                // Legacy floating video overlay expansion
                playerController.setPipActive(false)
                finish()
            } else {
                playerController.setPipActive(false)
            }
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        // Release ExoPlayer cleanly without canceling WorkManager downloads
        if (stageState.value.payload != null) {
            playerController.dismiss()
        } else {
            playerController.setPipActive(false)
        }
        super.onDestroy()
    }

    private fun resolveDownloadHudState(
        stage: PipStageState,
        playerUi: GrabPlayerUiState,
    ): PlayerDownloadHudState = if (stage.payload != null) stage.batchDownloadState else playerUi.downloadState

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(
        stage: PipStageState,
        playerUi: GrabPlayerUiState,
        downloadState: PlayerDownloadHudState,
    ): PictureInPictureParams {
        val activeSlide = stage.payload?.slideAt(stage.activeSlideIndex)
        val safeAspectRatio = when {
            activeSlide?.mediaType == MediaType.IMAGE -> {
                val w = stage.activeWidth.takeIf { it > 0 } ?: activeSlide.width
                val h = stage.activeHeight.takeIf { it > 0 } ?: activeSlide.height
                VideoDimensionAnalyzer.toSafePipRationalForDimensions(w, h)
            }
            playerUi.geometry.isResolved -> {
                VideoDimensionAnalyzer.toSafePipRational(playerUi.geometry.aspectRatio)
            }
            activeSlide != null && activeSlide.width > 0 && activeSlide.height > 0 -> {
                VideoDimensionAnalyzer.toSafePipRationalForDimensions(activeSlide.width, activeSlide.height)
            }
            else -> VideoDimensionAnalyzer.toSafePipRationalForDimensions(0, 0)
        }

        val planned = PipRemoteActionPlanner.planActions(
            payload = stage.payload,
            activeSlideIndex = stage.activeSlideIndex,
            isPlaying = playerUi.isPlaying,
            isImageCropped = stage.isImageCropped,
            downloadState = downloadState,
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(safeAspectRatio)
            .setActions(planned.map { toRemoteAction(it, playerUi.isPlaying, downloadState) })

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(stage.payload != null || (playerUi.autoEnterPipEnabled && playerUi.isPlaying))
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun toRemoteAction(
        spec: PipActionSpec,
        isPlaying: Boolean,
        downloadState: PlayerDownloadHudState,
    ): RemoteAction {
        val (actionString, reqCode, iconRes) = when (spec.kind) {
            PipActionKind.PLAY_PAUSE -> Triple(
                ACTION_PLAY_PAUSE,
                REQ_PLAY_PAUSE,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            )
            PipActionKind.TOGGLE_IMAGE_FIT -> Triple(
                ACTION_TOGGLE_IMAGE_FIT,
                REQ_TOGGLE_FIT,
                android.R.drawable.ic_menu_crop,
            )
            PipActionKind.PREV_SLIDE -> Triple(
                ACTION_PREV_SLIDE,
                REQ_PREV_SLIDE,
                android.R.drawable.ic_media_previous,
            )
            PipActionKind.NEXT_SLIDE -> Triple(
                ACTION_NEXT_SLIDE,
                REQ_NEXT_SLIDE,
                android.R.drawable.ic_media_next,
            )
            PipActionKind.GRAB_MEDIA -> {
                val res = when (downloadState) {
                    is PlayerDownloadHudState.Saved -> android.R.drawable.checkbox_on_background
                    is PlayerDownloadHudState.Failed -> android.R.drawable.stat_notify_error
                    else -> android.R.drawable.stat_sys_download
                }
                Triple(ACTION_GRAB_MEDIA, REQ_GRAB_MEDIA, res)
            }
            PipActionKind.EXPAND_PLAYER -> Triple(
                ACTION_EXPAND_PLAYER,
                REQ_EXPAND,
                android.R.drawable.ic_menu_view,
            )
        }

        val pendingIntent = PendingIntent.getBroadcast(
            this,
            reqCode,
            Intent(actionString).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(
            Icon.createWithResource(this, iconRes),
            spec.title,
            spec.contentDescription,
            pendingIntent,
        ).apply {
            isEnabled = spec.enabled
        }
    }

    companion object {
        const val ACTION_PREV_SLIDE = "com.grabem.app.action.PIP_PREV_SLIDE"
        const val ACTION_NEXT_SLIDE = "com.grabem.app.action.PIP_NEXT_SLIDE"
        const val ACTION_PLAY_PAUSE = "com.grabem.app.action.PIP_PLAY_PAUSE"
        const val ACTION_TOGGLE_IMAGE_FIT = "com.grabem.app.action.PIP_TOGGLE_IMAGE_FIT"
        const val ACTION_GRAB_MEDIA = "com.grabem.app.action.PIP_GRAB_MEDIA"
        const val ACTION_EXPAND_PLAYER = "com.grabem.app.action.PIP_EXPAND_PLAYER"

        // Backward-compatible legacy action aliases
        const val ACTION_PIP_TOGGLE_PLAY = "com.grabem.app.action.PIP_TOGGLE_PLAY"
        const val ACTION_PIP_TRIGGER_GRAB = "com.grabem.app.action.PIP_TRIGGER_GRAB"

        const val EXTRA_MEDIA_PAYLOAD = "extra_media_payload"
        const val EXTRA_AUTO_ENTER_PIP = "extra_auto_enter_pip"
        const val EXTRA_AUTO_DOWNLOAD = "extra_auto_download"
        private const val EXTRA_ENTER_PIP_IMMEDIATELY = "extra_enter_pip_immediately"

        private const val EARLY_PIP_REJECTION_WINDOW_MS = 500L
        private const val REQ_PLAY_PAUSE = 4101
        private const val REQ_GRAB_MEDIA = 4102
        private const val REQ_PREV_SLIDE = 4103
        private const val REQ_NEXT_SLIDE = 4104
        private const val REQ_TOGGLE_FIT = 4105
        private const val REQ_EXPAND = 4106

        fun createIntent(
            context: Context,
            enterPipImmediately: Boolean = true,
        ): Intent = Intent(context, PipPlayerActivity::class.java).apply {
            putExtra(EXTRA_ENTER_PIP_IMMEDIATELY, enterPipImmediately)
            putExtra(EXTRA_AUTO_ENTER_PIP, enterPipImmediately)
        }

        fun createPayloadIntent(
            context: Context,
            payload: SharedMediaPayload,
            autoEnterPip: Boolean = true,
            autoDownload: Boolean = false,
        ): Intent = Intent(context, PipPlayerActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_MEDIA_PAYLOAD, BrowserHandoffContract.encodePayload(payload))
            putExtra(EXTRA_AUTO_ENTER_PIP, autoEnterPip)
            putExtra(EXTRA_AUTO_DOWNLOAD, autoDownload)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PipUnifiedMediaStage(
    stage: PipStageState,
    playerUi: GrabPlayerUiState,
    downloadState: PlayerDownloadHudState,
    playerController: GrabPlayerController,
    onSelectSlide: (Int) -> Unit,
    onToggleSlideChecked: (Int) -> Unit,
    onToggleImageFit: () -> Unit,
    onImageDimensionsResolved: (Int, Int) -> Unit,
    onGrabSelected: () -> Unit,
    onGrabAll: () -> Unit,
    onReenterPip: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val payload = stage.payload

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        if (payload == null || payload.slides.isEmpty()) {
            // Legacy FloatingVideoWindowOverlay PiP handoff
            Media3VideoSurface(
                playerController = playerController,
                modifier = Modifier.fillMaxSize(),
            )
            PipCompactStatusOverlay(
                slideLabel = null,
                mediaBadge = playerUi.activeRequest?.qualityLabel?.takeIf { it.isNotBlank() },
                downloadState = downloadState,
            )
            return@Box
        }

        val slides = payload.slides
        val activeSlide = payload.slideAt(stage.activeSlideIndex) ?: slides.first()

        if (stage.isInPipMode) {
            // Compact PiP Surface + minimal translucent HUD pills
            Box(modifier = Modifier.fillMaxSize()) {
                if (activeSlide.mediaType == MediaType.VIDEO) {
                    Media3VideoSurface(
                        playerController = playerController,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AuthenticatedPhotoView(
                        slide = activeSlide,
                        contentScale = if (stage.isImageCropped) ContentScale.Crop else ContentScale.Fit,
                        enableZoom = false,
                        onDimensionsResolved = onImageDimensionsResolved,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                PipCompactStatusOverlay(
                    slideLabel = if (slides.size > 1) "${stage.activeSlideIndex + 1} / ${slides.size}" else null,
                    mediaBadge = if (activeSlide.mediaType == MediaType.IMAGE) "IMG" else activeSlide.qualityLabel.ifBlank { "HD" },
                    downloadState = downloadState,
                )
            }
        } else {
            // Expanded Full-Screen Controls with HorizontalPager, pinch-to-zoom, seekbar, checkboxes & Grab CTAs
            val pagerState = rememberPagerState(
                initialPage = stage.activeSlideIndex.coerceIn(0, slides.lastIndex),
                pageCount = { slides.size },
            )
            LaunchedEffect(stage.activeSlideIndex) {
                if (pagerState.currentPage != stage.activeSlideIndex && stage.activeSlideIndex in slides.indices) {
                    pagerState.animateScrollToPage(stage.activeSlideIndex)
                }
            }
            LaunchedEffect(pagerState.currentPage) {
                if (pagerState.currentPage != stage.activeSlideIndex) {
                    onSelectSlide(pagerState.currentPage)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgCanvas)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.size(GrabemSpacing.touchTargetMin)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = colors.textPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = payload.batchTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = buildString {
                            append(payload.platform.displayName)
                            if (slides.size > 1) append(" · ${stage.activeSlideIndex + 1} / ${slides.size}")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                    if (activeSlide.mediaType == MediaType.IMAGE) {
                        IconButton(onClick = onToggleImageFit, modifier = Modifier.size(GrabemSpacing.touchTargetMin)) {
                            Icon(
                                imageVector = Icons.Rounded.FitScreen,
                                contentDescription = "Toggle Fit or Fill",
                                tint = if (stage.isImageCropped) colors.primaryAction else colors.textPrimary,
                            )
                        }
                    }
                    IconButton(onClick = onReenterPip, modifier = Modifier.size(GrabemSpacing.touchTargetMin)) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Re-enter PiP",
                            tint = colors.primaryAction,
                        )
                    }
                }

                // Media Stage Pager
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.bgCanvas),
                ) { pageIndex ->
                    val slide = slides[pageIndex]
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (slide.mediaType == MediaType.VIDEO) {
                            if (pageIndex == stage.activeSlideIndex) {
                                Media3VideoSurface(
                                    playerController = playerController,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                AuthenticatedPhotoView(
                                    slide = slide.copy(mediaUrl = slide.thumbnailUrl ?: slide.mediaUrl),
                                    contentScale = ContentScale.Fit,
                                    enableZoom = false,
                                    onDimensionsResolved = { _, _ -> },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        } else {
                            AuthenticatedPhotoView(
                                slide = slide,
                                contentScale = if (stage.isImageCropped) ContentScale.Crop else ContentScale.Fit,
                                enableZoom = true,
                                onDimensionsResolved = { w, h ->
                                    if (pageIndex == stage.activeSlideIndex) {
                                        onImageDimensionsResolved(w, h)
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        if (slides.size > 1) {
                            val checked = pageIndex in stage.selectedSlideIndices
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceElevated.copy(alpha = 0.85f),
                                border = BorderStroke(
                                    1.dp,
                                    if (checked) colors.primaryAction else colors.borderGraphite,
                                ),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(GrabemSpacing.md)
                                    .clickable { onToggleSlideChecked(pageIndex) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 10.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { onToggleSlideChecked(pageIndex) },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = colors.primaryAction,
                                            uncheckedColor = colors.textSecondary,
                                            checkmarkColor = colors.onPrimaryAction,
                                        ),
                                    )
                                    Text(
                                        text = "${pageIndex + 1}/${slides.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Video Playback Controls when active slide is VIDEO
                if (activeSlide.mediaType == MediaType.VIDEO) {
                    val dur = playerUi.durationMs.coerceAtLeast(1L)
                    val pos = playerUi.positionMs.coerceIn(0L, dur)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceElevated)
                            .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { playerController.togglePlayPause() },
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(
                                imageVector = if (playerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerUi.isPlaying) "Pause" else "Play",
                                tint = colors.primaryAction,
                            )
                        }
                        Slider(
                            value = pos.toFloat() / dur.toFloat(),
                            onValueChange = { frac -> playerController.seekTo((frac * dur).toLong()) },
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primaryAction,
                                activeTrackColor = colors.primaryAction,
                                inactiveTrackColor = colors.borderGraphite,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Bottom Grab Controls Bar
                Surface(
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderGraphite),
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                    ) {
                        if (slides.size > 1) {
                            Text(
                                text = "Selected ${stage.selectedSlideIndices.size} of ${slides.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (slides.size > 1 && stage.selectedSlideIndices.size < slides.size) {
                                OutlinedButton(
                                    onClick = onGrabSelected,
                                    enabled = stage.selectedSlideIndices.isNotEmpty() &&
                                        downloadState !is PlayerDownloadHudState.Downloading,
                                    border = BorderStroke(1.dp, colors.primaryAction),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                                ) {
                                    Text(
                                        text = "Grab Selected (${stage.selectedSlideIndices.size})",
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            val isSaved = downloadState is PlayerDownloadHudState.Saved
                            val isDownloading = downloadState is PlayerDownloadHudState.Downloading
                            Button(
                                onClick = onGrabAll,
                                enabled = !isDownloading && !isSaved,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSaved) colors.highlightAmber else colors.primaryAction,
                                    contentColor = if (isSaved) ComposeColor.Black else colors.onPrimaryAction,
                                    disabledContainerColor = if (isSaved) colors.highlightAmber else colors.surfaceElevatedAlt,
                                    disabledContentColor = if (isSaved) ComposeColor.Black else colors.textSecondary,
                                ),
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                            ) {
                                when (downloadState) {
                                    is PlayerDownloadHudState.Downloading -> {
                                        CircularProgressIndicator(
                                            progress = { downloadState.progressPercent / 100f },
                                            strokeWidth = 2.dp,
                                            color = colors.primaryAction,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Grabbing ${downloadState.progressPercent}%")
                                    }
                                    is PlayerDownloadHudState.Saved -> {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Saved to Gallery")
                                    }
                                    else -> {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        val cta = when {
                                            slides.size > 1 -> "Grab All (${slides.size})"
                                            activeSlide.mediaType == MediaType.IMAGE -> "Grab Photo"
                                            else -> "Grab Video ${activeSlide.qualityLabel}".trim()
                                        }
                                        Text(cta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Media3VideoSurface(
    playerController: GrabPlayerController,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(Color.parseColor("#050505"))
                player = playerController.getPlayer()
            }
        },
        update = { view ->
            val live = playerController.getPlayer()
            if (view.player !== live) view.player = live
        },
    )
}

@Composable
private fun AuthenticatedPhotoView(
    slide: MediaSlideItem,
    contentScale: ContentScale,
    enableZoom: Boolean,
    onDimensionsResolved: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scale by remember(slide.mediaUrl) { mutableFloatStateOf(1f) }
    var offset by remember(slide.mediaUrl) { mutableStateOf(Offset.Zero) }

    val request = remember(context, slide.mediaUrl, slide.httpHeaders) {
        val builder = ImageRequest.Builder(context)
            .data(slide.mediaUrl)
            .crossfade(true)
        if (slide.httpHeaders.isNotEmpty()) {
            val headers = NetworkHeaders.Builder().apply {
                slide.httpHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) set(k, v)
                }
            }.build()
            builder.httpHeaders(headers)
        }
        builder.build()
    }

    val zoomModifier = if (enableZoom) {
        Modifier
            .pointerInput(slide.mediaUrl) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(slide.mediaUrl) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    offset = if (nextScale > 1f) offset + pan else Offset.Zero
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
    } else {
        Modifier
    }

    AsyncImage(
        model = request,
        contentDescription = slide.qualityLabel.ifBlank { "Shared media preview" },
        contentScale = contentScale,
        onSuccess = { success ->
            val w = success.result.image.width
            val h = success.result.image.height
            if (w > 0 && h > 0) {
                onDimensionsResolved(w, h)
            }
        },
        modifier = modifier.then(zoomModifier),
    )
}

@Composable
private fun PipCompactStatusOverlay(
    slideLabel: String?,
    mediaBadge: String?,
    downloadState: PlayerDownloadHudState,
) {
    val colors = GrabemTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(6.dp),
    ) {
        if (!slideLabel.isNullOrBlank() || !mediaBadge.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ComposeColor(0xB8050505),
                border = BorderStroke(0.5.dp, colors.borderGraphite),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!slideLabel.isNullOrBlank()) {
                        Text(
                            text = slideLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textPrimary,
                        )
                    }
                    if (!mediaBadge.isNullOrBlank()) {
                        Text(
                            text = mediaBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primaryAction,
                        )
                    }
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = ComposeColor(0xCC121212),
            border = BorderStroke(
                1.dp,
                when (downloadState) {
                    is PlayerDownloadHudState.Saved -> colors.highlightAmber
                    is PlayerDownloadHudState.Failed -> colors.statusError
                    else -> colors.primaryAction
                },
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(22.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                when (downloadState) {
                    is PlayerDownloadHudState.Downloading -> {
                        CircularProgressIndicator(
                            progress = { (downloadState.progressPercent / 100f).coerceIn(0.05f, 1f) },
                            strokeWidth = 2.dp,
                            color = colors.primaryAction,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    is PlayerDownloadHudState.Saved -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Saved",
                            tint = colors.highlightAmber,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Grab ready",
                            tint = colors.primaryAction,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}
