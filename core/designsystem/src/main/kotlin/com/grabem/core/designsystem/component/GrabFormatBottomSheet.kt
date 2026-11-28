package com.grabem.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.grabem.core.common.ByteFormatters
import com.grabem.core.designsystem.theme.GrabemShapes
import com.grabem.core.designsystem.theme.GrabemSpacing
import com.grabem.core.designsystem.theme.GrabemTheme
import com.grabem.core.designsystem.theme.LocalReducedMotion
import com.grabem.core.domain.model.MediaProbeFormat
import com.grabem.core.domain.model.MediaProbeItem
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.orchestrator.BatchEnqueueItemSpec
import com.grabem.core.domain.orchestrator.BulkDownloadWarning
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

enum class FormatSelectionMode(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGES("Images"),
}

@Immutable
sealed interface GrabFormatSheetUiState {
    @Immutable
    data class Loading(
        val url: String,
        val platform: Platform,
    ) : GrabFormatSheetUiState

    @Immutable
    data class Resolved(
        val probeResult: MediaProbeResult,
        val selectedMode: FormatSelectionMode,
        val selectedItemIndices: Set<Int>,
        val selectedFormatId: String?,
        val includeSlideshowAudio: Boolean = true,
        val bulkWarning: BulkDownloadWarning? = null,
        val isSubmitting: Boolean = false,
        val inlineError: String? = null,
    ) : GrabFormatSheetUiState

    @Immutable
    data class Failed(
        val url: String,
        val platform: Platform,
        val code: ProbeFailureCode,
        val message: String,
        val isCobaltConfigured: Boolean,
    ) : GrabFormatSheetUiState
}

fun buildInitialResolvedSheetState(
    probe: MediaProbeResult,
    prefs: UserPreferences,
): GrabFormatSheetUiState.Resolved {
    val hasVideo = probe.items.any { item ->
        item.mediaType == MediaType.VIDEO || item.formats.any { it.mimeType.startsWith("video/") }
    }
    val hasImage = probe.items.any { it.mediaType == MediaType.IMAGE }
    val defaultMode = when {
        hasVideo -> FormatSelectionMode.VIDEO
        hasImage -> FormatSelectionMode.IMAGES
        else -> FormatSelectionMode.AUDIO
    }

    val allIndices = probe.items.map { it.itemIndex }.toSet()
    val candidateFormats = formatsForMode(probe, defaultMode)
    val preferredFormatId = selectPreferredFormatId(candidateFormats, defaultMode, prefs)

    return GrabFormatSheetUiState.Resolved(
        probeResult = probe,
        selectedMode = defaultMode,
        selectedItemIndices = allIndices,
        selectedFormatId = preferredFormatId,
        includeSlideshowAudio = probe.slideshowAudio != null,
    )
}

fun formatsForMode(
    probe: MediaProbeResult,
    mode: FormatSelectionMode,
): List<MediaProbeFormat> {
    val allFormats = probe.items.flatMap { it.formats }
    val filtered = when (mode) {
        FormatSelectionMode.VIDEO -> allFormats.filter {
            it.mimeType.startsWith("video/", ignoreCase = true) || it.ext in setOf("mp4", "webm", "m4v")
        }
        FormatSelectionMode.AUDIO -> buildList {
            probe.slideshowAudio?.let(::add)
            addAll(
                allFormats.filter {
                    it.mimeType.startsWith("audio/", ignoreCase = true) ||
                        it.ext in setOf("m4a", "mp3", "opus", "ogg")
                },
            )
            // Offer audio-extraction virtual option when video track is present without dedicated audio format
            if (isEmpty() && allFormats.any { it.mimeType.startsWith("video/", ignoreCase = true) }) {
                add(
                    MediaProbeFormat(
                        formatId = "extract_audio_m4a",
                        qualityLabel = "Extract Audio (M4A)",
                        ext = "m4a",
                        mimeType = "audio/mp4",
                        requiresMuxing = true,
                    ),
                )
            }
        }
        FormatSelectionMode.IMAGES -> allFormats.filter {
            it.mimeType.startsWith("image/", ignoreCase = true) ||
                it.ext in setOf("jpg", "jpeg", "png", "webp")
        }
    }.distinctBy { it.formatId }

    return filtered.ifEmpty { allFormats.distinctBy { it.formatId } }
}

