package com.grabem.core.domain.model

enum class ProbeFailureCode {
    AUTH_REQUIRED,
    RATE_LIMITED,
    UNSUPPORTED_URL,
    EXPIRED_CDN,
    GEO_BLOCKED,
    DRM_PROTECTED,
    NETWORK_ERROR,
    CANCELLED,
}

data class MediaProbeError(
    val code: ProbeFailureCode,
    val message: String,
    val platform: Platform = Platform.GENERIC,
    val retryable: Boolean = false,
    val httpStatus: Int? = null,
)

class MediaProbeException(val error: MediaProbeError) : Exception(error.message)

data class MediaProbeFormat(
    val formatId: String,
    val qualityLabel: String,
    val ext: String,
    val mimeType: String,
    val width: Int? = null,
    val height: Int? = null,
    val estimatedBytes: Long? = null,
    val requiresMuxing: Boolean = false,
    val directUrl: String? = null,
)

data class MediaProbeItem(
    val itemIndex: Int,
    val mediaType: MediaType,
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val formats: List<MediaProbeFormat> = emptyList(),
)

data class MediaProbeResult(
    val platform: Platform,
    val engineUsed: EngineUsed,
    val canonicalUrl: String,
    val title: String,
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val isCarousel: Boolean = false,
    val items: List<MediaProbeItem> = emptyList(),
    val slideshowAudio: MediaProbeFormat? = null,
)
