package com.grabem.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.domain.media.ResolutionOption
import com.grabem.core.domain.media.ResolutionPickerModel

/**
 * Pre-download resolution picker shared by the in-app browser player HUD and the Detected Media
 * Streams sheet. Only detected qualities are selectable; the saved Settings default is tagged with
 * an amber `DEFAULT` badge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabResolutionBottomSheet(
    model: ResolutionPickerModel,
    onSelect: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        scrimColor = colors.bgCanvas.copy(alpha = 0.75f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
    ) {
        GrabResolutionSheetBody(
            model = model,
            onSelect = onSelect,
            onConfirm = onConfirm,
            confirmLabel = confirmLabel,
            modifier = Modifier.navigationBarsPadding(),
        )
    }
}

/** Sheet body, reusable by hosts that own their own [ModalBottomSheet] instance. */
@Composable
fun GrabResolutionSheetBody(
    model: ResolutionPickerModel,
    onSelect: (Int) -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = GrabemTheme.colors
    val selected = model.selectedOption

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = GrabemSpacing.lg)
            .padding(bottom = GrabemSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Grab quality",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Text(
                text = model.title.ifBlank { "Choose a resolution for this download" },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(GrabemSpacing.sm)) {
            model.options.forEachIndexed { index, option ->
                ResolutionOptionRow(
                    option = option,
                    selected = index == model.selectedIndex,
                    onClick = { onSelect(index) },
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onConfirm,
            enabled = selected != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primaryAction,
                contentColor = colors.onPrimaryAction,
                disabledContainerColor = colors.surfaceElevatedAlt,
                disabledContentColor = colors.inactiveSecondary,
            ),
            shape = GrabemShapes.small,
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
                text = confirmLabel ?: "Grab ${selected?.label ?: "Selected"}",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun ResolutionOptionRow(
    option: ResolutionOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val rowBorder = remember(selected) {
        if (selected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth
    }
    val borderColor = when {
        selected -> colors.primaryAction
        option.isAvailable -> colors.borderGraphite
        else -> colors.borderGraphite.copy(alpha = 0.6f)
    }
    val container = if (selected) Color(0xFF2A1409) else colors.surfaceElevatedAlt

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GrabemShapes.small)
            .background(container)
            .border(BorderStroke(rowBorder, borderColor), GrabemShapes.small)
            .selectable(
                selected = selected,
                enabled = option.isAvailable,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .semantics {
                contentDescription = buildString {
                    append(option.label)
                    if (option.isDefault) append(", saved default")
                    if (!option.isAvailable) append(", not detected")
                }
            }
            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin)
            .padding(horizontal = GrabemSpacing.md, vertical = GrabemSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        SelectionIndicator(selected = selected, enabled = option.isAvailable)

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (option.isAvailable) colors.textPrimary else colors.textSecondary,
                )
                if (option.isDefault) {
                    DefaultBadge()
                }
                if (!option.isAvailable) {
                    Text(
                        text = "NOT DETECTED",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary,
                    )
                }
            }
            option.subtitle?.let { subtitle ->
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary,
                )
            }
        }
    }
}

@Composable
private fun SelectionIndicator(selected: Boolean, enabled: Boolean) {
    val colors = GrabemTheme.colors
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .border(
                width = GrabemSpacing.borderWidth,
                color = when {
                    selected -> colors.primaryAction
                    enabled -> colors.borderFocus
                    else -> colors.borderGraphite
                },
                shape = CircleShape,
            )
            .background(if (selected) colors.primaryAction else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = colors.onPrimaryAction,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun DefaultBadge() {
    val colors = GrabemTheme.colors
    Text(
        text = "DEFAULT",
        style = MaterialTheme.typography.labelSmall,
        color = colors.onHighlightAmber,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.highlightAmber)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
