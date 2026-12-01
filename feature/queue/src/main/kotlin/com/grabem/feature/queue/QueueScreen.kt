package com.grabem.feature.queue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.grabem.core.common.ByteFormatters
import com.grabem.core.designsystem.component.CardMoreButtonStyle
import com.grabem.core.designsystem.component.CardMoreMenuAnchor
import com.grabem.core.designsystem.component.ClawProgressBar
import com.grabem.core.designsystem.component.ConfirmActionDialog
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.GrabEmEmptyState
import com.grabem.core.designsystem.component.GrabEmWordmarkHeader
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.component.deleteCardAction
import com.grabem.core.designsystem.component.editCardAction
import com.grabem.core.designsystem.component.shareCardAction
import com.grabem.core.designsystem.component.shareText
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.ItemStatus

@Composable
fun QueueScreen(
    modifier: Modifier = Modifier,
    onGoToGrab: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    viewModel: QueueViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors
    val context = LocalContext.current
    var batchPendingDelete by remember { mutableStateOf<BatchWithItems?>(null) }
    var detailsBatch by remember { mutableStateOf<BatchWithItems?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        GrabEmWordmarkHeader(
            actions = {
                ImpactStatusPill(
                    label = if (uiState.activeCount > 0) "${uiState.activeCount} Active" else "Idle",
                    tone = if (uiState.activeCount > 0) StatusTone.INFO else StatusTone.INACTIVE,
                )
            },
        )

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            items(QueueFilter.entries, key = { it.name }) { filter ->
                val selected = uiState.filter == filter
                Surface(
                    onClick = { viewModel.setFilter(filter) },
                    shape = CircleShape,
                    color = if (selected) colors.primaryAction else colors.surfaceElevated,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selected) colors.primaryAction else colors.borderGraphite,
                    ),
                    tonalElevation = 0.dp,
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onPrimaryAction else colors.textSecondary,
                        )
                    }
                }
            }
        }

        // Current section header — filters map to Active / Completed / Failed views.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when (uiState.filter) {
                    QueueFilter.ALL -> "All Grabs"
                    QueueFilter.ACTIVE -> "Active Grabs"
                    QueueFilter.COMPLETED -> "Completed Grabs"
                    QueueFilter.FAILED -> "Failed Grabs"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary,
            )
            Text(
                text = "${uiState.batches.size} ${if (uiState.batches.size == 1) "batch" else "batches"}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }

        if (uiState.batches.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                GrabEmEmptyState(
                    title = "No Active Grabs",
                    subtitle = "Paste a link or share from any social app. Carousels, videos, and audio conversions appear here.",
                    action = {
                        OutlinedButton(
                            onClick = onGoToGrab,
                            border = BorderStroke(1.dp, colors.primaryAction),
                            shape = CircleShape,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Go to Grabber", color = colors.primaryAction)
                        }
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(GrabemSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
            ) {
                items(uiState.batches, key = { it.batch.batchId }) { batchWithItems ->
                    BatchQueueCard(
                        batchWithItems = batchWithItems,
                        isExpanded = batchWithItems.batch.batchId in uiState.expandedBatchIds,
                        onToggleExpand = { viewModel.toggleBatchExpanded(batchWithItems.batch.batchId) },
                        onPauseBatch = { viewModel.pauseBatch(batchWithItems.batch.batchId) },
                        onResumeBatch = { viewModel.resumeBatch(batchWithItems.batch.batchId) },
                        onRetryFailed = { viewModel.retryFailedOnly(batchWithItems.batch.batchId) },
                        onCancelBatch = { viewModel.cancelBatch(batchWithItems.batch.batchId) },
                        onOpenVault = onOpenVault,
                        onPauseItem = viewModel::pauseItem,
                        onCancelItem = viewModel::cancelItem,
                        onEdit = { detailsBatch = batchWithItems },
                        onShare = {
                            shareText(
                                context = context,
                                subject = batchWithItems.batch.title,
                                text = "${batchWithItems.batch.title}\n${batchWithItems.batch.sourceUrl}",
                            )
                        },
                        onDelete = { batchPendingDelete = batchWithItems },
                    )
                }
            }
        }
    }

    batchPendingDelete?.let { batch ->
        ConfirmActionDialog(
            title = "Remove Grab from Queue?",
            message = "Cancels any active download for \"${batch.batch.title}\" and removes the batch from the queue. Media already saved in the Vault is not affected.",
            confirmLabel = "Remove",
            onConfirm = {
                viewModel.deleteBatch(batch.batch.batchId)
                batchPendingDelete = null
            },
            onDismiss = { batchPendingDelete = null },
        )
    }

    detailsBatch?.let { batch ->
        BatchDetailsDialog(
            batchWithItems = batch,
            onDismiss = { detailsBatch = null },
            onPause = {
                viewModel.pauseBatch(batch.batch.batchId)
                detailsBatch = null
            },
            onResume = {
                viewModel.resumeBatch(batch.batch.batchId)
                detailsBatch = null
            },
            onRetry = {
                viewModel.retryFailedOnly(batch.batch.batchId)
                detailsBatch = null
            },
            onCancel = {
                viewModel.cancelBatch(batch.batch.batchId)
                detailsBatch = null
            },
            onOpenVault = {
                onOpenVault()
                detailsBatch = null
            },
        )
    }
}

@Composable
private fun BatchDetailsDialog(
    batchWithItems: BatchWithItems,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onOpenVault: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val batch = batchWithItems.batch
    val failedCount = batchWithItems.items.count { it.status == ItemStatus.FAILED }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text(text = batch.title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformBadge(platform = batch.platform, showFullName = true)
                    ImpactStatusPill(
                        label = "${batch.completedItems}/${batch.totalItems} saved",
                        tone = when (batch.status) {
                            BatchStatus.COMPLETED -> StatusTone.COMPLETED
                            BatchStatus.FAILED -> StatusTone.ERROR
                            BatchStatus.PARTIAL_FAILURE, BatchStatus.PAUSED -> StatusTone.WARNING
                            BatchStatus.RUNNING, BatchStatus.QUEUED -> StatusTone.INFO
                            BatchStatus.CANCELLED -> StatusTone.INACTIVE
                        },
                    )
                }
                Text(
                    text = batch.sourceUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (failedCount > 0) {
                    Text(
                        text = "$failedCount item${if (failedCount == 1) "" else "s"} failed",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusError,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm)) {
                    when (batch.status) {
                        BatchStatus.QUEUED, BatchStatus.RUNNING -> TextButton(
                            onClick = onPause,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Pause", color = colors.primaryAction)
                        }
                        BatchStatus.PAUSED -> TextButton(
                            onClick = onResume,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Resume", color = colors.primaryAction)
                        }
                        BatchStatus.FAILED, BatchStatus.PARTIAL_FAILURE -> if (failedCount > 0) {
                            TextButton(
                                onClick = onRetry,
                                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                            ) {
                                Text("Retry Failed", color = colors.primaryAction)
                            }
                        }
                        BatchStatus.COMPLETED -> TextButton(
                            onClick = onOpenVault,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("View in Vault", color = colors.highlightAmber)
                        }
                        BatchStatus.CANCELLED -> Unit
                    }
                    if (batch.status != BatchStatus.COMPLETED && batch.status != BatchStatus.CANCELLED) {
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Cancel", color = colors.statusError)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Text("Done", color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun BatchQueueCard(
    batchWithItems: BatchWithItems,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onPauseBatch: () -> Unit,
    onResumeBatch: () -> Unit,
    onRetryFailed: () -> Unit,
    onCancelBatch: () -> Unit,
    onOpenVault: () -> Unit,
    onPauseItem: (String) -> Unit,
    onCancelItem: (String) -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = GrabemTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val batch = batchWithItems.batch
    val items = batchWithItems.items
    val failedCount = items.count { it.status == ItemStatus.FAILED }
    val aggregateProgress = if (items.isEmpty()) 0f else {
        items.sumOf { (it.progressPercent / 100f).toDouble() }.toFloat() / items.size
    }
    val hasIndeterminateStage = items.any {
        it.status == ItemStatus.PROBING || it.status == ItemStatus.MUXING || it.status == ItemStatus.SAVING
    }
    val totalDownloaded = items.sumOf { it.downloadedBytes }
    val totalExpected = items.sumOf { it.fileSizeBytes }

    val (statusLabel, statusTone) = when (batch.status) {
        BatchStatus.QUEUED -> "Queued" to StatusTone.INACTIVE
        BatchStatus.RUNNING -> when {
            items.any { it.status == ItemStatus.MUXING } -> "Muxing" to StatusTone.WARNING
            items.any { it.status == ItemStatus.SAVING } -> "Saving" to StatusTone.INFO
            items.any { it.status == ItemStatus.PROBING } -> "Probing" to StatusTone.INFO
            else -> "Grabbing" to StatusTone.INFO
        }
        BatchStatus.COMPLETED -> "Done" to StatusTone.COMPLETED
        BatchStatus.PARTIAL_FAILURE -> "Partial ($failedCount failed)" to StatusTone.WARNING
        BatchStatus.FAILED -> "Failed" to StatusTone.ERROR
        BatchStatus.PAUSED -> "Paused" to StatusTone.WARNING
        BatchStatus.CANCELLED -> "Cancelled" to StatusTone.INACTIVE
    }

    val borderColor = when (batch.status) {
        BatchStatus.COMPLETED -> colors.highlightAmber.copy(alpha = 0.7f)
        BatchStatus.FAILED -> colors.statusError.copy(alpha = 0.7f)
        BatchStatus.PARTIAL_FAILURE -> colors.statusWarning.copy(alpha = 0.7f)
        else -> colors.borderGraphite
    }

    val menuActions = remember(onEdit, onShare, onDelete) {
        listOf(
            editCardAction(onEdit),
            shareCardAction(onShare),
            deleteCardAction(onDelete),
        )
    }

    GrabEmCard(
        borderColor = borderColor,
        onLongClick = { menuExpanded = true },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(GrabemShapes.small)
                    .background(colors.surfaceElevatedAlt)
                    .border(1.dp, colors.borderGraphite, GrabemShapes.small),
            ) {
                AsyncImage(
                    model = batch.thumbnailUrl,
                    contentDescription = batch.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                    PlatformBadge(platform = batch.platform, showFullName = false)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = batch.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    ImpactStatusPill(
                        label = statusLabel,
                        tone = statusTone,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    CardMoreMenuAnchor(
                        expanded = menuExpanded,
                        actions = menuActions,
                        onOpen = { menuExpanded = true },
                        onDismiss = { menuExpanded = false },
                        style = CardMoreButtonStyle.Standard,
                        contentDescription = "More options for ${batch.title}",
                    )
                }

                    val telemetryText = buildString {
                        if (batch.totalItems > 1) {
                            append("${batch.completedItems} of ${batch.totalItems} saved")
                        } else {
                            append(items.firstOrNull()?.qualityLabel ?: "Media")
                        }
                        if (totalExpected > 0L) {
                            append(" • ")
                            append("${ByteFormatters.formatBytes(totalDownloaded)} / ${ByteFormatters.formatBytes(totalExpected)}")
                        } else if (totalDownloaded > 0L) {
                            append(" • ")
                            append(ByteFormatters.formatBytes(totalDownloaded))
                        }
                        if (batch.status == BatchStatus.RUNNING && !hasIndeterminateStage) {
                            append(" • ${(aggregateProgress * 100).toInt()}%")
                        }
                    }
                    Text(
                        text = telemetryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ClawProgressBar(
                progress = aggregateProgress,
                isIndeterminate = hasIndeterminateStage,
                isActiveTransfer = batch.status == BatchStatus.RUNNING,
                isCompleted = batch.status == BatchStatus.COMPLETED,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Action Controls (>= 48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (batch.status) {
                    BatchStatus.RUNNING, BatchStatus.QUEUED -> {
                        OutlinedButton(
                            onClick = onPauseBatch,
                            border = BorderStroke(1.dp, colors.borderGraphite),
                            shape = CircleShape,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pause", color = colors.textPrimary)
                        }
                        IconButton(
                            onClick = onCancelBatch,
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Cancel batch",
                                tint = colors.statusError,
                            )
                        }
                    }

                    BatchStatus.PAUSED -> {
                        Button(
                            onClick = onResumeBatch,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primaryAction,
                                contentColor = colors.onPrimaryAction,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume")
                        }
                        IconButton(
                            onClick = onCancelBatch,
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Cancel batch",
                                tint = colors.statusError,
                            )
                        }
                    }

                    BatchStatus.PARTIAL_FAILURE, BatchStatus.FAILED -> {
                        if (failedCount > 0) {
                            Button(
                                onClick = onRetryFailed,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.primaryAction,
                                    contentColor = colors.onPrimaryAction,
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry Failed ($failedCount)")
                            }
                        }
                        IconButton(
                            onClick = onCancelBatch,
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Cancel batch",
                                tint = colors.textSecondary,
                            )
                        }
                    }

                    BatchStatus.COMPLETED -> {
                        Button(
                            onClick = onOpenVault,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.highlightAmber,
                                contentColor = colors.onHighlightAmber,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("View in Vault")
                        }
                    }

                    BatchStatus.CANCELLED -> Unit
                }

                Spacer(modifier = Modifier.weight(1f))

                if (items.size > 1) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse items" else "Expand ${items.size} items",
                            tint = colors.textPrimary,
                        )
                    }
                }
            }

            // Expandable Child Items Section for Carousels
            AnimatedVisibility(visible = isExpanded && items.size > 1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = GrabemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                ) {
                    HorizontalDivider(thickness = 1.dp, color = colors.borderGraphite)
                    items.forEach { child ->
                        ChildItemRow(
                            item = child,
                            onPause = { onPauseItem(child.itemId) },
                            onCancel = { onCancelItem(child.itemId) },
                        )
                    }
                }
            }
        }
}

