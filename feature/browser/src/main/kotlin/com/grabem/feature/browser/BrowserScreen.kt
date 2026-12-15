package com.grabem.feature.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.grabem.core.designsystem.component.CardMoreButton
import com.grabem.core.designsystem.component.CardMoreButtonStyle
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.GrabResolutionBottomSheet
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.theme.GrabemElevation
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.SniffedMedia
import com.grabem.core.domain.player.BrowserHandoffPayload
import com.grabem.feature.browser.adblock.AdBlockEngine
import com.grabem.feature.browser.adblock.AdBlockShieldBottomSheetContent
import com.grabem.feature.browser.adblock.PopUpGuard
import com.grabem.feature.browser.adblock.PopUpGuardDecision
import com.grabem.feature.browser.sniffer.SnifferWebViewClient
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DESKTOP_CHROME_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

@Composable
fun BrowserScreen(
    modifier: Modifier = Modifier,
    initialUrl: String? = null,
    onInitialUrlConsumed: () -> Unit = {},
    pendingHandoff: BrowserHandoffPayload? = null,
    onHandoffConsumed: () -> Unit = {},
    onEnqueuedToQueue: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    GrabBrowserScreen(
        modifier = modifier,
        initialUrl = initialUrl,
        onInitialUrlConsumed = onInitialUrlConsumed,
        pendingHandoff = pendingHandoff,
        onHandoffConsumed = onHandoffConsumed,
        onEnqueuedToQueue = onEnqueuedToQueue,
        onOpenSettings = onOpenSettings,
        viewModel = viewModel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GrabBrowserScreen(
    modifier: Modifier = Modifier,
    initialUrl: String? = null,
    onInitialUrlConsumed: () -> Unit = {},
    pendingHandoff: BrowserHandoffPayload? = null,
    onHandoffConsumed: () -> Unit = {},
    onEnqueuedToQueue: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var defaultMobileUserAgent by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            viewModel.navigateTo(initialUrl)
            onInitialUrlConsumed()
        }
    }

    LaunchedEffect(pendingHandoff?.nonce) {
        val handoff = pendingHandoff ?: return@LaunchedEffect
        viewModel.handleBrowserHandoff(handoff)
        onHandoffConsumed()
    }

    BackHandler(enabled = uiState.canGoBack && webViewRef?.canGoBack() == true) {
        webViewRef?.goBack()
    }

    LaunchedEffect(uiState.navigationNonce) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (wv.url != uiState.activeUrl) {
            wv.loadUrl(uiState.activeUrl)
        }
    }

    LaunchedEffect(uiState.isDesktopMode) {
        val wv = webViewRef ?: return@LaunchedEffect
        val baseUa = defaultMobileUserAgent ?: wv.settings.userAgentString
        if (defaultMobileUserAgent == null) {
            defaultMobileUserAgent = baseUa
        }
        val targetUa = if (uiState.isDesktopMode) DESKTOP_CHROME_USER_AGENT else baseUa
        if (wv.settings.userAgentString != targetUa) {
            wv.settings.userAgentString = targetUa
            wv.settings.useWideViewPort = true
            wv.reload()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                webChromeClient = null
                destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        BrowserTopChrome(
            addressInput = uiState.addressInput,
            isLoading = uiState.isLoading,
            loadProgress = loadProgress,
            isAuthenticated = uiState.isCurrentPlatformAuthenticated,
            tabCount = uiState.tabs.size,
            blockedCount = uiState.sessionStats.total,
            isShieldActive = uiState.adBlockEnabled && !uiState.isCurrentDomainPaused,
            isShieldPaused = uiState.isCurrentDomainPaused,
            isToolsSheetOpen = uiState.showToolsSheet,
            onAddressChange = viewModel::onAddressInputChange,
            onSubmitUrl = {
                focusManager.clearFocus()
                viewModel.navigateTo(uiState.addressInput)
            },
            onShieldClick = { viewModel.setShowShieldSheet(true) },
            onTabsClick = { viewModel.setShowTabsSheet(true) },
            onToolsClick = { viewModel.setShowToolsSheet(true) },
        )

        BrowserBookmarkBar(
            bookmarks = uiState.bookmarks,
            activeUrl = uiState.activeUrl,
            onOpenBookmark = { bookmark ->
                focusManager.clearFocus()
                viewModel.navigateTo(bookmark.url)
            },
            onEditBookmark = viewModel::openEditBookmarkDialog,
            onAddBookmarkClick = viewModel::openAddBookmarkDialog,
            onManageBookmarksClick = { viewModel.setShowManageBookmarksSheet(true) },
        )

        AnimatedVisibility(visible = uiState.fallbackBannerReason != null) {
            uiState.fallbackBannerReason?.let { reason ->
                BrowserFallbackBanner(
                    reason = reason,
                    onDismiss = viewModel::dismissFallbackBanner,
                )
            }
        }

        AnimatedVisibility(visible = uiState.dockedPayload != null) {
            uiState.dockedPayload?.let { payload ->
                BrowserDockedMediaStage(
                    payload = payload,
                    activeSlideIndex = uiState.dockedSlideIndex,
                    downloadState = uiState.dockedDownloadState,
                    playerController = viewModel.playerController,
                    onSelectSlide = viewModel::selectDockedSlide,
                    onGrabAll = viewModel::grabDockedPayload,
                    onClose = viewModel::closeDockedMediaStage,
                )
            }
        }

        AnimatedVisibility(visible = uiState.statusBanner != null) {
            uiState.statusBanner?.let { banner ->
                BrowserStatusBanner(
                    message = banner,
                    onDismiss = viewModel::dismissStatusBanner,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(colors.bgCanvas),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(android.graphics.Color.parseColor("#050505"))
                        defaultMobileUserAgent = settings.userAgentString
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            allowFileAccess = false
                            allowContentAccess = false
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(true)
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        val targetWebView = this
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(targetWebView, true)
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress.coerceIn(0, 100)
                            }

                            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                                BookmarkFaviconCache.saveBitmapAsync(
                                    context = ctx,
                                    url = view?.url,
                                    bitmap = icon,
                                )
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?,
                            ): Boolean {
                                val hitUrl = view?.hitTestResult?.extra
                                val pageHost = runCatching {
                                    AdBlockEngine.normalizeHost(URI(view?.url.orEmpty()).host.orEmpty())
                                }.getOrDefault("")
                                val decision = PopUpGuard.evaluateCreateWindow(
                                    targetUrl = hitUrl,
                                    pageHost = pageHost,
                                    isUserGesture = isUserGesture,
                                    popupBlockerEnabled = viewModel.popupBlockerEnabledSnapshot,
                                    isPageWhitelisted = viewModel.adBlockRepository.isDomainWhitelistedSync(pageHost),
                                    isPopupDomainCheck = { host -> viewModel.adBlockEngine.isPopupDomain(host) },
                                )
                                return when (decision) {
                                    is PopUpGuardDecision.Block -> {
                                        viewModel.onRequestBlocked(AdBlockCategory.POPUP)
                                        viewModel.onPopUpBlocked(decision.reason, decision.targetUrl)
                                        false
                                    }
                                    PopUpGuardDecision.Allow -> {
                                        if (!hitUrl.isNullOrBlank() &&
                                            (hitUrl.startsWith("http://") || hitUrl.startsWith("https://"))
                                        ) {
                                            view?.loadUrl(hitUrl)
                                        }
                                        false
                                    }
                                }
                            }
                        }
                        webViewClient = SnifferWebViewClient(
                            sniffer = viewModel.sniffer,
                            adBlockEngine = viewModel.adBlockEngine,
                            isAdBlockEnabled = { viewModel.adBlockEnabledSnapshot },
                            isPopupBlockerEnabled = { viewModel.popupBlockerEnabledSnapshot },
                            isCosmeticFilterEnabled = { viewModel.cosmeticFilterEnabledSnapshot },
                            isDomainWhitelisted = { host -> viewModel.adBlockRepository.isDomainWhitelistedSync(host) },
                            onBlockedRequest = viewModel::onRequestBlocked,
                            onPopUpBlocked = viewModel::onPopUpBlocked,
                            onPageStartedCallback = viewModel::onPageStarted,
                            onPageFinishedCallback = viewModel::onPageFinished,
                        )
                        loadUrl(uiState.activeUrl)
                        webViewRef = this
                    }
                },
            )

            // Subtle non-intrusive dark snackbar when a pop-up or hijack redirect is blocked
            androidx.compose.animation.AnimatedVisibility(
                visible = uiState.blockedPopUpPrompt != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = GrabemSpacing.md, end = GrabemSpacing.md, bottom = GrabemSpacing.lg),
            ) {
                uiState.blockedPopUpPrompt?.let { prompt ->
                    Surface(
                        shape = GrabemShapes.medium,
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.statusWarning),
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.statusWarning,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Pop-up blocked",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                            )
                            if (!prompt.targetUrl.isNullOrBlank() &&
                                (prompt.targetUrl.startsWith("http://") || prompt.targetUrl.startsWith("https://"))
                            ) {
                                Text(
                                    text = "Allow once",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.highlightAmber,
                                    modifier = Modifier
                                        .clickable(onClick = viewModel::allowBlockedPopUpOnce)
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                            IconButton(
                                onClick = viewModel::dismissBlockedPopUpPrompt,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss pop-up notice",
                                    tint = colors.textTertiary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            val detectedCount = uiState.sniffedMedia.size
            val reducedMotion = LocalReducedMotion.current
            var isDetectedMediaExpanded by remember { mutableStateOf(false) }

            LaunchedEffect(uiState.showDetectedMediaSheet) {
                if (uiState.showDetectedMediaSheet && uiState.sniffedMedia.isNotEmpty()) {
                    viewModel.selectAllSniffedMedia()
                }
            }

            LaunchedEffect(detectedCount, uiState.activeTabId) {
                if (detectedCount > 0) {
                    isDetectedMediaExpanded = true
                    delay(2_000L)
                    isDetectedMediaExpanded = false
                } else {
                    isDetectedMediaExpanded = false
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = detectedCount > 0,
                enter = fadeIn(tween(if (reducedMotion) 0 else 180)) +
                    scaleIn(initialScale = 0.9f, animationSpec = tween(if (reducedMotion) 0 else 180)),
                exit = fadeOut(tween(if (reducedMotion) 0 else 150)) +
                    scaleOut(targetScale = 0.9f, animationSpec = tween(if (reducedMotion) 0 else 150)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(GrabemSpacing.md),
            ) {
                DetectedMediaActionPill(
                    count = detectedCount,
                    expanded = isDetectedMediaExpanded,
                    reducedMotion = reducedMotion,
                    onClick = { viewModel.setShowDetectedMediaSheet(true) },
                )
            }
        }

        // Standard Browser Navigation & Utility Strip (Back, Forward, Reload/Stop, Bookmark, New Tab)
        BrowserBottomUtilityBar(
            canGoBack = uiState.canGoBack,
            canGoForward = uiState.canGoForward,
            isLoading = uiState.isLoading,
            isBookmarked = uiState.isCurrentUrlBookmarked,
            onBackClick = { webViewRef?.goBack() },
            onForwardClick = { webViewRef?.goForward() },
            onReloadOrStopClick = {
                val wv = webViewRef ?: return@BrowserBottomUtilityBar
                if (uiState.isLoading) wv.stopLoading() else wv.reload()
            },
            onBookmarkClick = viewModel::openAddBookmarkDialog,
            onNewTabClick = { viewModel.openNewTab() },
        )
    }

    if (uiState.showDetectedMediaSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowDetectedMediaSheet(false) },
            sheetState = sheetState,
            containerColor = colors.surfaceElevated,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            tonalElevation = 0.dp,
        ) {
            DetectedMediaBottomSheetContent(
                items = uiState.sniffedMedia,
                selectedIds = uiState.selectedSniffedMediaIds,
                onToggleSelect = viewModel::toggleSniffedMediaSelection,
                onSelectAll = viewModel::selectAllSniffedMedia,
                onClearSelection = viewModel::clearSniffedMediaSelection,
                onGrabItem = { item ->
                    viewModel.setShowDetectedMediaSheet(false)
                    viewModel.requestGrabSniffedMedia(item, onEnqueued = onEnqueuedToQueue)
                },
                onGrabSelected = {
                    viewModel.setShowDetectedMediaSheet(false)
                    viewModel.requestGrabSelectedSniffedMedia(onEnqueued = onEnqueuedToQueue)
                },
                onGrabAll = {
                    viewModel.setShowDetectedMediaSheet(false)
                    viewModel.requestGrabAllSniffedMedia(onEnqueued = onEnqueuedToQueue)
                },
                onClearAll = {
                    viewModel.clearSniffedMedia()
                    viewModel.clearSniffedMediaSelection()
                    viewModel.setShowDetectedMediaSheet(false)
                },
            )
        }
    }

    uiState.resolutionPrompt?.let { prompt ->
        GrabResolutionBottomSheet(
            model = prompt.model,
            onSelect = viewModel::selectResolutionOption,
            onConfirm = { viewModel.confirmResolutionGrab(onEnqueued = onEnqueuedToQueue) },
            onDismiss = viewModel::dismissResolutionPrompt,
        )
    }

    if (uiState.showShieldSheet) {
        val shieldSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowShieldSheet(false) },
            sheetState = shieldSheetState,
            containerColor = colors.surfaceElevated,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 0.dp,
        ) {
            AdBlockShieldBottomSheetContent(
                currentDomain = uiState.currentHost,
                isMasterEnabled = uiState.adBlockEnabled,
                isCurrentDomainPaused = uiState.isCurrentDomainPaused,
                sessionStats = uiState.sessionStats,
                todayStats = uiState.todayStats,
                loadedRuleCount = viewModel.adBlockEngine.loadedRuleCount,
                onTogglePauseForDomain = viewModel::toggleCurrentDomainPaused,
                onReloadPage = { webViewRef?.reload() },
                onOpenSettings = {
                    viewModel.setShowShieldSheet(false)
                    onOpenSettings()
                },
            )
        }
    }

    if (uiState.showTabsSheet) {
        val tabsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowTabsSheet(false) },
            sheetState = tabsSheetState,
            containerColor = colors.surfaceElevated,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 0.dp,
        ) {
            BrowserTabsBottomSheetContent(
                tabs = uiState.tabs,
                activeTabId = uiState.activeTabId,
                onSelectTab = viewModel::switchToTab,
                onCloseTab = viewModel::closeTab,
                onNewTab = { viewModel.openNewTab() },
            )
        }
    }

    if (uiState.showToolsSheet) {
        val toolsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowToolsSheet(false) },
            sheetState = toolsSheetState,
            containerColor = colors.surfaceElevated,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 0.dp,
        ) {
            BrowserToolsBottomSheetContent(
                isLoading = uiState.isLoading,
                isBookmarked = uiState.isCurrentUrlBookmarked,
                isDesktopMode = uiState.isDesktopMode,
                blockedCount = uiState.sessionStats.total,
                onReloadOrStop = {
                    viewModel.setShowToolsSheet(false)
                    val wv = webViewRef ?: return@BrowserToolsBottomSheetContent
                    if (uiState.isLoading) wv.stopLoading() else wv.reload()
                },
                onBookmarkPage = viewModel::openAddBookmarkDialog,
                onManageBookmarks = { viewModel.setShowManageBookmarksSheet(true) },
                onToggleDesktopMode = { viewModel.toggleDesktopMode() },
                onOpenShield = { viewModel.setShowShieldSheet(true) },
                onSyncCookies = viewModel::syncCurrentPlatformCookies,
                onOpenExternalBrowser = {
                    viewModel.setShowToolsSheet(false)
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uiState.activeUrl)))
                    }
                },
                onClearCache = {
                    webViewRef?.clearCache(true)
                    viewModel.notifyStatus("Cleared browser cache")
                },
            )
        }
    }

    if (uiState.showManageBookmarksSheet) {
        val bookmarksSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowManageBookmarksSheet(false) },
            sheetState = bookmarksSheetState,
            containerColor = colors.surfaceElevated,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            tonalElevation = 0.dp,
        ) {
            ManageBookmarksBottomSheetContent(
                bookmarks = uiState.bookmarks,
                onOpenBookmark = { item ->
                    viewModel.setShowManageBookmarksSheet(false)
                    viewModel.navigateTo(item.url)
                },
                onAddNewClick = viewModel::openBlankBookmarkDialog,
                onEditBookmark = viewModel::openEditBookmarkDialog,
                onDeleteBookmark = { item -> viewModel.deleteBookmark(item.id) },
            )
        }
    }

    if (uiState.showBookmarkDialog && uiState.editingBookmark != null) {
        val target = uiState.editingBookmark!!
        BookmarkEditorDialog(
            initialBookmark = target,
            onDismiss = viewModel::dismissBookmarkDialog,
            onSave = viewModel::saveBookmark,
            onDelete = if (target.id.isNotBlank()) {
                {
                    viewModel.deleteBookmark(target.id)
                    viewModel.dismissBookmarkDialog()
                }
            } else {
                null
            },
        )
    }
}

