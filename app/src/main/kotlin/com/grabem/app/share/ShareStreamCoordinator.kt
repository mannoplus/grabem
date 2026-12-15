package com.grabem.app.share

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaProbeFormat
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.player.MediaSlideItem
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.domain.player.withoutVideoPosters
import com.grabem.core.media.player.PipSupportStatus
import java.util.Locale

data class DirectSharedUriInput(
    val uriString: String,
    val mimeType: String,
    val displayName: String? = null,
    val width: Int = 0,
    val height: Int = 0,
)

sealed interface ShareRouteDecision {
    data class OpenPip(
        val payload: SharedMediaPayload,
        val autoDownload: Boolean,
    ) : ShareRouteDecision

    data class OpenBrowserMediaStage(
        val payload: SharedMediaPayload,
        val reason: PipFallbackReason,
        val autoDownload: Boolean,
    ) : ShareRouteDecision

    data class OpenBrowserUrl(
        val url: String,
        val reason: PipFallbackReason,
    ) : ShareRouteDecision

    data class ShowBottomSheet(
        val probe: MediaProbeResult,
    ) : ShareRouteDecision

    data class ShowError(
        val message: String,
    ) : ShareRouteDecision
}

/**
 * Pure, testable coordinator governing Share-to-PiP payload assembly and automatic fallback
 * routing across OS PiP restrictions, user preferences, and platform extraction blocks.
 */
object ShareStreamCoordinator {

    private val BROWSER_FALLBACK_FAILURE_CODES = setOf(
        ProbeFailureCode.AUTH_REQUIRED,
        ProbeFailureCode.RATE_LIMITED,
        ProbeFailureCode.UNSUPPORTED_URL,
    )

