package com.grabem.feature.vault

import android.net.Uri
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.grabem.core.common.ByteFormatters
import com.grabem.core.designsystem.component.GrabEmEmptyState
import com.grabem.core.designsystem.component.GrabEmWordmarkHeader
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.VaultEntry

private val vaultPlatformFilters: List<Platform?> = listOf(
    null,
    Platform.INSTAGRAM,
    Platform.THREADS,
    Platform.X,
    Platform.TIKTOK,
    Platform.REDDIT,
    Platform.BLUESKY,
    Platform.DISCORD,
    Platform.LINE,
    Platform.YOUTUBE,
)

@Composable
fun VaultScreen(
    modifier: Modifier = Modifier,
    onGoToGrab: () -> Unit = {},
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        GrabEmWordmarkHeader(
            actions = {
                ImpactStatusPill(
                    label = "${uiState.entries.size} Saved",
                    tone = StatusTone.COMPLETED,
                )
                IconButton(
                    onClick = viewModel::syncIntegrity,
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Verify local Vault files",
                        tint = colors.textSecondary,
                    )
                }
            },
        )

        // Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.sm)
                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                .clip(GrabemShapes.medium)
                .background(colors.surfaceElevated)
                .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.medium)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (uiState.query.isEmpty()) {
                    Text(
                        text = "Search Vault by title, author, filename...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textTertiary,
                    )
                }
                BasicTextField(
                    value = uiState.query,
                    onValueChange = viewModel::onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.primaryAction),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (uiState.query.isNotEmpty()) {
                IconButton(
                    onClick = { viewModel.onQueryChange("") },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = colors.textSecondary,
                    )
                }
            }
        }

        // Media-Type Tabs: All, Videos, Photos, Audio
        val selectedIndex = VaultMediaTab.entries.indexOf(uiState.selectedTab).coerceAtLeast(0)
        TabRow(
            selectedTabIndex = selectedIndex,
            containerColor = colors.bgCanvas,
            contentColor = colors.textPrimary,
            indicator = { tabPositions ->
                SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedIndex]),
                    color = colors.primaryAction,
                )
            },
        ) {
            VaultMediaTab.entries.forEach { tab ->
                val selected = tab == uiState.selectedTab
                Tab(
                    selected = selected,
                    onClick = { viewModel.selectTab(tab) },
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    text = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.primaryAction else colors.textSecondary,
                            maxLines = 1,
                        )
                    },
                )
            }
        }

        // Platform Filter Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = GrabemSpacing.sm),
            contentPadding = PaddingValues(horizontal = GrabemSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            items(vaultPlatformFilters, key = { it?.name ?: "ALL" }) { platform ->
                val selected = uiState.selectedPlatform == platform
                Surface(
                    onClick = { viewModel.selectPlatform(platform) },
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
                        modifier = Modifier.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = platform?.displayName ?: "All",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onPrimaryAction else colors.textSecondary,
                        )
                    }
                }
            }
        }

        if (uiState.entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                GrabEmEmptyState(
                    title = if (uiState.query.isNotBlank() || uiState.selectedPlatform != null || uiState.selectedTab != VaultMediaTab.ALL) {
                        "No Matching Media"
                    } else {
                        "Nothing Saved Yet"
                    },
                    subtitle = "Grabbed videos, photos, and audio tracks are indexed here for offline playback.",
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
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(GrabemSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(uiState.entries, key = { it.entryId }) { entry ->
                    VaultMediaGridTile(
                        entry = entry,
                        onClick = { viewModel.openEntry(entry) },
                    )
                }
            }
        }
    }

    uiState.activeEntry?.let { entry ->
        VaultMediaPlayerDialog(
            entry = entry,
            onDismiss = viewModel::closePlayer,
            onToggleFavorite = viewModel::toggleFavorite,
            onDeleteEntry = viewModel::deleteEntry,
        )
    }
}

@Composable
private fun VaultMediaGridTile(
    entry: VaultEntry,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GrabemShapes.medium)
            .background(colors.surfaceElevated)
            .border(
                width = GrabemSpacing.borderWidth,
                color = if (entry.isMissingOnDisk) colors.statusError else colors.borderGraphite,
                shape = GrabemShapes.medium,
            )
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.1f)
                .background(colors.surfaceElevatedAlt),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.mediaType == MediaType.AUDIO) {
                Icon(
                    imageVector = Icons.Rounded.AudioFile,
                    contentDescription = null,
                    tint = colors.primaryAction,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                AsyncImage(
                    model = Uri.parse(entry.mediastoreUri),
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (entry.mediaType == MediaType.VIDEO) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircleOutline,
                        contentDescription = "Play video",
                        tint = colors.textPrimary.copy(alpha = 0.88f),
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            ) {
                PlatformBadge(platform = entry.platform, showFullName = false)
            }

            if (entry.isFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = "Favorite",
                    tint = colors.highlightAmber,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(18.dp),
                )
            }

            if (entry.isMissingOnDisk) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.statusError)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = colors.bgCanvas,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "Missing",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.bgCanvas,
                    )
                }
            } else {
                val badge = ByteFormatters.formatDurationMs(entry.durationMs).ifBlank {
                    entry.resolutionLabel ?: entry.mediaType.name
                }
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bgCanvas.copy(alpha = 0.82f))
                        .border(1.dp, colors.borderGraphite, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = ByteFormatters.formatBytes(entry.fileSizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
                maxLines = 1,
            )
        }
    }
}
