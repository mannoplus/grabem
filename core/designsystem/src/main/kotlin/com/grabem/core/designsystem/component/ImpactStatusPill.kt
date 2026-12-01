package com.grabem.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.model.Platform

enum class StatusTone {
    SUCCESS,
    COMPLETED,
    WARNING,
    ERROR,
    INFO,
    INACTIVE,
}

/**
 * Accessible status pill that always pairs color tokens with a semantic icon and label.
 */
@Composable
fun ImpactStatusPill(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    iconOverride: ImageVector? = null,
) {
    val colors = GrabemTheme.colors
    val (accentColor, bgColor, defaultIcon) = when (tone) {
        StatusTone.SUCCESS -> Triple(colors.statusSuccess, colors.statusSuccess.copy(alpha = 0.12f), Icons.Rounded.VerifiedUser)
        StatusTone.COMPLETED -> Triple(colors.highlightAmber, colors.highlightAmber.copy(alpha = 0.12f), Icons.Rounded.CheckCircle)
        StatusTone.WARNING -> Triple(colors.statusWarning, colors.statusWarning.copy(alpha = 0.12f), Icons.Rounded.WarningAmber)
        StatusTone.ERROR -> Triple(colors.statusError, colors.statusError.copy(alpha = 0.12f), Icons.Rounded.ErrorOutline)
        StatusTone.INFO -> Triple(colors.statusInfo, colors.statusInfo.copy(alpha = 0.12f), Icons.Rounded.Info)
        StatusTone.INACTIVE -> Triple(colors.textSecondary, colors.surfaceElevatedAlt, Icons.Rounded.Public)
    }

    val borderColor = if (tone == StatusTone.INACTIVE) colors.borderGraphite else accentColor.copy(alpha = 0.65f)
    val iconTint = if (tone == StatusTone.INACTIVE) colors.inactiveSecondary else accentColor

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = iconOverride ?: defaultIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Compact source platform identifier badge (#1A1A1A fill + 1dp #262626 graphite outline).
 */
@Composable
fun PlatformBadge(
    platform: Platform,
    modifier: Modifier = Modifier,
    showFullName: Boolean = true,
) {
    val colors = GrabemTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = colors.surfaceElevatedAlt,
        border = BorderStroke(1.dp, colors.borderGraphite),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = platform.shortCode,
                style = MaterialTheme.typography.labelSmall,
                color = colors.primaryAction,
            )
            if (showFullName && platform.displayName != platform.shortCode) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = platform.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}
