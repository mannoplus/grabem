package com.grabem.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object GrabemSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val touchTargetMin = 48.dp
    val borderWidth = 1.dp
    val activeBorderWidth = 1.5.dp
}

/**
 * Restrained elevation for OLED surfaces. Shadows stay soft and low-opacity; separation from the
 * pitch-black canvas is still primarily carried by the crisp graphite outline.
 */
object GrabemElevation {
    val card = 6.dp
    val menu = 12.dp
}

val GrabemShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
