package com.grabem.core.designsystem.component

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion

/**
 * Signature Claw-Grip Progress Bar:
 * 6dp rounded #262626 track, #FF5E13 -> #FFC000 active gradient fill,
 * and a downward-pointing claw grip chevron at the leading edge with a rhythmic downward impact pulse.
 */
@Composable
fun ClawProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    isIndeterminate: Boolean = false,
    isActiveTransfer: Boolean = true,
    isCompleted: Boolean = progress >= 1f,
) {
    val colors = GrabemTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val clampedProgress = progress.coerceIn(0f, 1f)

    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 250),
        label = "claw-progress",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "claw-motion")
    val pulseOffsetDp by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (isActiveTransfer && !isCompleted && !reducedMotion) 1.5f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "claw-impact-pulse",
    )
    val indeterminatePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "claw-indeterminate",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .semantics {
                progressBarRangeInfo = if (isIndeterminate) {
                    ProgressBarRangeInfo.Indeterminate
                } else {
                    ProgressBarRangeInfo(clampedProgress, 0f..1f)
                }
            },
    ) {
        val trackHeight = 6.dp.toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        // Track (#262626)
        drawRoundRect(
            color = colors.borderGraphite,
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = corner,
        )

        if (isIndeterminate) {
            val segWidth = size.width * 0.35f
            val startX = (size.width + segWidth) * indeterminatePhase - segWidth
            val clampedStart = startX.coerceIn(0f, size.width)
            val clampedEnd = (startX + segWidth).coerceIn(0f, size.width)
            val drawWidth = (clampedEnd - clampedStart).coerceAtLeast(0f)
            if (drawWidth > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(colors.primaryAction, colors.highlightAmber),
                        startX = clampedStart,
                        endX = clampedEnd,
                    ),
                    topLeft = Offset(clampedStart, trackTop),
                    size = Size(drawWidth, trackHeight),
                    cornerRadius = corner,
                )
            }
            return@Canvas
        }

        val fillWidth = (size.width * animatedProgress).coerceAtLeast(0f)
        if (fillWidth > 0f) {
            if (isCompleted) {
                drawRoundRect(
                    color = colors.highlightAmber,
                    topLeft = Offset(0f, trackTop),
                    size = Size(fillWidth, trackHeight),
                    cornerRadius = corner,
                )
            } else {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(colors.primaryAction, colors.highlightAmber),
                        startX = 0f,
                        endX = fillWidth,
                    ),
                    topLeft = Offset(0f, trackTop),
                    size = Size(fillWidth, trackHeight),
                    cornerRadius = corner,
                )

                // Downward Claw-Grip indicator at leading edge
                val tipX = fillWidth.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                val clawHalfW = 5.dp.toPx()
                val pulseY = pulseOffsetDp.dp.toPx()
                val tipTopY = trackTop - 3.dp.toPx() + pulseY
                val tipBottomY = trackTop + trackHeight + 3.5.dp.toPx() + pulseY

                val clawPath = Path().apply {
                    moveTo(tipX - clawHalfW, tipTopY)
                    lineTo(tipX + clawHalfW, tipTopY)
                    lineTo(tipX, tipBottomY)
                    close()
                }
                drawPath(path = clawPath, color = colors.highlightAmber)
                drawPath(
                    path = clawPath,
                    color = colors.bgCanvas,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
    }
}
