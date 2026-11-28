package com.grabem.feature.settings

import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.grabem.core.domain.update.ApkUpdateState
import java.text.SimpleDateFormat
import java.util.Date
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grabem.core.designsystem.component.GrabEmCard
import com.grabem.core.designsystem.component.GrabEmWordmarkHeader
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.PlatformBadge
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.util.PlatformCookieRegistry
import java.util.Locale
import kotlin.math.roundToInt

private val VIDEO_QUALITY_OPTIONS = listOf("2160p", "1080p", "720p", "480p", "best")
private val AUDIO_FORMAT_OPTIONS = listOf("m4a", "mp3", "opus")
private val OTA_CHANNEL_OPTIONS = listOf("stable", "nightly")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenBrowserLogin: (String) -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabemTheme.colors
    var pendingImportPlatform by remember { mutableStateOf<Platform?>(null) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        viewModel.onSafTreePicked(uri)
    }

    val cookieFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val platform = pendingImportPlatform
        pendingImportPlatform = null
        if (platform != null && uri != null) {
            viewModel.importNetscapeCookieUri(platform, uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas),
    ) {
        GrabEmWordmarkHeader()

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(GrabemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.lg),
        ) {
            uiState.statusMessage?.let { status ->
                GrabEmCard(
                    borderColor = colors.primaryAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = viewModel::dismissStatusMessage,
                            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss status", tint = colors.textSecondary)
                        }
                    }
                }
            }

            // 0. App Updates (GitHub Direct Self-Updater)
            val context = LocalContext.current
            var hasNotifPermission by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                )
            }
            val notifPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted -> hasNotifPermission = granted }

            GrabEmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "App Updates",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    ImpactStatusPill(
                        label = "v${uiState.installedVersionName} (${uiState.installedVersionCode})",
                        tone = if (uiState.appUpdateState is ApkUpdateState.UpdateAvailable) {
                            StatusTone.WARNING
                        } else {
                            StatusTone.INFO
                        },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val lastCheckedText = if (uiState.preferences.lastAppUpdateCheckAtMs > 0L) {
                    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
                    "Last checked: ${fmt.format(Date(uiState.preferences.lastAppUpdateCheckAtMs))}"
                } else {
                    "Not checked yet · Checks GitHub Releases (mannoplus/grabem)"
                }
                Text(
                    text = lastCheckedText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Auto-Check & Notify for Updates",
                    subtitle = "Check GitHub Releases every 12 hours and notify once per new version",
                    checked = uiState.preferences.autoCheckAppUpdates,
                    onCheckedChange = viewModel::setAutoCheckAppUpdates,
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = GrabemShapes.medium,
                        color = colors.surfaceElevatedAlt,
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Allow notifications so Grab'em can alert you when a new GitHub APK drops.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                border = BorderStroke(1.dp, colors.primaryAction),
                                shape = CircleShape,
                            ) {
                                Text("Enable", color = colors.primaryAction)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val isCheckingUpdate = uiState.appUpdateState is ApkUpdateState.Checking
                Button(
                    onClick = viewModel::checkForAppUpdate,
                    enabled = !isCheckingUpdate,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAction,
                        contentColor = colors.onPrimaryAction,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = colors.onPrimaryAction,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Checking GitHub Releases...")
                    } else {
                        Text("Check for Updates")
                    }
                }
            }

            // 1. Default Quality & Storage Card
            GrabEmCard {
                Text(
                    text = "Quality & Storage Defaults",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Default Video Resolution",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VIDEO_QUALITY_OPTIONS.forEach { res ->
                        SelectableOledChip(
                            label = res.uppercase(Locale.US),
                            selected = uiState.preferences.defaultVideoResolution.equals(res, ignoreCase = true),
                            onClick = { viewModel.setDefaultVideoResolution(res) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Preferred Audio Format",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AUDIO_FORMAT_OPTIONS.forEach { fmt ->
                        SelectableOledChip(
                            label = fmt.uppercase(Locale.US),
                            selected = uiState.preferences.preferredAudioFormat.equals(fmt, ignoreCase = true),
                            onClick = { viewModel.setPreferredAudioFormat(fmt) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = colors.borderGraphite)
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Save Location",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = uiState.preferences.safOutputTreeUri.ifBlank {
                        "Default Gallery folders (Movies/GrabEm, Pictures/GrabEm, Music/GrabEm)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { safFolderLauncher.launch(null) },
                        border = BorderStroke(1.dp, colors.borderFocus),
                        shape = CircleShape,
                        modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick Folder", color = colors.textPrimary)
                    }
                    if (uiState.preferences.safOutputTreeUri.isNotBlank()) {
                        OutlinedButton(
                            onClick = viewModel::resetSafOutputFolder,
                            border = BorderStroke(1.dp, colors.borderGraphite),
                            shape = CircleShape,
                            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Reset", color = colors.textSecondary)
                        }
                    }
                }
            }

            // 2. Network, Concurrency & Anti-Ban Safety
            GrabEmCard {
                Text(
                    text = "Network & Rate-Limit Safety",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Wi-Fi Only Downloads",
                    subtitle = "Pause large WorkManager transfers on metered cellular networks",
                    checked = uiState.preferences.wifiOnlyDownloads,
                    onCheckedChange = viewModel::setWifiOnlyDownloads,
                )

                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Smart Clipboard Detect",
                    subtitle = "Show quick Grab banner when returning with a copied social URL",
                    checked = uiState.preferences.clipboardAutoDetect,
                    onCheckedChange = viewModel::setClipboardAutoDetect,
                )
            }

            // 2b. Smart Pop-Out Video Player
            GrabEmCard {
                Text(
                    text = "Smart Player",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Automatically opens a resizable OLED floating video window sized to the stream's true aspect ratio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Auto-Play Grabbed Video in Window",
                    subtitle = "Launch grabbed or sniffed video streams in a separate floating player automatically",
                    checked = uiState.preferences.autoPlayGrabbedVideoInWindow,
                    onCheckedChange = viewModel::setAutoPlayGrabbedVideoInWindow,
                )

                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Auto-Enter System PiP",
                    subtitle = "Transition active floating playback to Android Picture-in-Picture when leaving Grab'em",
                    checked = uiState.preferences.autoEnterPipOnBackground,
                    onCheckedChange = viewModel::setAutoEnterPipOnBackground,
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = colors.borderGraphite)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Share-to-PiP Behavior",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = uiState.preferences.shareToPipBehavior.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShareToPiPBehavior.entries.forEach { behavior ->
                        SelectableOledChip(
                            label = behavior.displayName,
                            selected = uiState.preferences.shareToPipBehavior == behavior,
                            onClick = { viewModel.setShareToPipBehavior(behavior) },
                        )
                    }
                }
            }

            // 2b-2. Ad & Pop-Up Blocker
            GrabEmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ad & Pop-Up Blocker",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    ImpactStatusPill(
                        label = "${uiState.adBlockTotalStats.total} blocked",
                        tone = if (uiState.preferences.adblockEnabled) StatusTone.SUCCESS else StatusTone.INFO,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "3-layer shield inside Grab'em Browser stops ad videos, trackers, and pop-ups before stream sniffing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Master Ad Blocker",
                    subtitle = "Block ad networks, VAST/IMA video ads, and trackers at the network layer",
                    checked = uiState.preferences.adblockEnabled,
                    onCheckedChange = viewModel::setAdBlockEnabled,
                )

                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Pop-Up & Redirect Blocker",
                    subtitle = "Stop scripted pop-ups, pop-unders, and deceptive intent:// or market:// hijacks",
                    checked = uiState.preferences.popupBlockerEnabled,
                    onCheckedChange = viewModel::setPopupBlockerEnabled,
                )

                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Cosmetic CSS Filtering",
                    subtitle = "Hide empty ad slots, sticky banners, and anti-adblock backdrops",
                    checked = uiState.preferences.cosmeticFilterEnabled,
                    onCheckedChange = viewModel::setCosmeticFilterEnabled,
                )

                if (uiState.whitelistedDomains.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = colors.borderGraphite)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Whitelisted Sites (${uiState.whitelistedDomains.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textSecondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    uiState.whitelistedDomains.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = entry.domain,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { viewModel.removeWhitelistedDomain(entry.domain) },
                                border = BorderStroke(1.dp, colors.borderGraphite),
                                shape = CircleShape,
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            ) {
                                Text("Resume Shield", color = colors.primaryAction, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = colors.borderGraphite)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ads: ${uiState.adBlockTotalStats.adsBlocked} • Pop-Ups: ${uiState.adBlockTotalStats.popupsBlocked} • Trackers: ${uiState.adBlockTotalStats.trackersBlocked}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = viewModel::resetAdBlockStats,
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        shape = CircleShape,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) {
                        Text("Reset Stats", color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 2c. Concurrency & Anti-Ban
            GrabEmCard {

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Concurrent Downloads",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "${uiState.preferences.maxConcurrentDownloads}",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.highlightAmber,
                    )
                }
                Slider(
                    value = uiState.preferences.maxConcurrentDownloads.toFloat(),
                    onValueChange = { viewModel.setMaxConcurrentDownloads(it.roundToInt()) },
                    valueRange = 1f..4f,
                    steps = 2,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primaryAction,
                        activeTrackColor = colors.primaryAction,
                        inactiveTrackColor = colors.borderGraphite,
                    ),
                )

                Spacer(modifier = Modifier.height(8.dp))
                val minSec = uiState.preferences.sleepIntervalMinSec
                val maxSec = uiState.preferences.sleepIntervalMaxSec
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Extractor Anti-Ban Delay",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fs – %.1fs", minSec, maxSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.highlightAmber,
                    )
                }
                Slider(
                    value = minSec,
                    onValueChange = viewModel::setSleepIntervalMin,
                    valueRange = 0.8f..5.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.highlightAmber,
                        activeTrackColor = colors.primaryAction,
                        inactiveTrackColor = colors.borderGraphite,
                    ),
                )
                Text(
                    text = "Locked >= 0.8s floor when signed-in Cookie Vault sessions are attached.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                )
            }

            // 3. Encrypted Cookie Vault Manager
            GrabEmCard {
                Text(
                    text = "Encrypted Cookie Vault",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Hardware Keystore AES-256 encrypted Netscape cookies for Stories, NSFW/age-gated, and logged-in media.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))

                uiState.sessions.forEachIndexed { index, session ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = colors.borderGraphite,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    CookieSessionRow(
                        session = session,
                        onSignInClick = {
                            val loginUrl = PlatformCookieRegistry.specFor(session.platform)?.loginUrl
                            if (loginUrl != null) onOpenBrowserLogin(loginUrl)
                        },
                        onImportClick = {
                            pendingImportPlatform = session.platform
                            cookieFileLauncher.launch(arrayOf("text/plain", "*/*"))
                        },
                        onClearClick = { viewModel.clearSession(session.platform) },
                    )
                }
            }

            // 4. Optional Self-Hosted Cobalt Fallback
            GrabEmCard {
                Text(
                    text = "Optional Cobalt Fallback Instance",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Disabled by default. Sends only URLs to your self-hosted Cobalt v10 server—Cookie Vault credentials are never shared.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(10.dp))

                SettingToggleRow(
                    title = "Enable Cobalt Fallback",
                    subtitle = "Used only when primary Python extractors fail",
                    checked = uiState.preferences.cobaltEnabled,
                    onCheckedChange = viewModel::setCobaltEnabled,
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = uiState.cobaltUrlDraft,
                    onValueChange = viewModel::onCobaltUrlDraftChange,
                    label = { Text("Self-Hosted Cobalt Base URL") },
                    placeholder = { Text("https://cobalt.example.com") },
                    singleLine = true,
                    isError = uiState.cobaltUrlError != null,
                    supportingText = uiState.cobaltUrlError?.let { err ->
                        { Text(err, color = colors.statusError) }
                    },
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
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = viewModel::saveCobaltUrl,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceElevatedAlt,
                        contentColor = colors.textPrimary,
                    ),
                    border = BorderStroke(1.dp, colors.borderFocus),
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Text("Save Cobalt Endpoint")
                }
            }

            // 5. Extractor Engine Status Panel
            GrabEmCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Extractor Engine Status",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    ImpactStatusPill(label = "Chaquopy 3.13", tone = StatusTone.INFO)
                }
                Spacer(modifier = Modifier.height(10.dp))

                uiState.extractorVersions.forEach { version ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = version.packageName,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = version.otaVersion?.let { "OTA $it" } ?: version.bundledVersion,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (version.otaVersion != null) colors.highlightAmber else colors.textSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "OTA Update Channel",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OTA_CHANNEL_OPTIONS.forEach { channel ->
                        SelectableOledChip(
                            label = channel.replaceFirstChar { it.titlecase(Locale.US) },
                            selected = uiState.preferences.otaAutoUpdateChannel.equals(channel, ignoreCase = true),
                            onClick = { viewModel.setOtaChannel(channel) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = viewModel::checkAndApplyOtaUpdates,
                    enabled = !uiState.isUpdatingOta && !uiState.isRefreshingEngine,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAction,
                        contentColor = colors.onPrimaryAction,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    if (uiState.isUpdatingOta) {
                        CircularProgressIndicator(
                            color = colors.onPrimaryAction,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Checking & Staging OTA Wheels...")
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Check & Apply OTA Updates")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::refreshRuntimeVersions,
                    enabled = !uiState.isRefreshingEngine && !uiState.isUpdatingOta,
                    border = BorderStroke(1.dp, colors.borderFocus),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    if (uiState.isRefreshingEngine) {
                        CircularProgressIndicator(
                            color = colors.primaryAction,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Inspecting Python Environment...", color = colors.textPrimary)
                    } else {
                        Text("Inspect Extractor Runtime", color = colors.textPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableOledChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Surface(
        onClick = onClick,
        shape = GrabemShapes.small,
        color = if (selected) Color(0xFF2A1409) else colors.surfaceElevatedAlt,
        border = BorderStroke(
            width = if (selected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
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
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) colors.textPrimary else colors.textSecondary,
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = GrabemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimaryAction,
                checkedTrackColor = colors.primaryAction,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.surfaceElevatedAlt,
                uncheckedBorderColor = colors.borderGraphite,
            ),
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun CookieSessionRow(
    session: PlatformSession,
    onSignInClick: () -> Unit,
    onImportClick: () -> Unit,
    onClearClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val (statusLabel, statusTone) = when (session.cookieStatus) {
        CookieStatus.ACTIVE -> "Active" to StatusTone.SUCCESS
        CookieStatus.EXPIRING_SOON -> "Expiring Soon" to StatusTone.WARNING
        CookieStatus.EXPIRED -> "Expired" to StatusTone.ERROR
        CookieStatus.PUBLIC_ONLY -> "Public Only" to StatusTone.INACTIVE
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlatformBadge(platform = session.platform)
                ImpactStatusPill(label = statusLabel, tone = statusTone)
            }
            Text(
                text = session.domain,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
            )
        }

        IconButton(
            onClick = onImportClick,
            modifier = Modifier.size(GrabemSpacing.touchTargetMin),
        ) {
            Icon(
                imageVector = Icons.Rounded.UploadFile,
                contentDescription = "Import cookies.txt for ${session.platform.displayName}",
                tint = colors.textSecondary,
            )
        }

        if (session.isAuthenticated || session.encryptedCookieFilename != null) {
            IconButton(
                onClick = onClearClick,
                modifier = Modifier.size(GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Clear cookies for ${session.platform.displayName}",
                    tint = colors.statusError,
                )
            }
        }

        Surface(
            onClick = onSignInClick,
            shape = GrabemShapes.extraSmall,
            color = if (session.isAuthenticated) colors.surfaceElevatedAlt else colors.primaryAction,
            border = BorderStroke(1.dp, if (session.isAuthenticated) colors.borderFocus else colors.primaryAction),
            tonalElevation = 0.dp,
            modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Login,
                    contentDescription = null,
                    tint = if (session.isAuthenticated) colors.textPrimary else colors.onPrimaryAction,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (session.isAuthenticated) "Refresh" else "Sign In",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (session.isAuthenticated) colors.textPrimary else colors.onPrimaryAction,
                )
            }
        }
    }
}
