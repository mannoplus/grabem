package com.grabem.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.BrowserBookmark

private val BOOKMARK_TILE_SIZE = 36.dp
private val BOOKMARK_FAVICON_SIZE = 20.dp
private val BOOKMARK_TILE_SHAPE = RoundedCornerShape(10.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowserBookmarkBar(
    bookmarks: List<BrowserBookmark>,
    activeUrl: String,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onEditBookmark: (BrowserBookmark) -> Unit,
    onAddBookmarkClick: () -> Unit,
    onManageBookmarksClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgCanvas),
            contentPadding = PaddingValues(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(bookmarks, key = { it.id }) { bookmark ->
                val isSelected = BrowserViewModel.urlsMatchForBookmark(bookmark.url, activeUrl)
                Surface(
                    shape = BOOKMARK_TILE_SHAPE,
                    color = if (isSelected) colors.surfaceElevatedAlt else colors.surfaceElevated,
                    border = BorderStroke(
                        width = if (isSelected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
                        color = if (isSelected) colors.primaryAction else colors.borderGraphite,
                    ),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .size(BOOKMARK_TILE_SIZE)
                        .clip(BOOKMARK_TILE_SHAPE)
                        .combinedClickable(
                            onClick = { onOpenBookmark(bookmark) },
                            onLongClick = { onEditBookmark(bookmark) },
                        )
                        .semantics {
                            contentDescription = "${bookmark.title} (${bookmark.url})"
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        BookmarkFavicon(
                            url = bookmark.url,
                            tintWhenFallback = if (isSelected) colors.primaryAction else colors.textSecondary,
                            modifier = Modifier.size(BOOKMARK_FAVICON_SIZE),
                        )
                    }
                }
            }

            item(key = "add-bookmark-action") {
                Surface(
                    onClick = onAddBookmarkClick,
                    shape = BOOKMARK_TILE_SHAPE,
                    color = colors.surfaceElevated,
                    border = BorderStroke(GrabemSpacing.borderWidth, colors.borderFocus),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .size(BOOKMARK_TILE_SIZE)
                        .semantics { contentDescription = "Add bookmark" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.primaryAction,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                item(key = "manage-bookmarks-action") {
                    Surface(
                        onClick = onManageBookmarksClick,
                        shape = BOOKMARK_TILE_SHAPE,
                        color = colors.surfaceElevated,
                        border = BorderStroke(GrabemSpacing.borderWidth, colors.borderGraphite),
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .size(BOOKMARK_TILE_SIZE)
                            .semantics { contentDescription = "Manage bookmarks" },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmarks,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderGraphite)
    }
}

@Composable
internal fun BookmarkFavicon(
    url: String,
    tintWhenFallback: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cacheVersion by BookmarkFaviconCache.version.collectAsStateWithLifecycle()
    val localFile = remember(url, cacheVersion) {
        BookmarkFaviconCache.cachedIconFile(context, url)
    }
    val remoteUrl = remember(url) {
        BookmarkFaviconCache.buildRemoteFaviconUrl(url)
    }
    var loadFailed by remember(url, localFile, remoteUrl) { mutableStateOf(false) }
    var isLoaded by remember(url, localFile, remoteUrl) { mutableStateOf(false) }
    val modelData: Any? = localFile ?: remoteUrl

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (!isLoaded || loadFailed || modelData == null) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = null,
                tint = tintWhenFallback,
                modifier = Modifier.size(18.dp),
            )
        }
        if (modelData != null && !loadFailed) {
            val host = remember(url) { BookmarkFaviconCache.normalizeHost(url) }
            val request = remember(context, modelData, cacheVersion, localFile != null, host) {
                ImageRequest.Builder(context)
                    .data(modelData)
                    .apply {
                        if (localFile != null) {
                            memoryCacheKey("favicon_${host}_$cacheVersion")
                            diskCachePolicy(CachePolicy.DISABLED)
                        }
                    }
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { isLoaded = true },
                onError = {
                    isLoaded = false
                    loadFailed = true
                },
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
internal fun BookmarkEditorDialog(
    initialBookmark: BrowserBookmark,
    onDismiss: () -> Unit,
    onSave: (title: String, url: String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = GrabemTheme.colors
    var title by remember(initialBookmark) { mutableStateOf(initialBookmark.title) }
    var url by remember(initialBookmark) { mutableStateOf(initialBookmark.url) }
    val isEditingExisting = initialBookmark.id.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = {
            Text(
                text = if (isEditingExisting) "Edit Bookmark" else "Add Bookmark",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Label") },
                    placeholder = { Text("My Website") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primaryAction,
                        unfocusedBorderColor = colors.borderGraphite,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedLabelColor = colors.primaryAction,
                        unfocusedLabelColor = colors.textSecondary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primaryAction,
                        unfocusedBorderColor = colors.borderGraphite,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedLabelColor = colors.primaryAction,
                        unfocusedLabelColor = colors.textSecondary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, url) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAction,
                    contentColor = colors.onPrimaryAction,
                ),
                shape = CircleShape,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isEditingExisting && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = colors.statusError)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        },
    )
}

@Composable
internal fun ManageBookmarksBottomSheetContent(
    bookmarks: List<BrowserBookmark>,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onAddNewClick: () -> Unit,
    onEditBookmark: (BrowserBookmark) -> Unit,
    onDeleteBookmark: (BrowserBookmark) -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Saved Bookmarks",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "${bookmarks.size} custom shortcut(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            OutlinedButton(
                onClick = onAddNewClick,
                border = BorderStroke(1.dp, colors.primaryAction),
                shape = CircleShape,
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("New", color = colors.primaryAction)
            }
        }

        if (bookmarks.isEmpty()) {
            Text(
                text = "No bookmarks saved yet. Tap New or Add Bookmark from any page.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(vertical = GrabemSpacing.md),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
                contentPadding = PaddingValues(bottom = GrabemSpacing.md),
            ) {
                items(bookmarks, key = { it.id }) { item ->
                    GrabEmCard(
                        onClick = { onOpenBookmark(item) },
                        contentPadding = PaddingValues(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(BOOKMARK_TILE_SIZE)
                                    .clip(BOOKMARK_TILE_SHAPE)
                                    .background(colors.surfaceElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                                BookmarkFavicon(
                                    url = item.url,
                                    tintWhenFallback = colors.textSecondary,
                                    modifier = Modifier.size(BOOKMARK_FAVICON_SIZE),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onEditBookmark(item) },
                                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit ${item.title}",
                                    tint = colors.textSecondary,
                                )
                            }
                            IconButton(
                                onClick = { onDeleteBookmark(item) },
                                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${item.title}",
                                    tint = colors.statusError,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrowserTabsBottomSheetContent(
    tabs: List<BrowserTabState>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Browser Tabs (${tabs.size})",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Button(
                onClick = onNewTab,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAction,
                    contentColor = colors.onPrimaryAction,
                ),
                shape = CircleShape,
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New Tab")
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            contentPadding = PaddingValues(bottom = GrabemSpacing.md),
        ) {
            items(tabs, key = { it.id }) { tab ->
                val isSelected = tab.id == activeTabId
                GrabEmCard(
                    onClick = { onSelectTab(tab.id) },
                    borderColor = if (isSelected) colors.primaryAction else colors.borderGraphite,
                    borderWidth = if (isSelected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
                    contentPadding = PaddingValues(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.Public,
                            contentDescription = null,
                            tint = if (isSelected) colors.primaryAction else colors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tab.title.ifBlank { tab.url },
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = tab.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onCloseTab(tab.id) },
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close tab ${tab.title}",
                                tint = colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrowserToolsBottomSheetContent(
    isLoading: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    blockedCount: Long,
    onReloadOrStop: () -> Unit,
    onBookmarkPage: () -> Unit,
    onManageBookmarks: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onOpenShield: () -> Unit,
    onSyncCookies: () -> Unit,
    onOpenExternalBrowser: () -> Unit,
    onClearCache: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
    ) {
        Text(
            text = "Browser Tools",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(2.dp))

        BrowserToolRow(
            icon = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
            title = if (isLoading) "Stop Loading" else "Reload Page",
            subtitle = "Refresh active browser page",
            onClick = onReloadOrStop,
        )
        BrowserToolRow(
            icon = if (isBookmarked) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
            title = if (isBookmarked) "Edit Current Bookmark" else "Bookmark This Page",
            subtitle = "Save or update in your custom bookmark bar",
            onClick = onBookmarkPage,
        )
        BrowserToolRow(
            icon = Icons.Rounded.Bookmarks,
            title = "Manage Bookmarks",
            subtitle = "Add, edit, or remove saved websites",
            onClick = onManageBookmarks,
        )

        Surface(
            onClick = onToggleDesktopMode,
            shape = GrabemShapes.medium,
            color = colors.surfaceElevatedAlt,
            border = BorderStroke(1.dp, colors.borderGraphite),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                    .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DesktopWindows,
                    contentDescription = null,
                    tint = if (isDesktopMode) colors.primaryAction else colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Desktop Site", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                    Text("Request desktop layout User-Agent", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
                Switch(
                    checked = isDesktopMode,
                    onCheckedChange = { onToggleDesktopMode() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onPrimaryAction,
                        checkedTrackColor = colors.primaryAction,
                        uncheckedThumbColor = colors.textSecondary,
                        uncheckedTrackColor = colors.borderGraphite,
                    ),
                )
            }
        }

        BrowserToolRow(
            icon = Icons.Rounded.Shield,
            title = "Browser Shield ($blockedCount blocked)",
            subtitle = "Ad, pop-up & tracker stats and per-site pause",
            onClick = onOpenShield,
        )
        BrowserToolRow(
            icon = Icons.Rounded.Sync,
            title = "Sync Site Cookies",
            subtitle = "Encrypt active session cookies to Cookie Vault",
            onClick = onSyncCookies,
        )
        BrowserToolRow(
            icon = Icons.Rounded.OpenInBrowser,
            title = "Open in System Browser",
            subtitle = "Launch current URL outside Grab'em",
            onClick = onOpenExternalBrowser,
        )
        BrowserToolRow(
            icon = Icons.Rounded.DeleteSweep,
            title = "Clear Browser Cache",
            subtitle = "Purge temporary WebView page assets",
            onClick = onClearCache,
        )
    }
}

@Composable
private fun BrowserToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Surface(
        onClick = onClick,
        shape = GrabemShapes.medium,
        color = colors.surfaceElevatedAlt,
        border = BorderStroke(1.dp, colors.borderGraphite),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primaryAction,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
    }
}
