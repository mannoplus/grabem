package com.grabem.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion
import kotlin.math.cos
import kotlin.math.sin

/**
 * URL Grabber Input Bar with Idle (#262626), Active (#FF5E13), Scanning (orbital gradient pulse),
 * and Error (#FF453A) border states, enforcing >= 48dp touch targets on all actions.
 */
@Composable
fun GrabEmUrlInput(
    value: String,
    onValueChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onGrabClick: () -> Unit,
    modifier: Modifier = Modifier,
    isScanning: Boolean = false,
    errorMessage: String? = null,
    placeholder: String = "Paste media URL to grab...",
) {
    val colors = GrabemTheme.colors
    val reducedMotion = LocalReducedMotion.current
    var isFocused by remember { mutableStateOf(false) }

    val transition = rememberInfiniteTransition(label = "url-scanning")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scan-phase",
    )

    val borderBrush = when {
        errorMessage != null -> SolidColor(colors.statusError)
        isScanning && !reducedMotion -> Brush.linearGradient(
            colors = listOf(colors.primaryAction, colors.highlightAmber, colors.primaryAction),
            start = Offset(x = 220f * cos(phase), y = 80f * sin(phase)),
            end = Offset(x = 220f * cos(phase + Math.PI.toFloat()), y = 80f * sin(phase + Math.PI.toFloat())),
        )
        isScanning -> SolidColor(colors.highlightAmber)
        isFocused || value.isNotBlank() -> SolidColor(colors.primaryAction)
        else -> SolidColor(colors.borderGraphite)
    }

    val borderWidth = if (isFocused || value.isNotBlank() || isScanning || errorMessage != null) {
        GrabemSpacing.activeBorderWidth
    } else {
        GrabemSpacing.borderWidth
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clip(GrabemShapes.medium)
                .background(colors.surfaceElevated)
                .border(width = borderWidth, brush = borderBrush, shape = GrabemShapes.medium)
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = if (value.isNotBlank() || isFocused) colors.primaryAction else colors.inactiveSecondary,
                modifier = Modifier.size(20.dp),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textTertiary,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.primaryAction),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { if (value.isNotBlank()) onGrabClick() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .semantics { contentDescription = "Media URL input" },
                )
            }

            if (value.isEmpty()) {
                Surface(
                    onClick = onPasteClick,
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceElevatedAlt,
                    border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderGraphite),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .defaultMinSize(minWidth = GrabemSpacing.touchTargetMin, minHeight = GrabemSpacing.touchTargetMin)
                        .semantics { contentDescription = "Paste URL from clipboard" },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Paste",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary,
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(GrabemSpacing.touchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear URL",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            val canGrab = value.isNotBlank() && !isScanning
            val grabInteractionSource = remember { MutableInteractionSource() }
            val isGrabPressed by grabInteractionSource.collectIsPressedAsState()
            val grabScale by animateFloatAsState(
                targetValue = if (isGrabPressed && canGrab && !reducedMotion) 0.94f else 1f,
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 110),
                label = "grab-button-scale",
            )
            val grabBg by animateColorAsState(
                targetValue = when {
                    isScanning -> MaterialTheme.colorScheme.primaryContainer
                    canGrab -> colors.primaryAction
                    else -> colors.surfaceElevatedAlt
                },
                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150),
                label = "grab-button-bg",
            )
            Box(
                modifier = Modifier
                    .size(GrabemSpacing.touchTargetMin)
                    .graphicsLayer {
                        scaleX = grabScale
                        scaleY = grabScale
                    }
                    .clip(CircleShape)
                    .background(grabBg)
                    .clickable(
                        enabled = canGrab,
                        role = Role.Button,
                        interactionSource = grabInteractionSource,
                        indication = ripple(bounded = true, color = colors.onPrimaryAction),
                        onClick = onGrabClick,
                    )
                    .semantics { contentDescription = if (isScanning) "Scanning URL" else "Grab media" },
                contentAlignment = Alignment.Center,
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        color = colors.highlightAmber,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = if (canGrab) colors.onPrimaryAction else colors.inactiveSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (isScanning) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Inspecting stream metadata...",
                style = MaterialTheme.typography.bodySmall,
                color = colors.highlightAmber,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (errorMessage != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.statusError,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusError,
                )
            }
        }
    }
}
