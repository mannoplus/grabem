package com.grabem.feature.vault

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.grabem.core.common.ByteFormatters
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.VaultEntry
import kotlinx.coroutines.delay

@Composable
fun VaultMediaPlayerDialog(
    entry: VaultEntry,
    onDismiss: () -> Unit,
    onToggleFavorite: (VaultEntry) -> Unit,
    onDeleteEntry: (VaultEntry) -> Unit,
) {
    val context = LocalContext.current
    val colors = GrabemTheme.colors
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Chrome
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgCanvas)
                    .padding(horizontal = GrabemSpacing.sm, vertical = GrabemSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Vault",
                        tint = colors.textPrimary,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${entry.platform.displayName} • ${ByteFormatters.formatBytes(entry.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = { onToggleFavorite(entry) },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = if (entry.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Toggle Favorite",
                        tint = if (entry.isFavorite) colors.highlightAmber else colors.textPrimary,
                    )
                }

                IconButton(
                    onClick = { shareVaultEntry(context, entry) },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share Media",
                        tint = colors.textPrimary,
                    )
                }

                IconButton(
                    onClick = { openInExternalGallery(context, entry) },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open in Gallery",
                        tint = colors.textPrimary,
                    )
                }

                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete from Vault",
                        tint = colors.statusError,
                    )
                }
            }

            // Content Surface
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                when (entry.mediaType) {
                    MediaType.IMAGE -> ZoomableImageViewport(entry = entry)
                    MediaType.VIDEO, MediaType.AUDIO -> OledMedia3PlayerViewport(entry = entry)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Delete Grabbed Media?") },
            text = { Text("Removes \"${entry.title}\" from your Vault and deletes the saved file from MediaStore.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteEntry(entry)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusError,
                        contentColor = colors.bgCanvas,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun ZoomableImageViewport(entry: VaultEntry) {
    var scale by remember(entry.entryId) { mutableFloatStateOf(1f) }
    var offsetX by remember(entry.entryId) { mutableFloatStateOf(0f) }
    var offsetY by remember(entry.entryId) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(entry.entryId) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(entry.entryId) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    if (nextScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = Uri.parse(entry.mediastoreUri),
            contentDescription = entry.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY,
                ),
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun OledMedia3PlayerViewport(entry: VaultEntry) {
    val context = LocalContext.current
    val colors = GrabemTheme.colors

    val exoPlayer = remember(entry.entryId) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(entry.mediastoreUri)))
            prepare()
            playWhenReady = true
        }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(entry.durationMs ?: 0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (exoPlayer.duration > 0L) {
                    durationMs = exoPlayer.duration
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (true) {
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (exoPlayer.duration > 0L) {
                durationMs = exoPlayer.duration
            }
            delay(250L)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.mediaType == MediaType.VIDEO) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            useController = false
                            setBackgroundColor(android.graphics.Color.BLACK)
                            player = exoPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) {
                            view.player = exoPlayer
                        }
                    },
                )
            } else {
                // Dedicated OLED Audio Card Artwork
                GrabEmCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GrabemSpacing.xl),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(colors.primaryAction.copy(alpha = 0.14f))
                                .border(1.5.dp, colors.primaryAction, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AudioFile,
                                contentDescription = null,
                                tint = colors.primaryAction,
                                modifier = Modifier.size(44.dp),
                            )
                        }
                        PlatformBadge(platform = entry.platform)
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        entry.author?.let { author ->
                            Text(
                                text = author,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        // OLED Transport Scrubber Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgCanvas)
                .border(1.dp, colors.borderGraphite)
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val safeDuration = durationMs.coerceAtLeast(1L)
            Slider(
                value = currentPositionMs.coerceIn(0L, safeDuration).toFloat(),
                onValueChange = { pos ->
                    currentPositionMs = pos.toLong()
                    exoPlayer.seekTo(currentPositionMs)
                },
                valueRange = 0f..safeDuration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = colors.highlightAmber,
                    activeTrackColor = colors.primaryAction,
                    inactiveTrackColor = colors.borderGraphite,
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = ByteFormatters.formatDurationMs(currentPositionMs).ifEmpty { "00:00" },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconButton(
                        onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                        modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            tint = colors.textPrimary,
                        )
                    }

                    Surface(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        shape = CircleShape,
                        color = colors.primaryAction,
                        tonalElevation = 0.dp,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = colors.onPrimaryAction,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(safeDuration))
                        },
                        modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = colors.textPrimary,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = {
                            val nextSpeed = when (playbackSpeed) {
                                1.0f -> 1.25f
                                1.25f -> 1.5f
                                1.5f -> 2.0f
                                else -> 1.0f
                            }
                            playbackSpeed = nextSpeed
                            exoPlayer.setPlaybackSpeed(nextSpeed)
                        },
                        shape = GrabemShapes.extraSmall,
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        tonalElevation = 0.dp,
                        modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${playbackSpeed}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.highlightAmber,
                            )
                        }
                    }
                    Text(
                        text = ByteFormatters.formatDurationMs(durationMs).ifEmpty { "--:--" },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}

fun shareVaultEntry(context: Context, entry: VaultEntry) {
    val uri = Uri.parse(entry.mediastoreUri)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = entry.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, entry.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(shareIntent, "Share ${entry.title}"))
    }.onFailure {
        Toast.makeText(context, "Unable to open Share sheet for this media.", Toast.LENGTH_SHORT).show()
    }
}

fun openInExternalGallery(context: Context, entry: VaultEntry) {
    val uri = Uri.parse(entry.mediastoreUri)
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, entry.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(viewIntent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No external Gallery app available for ${entry.mimeType}.", Toast.LENGTH_SHORT).show()
    }
}
