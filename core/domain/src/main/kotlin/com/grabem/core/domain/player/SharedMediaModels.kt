package com.grabem.core.domain.player

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import java.util.Locale
import kotlinx.serialization.Serializable

/**
 * User-configurable behavior when sharing a media post or file into Grab'em from Android's Share Sheet.
 */
@Serializable
enum class ShareToPiPBehavior(val displayName: String, val description: String) {
    PIP_AND_AUTO_DOWNLOAD(
        displayName = "PiP + Auto-Grab",
        description = "Float immediately in PiP (or Browser fallback) and auto-save all media in the background",
    ),
    PIP_MANUAL_DOWNLOAD(
        displayName = "PiP (Manual)",
        description = "Float immediately in PiP (or Browser fallback) and save only when you tap Grab",
    ),
    BROWSER_FALLBACK_ONLY(
        displayName = "Browser Only",
        description = "Always open shared media and links directly inside Grab'em Browser",
    ),
    BOTTOM_SHEET_ONLY(
        displayName = "Format Sheet",
        description = "Show the format and carousel picker bottom sheet before grabbing",
    ),
}

/**
 * Reason why a Share-to-PiP flow handed off to Grab'em Browser.
 */
@Serializable
enum class PipFallbackReason {
    PIP_DISABLED,
    PIP_REJECTED_BY_SYSTEM,
    EXTRACTION_REQUIRES_BROWSER,
}

/**
 * A single resolved photo or video slide inside a [SharedMediaPayload].
 */
@Serializable
data class MediaSlideItem(
    val index: Int,
    val mediaType: MediaType,
    val mediaUrl: String,
    val audioUrl: String? = null,
    val thumbnailUrl: String? = null,
    val qualityLabel: String = "",
    val mimeType: String = "",
    val filename: String? = null,
    val formatId: String? = null,
    val engineUsed: EngineUsed = EngineUsed.DIRECT,
    val width: Int = 0,
    val height: Int = 0,
    val httpHeaders: Map<String, String> = emptyMap(),
)

/**
 * Unified transport payload for single videos, single photos, multi-photo carousels,
 * and mixed-media posts moving between ShareReceiverActivity, PipPlayerActivity,
 * and GrabBrowserScreen.
 */
@Serializable
data class SharedMediaPayload(
    val batchTitle: String,
    val author: String? = null,
    val platform: Platform = Platform.GENERIC,
    val sourceUrl: String,
    val isCarousel: Boolean = false,
    val slides: List<MediaSlideItem> = emptyList(),
    val initialSlideIndex: Int = 0,
    val initialPositionMs: Long = 0L,
    val existingBatchId: String? = null,
    val existingItemIds: List<String> = emptyList(),
) {
    val isMultiSlide: Boolean
        get() = slides.size > 1

    val isSingleVideo: Boolean
        get() = slides.size == 1 && slides.first().mediaType == MediaType.VIDEO

    val isSinglePhoto: Boolean
        get() = slides.size == 1 && slides.first().mediaType == MediaType.IMAGE

    fun slideAt(index: Int): MediaSlideItem? =
        if (slides.isEmpty()) null else slides[index.coerceIn(0, slides.lastIndex)]
}

private val POSTER_FILENAME_HINTS = listOf("cover", "thumb", "poster", "preview", "_p.")

/**
 * Drops cover/poster images that extractors attach alongside a video for the same post
 * (gallery-dl and OpenGraph probes can emit the video cover JPG as a separate IMAGE item).
 *
 * Without this filter a single video grab writes the poster into `Pictures/GrabEm` as a stray
 * gallery entry next to the real video. Filtering only happens when the slide set still contains
 * a video, so image-only carousels are never touched.
 */
fun List<MediaSlideItem>.withoutVideoPosters(): List<MediaSlideItem> {
    if (none { it.mediaType == MediaType.VIDEO }) return this
    val videoThumbnails = filter { it.mediaType == MediaType.VIDEO }
        .mapNotNull { it.thumbnailUrl?.substringBefore('?')?.takeIf(String::isNotBlank) }
        .toSet()
    val filtered = filterNot { slide ->
        if (slide.mediaType != MediaType.IMAGE) return@filterNot false
        val normalizedUrl = slide.mediaUrl.substringBefore('?')
        if (normalizedUrl in videoThumbnails) return@filterNot true
        val hint = (slide.filename ?: slide.mediaUrl).lowercase(Locale.US)
        POSTER_FILENAME_HINTS.any { hint.contains(it) }
    }
    return if (filtered.any { it.mediaType == MediaType.VIDEO }) filtered else this
}

/**
 * Handoff contract delivered from MainActivity to GrabBrowserScreen when PiP is unavailable,
 * rejected at runtime, or extraction requires interactive WebView login/sniffing.
 */
data class BrowserHandoffPayload(
    val targetUrl: String? = null,
    val mediaPayload: SharedMediaPayload? = null,
    val initialPositionMs: Long = 0L,
    val initialSlideIndex: Int = 0,
    val fallbackReason: PipFallbackReason? = null,
    val autoDownload: Boolean = false,
    val nonce: Long = System.nanoTime(),
)
