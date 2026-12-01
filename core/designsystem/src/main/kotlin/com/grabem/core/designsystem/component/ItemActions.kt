package com.grabem.core.designsystem.component

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemElevation
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion

/** Visual presentation of [CardMoreButton] while always preserving a 48dp hit target. */
enum class CardMoreButtonStyle {
    /** Elevated stealth pill for card headers, footers, and toolbars. */
    Standard,

    /** Compact dark obsidian badge tucked inside a thumbnail corner. */
    Overlay,
}

/** A single action exposed by a card's overflow menu. */
data class CardAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

fun editCardAction(onClick: () -> Unit) = CardAction("Edit", Icons.Rounded.Edit, onClick = onClick)
fun shareCardAction(onClick: () -> Unit) = CardAction("Share", Icons.Rounded.Share, onClick = onClick)
fun deleteCardAction(onClick: () -> Unit) =
    CardAction("Delete", Icons.Rounded.DeleteOutline, destructive = true, onClick = onClick)

/**
 * Overflow menu shared by Grab, Queue and Vault cards. The expanded state is hoisted so the same
 * menu can be opened from either the three-dot button or a long-press on the card.
 */
@Composable
fun CardActionsMenu(
    expanded: Boolean,
    actions: List<CardAction>,
    onDismissRequest: () -> Unit,
) {
    val colors = GrabemTheme.colors
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = GrabemShapes.small,
        containerColor = colors.surfaceElevated,
        tonalElevation = 0.dp,
        shadowElevation = GrabemElevation.menu,
        border = BorderStroke(GrabemSpacing.borderWidth, colors.borderFocus),
    ) {
        actions.forEachIndexed { index, action ->
            if (action.destructive && index > 0 && !actions[index - 1].destructive) {
                HorizontalDivider(
                    thickness = GrabemSpacing.borderWidth,
                    color = colors.borderGraphite,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            val contentColor = if (action.destructive) colors.statusError else colors.textPrimary
            val iconTint = if (action.destructive) colors.statusError else colors.textSecondary
            DropdownMenuItem(
                text = {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                colors = MenuDefaults.itemColors(
                    textColor = contentColor,
                    leadingIconColor = iconTint,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.defaultMinSize(minWidth = 148.dp, minHeight = GrabemSpacing.touchTargetMin),
                onClick = {
                    onDismissRequest()
                    action.onClick()
                },
            )
        }
    }
}

/**
 * 48dp overflow trigger with tactile press feedback, a crisp bordered pill badge, and animated
 * active state when its menu or sheet is open.
 */
@Composable
fun CardMoreButton(
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CardMoreButtonStyle = CardMoreButtonStyle.Standard,
    contentDescription: String = "More options",
    highContrast: Boolean = false,
    overlayBadgeSize: Dp = 28.dp,
) {
    val colors = GrabemTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val duration = if (reducedMotion) 0 else 180
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = duration),
        label = "CardMenuRotation",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) 0.92f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 110),
        label = "CardMenuPressScale",
    )

    val idleContainer = when (style) {
        CardMoreButtonStyle.Standard -> colors.surfaceElevatedAlt
        CardMoreButtonStyle.Overlay -> colors.bgCanvas.copy(alpha = 0.78f)
    }
    val activeContainer = when (style) {
        CardMoreButtonStyle.Standard -> colors.primaryAction.copy(alpha = 0.16f)
        CardMoreButtonStyle.Overlay -> colors.bgCanvas.copy(alpha = 0.92f)
    }
    val containerColor by animateColorAsState(
        targetValue = if (expanded) activeContainer else idleContainer,
        animationSpec = tween(durationMillis = duration),
        label = "CardMenuContainer",
    )

    val idleBorder = when (style) {
        CardMoreButtonStyle.Standard -> colors.borderGraphite
        CardMoreButtonStyle.Overlay -> colors.borderFocus.copy(alpha = 0.85f)
    }
    val borderColor by animateColorAsState(
        targetValue = if (expanded) colors.primaryAction else idleBorder,
        animationSpec = tween(durationMillis = duration),
        label = "CardMenuBorder",
    )

    val idleTint = when {
        style == CardMoreButtonStyle.Overlay || highContrast -> colors.textPrimary
        else -> colors.textSecondary
    }
    val iconTint by animateColorAsState(
        targetValue = if (expanded) colors.primaryAction else idleTint,
        animationSpec = tween(durationMillis = duration),
        label = "CardMenuTint",
    )

    val pillSize = if (style == CardMoreButtonStyle.Overlay) overlayBadgeSize else 34.dp
    val iconSize = if (style == CardMoreButtonStyle.Overlay) {
        if (overlayBadgeSize <= 24.dp) 15.dp else 17.dp
    } else {
        19.dp
    }
    val pillAlignment = if (style == CardMoreButtonStyle.Overlay) Alignment.TopEnd else Alignment.Center
    val pillInset = if (style == CardMoreButtonStyle.Overlay) 6.dp else 0.dp

    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = GrabemSpacing.touchTargetMin,
                minHeight = GrabemSpacing.touchTargetMin,
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 24.dp),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = pillAlignment,
    ) {
        Box(
            modifier = Modifier
                .padding(top = pillInset, end = pillInset)
                .size(pillSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(CircleShape)
                .background(containerColor)
                .border(GrabemSpacing.borderWidth, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
    }
}

/** Anchors [CardActionsMenu] directly to [CardMoreButton] while supporting hoisted long-press state. */
@Composable
fun CardMoreMenuAnchor(
    expanded: Boolean,
    actions: List<CardAction>,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    style: CardMoreButtonStyle = CardMoreButtonStyle.Standard,
    contentDescription: String = "More options",
    highContrast: Boolean = false,
    overlayBadgeSize: Dp = 28.dp,
) {
    Box(modifier = modifier) {
        CardMoreButton(
            expanded = expanded,
            onClick = onOpen,
            style = style,
            contentDescription = contentDescription,
            highContrast = highContrast,
            overlayBadgeSize = overlayBadgeSize,
        )
        CardActionsMenu(
            expanded = expanded,
            actions = actions,
            onDismissRequest = onDismiss,
        )
    }
}

/** Destructive-action confirmation used by all three tabs. */
@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String = "Delete",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text(text = title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(text = message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.statusError,
                    contentColor = colors.bgCanvas,
                ),
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Text("Cancel", color = colors.textSecondary)
            }
        },
    )
}

/** Shares a URL/text snippet from Queue and Recent Grabs cards. */
fun shareText(context: Context, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Share $subject"))
    }.onFailure {
        Toast.makeText(context, "Unable to open Share sheet.", Toast.LENGTH_SHORT).show()
    }
}