@Composable
private fun BrowserTopChrome(
    addressInput: String,
    isLoading: Boolean,
    loadProgress: Int,
    isAuthenticated: Boolean,
    tabCount: Int,
    blockedCount: Long,
    isShieldActive: Boolean,
    isShieldPaused: Boolean,
    isToolsSheetOpen: Boolean,
    onAddressChange: (String) -> Unit,
    onSubmitUrl: () -> Unit,
    onShieldClick: () -> Unit,
    onTabsClick: () -> Unit,
    onToolsClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .padding(horizontal = GrabemSpacing.sm, vertical = GrabemSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.xs),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                    .clip(GrabemShapes.small)
                    .background(colors.surfaceElevated)
                    .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small)
                    .padding(horizontal = GrabemSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (addressInput.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Public,
                    contentDescription = null,
                    tint = if (isAuthenticated) colors.statusSuccess else colors.textTertiary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(GrabemSpacing.sm))
                BasicTextField(
                    value = addressInput,
                    onValueChange = onAddressChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.primaryAction),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { onSubmitUrl() }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { innerTextField ->
                        if (addressInput.isEmpty()) {
                            Text(
                                text = "Search or enter URL...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textTertiary,
                                maxLines = 1,
                            )
                        }
                        innerTextField()
                    },
                )
                if (addressInput.isNotEmpty()) {
                    IconButton(
                        onClick = { onAddressChange("") },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear URL",
                            tint = colors.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Grab'em Shield Pill
            val shieldTint = when {
                isShieldPaused -> colors.statusWarning
                isShieldActive && blockedCount > 0L -> colors.primaryAction
                else -> colors.inactiveSecondary
            }
            val shieldBorder = when {
                isShieldPaused -> colors.statusWarning.copy(alpha = 0.65f)
                isShieldActive && blockedCount > 0L -> colors.primaryAction.copy(alpha = 0.7f)
                else -> colors.borderGraphite
            }
            Surface(
                onClick = onShieldClick,
                shape = CircleShape,
                color = if (isShieldActive && blockedCount > 0L) {
                    colors.primaryAction.copy(alpha = 0.14f)
                } else {
                    colors.surfaceElevated
                },
                border = BorderStroke(GrabemSpacing.borderWidth, shieldBorder),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .defaultMinSize(minWidth = GrabemSpacing.touchTargetMin, minHeight = GrabemSpacing.touchTargetMin)
                    .semantics {
                        contentDescription = "Grab'em Shield: $blockedCount items blocked. Tap for shield controls."
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = shieldTint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "$blockedCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (blockedCount > 0L) colors.textPrimary else colors.inactiveSecondary,
                    )
                }
            }

            // Browser Tabs Button ([N])
            Surface(
                onClick = onTabsClick,
                shape = GrabemShapes.extraSmall,
                color = colors.surfaceElevated,
                border = BorderStroke(GrabemSpacing.borderWidth, colors.borderGraphite),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .size(GrabemSpacing.touchTargetMin)
                    .semantics { contentDescription = "Open tabs ($tabCount)" },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .border(1.5.dp, colors.textPrimary, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (tabCount > 9) "9+" else "$tabCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textPrimary,
                        )
                    }
                }
            }

            CardMoreButton(
                expanded = isToolsSheetOpen,
                onClick = onToolsClick,
                style = CardMoreButtonStyle.Standard,
                contentDescription = "Browser tools",
                highContrast = true,
            )
        }

        if (isLoading) {
            Spacer(modifier = Modifier.height(2.dp))
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.primaryAction,
                trackColor = colors.surfaceElevated,
            )
        }
    }
}

