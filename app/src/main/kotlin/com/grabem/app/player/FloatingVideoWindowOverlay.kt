package com.grabem.app.player

import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.grabem.app.R
import com.grabem.core.designsystem.component.GrabResolutionBottomSheet
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.VideoOrientation
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.core.media.player.GrabPlayerUiState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Root-level True OLED floating video window overlay hosted in [com.grabem.app.MainActivity].
 * Automatically adapts dimensions to Landscape, Portrait, and Square streams, supports dragging
 * with magnetic edge snapping, pinch & corner-handle resizing, fullscreen expansion, System PiP
 * handoff, and a pinned live Grab/Download indicator HUD.
 */
@OptIn(UnstableApi::class)
@Composable
fun FloatingVideoWindowOverlay(
    controller: GrabPlayerController,
    onRequestSystemPip: () -> Unit,
    onOpenVault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by controller.uiState.collectAsStateWithLifecycle()
    if (!state.isVisible || state.isPipActive || state.activeRequest == null) return

    val context = LocalContext.current
    val supportsPip = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    if (state.isFullscreen) {
        FullscreenSmartPlayerOverlay(
            state = state,
            controller = controller,
            supportsPip = supportsPip,
            onRequestSystemPip = onRequestSystemPip,
            onOpenVault = onOpenVault,
            modifier = modifier,
        )
    } else {
        FloatingDraggableWindow(
            state = state,
            controller = controller,
            supportsPip = supportsPip,
            onRequestSystemPip = onRequestSystemPip,
            onOpenVault = onOpenVault,
            modifier = modifier,
        )
    }

    val resolutionPrompt by controller.resolutionPrompt.collectAsStateWithLifecycle()
    resolutionPrompt?.let { prompt ->
        GrabResolutionBottomSheet(
            model = prompt.model,
            onSelect = controller::selectResolution,
            onConfirm = controller::confirmResolutionDownload,
            onDismiss = controller::dismissResolutionPrompt,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FloatingDraggableWindow(
    state: GrabPlayerUiState,
    controller: GrabPlayerController,
    supportsPip: Boolean,
    onRequestSystemPip: () -> Unit,
    onOpenVault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    val density = LocalDensity.current

    var showHud by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableLongStateOf(0L) }
    var isDraggingOrResizing by remember { mutableStateOf(false) }
    var userWidthScale by remember(state.activeRequest?.streamUrl, state.geometry.orientation) {
        mutableFloatStateOf(1f)
    }

    LaunchedEffect(showHud, state.isPlaying, hudInteractionTick) {
        if (showHud && state.isPlaying && !isDraggingOrResizing) {
            delay(3_000L)
            showHud = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val viewportWidthPx = with(density) { maxWidth.toPx() }
        val viewportHeightPx = with(density) { maxHeight.toPx() }
        val gutterPx = with(density) { 10.dp.toPx() }
        val bottomNavReservePx = with(density) { 84.dp.toPx() }

        val ratio = state.geometry.aspectRatio.coerceIn(0.42f, 2.39f)
        val baseWidthFraction = when (state.geometry.orientation) {
            VideoOrientation.LANDSCAPE_WIDE -> 0.88f
            VideoOrientation.PORTRAIT_TALL -> 0.52f
            VideoOrientation.SQUARE -> 0.64f
        }
        val maxHeightFraction = when (state.geometry.orientation) {
            VideoOrientation.LANDSCAPE_WIDE -> 0.44f
            VideoOrientation.PORTRAIT_TALL -> 0.58f
            VideoOrientation.SQUARE -> 0.50f
        }

        val minWidthDp = 180.dp
        val maxWidthDp = (maxWidth - 20.dp).coerceAtLeast(minWidthDp)
        val rawTargetWidthDp = (maxWidth * baseWidthFraction * userWidthScale).coerceIn(minWidthDp, maxWidthDp)
        val maxAllowedHeightDp = (maxHeight * maxHeightFraction).coerceAtLeast(140.dp)
        val constrainedWidthDp = minOf(rawTargetWidthDp, maxAllowedHeightDp * ratio).coerceIn(minWidthDp, maxWidthDp)
        val targetHeightDp = (constrainedWidthDp / ratio).coerceIn(110.dp, maxAllowedHeightDp)

        val animatedWidthDp by animateDpAsState(
            targetValue = constrainedWidthDp,
            animationSpec = tween(durationMillis = 200),
            label = "floating_player_width",
        )
        val animatedHeightDp by animateDpAsState(
            targetValue = targetHeightDp,
            animationSpec = tween(durationMillis = 200),
            label = "floating_player_height",
        )

        val windowWidthPx = with(density) { animatedWidthDp.toPx() }
        val windowHeightPx = with(density) { animatedHeightDp.toPx() }

        val maxOffsetX = (viewportWidthPx - windowWidthPx - gutterPx).coerceAtLeast(gutterPx)
        val maxOffsetY = (viewportHeightPx - windowHeightPx - bottomNavReservePx).coerceAtLeast(gutterPx)

        var offsetX by remember(state.activeRequest?.streamUrl) {
            mutableFloatStateOf(((viewportWidthPx - windowWidthPx) / 2f).coerceIn(gutterPx, maxOffsetX))
        }
        var offsetY by remember(state.activeRequest?.streamUrl) {
            mutableFloatStateOf((gutterPx * 2f).coerceIn(gutterPx, maxOffsetY))
        }

        // Keep window inside safe viewport bounds whenever orientation or video geometry changes
        LaunchedEffect(maxOffsetX, maxOffsetY) {
            offsetX = offsetX.coerceIn(gutterPx, maxOffsetX)
            offsetY = offsetY.coerceIn(gutterPx, maxOffsetY)
        }

        val shape = RoundedCornerShape(12.dp)
        val borderColor = if (isDraggingOrResizing) colors.primaryAction else colors.borderGraphite
        val borderWidth = if (isDraggingOrResizing) 1.5.dp else 1.dp

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .width(animatedWidthDp)
                .height(animatedHeightDp)
                .clip(shape)
                .background(colors.bgCanvas)
                .border(borderWidth, borderColor, shape)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) {
                            isDraggingOrResizing = true
                            userWidthScale = (userWidthScale * zoom).coerceIn(0.65f, 1.45f)
                            hudInteractionTick++
                        }
                        if (pan != Offset.Zero) {
                            isDraggingOrResizing = true
                            offsetX = (offsetX + pan.x).coerceIn(gutterPx, maxOffsetX)
                            offsetY = (offsetY + pan.y).coerceIn(gutterPx, maxOffsetY)
                        }
                    }
                }
                .pointerInput(maxOffsetX, maxOffsetY) {
                    detectDragGestures(
                        onDragStart = {
                            isDraggingOrResizing = true
                            hudInteractionTick++
                        },
                        onDragEnd = {
                            isDraggingOrResizing = false
                            // Magnetic horizontal edge snapping
                            val midpoint = (gutterPx + maxOffsetX) / 2f
                            offsetX = if (offsetX < midpoint) gutterPx else maxOffsetX
                        },
                        onDragCancel = { isDraggingOrResizing = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(gutterPx, maxOffsetX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(gutterPx, maxOffsetY)
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            showHud = !showHud
                            hudInteractionTick++
                        },
                        onDoubleTap = { tapOffset ->
                            val third = size.width / 3f
                            when {
                                tapOffset.x < third -> controller.seekBy(-10_000L)
                                tapOffset.x > third * 2f -> controller.seekBy(10_000L)
                                else -> controller.toggleFullscreen()
                            }
                            showHud = true
                            hudInteractionTick++
                        },
                    )
                },
        ) {
            // Media3 TextureView surface (clean rounded-corner clipping & drag transforms)
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.view_floating_player_texture, null) as PlayerView).apply {
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        useController = false
                        player = controller.getPlayer()
                    }
                },
                update = { view ->
                    val currentPlayer = controller.getPlayer()
                    if (view.player !== currentPlayer) {
                        view.player = currentPlayer
                    }
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
            )

            // Buffering or Error Center State
            if (state.isBuffering && state.playbackError == null) {
                CircularProgressIndicator(
                    color = colors.primaryAction,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier
                        .size(28.dp)
                        .align(Alignment.Center),
                )
            } else if (state.playbackError != null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(colors.bgCanvas.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.playbackError ?: "Playback error",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.statusError,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        onClick = controller::retryPlayback,
                        shape = CircleShape,
                        color = colors.primaryAction,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry stream",
                                tint = colors.onPrimaryAction,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryAction,
                            )
                        }
                    }
                }
            }

            // Auto-Hiding Top & Bottom Gesture HUD
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bgCanvas.copy(alpha = 0.42f)),
                ) {
                    // Top Action Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(colors.bgCanvas.copy(alpha = 0.72f))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.activeRequest?.title.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 6.dp),
                        )
                        MiniHudIconButton(
                            onClick = {
                                controller.toggleMute()
                                hudInteractionTick++
                            },
                            contentDescription = if (state.isMuted) "Unmute" else "Mute",
                        ) {
                            Icon(
                                imageVector = if (state.isMuted) {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                },
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (supportsPip) {
                            MiniHudIconButton(
                                onClick = onRequestSystemPip,
                                contentDescription = "Enter Picture-in-Picture",
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureInPictureAlt,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        MiniHudIconButton(
                            onClick = {
                                hudInteractionTick++
                                when (state.downloadState) {
                                    is PlayerDownloadHudState.Idle,
                                    is PlayerDownloadHudState.Failed,
                                    -> controller.triggerDownloadFromPlayer()
                                    is PlayerDownloadHudState.Saved -> onOpenVault()
                                    is PlayerDownloadHudState.Downloading -> Unit
                                }
                            },
                            contentDescription = when (val dl = state.downloadState) {
                                is PlayerDownloadHudState.Downloading -> "Downloading ${dl.progressPercent}%"
                                is PlayerDownloadHudState.Saved -> "Saved. Open in Vault"
                                is PlayerDownloadHudState.Failed -> "Download failed. Tap to retry"
                                PlayerDownloadHudState.Idle -> "Download video"
                            },
                        ) {
                            when (val dl = state.downloadState) {
                                is PlayerDownloadHudState.Downloading -> {
                                    CircularProgressIndicator(
                                        progress = { (dl.progressPercent / 100f).coerceIn(0.05f, 1f) },
                                        strokeWidth = 2.dp,
                                        color = colors.primaryAction,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                is PlayerDownloadHudState.Saved -> {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.highlightAmber,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                is PlayerDownloadHudState.Failed -> {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.statusError,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                PlayerDownloadHudState.Idle -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = colors.primaryAction,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        MiniHudIconButton(
                            onClick = controller::toggleFullscreen,
                            contentDescription = "Open in App",
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fullscreen,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        MiniHudIconButton(
                            onClick = controller::dismiss,
                            contentDescription = "Close floating player",
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // Center Play/Pause Button
                    if (state.playbackError == null && !state.isBuffering) {
                        Surface(
                            onClick = {
                                controller.togglePlayPause()
                                hudInteractionTick++
                            },
                            shape = CircleShape,
                            color = colors.bgCanvas.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, colors.borderGraphite),
                            modifier = Modifier
                                .size(48.dp)
                                .align(Alignment.Center),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                                    tint = colors.primaryAction,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }

                    // Bottom Thin Scrubber
                    val durationMs = state.durationMs.coerceAtLeast(1L)
                    val progress = (state.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(colors.bgCanvas.copy(alpha = 0.72f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatClock(state.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                        Slider(
                            value = progress,
                            onValueChange = { fraction ->
                                controller.seekTo((fraction * durationMs).toLong())
                                hudInteractionTick++
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primaryAction,
                                activeTrackColor = colors.primaryAction,
                                inactiveTrackColor = colors.borderGraphite,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                                .padding(horizontal = 4.dp),
                        )
                        Text(
                            text = formatClock(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            // Pinned Live Download Indicator Pill (Always accessible at bottom-left above scrubber)
            EmbeddedGrabPill(
                qualityLabel = state.activeRequest?.qualityLabel ?: "HD",
                downloadState = state.downloadState,
                onClick = {
                    when (state.downloadState) {
                        is PlayerDownloadHudState.Idle,
                        is PlayerDownloadHudState.Failed,
                        -> controller.triggerDownloadFromPlayer()
                        is PlayerDownloadHudState.Saved -> onOpenVault()
                        is PlayerDownloadHudState.Downloading -> Unit
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, bottom = if (showHud) 30.dp else 8.dp),
            )

            // Bottom-Right Impact Orange Corner Resize Handle (48dp invisible hit area)
            val handleColor = if (isDraggingOrResizing) colors.highlightAmber else colors.primaryAction
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(48.dp)
                    .semantics { contentDescription = "Drag corner to resize video window" }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { isDraggingOrResizing = true },
                            onDragEnd = { isDraggingOrResizing = false },
                            onDragCancel = { isDraggingOrResizing = false },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val deltaRatio = dragAmount.x / (viewportWidthPx * baseWidthFraction).coerceAtLeast(1f)
                                userWidthScale = (userWidthScale + deltaRatio).coerceIn(0.65f, 1.45f)
                            },
                        )
                    },
                contentAlignment = Alignment.BottomEnd,
            ) {
                Canvas(
                    modifier = Modifier
                        .padding(6.dp)
                        .size(14.dp),
                ) {
                    val stroke = 2.dp.toPx()
                    drawLine(
                        color = handleColor,
                        start = Offset(size.width, 0f),
                        end = Offset(size.width, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = handleColor,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenSmartPlayerOverlay(
    state: GrabPlayerUiState,
    controller: GrabPlayerController,
    supportsPip: Boolean,
    onRequestSystemPip: () -> Unit,
    onOpenVault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    var showHud by remember { mutableStateOf(true) }

    LaunchedEffect(showHud, state.isPlaying) {
        if (showHud && state.isPlaying) {
            delay(3_500L)
            showHud = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { showHud = !showHud },
                    onDoubleTap = { tapOffset ->
                        val third = size.width / 3f
                        when {
                            tapOffset.x < third -> controller.seekBy(-10_000L)
                            tapOffset.x > third * 2f -> controller.seekBy(10_000L)
                            else -> controller.toggleFullscreen()
                        }
                    },
                )
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.view_floating_player_texture, null) as PlayerView).apply {
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    useController = false
                    player = controller.getPlayer()
                }
            },
            update = { view ->
                val currentPlayer = controller.getPlayer()
                if (view.player !== currentPlayer) view.player = currentPlayer
            },
        )

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(colors.bgCanvas.copy(alpha = 0.78f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = controller::toggleFullscreen) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = "Return to floating window",
                            tint = colors.textPrimary,
                        )
                    }
                    Text(
                        text = state.activeRequest?.title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = controller::toggleMute) {
                        Icon(
                            imageVector = if (state.isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = if (state.isMuted) "Unmute" else "Mute",
                            tint = colors.textPrimary,
                        )
                    }
                    if (supportsPip) {
                        IconButton(onClick = onRequestSystemPip) {
                            Icon(
                                imageVector = Icons.Rounded.PictureInPictureAlt,
                                contentDescription = "Picture-in-Picture",
                                tint = colors.textPrimary,
                            )
                        }
                    }
                    IconButton(onClick = controller::dismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close player",
                            tint = colors.textPrimary,
                        )
                    }
                }

                Surface(
                    onClick = controller::togglePlayPause,
                    shape = CircleShape,
                    color = colors.bgCanvas.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, colors.borderGraphite),
                    modifier = Modifier
                        .size(64.dp)
                        .align(Alignment.Center),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = colors.primaryAction,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                val durationMs = state.durationMs.coerceAtLeast(1L)
                val progress = (state.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(colors.bgCanvas.copy(alpha = 0.78f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatClock(state.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    Slider(
                        value = progress,
                        onValueChange = { controller.seekTo((it * durationMs).toLong()) },
                        colors = SliderDefaults.colors(
                            thumbColor = colors.primaryAction,
                            activeTrackColor = colors.primaryAction,
                            inactiveTrackColor = colors.borderGraphite,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    )
                    Text(
                        text = formatClock(state.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        EmbeddedGrabPill(
            qualityLabel = state.activeRequest?.qualityLabel ?: "HD",
            downloadState = state.downloadState,
            onClick = {
                when (state.downloadState) {
                    is PlayerDownloadHudState.Idle,
                    is PlayerDownloadHudState.Failed,
                    -> controller.triggerDownloadFromPlayer()
                    is PlayerDownloadHudState.Saved -> {
                        controller.setFullscreen(false)
                        onOpenVault()
                    }
                    is PlayerDownloadHudState.Downloading -> Unit
                }
            },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = if (showHud) 68.dp else 16.dp),
        )
    }
}

@Composable
fun EmbeddedGrabPill(
    qualityLabel: String,
    downloadState: PlayerDownloadHudState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    val containerColor: Color
    val contentColor: Color
    val borderStroke: BorderStroke?
    val description: String

    when (downloadState) {
        PlayerDownloadHudState.Idle -> {
            containerColor = colors.primaryAction
            contentColor = colors.onPrimaryAction
            borderStroke = null
            description = "Grab video ($qualityLabel)"
        }
        is PlayerDownloadHudState.Downloading -> {
            containerColor = colors.surfaceElevated.copy(alpha = 0.94f)
            contentColor = colors.textPrimary
            borderStroke = BorderStroke(1.dp, colors.primaryAction)
            description = "Downloading video ${downloadState.progressPercent} percent"
        }
        is PlayerDownloadHudState.Saved -> {
            containerColor = colors.highlightAmber
            contentColor = colors.onHighlightAmber
            borderStroke = null
            description = "Video saved to Vault. Tap to view."
        }
        is PlayerDownloadHudState.Failed -> {
            containerColor = colors.surfaceElevated.copy(alpha = 0.94f)
            contentColor = colors.statusError
            borderStroke = BorderStroke(1.5.dp, colors.statusError)
            description = "Download failed. Tap to retry."
        }
    }

    // 48dp minimum touch wrapper around sleek pill
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            border = borderStroke,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                when (downloadState) {
                    PlayerDownloadHudState.Idle -> {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = qualityLabel.take(12),
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                    is PlayerDownloadHudState.Downloading -> {
                        CircularProgressIndicator(
                            progress = { (downloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = colors.primaryAction,
                            trackColor = colors.borderGraphite,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${downloadState.progressPercent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                    is PlayerDownloadHudState.Saved -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                    is PlayerDownloadHudState.Failed -> {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniHudIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private fun formatClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
