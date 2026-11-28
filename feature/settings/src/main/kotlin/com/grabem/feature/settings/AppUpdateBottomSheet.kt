package com.grabem.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.update.ApkUpdateState
import com.grabem.core.domain.update.AppReleaseInfo
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateBottomSheet(
    currentVersionName: String,
    updateState: ApkUpdateState,
    canRequestPackageInstalls: () -> Boolean,
    onOpenUnknownSourcesSettings: () -> Unit,
    onDownloadAndInstall: (AppReleaseInfo) -> Unit,
    onLaunchInstall: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val release = when (updateState) {
        is ApkUpdateState.UpdateAvailable -> updateState.release
        is ApkUpdateState.Downloading -> updateState.release
        is ApkUpdateState.Verifying -> updateState.release
        is ApkUpdateState.ReadyToInstall -> updateState.release
        is ApkUpdateState.Error -> updateState.release
        else -> null
    } ?: return

    val colors = GrabemTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var waitingForInstallPermissionApkPath by remember { mutableStateOf<String?>(null) }
    var showUnknownSourcesPrompt by remember { mutableStateOf(false) }

    // Automatically resume APK installation when returning from Android's "Install unknown apps" settings
    DisposableEffect(lifecycleOwner, waitingForInstallPermissionApkPath) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val pendingPath = waitingForInstallPermissionApkPath
                if (pendingPath != null && canRequestPackageInstalls()) {
                    waitingForInstallPermissionApkPath = null
                    showUnknownSourcesPrompt = false
                    onLaunchInstall(pendingPath)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
        ) {
            // Header + Version Pill (vCurrent -> vNew in Electric Amber #FFC000)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = colors.primaryAction,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = release.title.ifBlank { "Grab'em Update Available" },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    if (release.apkSizeBytes > 0L) {
                        Text(
                            text = "APK Size: ${formatUpdateBytes(release.apkSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = colors.highlightAmber.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, colors.highlightAmber),
                ) {
                    Text(
                        text = "v$currentVersionName → v${release.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.highlightAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Scrollable Release Notes
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.bgCanvas,
                border = BorderStroke(1.dp, colors.borderGraphite),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp, max = 220.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(GrabemSpacing.md),
                ) {
                    Text(
                        text = "What's New",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primaryAction,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            // Unknown App Sources Explanation Prompt (API 26+)
            if (showUnknownSourcesPrompt) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceElevatedAlt,
                    border = BorderStroke(1.dp, colors.primaryAction),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(GrabemSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = colors.primaryAction,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Allow Install Unknown Apps",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                        }
                        Text(
                            text = "Because Grab'em updates directly from GitHub outside the Play Store, Android requires enabling \"Allow from this source\" to install the downloaded APK. Installation will resume automatically when you return.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Button(
                            onClick = onOpenUnknownSourcesSettings,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primaryAction,
                                contentColor = colors.onPrimaryAction,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                        ) {
                            Text("Open Install Permission Settings")
                        }
                    }
                }
            }

            // Live Download / Verification / Error Status
            when (updateState) {
                is ApkUpdateState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { (updateState.percent / 100f).coerceIn(0.02f, 1f) },
                            color = colors.primaryAction,
                            trackColor = colors.borderGraphite,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                        )
                        Text(
                            text = "Downloading APK... ${updateState.percent}% (${formatUpdateBytes(updateState.bytesDownloaded)} / ${formatUpdateBytes(updateState.totalBytes)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                }
                is ApkUpdateState.Verifying -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            color = colors.highlightAmber,
                            trackColor = colors.borderGraphite,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                        )
                        Text(
                            text = "Verifying SHA-256 integrity...",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.highlightAmber,
                        )
                    }
                }
                is ApkUpdateState.ReadyToInstall -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.highlightAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, colors.highlightAmber),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.highlightAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "APK verified and ready to install.",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
                is ApkUpdateState.Error -> {
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.statusError,
                    )
                }
                else -> Unit
            }

            // Primary CTA
            val isBusy = updateState is ApkUpdateState.Downloading || updateState is ApkUpdateState.Verifying
            Button(
                onClick = {
                    if (updateState is ApkUpdateState.ReadyToInstall) {
                        if (canRequestPackageInstalls()) {
                            showUnknownSourcesPrompt = false
                            onLaunchInstall(updateState.apkFilePath)
                        } else {
                            waitingForInstallPermissionApkPath = updateState.apkFilePath
                            showUnknownSourcesPrompt = true
                        }
                    } else {
                        onDownloadAndInstall(release)
                    }
                },
                enabled = !isBusy,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (updateState is ApkUpdateState.ReadyToInstall) colors.highlightAmber else colors.primaryAction,
                    contentColor = if (updateState is ApkUpdateState.ReadyToInstall) Color.Black else colors.onPrimaryAction,
                    disabledContainerColor = colors.surfaceElevatedAlt,
                    disabledContentColor = colors.textSecondary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when (updateState) {
                        is ApkUpdateState.Downloading -> "Downloading ${updateState.percent}%..."
                        is ApkUpdateState.Verifying -> "Verifying..."
                        is ApkUpdateState.ReadyToInstall -> "Install Grab'em v${release.versionName}"
                        else -> "Download & Install"
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            // Secondary actions: Open GitHub Release + Later
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (release.htmlUrl.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        shape = CircleShape,
                        modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open GitHub Release", color = colors.textSecondary)
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Text("Later", color = colors.textSecondary)
                }
            }
        }
    }
}

private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