@Composable
private fun BrowserBottomUtilityBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    isLoading: Boolean,
    isBookmarked: Boolean,
    onBackClick: () -> Unit,
    onForwardClick: () -> Unit,
    onReloadOrStopClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    onNewTabClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = colors.borderGraphite)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceElevated)
                .padding(horizontal = GrabemSpacing.sm),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBackClick,
                enabled = canGoBack,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = if (canGoBack) colors.textPrimary else colors.inactiveSecondary,
                )
            }

            IconButton(
                onClick = onForwardClick,
                enabled = canGoForward,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    tint = if (canGoForward) colors.textPrimary else colors.inactiveSecondary,
                )
            }

            IconButton(
                onClick = onReloadOrStopClick,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (isLoading) "Stop loading" else "Reload page",
                    tint = colors.textPrimary,
                )
            }

            IconButton(
                onClick = onBookmarkClick,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    contentDescription = if (isBookmarked) "Edit bookmark" else "Bookmark page",
                    tint = if (isBookmarked) colors.primaryAction else colors.textPrimary,
                )
            }

            IconButton(
                onClick = onNewTabClick,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Open new tab",
                    tint = colors.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun BrowserStatusBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceElevated)
            .border(GrabemSpacing.borderWidth, colors.borderGraphite)
            .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss",
                tint = colors.textSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun DetectedMediaBottomSheetContent(
    items: List<SniffedMedia>,
    selectedIds: Set<String>,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onGrabItem: (SniffedMedia) -> Unit,
    onGrabSelected: () -> Unit,
    onGrabAll: () -> Unit,
    onClearAll: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val selectedCount = items.count { it.id in selectedIds && !it.isDrmProtected }
    val grabbableCount = items.count { !it.isDrmProtected }
    val allSelected = grabbableCount > 0 && selectedCount == grabbableCount

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 640.dp)
            .padding(horizontal = GrabemSpacing.lg)
            .padding(bottom = GrabemSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Detected Media Streams",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "${items.size} capture candidate(s) · previews use your browser session",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelLarge,
                color = colors.primaryAction,
                modifier = Modifier
                    .clickable(onClick = onClearAll)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                    .padding(horizontal = GrabemSpacing.sm, vertical = GrabemSpacing.md),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "$selectedCount of $grabbableCount grabbable selected",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
            )
            Text(
                text = if (allSelected) "Clear selection" else "Select all",
                style = MaterialTheme.typography.labelLarge,
                color = colors.primaryAction,
                modifier = Modifier
                    .clickable {
                        if (allSelected) onClearSelection() else onSelectAll()
                    }
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
                    .padding(horizontal = GrabemSpacing.sm, vertical = GrabemSpacing.sm),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            contentPadding = PaddingValues(vertical = GrabemSpacing.sm),
        ) {
            items(items, key = { it.id }) { item ->
                DetectedMediaRow(
                    item = item,
                    selected = !item.isDrmProtected && item.id in selectedIds,
                    onToggleSelect = { onToggleSelect(item.id) },
                    onGrabClick = { onGrabItem(item) },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = GrabemSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            OutlinedButton(
                onClick = onGrabAll,
                enabled = grabbableCount > 0,
                shape = GrabemShapes.small,
                border = BorderStroke(GrabemSpacing.borderWidth, colors.borderGraphite),
                contentPadding = PaddingValues(horizontal = GrabemSpacing.md),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Text(
                    text = "Grab All",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
            Button(
                onClick = onGrabSelected,
                enabled = selectedCount > 0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAction,
                    contentColor = colors.onPrimaryAction,
                    disabledContainerColor = colors.surfaceElevatedAlt,
                    disabledContentColor = colors.inactiveSecondary,
                ),
                shape = GrabemShapes.small,
                contentPadding = PaddingValues(horizontal = GrabemSpacing.md),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Grab Selected ($selectedCount)",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DetectedMediaRow(
    item: SniffedMedia,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onGrabClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val host = remember(item.url) {
        runCatching { URI(item.url).host }.getOrNull().orEmpty()
    }

    GrabEmCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (item.isDrmProtected) null else onToggleSelect,
        containerColor = if (selected) colors.primaryAction.copy(alpha = 0.10f) else colors.surfaceElevated,
        borderColor = if (selected) colors.primaryAction else colors.borderGraphite,
        borderWidth = if (selected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
        contentPadding = PaddingValues(GrabemSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            SelectionCheckbox(
                checked = selected,
                enabled = !item.isDrmProtected,
                onToggle = onToggleSelect,
            )

            DetectedMediaThumbnail(item = item)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = item.filenameHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ImpactStatusPill(
                        label = if (item.isHlsManifest) "HLS .M3U8" else item.mimeType,
                        tone = if (item.isDrmProtected) StatusTone.WARNING else StatusTone.INFO,
                        iconOverride = if (item.isDrmProtected) Icons.Rounded.WarningAmber else null,
                    )
                    if (item.isDrmProtected) {
                        ImpactStatusPill(label = "DRM", tone = StatusTone.ERROR)
                    }
                }
                if (host.isNotBlank()) {
                    Text(
                        text = host,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Button(
                onClick = onGrabClick,
                enabled = !item.isDrmProtected,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAction,
                    contentColor = colors.onPrimaryAction,
                    disabledContainerColor = colors.surfaceElevatedAlt,
                    disabledContentColor = colors.inactiveSecondary,
                ),
                shape = GrabemShapes.small,
                contentPadding = PaddingValues(horizontal = GrabemSpacing.sm),
                modifier = Modifier.defaultMinSize(
                    minWidth = GrabemSpacing.touchTargetMin,
                    minHeight = GrabemSpacing.touchTargetMin,
                ),
            ) {
                Text(
                    text = if (item.isDrmProtected) "Locked" else "Grab",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SelectionCheckbox(
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Box(
        modifier = Modifier
            .size(GrabemSpacing.touchTargetMin)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onToggle)
            .semantics {
                contentDescription = when {
                    !enabled -> "Item cannot be selected"
                    checked -> "Deselect item"
                    else -> "Select item"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) colors.primaryAction else colors.surfaceElevatedAlt)
                .border(
                    width = GrabemSpacing.borderWidth,
                    color = when {
                        !enabled -> colors.borderGraphite.copy(alpha = 0.5f)
                        checked -> colors.primaryAction
                        else -> colors.borderFocus
                    },
                    shape = RoundedCornerShape(6.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.onPrimaryAction,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun DetectedMediaThumbnail(item: SniffedMedia) {
    val colors = GrabemTheme.colors
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(GrabemShapes.small)
            .background(colors.surfaceElevatedAlt)
            .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small),
        contentAlignment = Alignment.Center,
    ) {
        when (item.mediaType) {
            MediaType.IMAGE -> AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.url)
                    .crossfade(true)
                    .apply {
                        if (item.headers.isNotEmpty()) {
                            httpHeaders(
                                NetworkHeaders.Builder().apply {
                                    item.headers.forEach { (name, value) -> set(name, value) }
                                }.build(),
                            )
                        }
                    }
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            MediaType.VIDEO -> VideoFrameThumbnail(item = item)
            MediaType.AUDIO -> Icon(
                imageVector = Icons.Rounded.AudioFile,
                contentDescription = null,
                tint = colors.primaryAction,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun VideoFrameThumbnail(item: SniffedMedia) {
    val colors = GrabemTheme.colors
    val frame by produceState<Bitmap?>(initialValue = null, item.url, item.headers) {
        value = withContext(Dispatchers.IO) { extractVideoFrame(item.url, item.headers) }
    }
    val bitmap = frame
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Icon(
            imageVector = Icons.Rounded.VideoFile,
            contentDescription = null,
            tint = colors.primaryAction,
            modifier = Modifier.size(22.dp),
        )
    }
}

/**
 * Video previews need the same replay headers as downloads, otherwise authenticated CDNs answer
 * 401 and the row would fall back to a generic icon.
 */
private fun extractVideoFrame(url: String, headers: Map<String, String>): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(url, headers)
        retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}


@Composable
private fun DetectedMediaActionPill(
    count: Int,
    expanded: Boolean,
    reducedMotion: Boolean,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val motionMs = if (reducedMotion) 0 else 220

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = GrabemSpacing.touchTargetMin, minHeight = GrabemSpacing.touchTargetMin)
            .semantics { contentDescription = "Grab Detected Media ($count)" },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = colors.primaryAction,
            contentColor = colors.onPrimaryAction,
            tonalElevation = 0.dp,
            shadowElevation = GrabemElevation.card,
            border = BorderStroke(GrabemSpacing.borderWidth, colors.bgCanvas.copy(alpha = 0.25f)),
            modifier = Modifier
                .defaultMinSize(minWidth = GrabemSpacing.touchTargetMin, minHeight = GrabemSpacing.touchTargetMin)
                .animateContentSize(animationSpec = tween(durationMillis = motionMs)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (expanded) 14.dp else 13.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = colors.onPrimaryAction,
                    modifier = Modifier.size(if (expanded) 18.dp else 20.dp),
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(motionMs)) + expandHorizontally(tween(motionMs)),
                    exit = fadeOut(tween(if (reducedMotion) 0 else 140)) + shrinkHorizontally(tween(motionMs)),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Grab Detected Media ($count)",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                            color = colors.onPrimaryAction,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !expanded,
            enter = fadeIn(tween(motionMs)) + scaleIn(initialScale = 0.7f, animationSpec = tween(motionMs)),
            exit = fadeOut(tween(if (reducedMotion) 0 else 120)) + scaleOut(targetScale = 0.7f, animationSpec = tween(motionMs)),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(colors.bgCanvas)
                    .border(GrabemSpacing.borderWidth, colors.primaryAction, CircleShape)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (count > 99) "99+" else "$count",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.highlightAmber,
                    maxLines = 1,
                )
            }
        }
    }
}
