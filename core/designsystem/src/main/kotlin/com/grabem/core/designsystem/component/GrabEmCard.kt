package com.grabem.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemElevation
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme

/**
 * True OLED Stealth Gray (#121212) container with a crisp 1dp graphite outline (#262626)
 * and a restrained soft shadow that lifts it off the pitch-black canvas.
 */
@Composable
fun GrabEmCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = GrabemShapes.medium,
    containerColor: Color = GrabemTheme.colors.surfaceElevated,
    borderColor: Color = GrabemTheme.colors.borderGraphite,
    borderWidth: Dp = GrabemSpacing.borderWidth,
    elevation: Dp = GrabemElevation.card,
    contentPadding: PaddingValues = PaddingValues(GrabemSpacing.lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardColors = CardDefaults.cardColors(
        containerColor = containerColor,
        contentColor = GrabemTheme.colors.textPrimary,
    )
    val cardElevation = CardDefaults.cardElevation(
        defaultElevation = elevation,
        pressedElevation = elevation,
        focusedElevation = elevation,
        hoveredElevation = elevation,
    )
    val interactiveModifier = if (onClick != null || onLongClick != null) {
        modifier.combinedClickable(
            onClick = onClick ?: {},
            onLongClick = onLongClick,
            role = Role.Button,
        )
    } else {
        modifier
    }

    Card(
        modifier = interactiveModifier,
        shape = shape,
        colors = cardColors,
        elevation = cardElevation,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}
