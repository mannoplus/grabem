package com.grabem.core.designsystem.theme

import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalReducedMotion = staticCompositionLocalOf { false }

object GrabemTheme {
    val colors: GrabemColorTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalGrabemColors.current
}

/**
 * Forces True OLED Dark Mode across the entire Grab'em application.
 * Zero tonal elevation washes, flat #050505 canvas, #121212 surfaces with 1dp graphite outlines.
 */
@Composable
fun GrabemTheme(
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    val colorTokens = remember { GrabemColorTokens() }

    CompositionLocalProvider(
        LocalGrabemColors provides colorTokens,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = GrabemDarkColorScheme,
            typography = GrabemTypography,
            shapes = GrabemShapes,
            content = content,
        )
    }
}
