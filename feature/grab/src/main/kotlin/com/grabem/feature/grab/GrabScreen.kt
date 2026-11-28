package com.grabem.feature.grab

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.grabem.core.designsystem.component.ClawProgressBar
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.GrabEmEmptyState
import com.grabem.core.designsystem.component.GrabEmUrlInput
import com.grabem.core.designsystem.component.GrabEmWordmarkHeader
import com.grabem.core.designsystem.component.GrabFormatBottomSheet
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.BatchWithItems

@Composable
fun GrabScreen(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenQueue: () -> Unit = {},
    onOpenBrowserUrl: (String) -> Unit = {},
    viewModel: GrabViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                GrabNavigationEvent.OpenQueue -> onOpenQueue()
                is GrabNavigationEvent.OpenBrowser -> onOpenBrowserUrl(event.url)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.inspectClipboardText(readClipboardText(context))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .verticalScroll(rememberScrollState()),
    ) {
        GrabEmWordmarkHeader(
            actions = {
                Surface(
                    onClick = onOpenSettings,
                    shape = GrabemShapes.extraSmall,
                    color = colors.bgCanvas,
                    tonalElevation = 0.dp,
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ImpactStatusPill(
                            label = if (uiState.activeCookieCount > 0) {
                                "Cookies: ${uiState.activeCookieCount} OK"
                            } else {
                                "Public Mode"
                            },
                            tone = if (uiState.activeCookieCount > 0) StatusTone.SUCCESS else StatusTone.INACTIVE,
                        )
                    }
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.lg),
        ) {
            GrabEmUrlInput(
                value = uiState.urlInput,
                onValueChange = viewModel::onUrlInputChange,
                onPasteClick = { viewModel.pasteAndProbe(readClipboardText(context)) },
                onGrabClick = viewModel::submitCurrentUrl,
                isScanning = uiState.isScanning,
                errorMessage = uiState.inputError,
            )

            // Smart Clipboard Detection Banner
            uiState.clipboardCandidate?.let { candidate ->
                ClipboardDetectBanner(
                    candidate = candidate,
                    onGrabClick = viewModel::acceptClipboardCandidate,
                    onDismiss = viewModel::dismissClipboardCandidate,
                )
            }

            // Recent Grabs Strip or Branded Empty State
            if (uiState.recentBatches.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Recent Grabs",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "View Queue",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primaryAction,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onOpenQueue)
                            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
                    contentPadding = PaddingValues(end = GrabemSpacing.sm),
                ) {
                    items(uiState.recentBatches, key = { it.batch.batchId }) { batchWithItems ->
                        RecentGrabCard(
                            batchWithItems = batchWithItems,
                            onClick = onOpenQueue,
                        )
                    }
                }
            } else {
                GrabEmEmptyState(
                    title = "Ready to Grab",
                    subtitle = "Paste a link or share from your favorite websites.",
                    action = {
                        Button(
                            onClick = { viewModel.pasteAndProbe(readClipboardText(context)) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.surfaceElevatedAlt,
                                contentColor = colors.textPrimary,
                            ),
                            border = BorderStroke(1.dp, colors.borderGraphite),
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Paste Clipboard Link")
                        }
                    },
                )
            }
        }
    }

    uiState.sheetState?.let { sheetState ->
        GrabFormatBottomSheet(
            state = sheetState,
            onDismiss = viewModel::dismissSheet,
            onSelectMode = viewModel::selectMode,
            onSelectFormat = viewModel::selectFormat,
            onToggleCarouselItem = viewModel::toggleCarouselItem,
            onToggleSelectAllCarousel = viewModel::toggleSelectAllCarousel,
            onToggleSlideshowAudio = viewModel::toggleSlideshowAudio,
            onConfirmGrab = viewModel::confirmEnqueue,
            onDismissBulkWarning = viewModel::dismissBulkWarning,
            onRetryProbe = {
                val url = when (sheetState) {
                    is com.grabem.core.designsystem.component.GrabFormatSheetUiState.Failed -> sheetState.url
                    is com.grabem.core.designsystem.component.GrabFormatSheetUiState.Loading -> sheetState.url
                    is com.grabem.core.designsystem.component.GrabFormatSheetUiState.Resolved -> sheetState.probeResult.canonicalUrl
                }
                viewModel.startProbe(url)
            },
            onOpenInBrowser = { targetUrl ->
                viewModel.dismissSheet()
                onOpenBrowserUrl(targetUrl)
            },
            onTryCobaltFallback = viewModel::tryCobaltFallback,
        )
    }
}

@Composable
private fun ClipboardDetectBanner(
    candidate: ClipboardCandidate,
    onGrabClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    GrabEmCard(
        containerColor = colors.surfaceElevated,
        borderColor = colors.primaryAction,
        borderWidth = GrabemSpacing.activeBorderWidth,
        contentPadding = PaddingValues(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentPaste,
                contentDescription = null,
                tint = colors.primaryAction,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Copied ${candidate.platform.displayName} link detected",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = candidate.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onGrabClick,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAction,
                    contentColor = colors.onPrimaryAction,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Grab", style = MaterialTheme.typography.labelLarge)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss clipboard banner",
                    tint = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun RecentGrabCard(
    batchWithItems: BatchWithItems,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val batch = batchWithItems.batch
    val items = batchWithItems.items
    val aggregateProgress = if (items.isEmpty()) 0f else {
        items.sumOf { (it.progressPercent / 100f).toDouble() }.toFloat() / items.size
    }
    val (label, tone) = when (batch.status) {
        BatchStatus.COMPLETED -> "Done" to StatusTone.COMPLETED
        BatchStatus.RUNNING, BatchStatus.QUEUED -> "${batch.completedItems}/${batch.totalItems}" to StatusTone.INFO
        BatchStatus.PARTIAL_FAILURE -> "${batch.completedItems}/${batch.totalItems}" to StatusTone.WARNING
        BatchStatus.FAILED -> "Failed" to StatusTone.ERROR
        BatchStatus.PAUSED -> "Paused" to StatusTone.WARNING
        BatchStatus.CANCELLED -> "Cancelled" to StatusTone.INACTIVE
    }

    GrabEmCard(
        onClick = onClick,
        modifier = Modifier.width(230.dp),
        borderColor = if (batch.status == BatchStatus.COMPLETED) colors.highlightAmber.copy(alpha = 0.6f) else colors.borderGraphite,
        contentPadding = PaddingValues(GrabemSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(GrabemShapes.small)
                    .background(colors.surfaceElevatedAlt)
                    .border(1.dp, colors.borderGraphite, GrabemShapes.small),
            ) {
                AsyncImage(
                    model = batch.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = batch.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformBadge(platform = batch.platform, showFullName = false)
                    ImpactStatusPill(label = label, tone = tone)
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        ClawProgressBar(
            progress = aggregateProgress,
            isIndeterminate = batch.status == BatchStatus.RUNNING && aggregateProgress <= 0.01f,
            isActiveTransfer = batch.status == BatchStatus.RUNNING,
            isCompleted = batch.status == BatchStatus.COMPLETED,
        )
    }
}

private fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
