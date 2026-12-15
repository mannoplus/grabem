package com.grabem.core.extractor.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ExtractorErrorCode {
    AUTH_REQUIRED,
    RATE_LIMITED,
    UNSUPPORTED_URL,
    EXPIRED_CDN,
    GEO_BLOCKED,
    DRM_PROTECTED,
    NETWORK_ERROR,
    CANCELLED,
}

@Serializable
data class ExtractorErrorDto(
    val code: ExtractorErrorCode,
    val message: String,
    val platform: String = "GENERIC",
    val retryable: Boolean = false,
    @SerialName("http_status") val httpStatus: Int? = null,
)

@Serializable
data class ProbeRequest(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("job_id") val jobId: String,
    val url: String,
    @SerialName("engine_hint") val engineHint: String = "AUTO",
    @SerialName("cookies_path") val cookiesPath: String? = null,
    @SerialName("sleep_min_sec") val sleepMinSec: Float = 1.0f,
    @SerialName("sleep_max_sec") val sleepMaxSec: Float = 3.0f,
    @SerialName("timeout_sec") val timeoutSec: Int = 20,
    @SerialName("ota_dir") val otaDir: String? = null,
)

@Serializable
data class ProbedFormatDto(
    @SerialName("format_id") val formatId: String,
    @SerialName("quality_label") val qualityLabel: String,
    val ext: String,
    @SerialName("mime_type") val mimeType: String,
    val width: Int? = null,
    val height: Int? = null,
    @SerialName("estimated_bytes") val estimatedBytes: Long? = null,
    @SerialName("requires_muxing") val requiresMuxing: Boolean = false,
    @SerialName("direct_url") val directUrl: String? = null,
    @SerialName("expires_at_epoch_ms") val expiresAtEpochMs: Long? = null,
)

@Serializable
data class ProbedItemDto(
    @SerialName("item_index") val itemIndex: Int,
    @SerialName("media_type") val mediaType: String,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val formats: List<ProbedFormatDto> = emptyList(),
)

@Serializable
data class ProbeResponse(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val ok: Boolean,
    val platform: String = "GENERIC",
    @SerialName("engine_used") val engineUsed: String = "YT_DLP",
    @SerialName("canonical_url") val canonicalUrl: String = "",
    val title: String = "",
    val author: String? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    @SerialName("is_carousel") val isCarousel: Boolean = false,
    val items: List<ProbedItemDto> = emptyList(),
    @SerialName("slideshow_audio") val slideshowAudio: ProbedFormatDto? = null,
    val error: ExtractorErrorDto? = null,
)

@Serializable
data class ResolveDirectRequest(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("job_id") val jobId: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("engine_used") val engineUsed: String,
    @SerialName("item_index") val itemIndex: Int = 0,
    @SerialName("format_id") val formatId: String? = null,
    @SerialName("cookies_path") val cookiesPath: String? = null,
    @SerialName("ota_dir") val otaDir: String? = null,
)

@Serializable
data class ResolvedStreamDto(
    val role: String,
    val url: String,
    @SerialName("mime_type") val mimeType: String,
    val headers: Map<String, String> = emptyMap(),
    @SerialName("expires_at_epoch_ms") val expiresAtEpochMs: Long? = null,
)

@Serializable
data class ResolveDirectResponse(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val ok: Boolean,
    val streams: List<ResolvedStreamDto> = emptyList(),
    @SerialName("requires_muxing") val requiresMuxing: Boolean = false,
    @SerialName("target_ext") val targetExt: String = "mp4",
    val error: ExtractorErrorDto? = null,
)

@Serializable
data class DownloadMediaRequest(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("job_id") val jobId: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("format_id") val formatId: String? = null,
    @SerialName("output_part_path") val outputPartPath: String,
    @SerialName("cookies_path") val cookiesPath: String? = null,
    /**
     * Browser replay headers captured by the WebView sniffer. yt-dlp needs them for
     * Referer/Cookie-gated HLS manifests and signed CDN segment URLs.
     */
    @SerialName("http_headers") val httpHeaders: Map<String, String> = emptyMap(),
    @SerialName("sleep_min_sec") val sleepMinSec: Float = 1.0f,
    @SerialName("sleep_max_sec") val sleepMaxSec: Float = 3.0f,
    @SerialName("ota_dir") val otaDir: String? = null,
)

@Serializable
data class DownloadMediaResponse(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val ok: Boolean,
    @SerialName("output_path") val outputPath: String? = null,
    val error: ExtractorErrorDto? = null,
)

@Serializable
data class DownloadProgressEvent(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("job_id") val jobId: String,
    val status: String,
    @SerialName("downloaded_bytes") val downloadedBytes: Long = 0L,
    @SerialName("total_bytes") val totalBytes: Long = 0L,
    @SerialName("speed_bytes_per_sec") val speedBytesPerSec: Float = 0f,
    @SerialName("eta_seconds") val etaSeconds: Int = 0,
)
