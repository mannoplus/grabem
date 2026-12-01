package com.grabem.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.grabem.app.player.FloatingVideoWindowOverlay
import com.grabem.app.player.PipPlayerActivity
import com.grabem.app.share.BrowserHandoffContract
import com.grabem.core.data.download.MediaDownloadNotificationHelper
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.player.BrowserHandoffPayload
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.update.ApkUpdateState
import com.grabem.core.domain.update.AppUpdateCheckResult
import com.grabem.core.domain.update.AppUpdateRepository
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.feature.browser.BrowserScreen
import com.grabem.feature.grab.GrabScreen
import com.grabem.feature.queue.QueueScreen
import com.grabem.feature.settings.AppUpdateBottomSheet
import com.grabem.feature.settings.SettingsScreen
import com.grabem.feature.vault.VaultScreen
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object GrabRoute
@Serializable data object BrowserRoute
@Serializable data object QueueRoute
@Serializable data object VaultRoute
@Serializable data object SettingsRoute

private data class TopLevelDestination(
    val route: Any,
    val label: String,
    val icon: ImageVector,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(GrabRoute, "Grab", Icons.Rounded.ArrowDownward),
    TopLevelDestination(BrowserRoute, "Browser", Icons.Rounded.Public),
    TopLevelDestination(QueueRoute, "Queue", Icons.Rounded.Downloading),
    TopLevelDestination(VaultRoute, "Vault", Icons.Rounded.FolderSpecial),
    TopLevelDestination(SettingsRoute, "Settings", Icons.Rounded.Tune),
)

data class MainShellUiState(
    val activeQueueCount: Int = 0,
    val hasExpiredCookie: Boolean = false,
    val pendingBrowserUrl: String? = null,
    val pendingBrowserHandoff: BrowserHandoffPayload? = null,
    val pendingVaultDeepLink: Boolean = false,
    val pendingVaultEntryId: String? = null,
)

