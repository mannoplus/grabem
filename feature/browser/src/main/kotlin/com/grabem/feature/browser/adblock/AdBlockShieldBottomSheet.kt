package com.grabem.feature.browser.adblock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.component.ImpactStatusPill
import com.grabem.core.designsystem.component.StatusTone
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.adblock.AdBlockSessionStats
import com.grabem.core.domain.adblock.AdBlockStats

@Composable
fun AdBlockShieldBottomSheetContent(
    currentDomain: String,
    isMasterEnabled: Boolean,
    isCurrentDomainPaused: Boolean,
    sessionStats: AdBlockSessionStats,
    todayStats: AdBlockStats,
    loadedRuleCount: Int,
    onTogglePauseForDomain: (Boolean) -> Unit,
    onReloadPage: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val displayDomain = currentDomain.ifBlank { "Current page" }
    val shieldActiveForSite = isMasterEnabled && !isCurrentDomainPaused

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = when {
                    !isMasterEnabled -> colors.inactiveSecondary
                    isCurrentDomainPaused -> colors.statusWarning
                    else -> colors.primaryAction
                },
                modifier = Modifier.size(26.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Grab'em Browser Shield",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = displayDomain,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ImpactStatusPill(
                label = when {
                    !isMasterEnabled -> "Off"
                    isCurrentDomainPaused -> "Paused"
                    else -> "Active"
                },
                tone = when {
                    !isMasterEnabled -> StatusTone.INFO
                    isCurrentDomainPaused -> StatusTone.WARNING
                    else -> StatusTone.SUCCESS
                },
            )
        }

        // Live Session Breakdown (Ads / Pop-Ups / Trackers)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
        ) {
            ShieldStatTile(
                label = "Ads",
                value = sessionStats.adsBlocked,
                todayValue = todayStats.adsBlocked,
                accentColor = colors.primaryAction,
                modifier = Modifier.weight(1f),
            )
            ShieldStatTile(
                label = "Pop-Ups",
                value = sessionStats.popupsBlocked,
                todayValue = todayStats.popupsBlocked,
                accentColor = colors.highlightAmber,
                modifier = Modifier.weight(1f),
            )
            ShieldStatTile(
                label = "Trackers",
                value = sessionStats.trackersBlocked,
                todayValue = todayStats.trackersBlocked,
                accentColor = colors.statusInfo,
                modifier = Modifier.weight(1f),
            )
        }

        // Per-Domain Pause/Resume Toggle
        if (currentDomain.isNotBlank()) {
            Surface(
                shape = GrabemShapes.medium,
                color = colors.surfaceElevatedAlt,
                border = BorderStroke(1.dp, colors.borderGraphite),
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (shieldActiveForSite) "Shields Up on $displayDomain" else "Shields Paused on $displayDomain",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (shieldActiveForSite) {
                                "Blocking ad videos, pop-ups & trackers before sniffing"
                            } else {
                                "Whitelisted — all requests pass through unmodified"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.width(GrabemSpacing.sm))
                    Switch(
                        checked = !isCurrentDomainPaused,
                        enabled = isMasterEnabled,
                        onCheckedChange = { shieldsUp ->
                            onTogglePauseForDomain(!shieldsUp)
                            onReloadPage()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onPrimaryAction,
                            checkedTrackColor = colors.primaryAction,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.borderGraphite,
                        ),
                    )
                }
            }
        }

        HorizontalDivider(color = colors.borderGraphite)

        // Filter List Metadata + Quick Link to Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "EasyList + EasyPrivacy Rules",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = "$loadedRuleCount active domain & URL rules (bundled)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                )
            }
            OutlinedButton(
                onClick = onOpenSettings,
                shape = CircleShape,
                border = BorderStroke(1.dp, colors.borderFocus),
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = colors.primaryAction,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Settings", color = colors.textPrimary)
            }
        }

        Spacer(modifier = Modifier.height(GrabemSpacing.xs))
    }
}

@Composable
private fun ShieldStatTile(
    label: String,
    value: Long,
    todayValue: Long,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    Column(
        modifier = modifier
            .background(colors.surfaceElevatedAlt, GrabemShapes.small)
            .border(1.dp, colors.borderGraphite, GrabemShapes.small)
            .padding(horizontal = GrabemSpacing.sm, vertical = GrabemSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "$value",
            style = MaterialTheme.typography.headlineSmall,
            color = if (value > 0L) accentColor else colors.textPrimary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
        )
        Text(
            text = "Today: $todayValue",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textTertiary,
        )
    }
}