fun selectPreferredFormatId(
    formats: List<MediaProbeFormat>,
    mode: FormatSelectionMode,
    prefs: UserPreferences,
): String? {
    if (formats.isEmpty()) return null
    return when (mode) {
        FormatSelectionMode.VIDEO -> {
            val targetHeight = prefs.defaultVideoResolution.filter { it.isDigit() }.toIntOrNull()
            formats.firstOrNull { fmt ->
                targetHeight != null && fmt.height == targetHeight
            } ?: formats.firstOrNull { fmt ->
                prefs.defaultVideoResolution.equals("best", ignoreCase = true) ||
                    fmt.qualityLabel.contains(prefs.defaultVideoResolution, ignoreCase = true)
            } ?: formats.first()
        }
        FormatSelectionMode.AUDIO -> {
            formats.firstOrNull { fmt ->
                fmt.ext.equals(prefs.preferredAudioFormat, ignoreCase = true)
            } ?: formats.first()
        }
        FormatSelectionMode.IMAGES -> formats.first()
    }.formatId
}

fun GrabFormatSheetUiState.Resolved.toEnqueueBatchRequest(
    bypassCookieWarning: Boolean = false,
): EnqueueBatchRequest {
    val now = System.currentTimeMillis()
    val shortCode = probeResult.platform.shortCode.lowercase(Locale.US)
    val availableFormats = formatsForMode(probeResult, selectedMode)
    val chosenFormat = availableFormats.firstOrNull { it.formatId == selectedFormatId } ?: availableFormats.firstOrNull()

    val chosenItems = probeResult.items
        .filter { it.itemIndex in selectedItemIndices }
        .ifEmpty { probeResult.items.take(1) }

    val itemSpecs = chosenItems.map { item ->
        val matchingItemFormat = when (selectedMode) {
            FormatSelectionMode.AUDIO -> {
                item.formats.firstOrNull {
                    it.formatId == selectedFormatId &&
                        (it.mimeType.startsWith("audio/", ignoreCase = true) ||
                            it.ext in setOf("m4a", "mp3", "opus", "ogg"))
                } ?: chosenFormat
            }
            FormatSelectionMode.IMAGES -> {
                item.formats.firstOrNull {
                    it.formatId == selectedFormatId &&
                        (it.mimeType.startsWith("image/", ignoreCase = true) ||
                            it.ext in setOf("jpg", "jpeg", "png", "webp"))
                } ?: item.formats.firstOrNull { it.mimeType.startsWith("image/", ignoreCase = true) }
                    ?: chosenFormat
            }
            FormatSelectionMode.VIDEO -> {
                item.formats.firstOrNull { it.formatId == selectedFormatId }
                    ?: item.formats.firstOrNull()
                    ?: chosenFormat
            }
        }
        val finalMediaType = when (selectedMode) {
            FormatSelectionMode.AUDIO -> MediaType.AUDIO
            FormatSelectionMode.IMAGES -> MediaType.IMAGE
            FormatSelectionMode.VIDEO -> if (item.mediaType == MediaType.IMAGE && matchingItemFormat?.mimeType?.startsWith("image/") == true) {
                MediaType.IMAGE
            } else {
                MediaType.VIDEO
            }
        }
        val finalExt = when {
            finalMediaType == MediaType.AUDIO && selectedFormatId == "extract_audio_m4a" -> "m4a"
            matchingItemFormat != null -> matchingItemFormat.ext.ifBlank { defaultExtFor(finalMediaType) }
            else -> defaultExtFor(finalMediaType)
        }
        val finalMime = matchingItemFormat?.mimeType?.ifBlank { defaultMimeFor(finalMediaType, finalExt) }
            ?: defaultMimeFor(finalMediaType, finalExt)

        BatchEnqueueItemSpec(
            itemIndex = item.itemIndex,
            mediaType = finalMediaType,
            engineUsed = probeResult.engineUsed,
            formatId = matchingItemFormat?.formatId ?: chosenFormat?.formatId,
            qualityLabel = matchingItemFormat?.qualityLabel ?: chosenFormat?.qualityLabel ?: "Best",
            mimeType = finalMime,
            filename = "grabem_${shortCode}_${now}_slide_${item.itemIndex + 1}.$finalExt",
            targetUrl = matchingItemFormat?.directUrl,
            estimatedBytes = matchingItemFormat?.estimatedBytes ?: 0L,
        )
    }.toMutableList()

    val slideshowAudio = probeResult.slideshowAudio
    if (includeSlideshowAudio && slideshowAudio != null && selectedMode != FormatSelectionMode.AUDIO) {
        itemSpecs += BatchEnqueueItemSpec(
            itemIndex = probeResult.items.size,
            mediaType = MediaType.AUDIO,
            engineUsed = probeResult.engineUsed,
            formatId = slideshowAudio.formatId,
            qualityLabel = slideshowAudio.qualityLabel,
            mimeType = slideshowAudio.mimeType,
            filename = "grabem_${shortCode}_${now}_audio.${slideshowAudio.ext}",
            targetUrl = slideshowAudio.directUrl,
            estimatedBytes = slideshowAudio.estimatedBytes ?: 0L,
        )
    }

    return EnqueueBatchRequest(
        sourceUrl = probeResult.canonicalUrl,
        platform = probeResult.platform,
        title = probeResult.title,
        author = probeResult.author,
        thumbnailUrl = probeResult.thumbnailUrl ?: probeResult.items.firstOrNull()?.thumbnailUrl,
        bypassCookieWarning = bypassCookieWarning,
        items = itemSpecs,
    )
}