@Composable
private fun ChildItemRow(
    item: DownloadItem,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val (label, tone) = when (item.status) {
        ItemStatus.QUEUED -> "Queued" to StatusTone.INACTIVE
        ItemStatus.PROBING, ItemStatus.RESOLVING -> "Probing" to StatusTone.INFO
        ItemStatus.DOWNLOADING -> "${item.progressPercent.toInt()}%" to StatusTone.INFO
        ItemStatus.MUXING -> "Muxing" to StatusTone.WARNING
        ItemStatus.SAVING -> "Saving" to StatusTone.INFO
        ItemStatus.PAUSED -> "Paused" to StatusTone.WARNING
        ItemStatus.COMPLETED -> "Done" to StatusTone.COMPLETED
        ItemStatus.FAILED -> (item.errorCode ?: "Failed") to StatusTone.ERROR
        ItemStatus.CANCELLED -> "Cancelled" to StatusTone.INACTIVE
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GrabemShapes.small)
            .background(colors.surfaceElevatedAlt)
            .border(1.dp, colors.borderGraphite, GrabemShapes.small)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${item.itemIndex + 1} • ${item.localFilename}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.errorMessage ?: item.qualityLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.status == ItemStatus.FAILED) colors.statusError else colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            ImpactStatusPill(label = label, tone = tone)

            if (item.status == ItemStatus.DOWNLOADING || item.status == ItemStatus.QUEUED || item.status == ItemStatus.PROBING) {
                IconButton(onClick = onPause, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Pause, contentDescription = "Pause item", tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Cancel, contentDescription = "Cancel item", tint = colors.statusError, modifier = Modifier.size(16.dp))
                }
            }
        }
        ClawProgressBar(
            progress = (item.progressPercent / 100f).coerceIn(0f, 1f),
            isIndeterminate = item.status == ItemStatus.PROBING || item.status == ItemStatus.MUXING || item.status == ItemStatus.SAVING,
            isActiveTransfer = item.status == ItemStatus.DOWNLOADING,
            isCompleted = item.status == ItemStatus.COMPLETED,
        )
    }
}
