package com.grabem.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Grab'em True OLED Dark Palette Tokens (docs/01-ui-ux-design.md).
 */
@Immutable
data class GrabemColorTokens(
    val bgCanvas: Color = Color(0xFF050505),           // Onyx Dark (flat pitch-black)
    val surfaceElevated: Color = Color(0xFF121212),    // Stealth Gray
    val surfaceElevatedAlt: Color = Color(0xFF1A1A1A), // Carbon Lift
    val borderGraphite: Color = Color(0xFF262626),     // Crisp 1dp Graphite Outline
    val borderFocus: Color = Color(0xFF3D3D3D),        // Steel Rim
    val primaryAction: Color = Color(0xFFFF5E13),      // Impact Orange
    val primaryPressed: Color = Color(0xFFD6471A),     // Deep Ember
    val onPrimaryAction: Color = Color(0xFF050505),    // 6.66:1 WCAG AA ink
    val highlightAmber: Color = Color(0xFFFFC000),     // Electric Amber
    val onHighlightAmber: Color = Color(0xFF050505),   // 12.42:1 WCAG AAA ink
    val textPrimary: Color = Color(0xFFFFFFFF),        // Pure White
    val textSecondary: Color = Color(0xFFB0B0B0),      // Silver Ash (8.64:1 on #121212)
    val textTertiary: Color = Color(0xFF8E8E93),       // Muted Slate (5.75:1 on #121212)
    val inactiveSecondary: Color = Color(0xFF6C6C6C),  // Muted Steel (inactive icons/disabled)
    val statusError: Color = Color(0xFFFF453A),
    val statusWarning: Color = Color(0xFFFF9F0A),
    val statusSuccess: Color = Color(0xFF32D74B),
    val statusInfo: Color = Color(0xFF409CFF),
)

val LocalGrabemColors = staticCompositionLocalOf { GrabemColorTokens() }

val GrabemDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF5E13),
    onPrimary = Color(0xFF050505),
    primaryContainer = Color(0xFF2A1409),
    onPrimaryContainer = Color(0xFFFFC000),
    secondary = Color(0xFFFFC000),
    onSecondary = Color(0xFF050505),
    secondaryContainer = Color(0xFF2A2105),
    onSecondaryContainer = Color(0xFFFFC000),
    tertiary = Color(0xFF409CFF),
    onTertiary = Color(0xFF050505),
    background = Color(0xFF050505),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFB0B0B0),
    surfaceContainerLowest = Color(0xFF050505),
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF1A1A1A),
    outline = Color(0xFF262626),
    outlineVariant = Color(0xFF3D3D3D),
    error = Color(0xFFFF453A),
    onError = Color(0xFF050505),
)