object GrabSheetReducer {
    fun selectMode(
        current: GrabFormatSheetUiState.Resolved,
        mode: FormatSelectionMode,
        prefs: UserPreferences,
    ): GrabFormatSheetUiState.Resolved {
        val nextFormats = formatsForMode(current.probeResult, mode)
        val nextFormatId = selectPreferredFormatId(nextFormats, mode, prefs)
        return current.copy(
            selectedMode = mode,
            selectedFormatId = nextFormatId,
            inlineError = null,
        )
    }

    fun selectFormat(
        current: GrabFormatSheetUiState.Resolved,
        formatId: String,
    ): GrabFormatSheetUiState.Resolved = current.copy(
        selectedFormatId = formatId,
        inlineError = null,
    )

    fun toggleCarouselItem(
        current: GrabFormatSheetUiState.Resolved,
        itemIndex: Int,
    ): GrabFormatSheetUiState.Resolved {
        val nextSet = if (itemIndex in current.selectedItemIndices) {
            current.selectedItemIndices - itemIndex
        } else {
            current.selectedItemIndices + itemIndex
        }
        return current.copy(
            selectedItemIndices = nextSet,
            bulkWarning = null,
            inlineError = null,
        )
    }

    fun toggleSelectAllCarousel(
        current: GrabFormatSheetUiState.Resolved,
    ): GrabFormatSheetUiState.Resolved {
        val allIndices = current.probeResult.items.map { it.itemIndex }.toSet()
        val nextSet = if (current.selectedItemIndices.size == allIndices.size) {
            emptySet()
        } else {
            allIndices
        }
        return current.copy(
            selectedItemIndices = nextSet,
            bulkWarning = null,
            inlineError = null,
        )
    }

    fun toggleSlideshowAudio(
        current: GrabFormatSheetUiState.Resolved,
        include: Boolean,
    ): GrabFormatSheetUiState.Resolved = current.copy(
        includeSlideshowAudio = include,
        inlineError = null,
    )
}

private fun defaultExtFor(type: MediaType): String = when (type) {
    MediaType.VIDEO -> "mp4"
    MediaType.AUDIO -> "m4a"
    MediaType.IMAGE -> "jpg"
}

