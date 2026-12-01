package com.grabem.feature.grab

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.grabem.core.designsystem.component.CardMoreButtonStyle
import com.grabem.core.designsystem.component.CardMoreMenuAnchor
import com.grabem.core.designsystem.component.ClawProgressBar
import com.grabem.core.designsystem.component.ConfirmActionDialog
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.GrabEmEmptyState
import com.grabem.core.designsystem.component.GrabEmUrlInput
import com.grabem.core.designsystem.component.GrabEmWordmarkHeader
import com.grabem.core.designsystem.component.GrabFormatBottomSheet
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
import com.grabem.core.designsystem.theme.LocalReducedMotion
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.BatchWithItems

private enum class RecentGrabsLayout(val label: String, val icon: ImageVector) {
    COMPACT("Compact", Icons.Rounded.Apps),
    COMFORTABLE("Comfortable", Icons.Rounded.GridView),
    LIST("List", Icons.Rounded.ViewAgenda),
}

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
    val reducedMotion = LocalReducedMotion.current
    var layout by rememberSaveable { mutableStateOf(RecentGrabsLayout.COMFORTABLE) }
    var batchPendingDelete by remember { mutableStateOf<BatchWithItems?>(null) }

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
        val cookieLabel = if (uiState.activeCookieCount > 0) {
            "Cookies: ${uiState.activeCookieCount} OK"
        } else {
            "Public Mode"
        }
        GrabEmWordmarkHeader(
            actions = {
                Surface(
                    onClick = onOpenSettings,
                    shape = GrabemShapes.extraSmall,
                    color = colors.bgCanvas,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                        .semantics { contentDescription = "$cookieLabel. Tap to manage platform sessions." },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ImpactStatusPill(
                            label = cookieLabel,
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
            AnimatedVisibility(
                visible = uiState.clipboardCandidate != null,
                enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(180)) + expandVertically(tween(200)),
                exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(140)) + shrinkVertically(tween(160)),
            ) {
                uiState.clipboardCandidate?.let { candidate ->
                    ClipboardDetectBanner(
                        candidate = candidate,
                        onGrabClick = viewModel::acceptClipboardCandidate,
                        onDismiss = viewModel::dismissClipboardCandidate,
                    )
                }
            }

            // Recent Grabs — customizable compact grid / comfortable grid / list
            if (uiState.recentBatches.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                        ) {
                            Text(
                                text = "Recent Grabs",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "${uiState.recentBatches.size} latest",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textTertiary,
                            )
                        }
                        Surface(
                            onClick = onOpenQueue,
                            shape = CircleShape,
                            color = colors.surfaceElevated,
                            border = BorderStroke(GrabemSpacing.borderWidth, colors.borderGraphite),
                            tonalElevation = 0.dp,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "View Queue",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.primaryAction,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = colors.primaryAction,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }

                    LayoutModeSegmentedControl(
                        selectedLayout = layout,
                        onSelectLayout = { layout = it },
                    )

                    AnimatedContent(
                        targetState = layout,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(animationSpec = tween(0)) togetherWith fadeOut(animationSpec = tween(0))
                            } else {
                                (fadeIn(animationSpec = tween(180)) + slideInVertically { it / 16 }) togetherWith
                                    (fadeOut(animationSpec = tween(120)) + slideOutVertically { it / 16 })
                            }
                        },
                        label = "RecentGrabsLayout",
                    ) { mode ->
                        val onShareBatch: (BatchWithItems) -> Unit = { target ->
                            shareText(
                                context = context,
                                subject = target.batch.title,
                                text = "${target.batch.title}\n${target.batch.sourceUrl}",
                            )
                        }
                        when (mode) {
                            RecentGrabsLayout.COMPACT -> RecentGrabGrid(
                                batches = uiState.recentBatches,
                                columns = 4,
                                layout = mode,
                                onOpen = onOpenQueue,
                                onEdit = onOpenQueue,
                                onShare = onShareBatch,
                                onDelete = { batchPendingDelete = it },
                            )

                            RecentGrabsLayout.COMFORTABLE -> RecentGrabGrid(
                                batches = uiState.recentBatches,
                                columns = 2,
                                layout = mode,
                                onOpen = onOpenQueue,
                                onEdit = onOpenQueue,
                                onShare = onShareBatch,
                                onDelete = { batchPendingDelete = it },
                            )

                            RecentGrabsLayout.LIST -> Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                            ) {
                                uiState.recentBatches.forEach { batch ->
                                    RecentGrabCardSlot(
                                        batch = batch,
                                        layout = mode,
                                        modifier = Modifier.fillMaxWidth(),
                                        onOpen = onOpenQueue,
                                        onEdit = onOpenQueue,
                                        onShare = { onShareBatch(batch) },
                                        onDelete = { batchPendingDelete = batch },
                                    )
                                }
                            }
                        }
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

            Spacer(modifier = Modifier.height(GrabemSpacing.sm))
        }
    }

    batchPendingDelete?.let { batch ->
        ConfirmActionDialog(
            title = "Remove Grab?",
            message = "Cancels any active download for \"${batch.batch.title}\" and removes it from the queue. Media already saved in the Vault is not affected.",
            confirmLabel = "Remove",
            onConfirm = {
                viewModel.deleteBatch(batch.batch.batchId)
                batchPendingDelete = null
            },
            onDismiss = { batchPendingDelete = null },
        )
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
private fun LayoutModeSegmentedControl(
    selectedLayout: RecentGrabsLayout,
    onSelectLayout: (RecentGrabsLayout) -> Unit,
) {
    val colors = GrabemTheme.colors
    val duration = if (LocalReducedMotion.current) 0 else 160
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GrabemShapes.small)
            .background(colors.surfaceElevated)
            .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RecentGrabsLayout.entries.forEach { option ->
            val selected = option == selectedLayout
            val pillBg by animateColorAsState(
                targetValue = if (selected) colors.surfaceElevatedAlt else Color.Transparent,
                animationSpec = tween(duration),
                label = "LayoutSegBg",
            )
            val pillBorder by animateColorAsState(
                targetValue = if (selected) colors.primaryAction else Color.Transparent,
                animationSpec = tween(duration),
                label = "LayoutSegBorder",
            )
            val contentColor by animateColorAsState(
                targetValue = if (selected) colors.textPrimary else colors.textSecondary,
                animationSpec = tween(duration),
                label = "LayoutSegText",
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) colors.primaryAction else colors.textTertiary,
                animationSpec = tween(duration),
                label = "LayoutSegIcon",
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                    .clip(GrabemShapes.extraSmall)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelectLayout(option) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(GrabemShapes.extraSmall)
                        .background(pillBg)
                        .border(GrabemSpacing.borderWidth, pillBorder, GrabemShapes.extraSmall)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = option.icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = contentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentGrabGrid(
    batches: List<BatchWithItems>,
    columns: Int,
    layout: RecentGrabsLayout,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onShare: (BatchWithItems) -> Unit,
    onDelete: (BatchWithItems) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
    ) {
        batches.chunked(columns).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            ) {
                row.forEach { batch ->
                    RecentGrabCardSlot(
                        batch = batch,
                        layout = layout,
                        modifier = Modifier.weight(1f),
                        onOpen = onOpen,
                        onEdit = onEdit,
                        onShare = { onShare(batch) },
                        onDelete = { onDelete(batch) },
                    )
                }
                repeat(columns - row.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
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
        contentPadding = PaddingValues(start = GrabemSpacing.md, end = GrabemSpacing.xs, top = GrabemSpacing.sm, bottom = GrabemSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(GrabemShapes.extraSmall)
                    .background(colors.primaryAction.copy(alpha = 0.14f))
                    .border(GrabemSpacing.borderWidth, colors.primaryAction.copy(alpha = 0.45f), GrabemShapes.extraSmall),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    tint = colors.primaryAction,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${candidate.platform.displayName} link in clipboard",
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
private fun RecentGrabCardSlot(
    batch: BatchWithItems,
    layout: RecentGrabsLayout,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val actions = remember(onEdit, onShare, onDelete) {
        listOf(
            editCardAction(onEdit),
            shareCardAction(onShare),
            deleteCardAction(onDelete),
        )
    }
    RecentGrabCard(
        batchWithItems = batch,
        layout = layout,
        menuExpanded = menuExpanded,
        actions = actions,
        modifier = modifier,
        onOpen = onOpen,
        onOpenMenu = { menuExpanded = true },
        onDismissMenu = { menuExpanded = false },
    )
}

private data class RecentGrabVisualStatus(
    val label: String,
    val shortLabel: String,
    val tone: StatusTone,
    val icon: ImageVector,
    val accentColor: Color,
    val borderColor: Color,
)

@Composable
private fun rememberRecentGrabStatus(batch: BatchWithItems): RecentGrabVisualStatus {
    val colors = GrabemTheme.colors
    val entity = batch.batch
    return when (entity.status) {
        BatchStatus.COMPLETED -> RecentGrabVisualStatus(
            label = "Done",
            shortLabel = "Done",
            tone = StatusTone.COMPLETED,
            icon = Icons.Rounded.CheckCircle,
            accentColor = colors.highlightAmber,
            borderColor = colors.highlightAmber.copy(alpha = 0.55f),
        )
        BatchStatus.RUNNING, BatchStatus.QUEUED -> RecentGrabVisualStatus(
            label = "${entity.completedItems}/${entity.totalItems}",
            shortLabel = "${entity.completedItems}/${entity.totalItems}",
            tone = StatusTone.INFO,
            icon = Icons.Rounded.Downloading,
            accentColor = colors.statusInfo,
            borderColor = colors.borderGraphite,
        )
        BatchStatus.PARTIAL_FAILURE -> RecentGrabVisualStatus(
            label = "${entity.completedItems}/${entity.totalItems}",
            shortLabel = "${entity.completedItems}/${entity.totalItems}",
            tone = StatusTone.WARNING,
            icon = Icons.Rounded.WarningAmber,
            accentColor = colors.statusWarning,
            borderColor = colors.statusWarning.copy(alpha = 0.55f),
        )
        BatchStatus.FAILED -> RecentGrabVisualStatus(
            label = "Failed",
            shortLabel = "Failed",
            tone = StatusTone.ERROR,
            icon = Icons.Rounded.ErrorOutline,
            accentColor = colors.statusError,
            borderColor = colors.statusError.copy(alpha = 0.55f),
        )
        BatchStatus.PAUSED -> RecentGrabVisualStatus(
            label = "Paused",
            shortLabel = "Paused",
            tone = StatusTone.WARNING,
            icon = Icons.Rounded.PauseCircleOutline,
            accentColor = colors.statusWarning,
            borderColor = colors.borderGraphite,
        )
        BatchStatus.CANCELLED -> RecentGrabVisualStatus(
            label = "Cancelled",
            shortLabel = "Stopped",
            tone = StatusTone.INACTIVE,
            icon = Icons.Rounded.Public,
            accentColor = colors.textSecondary,
            borderColor = colors.borderGraphite,
        )
    }
}

@Composable
private fun RecentGrabThumbnail(
    thumbnailUrl: String?,
    platform: com.grabem.core.domain.model.Platform,
    modifier: Modifier = Modifier,
    badgePadding: androidx.compose.ui.unit.Dp = 6.dp,
    overlayMenu: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = null,
) {
    val colors = GrabemTheme.colors
    Box(
        modifier = modifier
            .clip(GrabemShapes.small)
            .background(colors.surfaceElevatedAlt)
            .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small),
    ) {
        Icon(
            imageVector = Icons.Rounded.PermMedia,
            contentDescription = null,
            tint = colors.inactiveSecondary.copy(alpha = 0.45f),
            modifier = Modifier
                .align(Alignment.Center)
                .size(22.dp),
        )
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(badgePadding),
        ) {
            PlatformBadge(platform = platform, showFullName = false)
        }
        if (overlayMenu != null) {
            overlayMenu()
        }
    }
}

@Composable
private fun RecentGrabCard(
    batchWithItems: BatchWithItems,
    layout: RecentGrabsLayout,
    menuExpanded: Boolean,
    actions: List<com.grabem.core.designsystem.component.CardAction>,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val batch = batchWithItems.batch
    val items = batchWithItems.items
    val aggregateProgress = if (items.isEmpty()) 0f else {
        items.sumOf { (it.progressPercent / 100f).toDouble() }.toFloat() / items.size
    }
    val status = rememberRecentGrabStatus(batchWithItems)
    val contentPadding = when (layout) {
        RecentGrabsLayout.COMPACT -> PaddingValues(6.dp)
        RecentGrabsLayout.COMFORTABLE -> PaddingValues(10.dp)
        RecentGrabsLayout.LIST -> PaddingValues(GrabemSpacing.md)
    }

    GrabEmCard(
        onClick = onOpen,
        onLongClick = onOpenMenu,
        modifier = modifier.fillMaxWidth(),
        borderColor = status.borderColor,
        contentPadding = contentPadding,
    ) {
        when (layout) {
            RecentGrabsLayout.COMPACT -> {
                RecentGrabThumbnail(
                    thumbnailUrl = batch.thumbnailUrl,
                    platform = batch.platform,
                    badgePadding = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    overlayMenu = {
                        CardMoreMenuAnchor(
                            expanded = menuExpanded,
                            actions = actions,
                            onOpen = onOpenMenu,
                            onDismiss = onDismissMenu,
                            style = CardMoreButtonStyle.Overlay,
                            overlayBadgeSize = 24.dp,
                            contentDescription = "More options for ${batch.title}",
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = batch.title,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = status.icon,
                        contentDescription = null,
                        tint = status.accentColor,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = status.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = status.accentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                ClawProgressBar(
                    progress = aggregateProgress,
                    isIndeterminate = batch.status == BatchStatus.RUNNING && aggregateProgress <= 0.01f,
                    isActiveTransfer = batch.status == BatchStatus.RUNNING,
                    isCompleted = batch.status == BatchStatus.COMPLETED,
                )
            }

            RecentGrabsLayout.COMFORTABLE -> {
                RecentGrabThumbnail(
                    thumbnailUrl = batch.thumbnailUrl,
                    platform = batch.platform,
                    badgePadding = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f),
                    overlayMenu = {
                        CardMoreMenuAnchor(
                            expanded = menuExpanded,
                            actions = actions,
                            onOpen = onOpenMenu,
                            onDismiss = onDismissMenu,
                            style = CardMoreButtonStyle.Overlay,
                            overlayBadgeSize = 28.dp,
                            contentDescription = "More options for ${batch.title}",
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    },
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = batch.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ImpactStatusPill(label = status.label, tone = status.tone)
                    if (batch.status != BatchStatus.COMPLETED) {
                        Text(
                            text = "${(aggregateProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textTertiary,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                ClawProgressBar(
                    progress = aggregateProgress,
                    isIndeterminate = batch.status == BatchStatus.RUNNING && aggregateProgress <= 0.01f,
                    isActiveTransfer = batch.status == BatchStatus.RUNNING,
                    isCompleted = batch.status == BatchStatus.COMPLETED,
                )
            }

            RecentGrabsLayout.LIST -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RecentGrabThumbnail(
                        thumbnailUrl = batch.thumbnailUrl,
                        platform = batch.platform,
                        badgePadding = 4.dp,
                        modifier = Modifier.size(68.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = batch.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ImpactStatusPill(label = status.label, tone = status.tone)
                            Text(
                                text = "${batch.completedItems}/${batch.totalItems} • ${(aggregateProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                    CardMoreMenuAnchor(
                        expanded = menuExpanded,
                        actions = actions,
                        onOpen = onOpenMenu,
                        onDismiss = onDismissMenu,
                        style = CardMoreButtonStyle.Standard,
                        contentDescription = "More options for ${batch.title}",
                    )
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
    }
}

private fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