    fun buildPayloadFromProbe(
        probe: MediaProbeResult,
        preferredResolution: String = "1080p",
        httpHeaders: Map<String, String> = emptyMap(),
    ): SharedMediaPayload? {
        val slides = probe.items.mapIndexedNotNull { listIndex, item ->
            val chosenFormat = selectBestFormat(
                formats = item.formats,
                mediaType = item.mediaType,
                preferredResolution = preferredResolution,
            )
            val resolvedUrl = chosenFormat?.directUrl
                ?.takeIf { it.isNotBlank() }
                ?: item.thumbnailUrl?.takeIf { item.mediaType == MediaType.IMAGE && it.isNotBlank() }
                ?: return@mapIndexedNotNull null

            val ext = chosenFormat?.ext?.takeIf { it.isNotBlank() }
                ?: if (item.mediaType == MediaType.VIDEO) "mp4" else "jpg"
            val mime = chosenFormat?.mimeType?.takeIf { it.isNotBlank() }
                ?: if (item.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
            val quality = chosenFormat?.qualityLabel?.takeIf { it.isNotBlank() }
                ?: buildFallbackQualityLabel(item.mediaType, chosenFormat?.width ?: 0, chosenFormat?.height ?: 0, ext)

            val slideAudioUrl = if (item.mediaType == MediaType.IMAGE) {
                probe.slideshowAudio?.directUrl?.takeIf { it.isNotBlank() }
            } else {
                null
            }

            MediaSlideItem(
                index = listIndex,
                mediaType = item.mediaType,
                mediaUrl = resolvedUrl,
                audioUrl = slideAudioUrl,
                thumbnailUrl = item.thumbnailUrl ?: probe.thumbnailUrl,
                qualityLabel = quality,
                mimeType = mime,
                filename = "${sanitizeFilename(probe.title)}_${listIndex + 1}.$ext",
                formatId = chosenFormat?.formatId,
                engineUsed = probe.engineUsed,
                width = chosenFormat?.width ?: 0,
                height = chosenFormat?.height ?: 0,
                httpHeaders = httpHeaders,
            )
        }

        if (slides.isEmpty()) return null

        val cleanedSlides = slides.withoutVideoPosters()
        if (cleanedSlides.isEmpty()) return null

        return SharedMediaPayload(
            batchTitle = probe.title.ifBlank { "${probe.platform.displayName} Media" },
            author = probe.author,
            platform = probe.platform,
            sourceUrl = probe.canonicalUrl,
            isCarousel = probe.isCarousel || cleanedSlides.size > 1,
            slides = cleanedSlides,
        )
    }

    fun buildPayloadFromDirectUris(
        uris: List<DirectSharedUriInput>,
        platform: Platform,
        timestampMs: Long = System.currentTimeMillis(),
    ): SharedMediaPayload? {
        if (uris.isEmpty()) return null
        val slides = uris.mapIndexed { index, input ->
            val mime = input.mimeType.lowercase(Locale.US)
            val mediaType = if (mime.startsWith("video/")) MediaType.VIDEO else MediaType.IMAGE
            val ext = inferExtFromMime(mime, mediaType)
            val filename = input.displayName?.takeIf { it.isNotBlank() }
                ?: "grabem_${platform.shortCode.lowercase(Locale.US)}_${timestampMs}_$index.$ext"
            MediaSlideItem(
                index = index,
                mediaType = mediaType,
                mediaUrl = input.uriString,
                thumbnailUrl = if (mediaType == MediaType.IMAGE) input.uriString else null,
                qualityLabel = if (mediaType == MediaType.VIDEO) "Shared Video" else "Shared Photo",
                mimeType = input.mimeType.ifBlank {
                    if (mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
                },
                filename = filename,
                engineUsed = EngineUsed.DIRECT,
                width = input.width,
                height = input.height,
            )
        }
        return SharedMediaPayload(
            batchTitle = if (slides.size > 1) {
                "${platform.displayName} Media (${slides.size})"
            } else {
                "${platform.displayName} Media"
            },
            platform = platform,
            sourceUrl = slides.first().mediaUrl,
            isCarousel = slides.size > 1,
            slides = slides,
        )
    }

    fun decideRouteForProbeSuccess(
        probe: MediaProbeResult,
        payload: SharedMediaPayload?,
        behavior: ShareToPiPBehavior,
        pipStatus: PipSupportStatus,
    ): ShareRouteDecision {
        if (behavior == ShareToPiPBehavior.BOTTOM_SHEET_ONLY) {
            return ShareRouteDecision.ShowBottomSheet(probe)
        }
        if (payload == null || payload.slides.isEmpty()) {
            return if (isHttpUrl(probe.canonicalUrl)) {
                ShareRouteDecision.OpenBrowserUrl(
                    url = probe.canonicalUrl,
                    reason = PipFallbackReason.EXTRACTION_REQUIRES_BROWSER,
                )
            } else {
                ShareRouteDecision.ShowError("No playable or viewable media streams found.")
            }
        }
        return decideRouteForPayload(
            payload = payload,
            behavior = behavior,
            pipStatus = pipStatus,
        )
    }

    fun decideRouteForPayload(
        payload: SharedMediaPayload,
        behavior: ShareToPiPBehavior,
        pipStatus: PipSupportStatus,
    ): ShareRouteDecision {
        if (payload.slides.isEmpty()) {
            return ShareRouteDecision.ShowError("No media items to display.")
        }
        val autoDownload = behavior == ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD
        return when {
            behavior == ShareToPiPBehavior.BROWSER_FALLBACK_ONLY -> {
                ShareRouteDecision.OpenBrowserMediaStage(
                    payload = payload,
                    reason = PipFallbackReason.PIP_DISABLED,
                    autoDownload = false,
                )
            }
            pipStatus != PipSupportStatus.Supported -> {
                ShareRouteDecision.OpenBrowserMediaStage(
                    payload = payload,
                    reason = PipFallbackReason.PIP_DISABLED,
                    autoDownload = autoDownload,
                )
            }
            else -> {
                ShareRouteDecision.OpenPip(
                    payload = payload,
                    autoDownload = autoDownload,
                )
            }
        }
    }

    fun decideRouteForProbeFailure(
        sourceUrl: String,
        failureCode: ProbeFailureCode,
        errorMessage: String,
        behavior: ShareToPiPBehavior,
    ): ShareRouteDecision {
        if (behavior != ShareToPiPBehavior.BOTTOM_SHEET_ONLY &&
            failureCode in BROWSER_FALLBACK_FAILURE_CODES &&
            isHttpUrl(sourceUrl)
        ) {
            return ShareRouteDecision.OpenBrowserUrl(
                url = sourceUrl,
                reason = PipFallbackReason.EXTRACTION_REQUIRES_BROWSER,
            )
        }
        return ShareRouteDecision.ShowError(errorMessage)
    }

    fun shouldUseFallbackNotification(isActivityInForeground: Boolean): Boolean = !isActivityInForeground

    private fun selectBestFormat(
        formats: List<MediaProbeFormat>,
        mediaType: MediaType,
        preferredResolution: String,
    ): MediaProbeFormat? {
        if (formats.isEmpty()) return null
        val directFormats = formats.filter { !it.directUrl.isNullOrBlank() }
        val pool = directFormats.ifEmpty { formats }
        if (mediaType != MediaType.VIDEO) {
            return pool.maxByOrNull { (it.width ?: 0) * (it.height ?: 0) } ?: pool.first()
        }
        val targetHeight = preferredResolution.filter { it.isDigit() }.toIntOrNull()
        if (targetHeight != null) {
            val exactOrLower = pool
                .filter { (it.height ?: 0) in 1..targetHeight }
                .maxByOrNull { it.height ?: 0 }
            if (exactOrLower != null) return exactOrLower
        }
        return pool.maxByOrNull { it.height ?: 0 } ?: pool.first()
    }

    private fun buildFallbackQualityLabel(mediaType: MediaType, width: Int, height: Int, ext: String): String {
        val upperExt = ext.uppercase(Locale.US)
        return when (mediaType) {
            MediaType.VIDEO -> if (height > 0) "${height}p $upperExt" else upperExt
            MediaType.IMAGE -> if (width > 0 && height > 0) "${width}x${height} $upperExt" else upperExt
            MediaType.AUDIO -> upperExt
        }
    }

    private fun inferExtFromMime(mime: String, mediaType: MediaType): String = when {
        mime.contains("png") -> "png"
        mime.contains("webp") -> "webp"
        mime.contains("gif") -> "gif"
        mime.contains("webm") -> "webm"
        mime.contains("quicktime") -> "mov"
        mediaType == MediaType.VIDEO -> "mp4"
        else -> "jpg"
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun sanitizeFilename(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9_-]+"""), "_")
            .trim('_')
            .take(40)
            .ifBlank { "grabem_media" }
}
