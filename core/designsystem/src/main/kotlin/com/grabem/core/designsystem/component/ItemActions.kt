package com.grabem.core.designsystem.component

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion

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
    ) {
        actions.forEach { action ->
            val contentColor = if (action.destructive) colors.statusError else colors.textPrimary
            DropdownMenuItem(
                text = {
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = null,
                        tint = if (action.destructive) colors.statusError else colors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    onDismissRequest()
                    action.onClick()
                },
            )
        }
    }
}

/** 48dp overflow trigger with a small rotation cue when the menu is open. */
@Composable
fun CardMoreButton(
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    val duration = if (LocalReducedMotion.current) 0 else 180
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = duration),
        label = "CardMenuRotation",
    )
    IconButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(
            minWidth = GrabemSpacing.touchTargetMin,
            minHeight = GrabemSpacing.touchTargetMin,
        ),
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "More options",
            tint = colors.textSecondary,
            modifier = Modifier.graphicsLayer { rotationZ = rotation },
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