@HiltViewModel
class MainShellViewModel @Inject constructor(
    downloadRepository: DownloadRepository,
    cookieVaultRepository: CookieVaultRepository,
) : ViewModel() {

    private val _pendingBrowserUrl = MutableStateFlow<String?>(null)
    private val _pendingBrowserHandoff = MutableStateFlow<BrowserHandoffPayload?>(null)
    private val _pendingVaultDeepLink = MutableStateFlow(false)
    private val _pendingVaultEntryId = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MainShellUiState> = combine(
        downloadRepository.observeBatchesWithItems(),
        cookieVaultRepository.observeSessions(),
        _pendingBrowserUrl,
        _pendingBrowserHandoff,
        combine(_pendingVaultDeepLink, _pendingVaultEntryId) { openVault, entryId -> openVault to entryId },
    ) { batches, sessions, browserUrl, browserHandoff, (openVault, entryId) ->
        val activeCount = batches.sumOf { bwi ->
            bwi.items.count {
                it.status == ItemStatus.QUEUED ||
                    it.status == ItemStatus.PROBING ||
                    it.status == ItemStatus.RESOLVING ||
                    it.status == ItemStatus.DOWNLOADING ||
                    it.status == ItemStatus.MUXING ||
                    it.status == ItemStatus.SAVING
            }
        }
        val expiredCookie = sessions.any { it.cookieStatus == CookieStatus.EXPIRED }
        MainShellUiState(
            activeQueueCount = activeCount,
            hasExpiredCookie = expiredCookie,
            pendingBrowserUrl = browserUrl,
            pendingBrowserHandoff = browserHandoff,
            pendingVaultDeepLink = openVault,
            pendingVaultEntryId = entryId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainShellUiState(),
    )

    fun requestBrowserUrl(url: String) {
        _pendingBrowserUrl.value = url
    }

    fun consumeBrowserUrl() {
        _pendingBrowserUrl.value = null
    }

    fun requestBrowserHandoff(handoff: BrowserHandoffPayload) {
        _pendingBrowserHandoff.value = handoff
    }

    fun consumeBrowserHandoff() {
        _pendingBrowserHandoff.value = null
    }

    fun requestVaultDeepLink(entryId: String? = null) {
        _pendingVaultEntryId.value = entryId?.takeIf { it.isNotBlank() }
        _pendingVaultDeepLink.value = true
    }

    fun consumeVaultDeepLink() {
        _pendingVaultDeepLink.value = false
    }

    fun consumeVaultEntryId() {
        _pendingVaultEntryId.value = null
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val shellViewModel: MainShellViewModel by viewModels()

    @Inject
    lateinit var playerController: GrabPlayerController

    @Inject
    lateinit var appUpdateRepository: AppUpdateRepository

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Foreground downloads work regardless; notification display degrades gracefully if declined */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            GrabemTheme {
                GrabemShell(
                    shellViewModel = shellViewModel,
                    playerController = playerController,
                    appUpdateRepository = appUpdateRepository,
                    onRequestSystemPip = ::launchSystemPip,
                )
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = playerController.uiState.value
        if (state.isVisible && state.isPlaying && !state.isPipActive && state.autoEnterPipEnabled) {
            launchSystemPip()
        }
    }

    private fun launchSystemPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            startActivity(PipPlayerActivity.createIntent(this, enterPipImmediately = true))
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == AppUpdateRepository.ACTION_OPEN_APP_UPDATE) {
            val autoDownload = intent.getBooleanExtra(AppUpdateRepository.EXTRA_AUTO_START_DOWNLOAD, false)
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
                val res = appUpdateRepository.checkForUpdate(force = true)
                if (autoDownload && res is AppUpdateCheckResult.UpdateAvailable) {
                    appUpdateRepository.downloadAndVerify(res.release).onSuccess { apkPath ->
                        if (appUpdateRepository.canRequestPackageInstalls()) {
                            appUpdateRepository.launchApkInstall(apkPath)
                        }
                    }
                }
            }
            return
        }
        if (intent.action == MediaDownloadNotificationHelper.ACTION_OPEN_VAULT_ITEM) {
            val entryId = intent.getStringExtra(MediaDownloadNotificationHelper.EXTRA_VAULT_ENTRY_ID)
            shellViewModel.requestVaultDeepLink(entryId)
            return
        }
        val handoff = BrowserHandoffContract.parseHandoff(intent)
        if (handoff != null) {
            shellViewModel.requestBrowserHandoff(handoff)
            return
        }
        val browserUrl = intent.getStringExtra(ShareReceiverActivity.EXTRA_OPEN_BROWSER_URL)
        if (!browserUrl.isNullOrBlank()) {
            shellViewModel.requestBrowserUrl(browserUrl)
        } else if (intent.getBooleanExtra(ShareReceiverActivity.EXTRA_OPEN_VAULT, false)) {
            shellViewModel.requestVaultDeepLink()
        }
    }
}