private fun defaultMimeFor(type: MediaType, ext: String): String = when (type) {
    MediaType.VIDEO -> if (ext == "webm") "video/webm" else "video/mp4"
    MediaType.AUDIO -> if (ext == "mp3") "audio/mpeg" else "audio/mp4"
    MediaType.IMAGE -> when (ext) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabFormatBottomSheet(
    state: GrabFormatSheetUiState,
    onDismiss: () -> Unit,
    onSelectMode: (FormatSelectionMode) -> Unit,
    onSelectFormat: (String) -> Unit,
    onToggleCarouselItem: (Int) -> Unit,
    onToggleSelectAllCarousel: () -> Unit,
    onToggleSlideshowAudio: (Boolean) -> Unit,
    onConfirmGrab: (bypassWarning: Boolean) -> Unit,
    onDismissBulkWarning: () -> Unit,
    onRetryProbe: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onTryCobaltFallback: (String) -> Unit,
    modifier: Modifier = Modifier,
    transparentScrim: Boolean = false,
) {
    val colors = GrabemTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = colors.surfaceElevated,
        contentColor = colors.textPrimary,
        scrimColor = if (transparentScrim) Color.Transparent else colors.bgCanvas.copy(alpha = 0.75f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = GrabemSpacing.lg)
                .padding(bottom = GrabemSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
        ) {
            when (state) {
                is GrabFormatSheetUiState.Loading -> SheetLoadingBody(
                    state = state,
                    onCancel = onDismiss,
                )

                is GrabFormatSheetUiState.Resolved -> SheetResolvedBody(
                    state = state,
                    onSelectMode = onSelectMode,
                    onSelectFormat = onSelectFormat,
                    onToggleCarouselItem = onToggleCarouselItem,
                    onToggleSelectAllCarousel = onToggleSelectAllCarousel,
                    onToggleSlideshowAudio = onToggleSlideshowAudio,
                    onConfirmGrab = onConfirmGrab,
                    onDismissBulkWarning = onDismissBulkWarning,
                )

                is GrabFormatSheetUiState.Failed -> SheetFailedBody(
                    state = state,
                    onRetryProbe = onRetryProbe,
                    onOpenInBrowser = onOpenInBrowser,
                    onTryCobaltFallback = onTryCobaltFallback,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun SheetLoadingBody(
    state: GrabFormatSheetUiState.Loading,
    onCancel: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val transition = rememberInfiniteTransition(label = "sheet-probe")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "probe-pulse",
    )

    val borderBrush = if (!reducedMotion) {
        Brush.linearGradient(
            colors = listOf(colors.primaryAction, colors.highlightAmber, colors.primaryAction),
            start = Offset(220f * cos(phase), 80f * sin(phase)),
            end = Offset(220f * cos(phase + Math.PI.toFloat()), 80f * sin(phase + Math.PI.toFloat())),
        )
    } else {
        SolidColor(colors.highlightAmber)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformBadge(platform = state.platform)
        ImpactStatusPill(label = "Probing Metadata", tone = StatusTone.INFO)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(GrabemShapes.medium)
            .background(colors.surfaceElevatedAlt)
            .border(GrabemSpacing.activeBorderWidth, borderBrush, GrabemShapes.medium)
            .padding(GrabemSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 96.dp, height = 54.dp)
                .clip(GrabemShapes.small)
                .background(colors.bgCanvas)
                .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = colors.primaryAction,
                strokeWidth = 2.dp,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(14.dp)
                    .clip(GrabemShapes.extraSmall)
                    .background(colors.borderGraphite),
            )
            Text(
                text = state.url,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm)) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(GrabemShapes.small)
                    .background(colors.surfaceElevatedAlt)
                    .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small),
            )
        }
    }

    OutlinedButton(
        onClick = onCancel,
        border = BorderStroke(1.dp, colors.borderGraphite),
        shape = CircleShape,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
    ) {
        Text("Cancel Probe", color = colors.textSecondary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetResolvedBody(
    state: GrabFormatSheetUiState.Resolved,
    onSelectMode: (FormatSelectionMode) -> Unit,
    onSelectFormat: (String) -> Unit,
    onToggleCarouselItem: (Int) -> Unit,
    onToggleSelectAllCarousel: () -> Unit,
    onToggleSlideshowAudio: (Boolean) -> Unit,
    onConfirmGrab: (Boolean) -> Unit,
    onDismissBulkWarning: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val probe = state.probeResult
    val formats = remember(probe, state.selectedMode) {
        formatsForMode(probe, state.selectedMode)
    }
    val selectedFormat = remember(formats, state.selectedFormatId) {
        formats.firstOrNull { it.formatId == state.selectedFormatId } ?: formats.firstOrNull()
    }
    val durationText = remember(probe.items) {
        ByteFormatters.formatDurationMs(probe.items.firstOrNull()?.durationMs)
    }
    val totalSelectedCount = state.selectedItemIndices.size.coerceAtLeast(if (probe.items.size <= 1) 1 else 0)
    val estimatedTotalBytes = remember(probe, state.selectedItemIndices, selectedFormat, state.includeSlideshowAudio) {
        val selectedItems = probe.items.filter { it.itemIndex in state.selectedItemIndices }
        val perItemSum = selectedItems.sumOf { item ->
            (item.formats.firstOrNull { it.formatId == selectedFormat?.formatId }
                ?: item.formats.firstOrNull()
                ?: selectedFormat)?.estimatedBytes ?: 0L
        }
        val audioBytes = if (state.includeSlideshowAudio) probe.slideshowAudio?.estimatedBytes ?: 0L else 0L
        perItemSum + audioBytes
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
    ) {
        // Preview Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 54.dp)
                    .clip(GrabemShapes.small)
                    .background(colors.surfaceElevatedAlt)
                    .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small),
            ) {
                AsyncImage(
                    model = probe.thumbnailUrl ?: probe.items.firstOrNull()?.thumbnailUrl,
                    contentDescription = probe.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = probe.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PlatformBadge(platform = probe.platform)
                    val meta = buildList {
                        probe.author?.let(::add)
                        if (durationText.isNotBlank()) add(durationText)
                    }.joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Multi-photo / Carousel Grid Picker
        if (probe.items.size > 1) {
            val allSelected = state.selectedItemIndices.size == probe.items.size
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Carousel Items (${probe.items.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${state.selectedItemIndices.size}/${probe.items.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    Surface(
                        onClick = onToggleSelectAllCarousel,
                        shape = GrabemShapes.extraSmall,
                        color = colors.surfaceElevatedAlt,
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        tonalElevation = 0.dp,
                        modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (allSelected) "Deselect All" else "Select All",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryAction,
                            )
                        }
                    }
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 104.dp, max = 230.dp),
            ) {
                items(probe.items, key = { it.itemIndex }) { item ->
                    CarouselTile(
                        item = item,
                        selected = item.itemIndex in state.selectedItemIndices,
                        onToggle = { onToggleCarouselItem(item.itemIndex) },
                    )
                }
            }
        }

        // Slideshow accompanying audio toggle (TikTok Photo-Mode)
        probe.slideshowAudio?.let { slideshowAudio ->
            Surface(
                onClick = { onToggleSlideshowAudio(!state.includeSlideshowAudio) },
                shape = GrabemShapes.small,
                color = if (state.includeSlideshowAudio) colors.primaryAction.copy(alpha = 0.14f) else colors.surfaceElevatedAlt,
                border = BorderStroke(
                    width = if (state.includeSlideshowAudio) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
                    color = if (state.includeSlideshowAudio) colors.primaryAction else colors.borderGraphite,
                ),
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = if (state.includeSlideshowAudio) colors.primaryAction else colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include Slideshow Audio (.${slideshowAudio.ext.uppercase(Locale.US)})",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        slideshowAudio.estimatedBytes?.let { bytes ->
                            Text(
                                text = ByteFormatters.formatBytes(bytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                    if (state.includeSlideshowAudio) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = colors.primaryAction,
                        )
                    }
                }
            }
        }

        // Mode Segmented Strip
        val availableModes = remember(probe) {
            buildList {
                if (probe.items.any { it.mediaType == MediaType.VIDEO || it.formats.any { f -> f.mimeType.startsWith("video/") } }) {
                    add(FormatSelectionMode.VIDEO)
                }
                add(FormatSelectionMode.AUDIO)
                if (probe.items.any { it.mediaType == MediaType.IMAGE }) {
                    add(FormatSelectionMode.IMAGES)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(GrabemShapes.small)
                .background(colors.surfaceElevatedAlt)
                .border(GrabemSpacing.borderWidth, colors.borderGraphite, GrabemShapes.small)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            availableModes.forEach { mode ->
                val selected = state.selectedMode == mode
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = GrabemShapes.extraSmall,
                    color = if (selected) colors.primaryAction else Color.Transparent,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onPrimaryAction else colors.textSecondary,
                        )
                    }
                }
            }
        }

        // Resolution / Format Chips
        Text(
            text = "Quality & Format",
            style = MaterialTheme.typography.titleSmall,
            color = colors.textPrimary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            formats.forEach { format ->
                val isSelected = format.formatId == selectedFormat?.formatId
                Surface(
                    onClick = { onSelectFormat(format.formatId) },
                    shape = GrabemShapes.small,
                    color = if (isSelected) Color(0xFF2A1409) else colors.surfaceElevatedAlt,
                    border = BorderStroke(
                        width = if (isSelected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
                        color = if (isSelected) colors.primaryAction else colors.borderGraphite,
                    ),
                    tonalElevation = 0.dp,
                    modifier = Modifier.defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column {
                            Text(
                                text = format.qualityLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            val sizeLabel = format.estimatedBytes?.let { "~${ByteFormatters.formatBytes(it)}" }
                            val sub = listOfNotNull(
                                format.ext.uppercase(Locale.US),
                                sizeLabel,
                            ).joinToString(" • ")
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                            )
                        }
                        if (format.requiresMuxing) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.highlightAmber.copy(alpha = 0.14f))
                                    .border(1.dp, colors.highlightAmber.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MergeType,
                                    contentDescription = "Requires video and audio muxing",
                                    tint = colors.highlightAmber,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "MUX",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.highlightAmber,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Inline Error if enqueue failed
        state.inlineError?.let { err ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.statusError,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.statusError,
                )
            }
        }

        // Cookie Safety Warning Banner for Bulk Profile Downloads
        state.bulkWarning?.let { warning ->
            GrabEmCard(
                containerColor = colors.statusWarning.copy(alpha = 0.12f),
                borderColor = colors.statusWarning,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = colors.statusWarning,
                    )
                    Text(
                        text = "Signed-In Account Risk",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.statusWarning,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = warning.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismissBulkWarning,
                        border = BorderStroke(1.dp, colors.borderGraphite),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Text("Trim", color = colors.textSecondary)
                    }
                    Button(
                        onClick = { onConfirmGrab(true) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.statusWarning,
                            contentColor = colors.onHighlightAmber,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
                    ) {
                        Text("Proceed Anyway")
                    }
                }
            }
        }

        // Sticky Primary CTA
        val isAllCarousel = probe.items.size > 1 && totalSelectedCount == probe.items.size
        val baseCta = when {
            isAllCarousel -> "Grab All ($totalSelectedCount)"
            probe.items.size > 1 -> "Grab Selected ($totalSelectedCount)"
            else -> "Grab ${state.selectedMode.label}"
        }
        val ctaLabel = if (estimatedTotalBytes > 0L) {
            "$baseCta • ~${ByteFormatters.formatBytes(estimatedTotalBytes)}"
        } else {
            baseCta
        }
        val canSubmit = !state.isSubmitting && totalSelectedCount > 0 && state.bulkWarning == null

        Button(
            onClick = { onConfirmGrab(false) },
            enabled = canSubmit,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primaryAction,
                contentColor = colors.onPrimaryAction,
                disabledContainerColor = colors.surfaceElevatedAlt,
                disabledContentColor = colors.inactiveSecondary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
        ) {
            if (state.isSubmitting) {
                CircularProgressIndicator(
                    color = colors.onPrimaryAction,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Queueing...", style = MaterialTheme.typography.labelLarge)
            } else {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(ctaLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun CarouselTile(
    item: MediaProbeItem,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val colors = GrabemTheme.colors
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(GrabemShapes.small)
            .background(colors.surfaceElevatedAlt)
            .border(
                width = if (selected) GrabemSpacing.activeBorderWidth else GrabemSpacing.borderWidth,
                color = if (selected) colors.primaryAction else colors.borderGraphite,
                shape = GrabemShapes.small,
            )
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics {
                contentDescription = "Slide ${item.itemIndex + 1}, ${if (selected) "selected" else "unselected"}"
            },
    ) {
        AsyncImage(
            model = item.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (selected) 1f else 0.55f),
        )

        // Corner 48dp hit zone for checkbox clarity
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(GrabemSpacing.touchTargetMin)
                .padding(8.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.primaryAction else colors.bgCanvas.copy(alpha = 0.7f))
                    .border(
                        width = 1.5.dp,
                        color = if (selected) colors.primaryAction else colors.textPrimary,
                        shape = CircleShape,
                    ),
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

        val badgeText = when (item.mediaType) {
            MediaType.VIDEO -> "VID"
            MediaType.AUDIO -> "AUD"
            MediaType.IMAGE -> "IMG"
        }
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.bgCanvas.copy(alpha = 0.8f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SheetFailedBody(
    state: GrabFormatSheetUiState.Failed,
    onRetryProbe: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onTryCobaltFallback: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabemTheme.colors
    val isAuthRequired = state.code == ProbeFailureCode.AUTH_REQUIRED
    val isDrm = state.code == ProbeFailureCode.DRM_PROTECTED

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformBadge(platform = state.platform)
        ImpactStatusPill(
            label = if (isAuthRequired) "Login Required" else state.code.name.replace('_', ' '),
            tone = if (isAuthRequired) StatusTone.WARNING else StatusTone.ERROR,
        )
    }

    GrabEmCard(
        containerColor = if (isAuthRequired) colors.statusWarning.copy(alpha = 0.1f) else colors.statusError.copy(alpha = 0.1f),
        borderColor = if (isAuthRequired) colors.statusWarning else colors.statusError,
    ) {
        Text(
            text = when {
                isAuthRequired -> "Authentication Required"
                isDrm -> "DRM-Protected Stream"
                state.code == ProbeFailureCode.EXPIRED_CDN -> "CDN Link Expired"
                else -> "Headless Extraction Failed"
            },
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = state.message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }

    if (isAuthRequired) {
        Button(
            onClick = { onOpenInBrowser(state.url) },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primaryAction,
                contentColor = colors.onPrimaryAction,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Login Required -> Open in Grab'em Browser")
        }
    } else if (!isDrm) {
        Button(
            onClick = { onOpenInBrowser(state.url) },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primaryAction,
                contentColor = colors.onPrimaryAction,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
        ) {
            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Try Traffic Sniffer (Open in Browser)")
        }

        if (state.isCobaltConfigured) {
            OutlinedButton(
                onClick = { onTryCobaltFallback(state.url) },
                border = BorderStroke(1.dp, colors.borderFocus),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Text("Try Self-Hosted Cobalt Fallback", color = colors.textPrimary)
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(GrabemSpacing.sm),
    ) {
        OutlinedButton(
            onClick = onDismiss,
            border = BorderStroke(1.dp, colors.borderGraphite),
            shape = CircleShape,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
        ) {
            Text("Dismiss", color = colors.textSecondary)
        }
        if (!isDrm) {
            OutlinedButton(
                onClick = onRetryProbe,
                border = BorderStroke(1.dp, colors.borderFocus),
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = GrabemSpacing.touchTargetMin),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Retry Probe", color = colors.textPrimary)
            }
        }
    }
}
