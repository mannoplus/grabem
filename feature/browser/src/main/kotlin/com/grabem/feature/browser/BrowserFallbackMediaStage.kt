package com.grabem.feature.browser

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.player.MediaSlideItem
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.core.media.player.PipAvailabilityGuard

/**
 * Compact, dismissible `#121212` Stealth Gray banner shown when Grab'em automatically falls back
 * from PiP or headless extraction into Grab'em Browser.
 */
@Composable
internal fun BrowserFallbackBanner(
    reason: PipFallbackReason,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val context = LocalContext.current
    val activity = context as? Activity
    val message = when (reason) {
        PipFallbackReason.PIP_DISABLED ->
            "PiP unavailable — viewing in Grab'em Browser. Tap Grab below once media loads."
        PipFallbackReason.PIP_REJECTED_BY_SYSTEM ->
            "PiP unavailable on this screen — viewing in Grab'em Browser."
        PipFallbackReason.EXTRACTION_REQUIRES_BROWSER ->
            "Viewing in Grab'em Browser — tap Grab below once media loads."
    }

    Surface(
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderGraphite),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.md, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.PictureInPictureAlt,
                contentDescription = null,
                tint = colors.primaryAction,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (reason == PipFallbackReason.PIP_DISABLED && activity != null) {
                TextButton(
                    onClick = { PipAvailabilityGuard.openSystemPipSettings(activity) },
                    modifier = Modifier.defaultMinSize(minHeight = 32.dp),
                ) {
                    Text(
                        text = "Enable PiP",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primaryAction,
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss fallback banner",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Mode A docked True OLED Dark Media Stage rendered directly inside [GrabBrowserScreen]
 * when media extraction succeeded but system PiP was disabled, unavailable, or rejected.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun BrowserDockedMediaStage(
    payload: SharedMediaPayload,
    activeSlideIndex: Int,
    downloadState: PlayerDownloadHudState,
    playerController: GrabPlayerController,
    onSelectSlide: (Int) -> Unit,
    onGrabAll: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val slides = payload.slides
    if (slides.isEmpty()) return

    val safeIndex = activeSlideIndex.coerceIn(0, slides.lastIndex)
    val activeSlide = slides[safeIndex]
    val playerUi by playerController.uiState.collectAsStateWithLifecycle()

    val pagerState = rememberPagerState(
        initialPage = safeIndex,
        pageCount = { slides.size },
    )
    LaunchedEffect(safeIndex) {
        if (pagerState.currentPage != safeIndex) {
            pagerState.animateScrollToPage(safeIndex)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != safeIndex) {
            onSelectSlide(pagerState.currentPage)
        }
    }

    Surface(
        color = colors.bgCanvas,
        border = BorderStroke(1.dp, colors.borderGraphite),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Stage Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .padding(horizontal = GrabemSpacing.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            ) {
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
                        if (slides.size > 1) append(" · Slide ${safeIndex + 1} / ${slides.size}")
                        if (activeSlide.qualityLabel.isNotBlank()) append(" · ${activeSlide.qualityLabel}")
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (activeSlide.mediaType == MediaType.VIDEO) {
                    IconButton(
                        onClick = { playerController.togglePlayPause() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (playerUi.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerUi.isPlaying) "Pause" else "Play",
                            tint = colors.primaryAction,
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close media stage",
                        tint = colors.textSecondary,
                    )
                }
            }

            // Docked Media Viewport
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .background(colors.bgCanvas),
            ) { pageIndex ->
                val slide = slides[pageIndex]
                Box(modifier = Modifier.fillMaxSize()) {
                    if (slide.mediaType == MediaType.VIDEO && pageIndex == safeIndex) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    setShutterBackgroundColor(AndroidColor.parseColor("#050505"))
                                    player = playerController.getPlayer()
                                }
                            },
                            update = { view ->
                                val live = playerController.getPlayer()
                                if (view.player !== live) view.player = live
                            },
                        )
                    } else {
                        BrowserAuthenticatedSlideImage(
                            slide = slide,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    if (slides.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xB8050505),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                        ) {
                            Text(
                                text = "${pageIndex + 1} / ${slides.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            // Pinned Impact Orange Grab Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (downloadState is PlayerDownloadHudState.Downloading) {
                    LinearProgressIndicator(
                        progress = { (downloadState.progressPercent / 100f).coerceIn(0.05f, 1f) },
                        color = colors.primaryAction,
                        trackColor = colors.borderGraphite,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                    )
                }

                val isSaved = downloadState is PlayerDownloadHudState.Saved
                val isDownloading = downloadState is PlayerDownloadHudState.Downloading
                val ctaLabel = when (downloadState) {
                    is PlayerDownloadHudState.Downloading -> "Grabbing ${downloadState.progressPercent}%..."
                    is PlayerDownloadHudState.Saved -> "Saved to Gallery"
                    is PlayerDownloadHudState.Failed -> "Retry Grab"
                    PlayerDownloadHudState.Idle -> when {
                        slides.size > 1 -> "Grab All (${slides.size})"
                        activeSlide.mediaType == MediaType.IMAGE -> "Grab Photo"
                        else -> "Grab Video ${activeSlide.qualityLabel}".trim()
                    }
                }

                Button(
                    onClick = onGrabAll,
                    enabled = !isDownloading && !isSaved,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSaved) colors.highlightAmber else colors.primaryAction,
                        contentColor = if (isSaved) Color.Black else colors.onPrimaryAction,
                        disabledContainerColor = if (isSaved) colors.highlightAmber else colors.surfaceElevatedAlt,
                        disabledContentColor = if (isSaved) Color.Black else colors.textSecondary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = ctaLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserAuthenticatedSlideImage(
    slide: MediaSlideItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scale by remember(slide.mediaUrl) { mutableFloatStateOf(1f) }
    var offset by remember(slide.mediaUrl) { mutableStateOf(Offset.Zero) }

    val imageUrl = if (slide.mediaType == MediaType.VIDEO) {
        slide.thumbnailUrl ?: slide.mediaUrl
    } else {
        slide.mediaUrl
    }

    val request = remember(context, imageUrl, slide.httpHeaders) {
        val builder = ImageRequest.Builder(context)
            .data(imageUrl)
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

    AsyncImage(
        model = request,
        contentDescription = slide.qualityLabel.ifBlank { "Shared media preview" },
        contentScale = ContentScale.Fit,
        modifier = modifier
            .pointerInput(imageUrl) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    },
                )
            }
            .pointerInput(imageUrl) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 3.5f)
                    scale = nextScale
                    offset = if (nextScale > 1f) offset + pan else Offset.Zero
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}
