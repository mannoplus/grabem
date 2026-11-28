package com.grabem.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.grabem.core.designsystem.R
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme

/**
 * Branded OLED Top Bar Header rendering the isolated "The Claw" crest alongside the
 * canonical Grab'em wordmark from grabemdesign/wordmark.png.
 */
@Composable
fun GrabEmWordmarkHeader(
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = GrabemTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GrabemSpacing.lg, vertical = GrabemSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.grabem_claw_crest),
                    contentDescription = "Grab'em emblem",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(30.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Image(
                    painter = painterResource(id = R.drawable.grabem_wordmark_inline),
                    contentDescription = "Grab'em",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(22.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderGraphite)
    }
}

/**
 * Low-luminance branded empty state rendering the official Grab'em crest in a subtle
 * monochromatic grayscale finish (`28%` opacity) on the pitch-black OLED canvas.
 */
@Composable
fun GrabEmEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = GrabemTheme.colors
    val monochromeFilter = ColorFilter.colorMatrix(
        ColorMatrix().apply { setToSaturation(0f) },
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.grabem_claw_crest),
            contentDescription = null,
            colorFilter = monochromeFilter,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(88.dp)
                .alpha(0.28f),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(modifier = Modifier.height(20.dp))
            action()
        }
    }
}
