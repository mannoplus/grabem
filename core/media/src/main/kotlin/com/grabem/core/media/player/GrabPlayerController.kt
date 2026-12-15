package com.grabem.core.media.player

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.media.ResolutionCandidate
import com.grabem.core.domain.media.ResolutionOption
import com.grabem.core.domain.media.ResolutionPickerModel
import com.grabem.core.domain.media.VideoResolutionCatalog
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.BatchEnqueueItemSpec
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.player.VideoGeometry
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GrabPlayerUiState(
    val isVisible: Boolean = false,
    val isFullscreen: Boolean = false,
    val isPipActive: Boolean = false,
    val activeRequest: PlayerStreamRequest? = null,
    val geometry: VideoGeometry = VideoGeometry(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackError: String? = null,
    val downloadState: PlayerDownloadHudState = PlayerDownloadHudState.Idle,
    val autoEnterPipEnabled: Boolean = true,
)

/**
 * Resolution prompt raised by the floating player before a grab so the person can choose a
 * quality instead of silently receiving the sniffed default.
 */
data class PendingPlayerResolution(
    val model: ResolutionPickerModel,
    val request: PlayerStreamRequest,
)

/**
 * Singleton Media3 ExoPlayer controller backing both the in-app [FloatingVideoWindowOverlay]
 * and system [PipPlayerActivity], with custom per-stream HTTP header injection (`User-Agent`,
 * `Referer`, `Cookie`), automatic [VideoDimensionAnalyzer] geometry updates, and live download HUD binding.
 */
@Singleton
class GrabPlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadRepository: DownloadRepository,
    private val orchestrator: BatchDownloadOrchestrator,
    private val preferencesRepository: UserPreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : FloatingPlayerLauncher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dimensionAnalyzer = VideoDimensionAnalyzer()

    private val _baseState = MutableStateFlow(BasePlayerState())
    private val _activeDownloadItemId = MutableStateFlow<String?>(null)
    private val _transientDownloadError = MutableStateFlow<String?>(null)
    private val _resolutionPrompt = MutableStateFlow<PendingPlayerResolution?>(null)
    private val enqueueInFlight = AtomicBoolean(false)

    /** Resolution picker state for the floating player HUD; `null` when no picker is open. */
    val resolutionPrompt: StateFlow<PendingPlayerResolution?> = _resolutionPrompt.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var progressTickerJob: Job? = null

    val videoGeometry: StateFlow<VideoGeometry> = dimensionAnalyzer.geometry

    val uiState: StateFlow<GrabPlayerUiState> = combine(
        _baseState,
        dimensionAnalyzer.geometry,
        downloadRepository.observeBatchesWithItems(),
        _activeDownloadItemId,
        preferencesRepository.preferences,
    ) { base, geometry, batches, activeItemId, prefs ->
        val matchedItem = if (activeItemId != null) {
            batches.asSequence()
                .flatMap { it.items.asSequence() }
                .firstOrNull { it.itemId == activeItemId }
        } else {
            null
        }
        val mappedDownload = PlayerDownloadHudReducer.mapItemToHudState(matchedItem).let { state ->
            val transientErr = _transientDownloadError.value
            if (state is PlayerDownloadHudState.Idle && !transientErr.isNullOrBlank()) {
                PlayerDownloadHudState.Failed(message = transientErr, itemId = activeItemId)
            } else {
                state
            }
        }
        GrabPlayerUiState(
            isVisible = base.isVisible,
            isFullscreen = base.isFullscreen,
            isPipActive = base.isPipActive,
            activeRequest = base.activeRequest,
            geometry = geometry,
            isPlaying = base.isPlaying,
            isBuffering = base.isBuffering,
            isMuted = base.isMuted,
            positionMs = base.positionMs,
            durationMs = base.durationMs,
            playbackError = base.playbackError,
            downloadState = mappedDownload,
            autoEnterPipEnabled = prefs.autoEnterPipOnBackground,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = GrabPlayerUiState(),
    )

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _baseState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val player = exoPlayer
            val dur = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: _baseState.value.durationMs
            _baseState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = dur,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val message = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "Stream link expired or denied (HTTP error). Tap Retry."
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                -> "Network error while loading stream."
                else -> error.localizedMessage ?: "Unable to play this stream."
            }
            _baseState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = message,
                )
            }
        }
    }

    fun getPlayer(): ExoPlayer? = exoPlayer

    fun currentPositionMs(): Long =
        exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _baseState.value.positionMs

    fun updateImageDimensions(width: Int, height: Int) {
        dimensionAnalyzer.updateFromDimensions(width, height)
    }

    fun pause() {
        scope.launch {
            exoPlayer?.pause()
        }
    }

    override fun openStream(request: PlayerStreamRequest) {
        if (request.streamUrl.isBlank()) return
        scope.launch {
            dimensionAnalyzer.reset()
            _transientDownloadError.value = null
            _activeDownloadItemId.value = request.existingItemId

            _baseState.update {
                it.copy(
                    isVisible = true,
                    activeRequest = request,
                    playbackError = null,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = 0L,
                )
            }

            prepareExoPlayer(request)
            startProgressTicker()
        }
    }

    override fun bindDownloadItem(itemId: String) {
        _transientDownloadError.value = null
        _activeDownloadItemId.value = itemId
    }

    fun retryPlayback() {
        val current = _baseState.value.activeRequest ?: return
        openStream(current.copy(existingItemId = _activeDownloadItemId.value))
    }

    fun togglePlayPause() {
        scope.launch {
            val player = exoPlayer ?: return@launch
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.play()
            }
        }
    }

    fun toggleMute() {
        scope.launch {
            val player = exoPlayer ?: return@launch
            val nextMuted = !_baseState.value.isMuted
            player.volume = if (nextMuted) 0f else 1f
            _baseState.update { it.copy(isMuted = nextMuted) }
        }
    }

    fun seekBy(deltaMs: Long) {
        scope.launch {
            val player = exoPlayer ?: return@launch
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
            val target = (player.currentPosition + deltaMs).coerceIn(0L, dur)
            player.seekTo(target)
            _baseState.update { it.copy(positionMs = target) }
        }
    }

    fun seekTo(positionMs: Long) {
        scope.launch {
            val player = exoPlayer ?: return@launch
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
            val clamped = positionMs.coerceIn(0L, dur)
            player.seekTo(clamped)
            _baseState.update { it.copy(positionMs = clamped) }
        }
    }

    fun toggleFullscreen() {
        _baseState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _baseState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun setPipActive(active: Boolean) {
        _baseState.update { it.copy(isPipActive = active) }
    }

    /**
     * Opens the pre-download resolution picker for the active stream. Confirming queues the grab
     * with the chosen quality and the same replay headers used for playback.
     */
    fun triggerDownloadFromPlayer() {
        val currentState = uiState.value
        val request = currentState.activeRequest ?: return
        if (currentState.downloadState is PlayerDownloadHudState.Downloading ||
            currentState.downloadState is PlayerDownloadHudState.Saved
        ) {
            return
        }
        _transientDownloadError.value = null
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            val options = buildResolutionOptions(request, prefs.defaultVideoResolution)
            _resolutionPrompt.value = PendingPlayerResolution(
                model = ResolutionPickerModel(
                    title = request.title.ifBlank { request.filename.orEmpty() },
                    options = options,
                    selectedIndex = VideoResolutionCatalog.defaultSelectedIndex(options),
                ),
                request = request,
            )
        }
    }

    fun selectResolution(index: Int) {
        _resolutionPrompt.update { current ->
            current?.copy(model = VideoResolutionCatalog.select(current.model, index))
        }
    }

    fun dismissResolutionPrompt() {
        _resolutionPrompt.value = null
    }

    fun confirmResolutionDownload() {
        val prompt = _resolutionPrompt.value ?: return
        val option = prompt.model.selectedOption ?: return
        _resolutionPrompt.value = null
        enqueueActiveDownload(prompt.request, option)
    }

    /**
     * Immediate grab used by PiP notification actions, where a bottom sheet cannot be shown.
     * Applies the saved default quality without prompting.
     */
    fun triggerImmediateDownloadFromPlayer() {
        val request = uiState.value.activeRequest ?: return
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            val options = buildResolutionOptions(request, prefs.defaultVideoResolution)
            val option = options.getOrNull(VideoResolutionCatalog.defaultSelectedIndex(options))
            enqueueActiveDownload(request, option)
        }
    }

    private fun buildResolutionOptions(
        request: PlayerStreamRequest,
        defaultLabel: String,
    ): List<ResolutionOption> {
        val inferred = ResolutionCandidate.fromUrl(
            request.streamUrl,
            "${request.qualityLabel} ${request.filename.orEmpty()}",
        )
        return VideoResolutionCatalog.buildOptions(setOfNotNull(inferred.height), defaultLabel)
    }

    private fun enqueueActiveDownload(request: PlayerStreamRequest, option: ResolutionOption?) {
        val currentState = uiState.value
        if (currentState.downloadState is PlayerDownloadHudState.Downloading ||
            currentState.downloadState is PlayerDownloadHudState.Saved
        ) {
            return
        }
        if (!enqueueInFlight.compareAndSet(false, true)) {
            return
        }

        _transientDownloadError.value = null
        scope.launch(ioDispatcher) {
            try {
                val inferredHeight = ResolutionCandidate.fromUrl(
                    request.streamUrl,
                    "${request.qualityLabel} ${request.filename.orEmpty()}",
                ).height
                val ext = inferFileExtension(request.mimeType, request.streamUrl)
                val safeFilename = request.filename?.takeIf { it.isNotBlank() }
                    ?: "${sanitizeTitle(request.title)}.$ext"
                val enqueueRequest = EnqueueBatchRequest(
                    sourceUrl = request.canonicalSourceUrl.ifBlank { request.streamUrl },
                    platform = request.platform,
                    title = request.title.ifBlank { "Grabbed Video" },
                    author = request.author,
                    bypassCookieWarning = true,
                    items = listOf(
                        BatchEnqueueItemSpec(
                            itemIndex = 0,
                            mediaType = MediaType.VIDEO,
                            engineUsed = request.engineUsed,
                            formatId = request.formatId,
                            qualityLabel = VideoResolutionCatalog.qualityLabelFor(option, inferredHeight),
                            mimeType = request.mimeType.ifBlank { "video/mp4" },
                            filename = safeFilename,
                            targetUrl = request.streamUrl,
                            headers = request.headers,
                        ),
                    ),
                )
                orchestrator.enqueueBatch(enqueueRequest).fold(
                    onSuccess = { outcome ->
                        if (outcome is EnqueueBatchOutcome.Enqueued) {
                            val firstId = outcome.itemIds.firstOrNull()
                            if (firstId != null) {
                                _activeDownloadItemId.value = firstId
                            }
                        }
                    },
                    onFailure = { err ->
                        _transientDownloadError.value = err.message ?: "Unable to queue video"
                    },
                )
            } finally {
                enqueueInFlight.set(false)
            }
        }
    }

    override fun dismiss() {
        scope.launch {
            progressTickerJob?.cancel()
            progressTickerJob = null
            releasePlayerInternal()
            dimensionAnalyzer.reset()
            _activeDownloadItemId.value = null
            _transientDownloadError.value = null
            _resolutionPrompt.value = null
            _baseState.value = BasePlayerState()
        }
    }

    @OptIn(UnstableApi::class)
    private fun prepareExoPlayer(request: PlayerStreamRequest) {
        val sanitizedHeaders = buildSanitizedHeaders(request.headers)
        val userAgent = sanitizedHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: DEFAULT_MOBILE_USER_AGENT

        val extraHeaders = sanitizedHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
            .apply {
                if (extraHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(extraHeaders)
                }
            }

        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)

        // Recreate player per stream so DefaultHttpDataSource headers never leak across origins
        releasePlayerInternal()

        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                addListener(dimensionAnalyzer)
                addListener(playerListener)
                volume = if (_baseState.value.isMuted) 0f else 1f
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
            }

        val videoItemBuilder = MediaItem.Builder().setUri(Uri.parse(request.streamUrl))
        inferMedia3MimeType(request.streamUrl, request.mimeType)?.let { mime ->
            videoItemBuilder.setMimeType(mime)
        }
        val videoItem = videoItemBuilder.build()

        val separateAudioUrl = request.audioUrl?.takeIf { it.isNotBlank() }
        if (separateAudioUrl != null) {
            val videoSource = mediaSourceFactory.createMediaSource(videoItem)
            val audioSource = mediaSourceFactory.createMediaSource(
                MediaItem.Builder().setUri(Uri.parse(separateAudioUrl)).build(),
            )
            player.setMediaSource(MergingMediaSource(videoSource, audioSource))
        } else {
            player.setMediaItem(videoItem)
        }
        if (request.initialPositionMs > 0L) {
            player.seekTo(request.initialPositionMs)
        }
        player.prepare()
        exoPlayer = player
    }

    private fun releasePlayerInternal() {
        exoPlayer?.let { current ->
            current.removeListener(dimensionAnalyzer)
            current.removeListener(playerListener)
            current.release()
        }
        exoPlayer = null
    }

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = scope.launch {
            while (isActive) {
                val player = exoPlayer
                if (player != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _baseState.value.durationMs
                    _baseState.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(500L)
            }
        }
    }

    private fun buildSanitizedHeaders(raw: Map<String, String>): Map<String, String> {
        val allowed = setOf("user-agent", "referer", "cookie", "origin", "accept", "accept-language")
        val out = LinkedHashMap<String, String>()
        raw.forEach { (k, v) ->
            val keyClean = k.trim()
            val valClean = v.trim()
            if (keyClean.lowercase(Locale.US) in allowed && valClean.isNotEmpty()) {
                out[keyClean] = valClean
            }
        }
        return out
    }

    private fun inferMedia3MimeType(url: String, mimeType: String): String? {
        val lowerUrl = url.lowercase(Locale.US)
        val lowerMime = mimeType.lowercase(Locale.US)
        return when {
            lowerUrl.contains(".m3u8") || lowerMime.contains("mpegurl") -> MimeTypes.APPLICATION_M3U8
            lowerUrl.contains(".mpd") || lowerMime.contains("dash+xml") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    private fun inferFileExtension(mimeType: String, url: String): String {
        val lowerUrl = url.lowercase(Locale.US)
        if (lowerUrl.contains(".m3u8") || lowerUrl.contains(".mpd")) return "mp4"
        return MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(mimeType.substringBefore(';').trim())
            ?.takeIf { it.isNotBlank() }
            ?: "mp4"
    }

    private fun sanitizeTitle(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9_-]+"""), "_")
            .trim('_')
            .take(48)
            .ifBlank { "grabem_video_${System.currentTimeMillis()}" }

    private data class BasePlayerState(
        val isVisible: Boolean = false,
        val isFullscreen: Boolean = false,
        val isPipActive: Boolean = false,
        val activeRequest: PlayerStreamRequest? = null,
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val isMuted: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val playbackError: String? = null,
    )

    companion object {
        const val DEFAULT_MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