@Composable
private fun GrabemShell(
    shellViewModel: MainShellViewModel,
    playerController: GrabPlayerController,
    appUpdateRepository: AppUpdateRepository,
    onRequestSystemPip: () -> Unit,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val shellState by shellViewModel.uiState.collectAsStateWithLifecycle()
    val appUpdateState by appUpdateRepository.state.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    fun navigateToTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(shellState.pendingBrowserUrl, shellState.pendingBrowserHandoff) {
        if (!shellState.pendingBrowserUrl.isNullOrBlank() || shellState.pendingBrowserHandoff != null) {
            navigateToTopLevel(BrowserRoute)
        }
    }

    LaunchedEffect(shellState.pendingVaultDeepLink) {
        if (shellState.pendingVaultDeepLink) {
            shellViewModel.consumeVaultDeepLink()
            navigateToTopLevel(VaultRoute)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.bgCanvas,
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 1.dp, color = colors.borderGraphite)
                NavigationBar(
                    containerColor = colors.surfaceElevated,
                    tonalElevation = 0.dp,
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    topLevelDestinations.forEach { destination ->
                        val selected = currentDestination
                            ?.hierarchy
                            ?.any { it.hasRoute(destination.route::class) } == true
                        val motionDuration = if (LocalReducedMotion.current) 0 else 200
                        val iconColor by animateColorAsState(
                            targetValue = if (selected) colors.primaryAction else colors.inactiveSecondary,
                            animationSpec = tween(motionDuration),
                            label = "NavIconColor",
                        )
                        val labelColor by animateColorAsState(
                            targetValue = if (selected) colors.primaryAction else colors.inactiveSecondary,
                            animationSpec = tween(motionDuration),
                            label = "NavLabelColor",
                        )
                        val indicatorColor by animateColorAsState(
                            targetValue = if (selected) {
                                colors.primaryAction.copy(alpha = 0.16f)
                            } else {
                                colors.bgCanvas.copy(alpha = 0f)
                            },
                            animationSpec = tween(motionDuration),
                            label = "NavIndicatorColor",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.1f else 1f,
                            animationSpec = tween(motionDuration),
                            label = "NavIconScale",
                        )
                        val indicatorWidth by animateDpAsState(
                            targetValue = if (selected) 18.dp else 0.dp,
                            animationSpec = tween(motionDuration),
                            label = "NavIndicatorWidth",
                        )

                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTopLevel(destination.route) },
                            icon = {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    BadgedBox(
                                        badge = {
                                            when {
                                                destination.route == QueueRoute && shellState.activeQueueCount > 0 -> {
                                                    Badge(
                                                        containerColor = colors.primaryAction,
                                                        contentColor = colors.onPrimaryAction,
                                                    ) {
                                                        Text("${shellState.activeQueueCount}")
                                                    }
                                                }
                                                destination.route == SettingsRoute && shellState.hasExpiredCookie -> {
                                                    Badge(containerColor = colors.statusError)
                                                }
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = destination.icon,
                                            contentDescription = destination.label,
                                            modifier = Modifier.scale(iconScale),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(indicatorWidth)
                                            .height(2.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(colors.primaryAction),
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = destination.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = labelColor,
                                    maxLines = 1,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = iconColor,
                                selectedTextColor = labelColor,
                                indicatorColor = indicatorColor,
                                unselectedIconColor = iconColor,
                                unselectedTextColor = labelColor,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = GrabRoute,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(innerPadding),
        ) {
            composable<GrabRoute> {
                GrabScreen(
                    onOpenSettings = { navigateToTopLevel(SettingsRoute) },
                    onOpenQueue = { navigateToTopLevel(QueueRoute) },
                    onOpenBrowserUrl = { url ->
                        shellViewModel.requestBrowserUrl(url)
                        navigateToTopLevel(BrowserRoute)
                    },
                )
            }
            composable<BrowserRoute> {
                BrowserScreen(
                    initialUrl = shellState.pendingBrowserUrl,
                    onInitialUrlConsumed = shellViewModel::consumeBrowserUrl,
                    pendingHandoff = shellState.pendingBrowserHandoff,
                    onHandoffConsumed = shellViewModel::consumeBrowserHandoff,
                    onEnqueuedToQueue = { navigateToTopLevel(QueueRoute) },
                    onOpenSettings = { navigateToTopLevel(SettingsRoute) },
                )
            }
            composable<QueueRoute> {
                QueueScreen(
                    onGoToGrab = { navigateToTopLevel(GrabRoute) },
                    onOpenVault = { navigateToTopLevel(VaultRoute) },
                )
            }
            composable<VaultRoute> {
                VaultScreen(
                    pendingEntryId = shellState.pendingVaultEntryId,
                    onPendingEntryConsumed = shellViewModel::consumeVaultEntryId,
                    onGoToGrab = { navigateToTopLevel(GrabRoute) },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    onOpenBrowserLogin = { loginUrl ->
                        shellViewModel.requestBrowserUrl(loginUrl)
                        navigateToTopLevel(BrowserRoute)
                    },
                )
            }
        }
        }

        FloatingVideoWindowOverlay(
            controller = playerController,
            onRequestSystemPip = onRequestSystemPip,
            onOpenVault = { navigateToTopLevel(VaultRoute) },
        )

        AppUpdateBottomSheet(
            currentVersionName = BuildConfig.VERSION_NAME,
            updateState = appUpdateState,
            canRequestPackageInstalls = appUpdateRepository::canRequestPackageInstalls,
            onOpenUnknownSourcesSettings = appUpdateRepository::openUnknownSourcesSettings,
            onDownloadAndInstall = { release ->
                coroutineScope.launch {
                    appUpdateRepository.downloadAndVerify(release).onSuccess { apkPath ->
                        if (appUpdateRepository.canRequestPackageInstalls()) {
                            appUpdateRepository.launchApkInstall(apkPath)
                        }
                    }
                }
            },
            onLaunchInstall = { apkPath -> appUpdateRepository.launchApkInstall(apkPath) },
            onDismiss = appUpdateRepository::dismissUpdateSheet,
        )
    }
}
