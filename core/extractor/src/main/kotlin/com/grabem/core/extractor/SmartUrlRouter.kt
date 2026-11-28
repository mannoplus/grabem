package com.grabem.core.extractor

import com.grabem.core.common.ShareTextParser
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.util.PlatformDetector
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

enum class ExtractionEngineHint {
    AUTO,
    YT_DLP,
    GALLERY_DL,
    DIRECT,
    ATPROTO,
    OPENGRAPH,
}

data class RouteDecision(
    val platform: Platform,
    val normalizedUrl: String,
    val primaryEngine: ExtractionEngineHint,
    val secondaryEngine: ExtractionEngineHint?,
    val isDiscordCdn: Boolean = false,
    val discordExpiryEpochMs: Long? = null,
    val isDiscordExpired: Boolean = false,
)

/**
 * Classifies incoming URLs across all 9 target platforms and selects the optimal extraction engine.
 */
@Singleton
class SmartUrlRouter @Inject constructor() {

    fun route(rawInput: String, nowEpochMs: Long = System.currentTimeMillis()): Result<RouteDecision> {
        val extracted = ShareTextParser.extractFirstUrl(rawInput)
            ?: return Result.failure(IllegalArgumentException("Enter a valid http(s) media URL"))

        val normalized = ShareTextParser.normalizeUrl(extracted)
        val uri = runCatching { URI(normalized) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Malformed URL"))

        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.lowercase().orEmpty()
        val platform = PlatformDetector.detectFromUrl(normalized)

        return Result.success(
            when (platform) {
                Platform.YOUTUBE -> RouteDecision(
                    platform = platform,
                    normalizedUrl = normalized,
                    primaryEngine = ExtractionEngineHint.YT_DLP,
                    secondaryEngine = null,
                )

                Platform.INSTAGRAM -> {
                    val isCollection = path.contains("/p/") || path.contains("/stories/")
                    RouteDecision(
                        platform = platform,
                        normalizedUrl = normalized,
                        primaryEngine = if (isCollection) ExtractionEngineHint.GALLERY_DL else ExtractionEngineHint.YT_DLP,
                        secondaryEngine = if (isCollection) ExtractionEngineHint.YT_DLP else ExtractionEngineHint.GALLERY_DL,
                    )
                }

                Platform.THREADS -> RouteDecision(
                    platform = platform,
                    normalizedUrl = normalized,
                    primaryEngine = ExtractionEngineHint.YT_DLP,
                    secondaryEngine = ExtractionEngineHint.OPENGRAPH,
                )

                Platform.X -> {
                    val isPhotoPost = path.contains("/photo/")
                    RouteDecision(
                        platform = platform,
                        normalizedUrl = normalized,
                        primaryEngine = if (isPhotoPost) ExtractionEngineHint.GALLERY_DL else ExtractionEngineHint.YT_DLP,
                        secondaryEngine = if (isPhotoPost) ExtractionEngineHint.YT_DLP else ExtractionEngineHint.GALLERY_DL,
                    )
                }

                Platform.TIKTOK -> {
                    val isPhotoMode = path.contains("/photo/")
                    RouteDecision(
                        platform = platform,
                        normalizedUrl = normalized,
                        primaryEngine = if (isPhotoMode) ExtractionEngineHint.GALLERY_DL else ExtractionEngineHint.YT_DLP,
                        secondaryEngine = if (isPhotoMode) ExtractionEngineHint.YT_DLP else ExtractionEngineHint.GALLERY_DL,
                    )
                }

                Platform.REDDIT -> {
                    val isGalleryOrImage = host == "i.redd.it" || path.contains("/gallery/")
                    RouteDecision(
                        platform = platform,
                        normalizedUrl = normalized,
                        primaryEngine = if (isGalleryOrImage) ExtractionEngineHint.GALLERY_DL else ExtractionEngineHint.YT_DLP,
                        secondaryEngine = if (isGalleryOrImage) ExtractionEngineHint.YT_DLP else ExtractionEngineHint.GALLERY_DL,
                    )
                }

                Platform.BLUESKY -> RouteDecision(
                    platform = platform,
                    normalizedUrl = normalized,
                    primaryEngine = ExtractionEngineHint.ATPROTO,
                    secondaryEngine = ExtractionEngineHint.YT_DLP,
                )

                Platform.DISCORD -> {
                    val isCdn = PlatformDetector.matchesDomain(host, "cdn.discordapp.com") ||
                        PlatformDetector.matchesDomain(host, "media.discordapp.net")
                    val expiryMs = if (isCdn) parseDiscordExpiryMs(uri.rawQuery) else null
                    val expired = expiryMs != null && nowEpochMs >= expiryMs
                    RouteDecision(
                        platform = platform,
                        normalizedUrl = normalized,
                        primaryEngine = if (isCdn) ExtractionEngineHint.DIRECT else ExtractionEngineHint.OPENGRAPH,
                        secondaryEngine = ExtractionEngineHint.OPENGRAPH,
                        isDiscordCdn = isCdn,
                        discordExpiryEpochMs = expiryMs,
                        isDiscordExpired = expired,
                    )
                }

                Platform.LINE -> RouteDecision(
                    platform = platform,
                    normalizedUrl = normalized,
                    primaryEngine = ExtractionEngineHint.OPENGRAPH,
                    secondaryEngine = ExtractionEngineHint.YT_DLP,
                )

                Platform.GENERIC -> RouteDecision(
                    platform = platform,
                    normalizedUrl = normalized,
                    primaryEngine = ExtractionEngineHint.YT_DLP,
                    secondaryEngine = ExtractionEngineHint.OPENGRAPH,
                )
            },
        )
    }

    private fun parseDiscordExpiryMs(rawQuery: String?): Long? {
        if (rawQuery.isNullOrBlank()) return null
        val exValue = rawQuery.split("&")
            .firstOrNull { it.startsWith("ex=", ignoreCase = true) }
            ?.substringAfter("=")
            ?.takeIf { it.isNotBlank() }
            ?: return null

        return exValue.toLongOrNull(16)?.times(1000L)
    }
}
