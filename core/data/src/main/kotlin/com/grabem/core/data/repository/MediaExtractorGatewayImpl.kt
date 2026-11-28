package com.grabem.core.data.repository

import com.grabem.core.common.IoDispatcher
import com.grabem.core.common.ShareTextParser
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaProbeError
import com.grabem.core.domain.model.MediaProbeException
import com.grabem.core.domain.model.MediaProbeFormat
import com.grabem.core.domain.model.MediaProbeItem
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.MediaExtractorGateway
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.util.PlatformDetector
import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.ExtractorException
import com.grabem.core.extractor.cobalt.CobaltFallbackClient
import com.grabem.core.extractor.dto.ExtractorErrorCode
import com.grabem.core.extractor.dto.ExtractorErrorDto
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ProbedFormatDto
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class MediaExtractorGatewayImpl @Inject constructor(
    private val extractorBridge: ExtractorBridge,
    private val cobaltFallbackClient: CobaltFallbackClient,
    private val cookieVaultRepository: CookieVaultRepository,
    private val preferencesRepository: UserPreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MediaExtractorGateway {

    override suspend fun probeUrl(rawUrl: String): Result<MediaProbeResult> = withContext(ioDispatcher) {
        val normalizedUrl = ShareTextParser.normalizeUrl(rawUrl)
        val platform = PlatformDetector.detectFromUrl(normalizedUrl)
        val prefs = preferencesRepository.preferences.first()

        val primaryResult = cookieVaultRepository.withDecryptedCookieFile(platform) { cookiesPath ->
            extractorBridge.probeUrl(
                rawUrl = normalizedUrl,
                cookiesPath = cookiesPath,
                sleepMinSec = prefs.sleepIntervalMinSec,
                sleepMaxSec = prefs.sleepIntervalMaxSec,
            )
        }

        primaryResult.fold(
            onSuccess = { response ->
                Result.success(response.toDomain(normalizedUrl, platform))
            },
            onFailure = { throwable ->
                val errorDto = (throwable as? ExtractorException)?.error
                val shouldTryCobalt = cobaltFallbackClient.isConfigured() &&
                    (errorDto == null || errorDto.code == ExtractorErrorCode.UNSUPPORTED_URL || errorDto.code == ExtractorErrorCode.NETWORK_ERROR)

                if (shouldTryCobalt) {
                    val cobaltResp = cobaltFallbackClient.probeFallback(normalizedUrl)
                    if (cobaltResp.ok) {
                        return@withContext Result.success(cobaltResp.toDomain(normalizedUrl, platform))
                    }
                }

                Result.failure(mapFailure(throwable, platform))
            },
        )
    }

    override suspend fun probeWithCobaltFallback(rawUrl: String): Result<MediaProbeResult> =
        withContext(ioDispatcher) {
            val normalizedUrl = ShareTextParser.normalizeUrl(rawUrl)
            val platform = PlatformDetector.detectFromUrl(normalizedUrl)
            if (!cobaltFallbackClient.isConfigured()) {
                return@withContext Result.failure(
                    MediaProbeException(
                        MediaProbeError(
                            code = ProbeFailureCode.UNSUPPORTED_URL,
                            message = "Self-hosted Cobalt endpoint is disabled or unconfigured in Settings.",
                            platform = platform,
                        ),
                    ),
                )
            }
            val resp = cobaltFallbackClient.probeFallback(normalizedUrl)
            if (resp.ok) {
                Result.success(resp.toDomain(normalizedUrl, platform))
            } else {
                val dto = resp.error
                Result.failure(
                    MediaProbeException(
                        dto?.toDomain(platform) ?: MediaProbeError(
                            code = ProbeFailureCode.NETWORK_ERROR,
                            message = "Cobalt fallback probe failed",
                            platform = platform,
                        ),
                    ),
                )
            }
        }

    override suspend fun getRuntimeVersions(): Result<Map<String, String>> =
        extractorBridge.getRuntimeVersions()

    private fun ProbeResponse.toDomain(
        fallbackUrl: String,
        fallbackPlatform: Platform,
    ): MediaProbeResult {
        val resolvedPlatform = runCatching { Platform.valueOf(platform.uppercase(Locale.US)) }
            .getOrDefault(fallbackPlatform)
        val resolvedEngine = runCatching { EngineUsed.valueOf(engineUsed.uppercase(Locale.US)) }
            .getOrDefault(EngineUsed.YT_DLP)

        val mappedItems = items.map { item ->
            val resolvedType = runCatching { MediaType.valueOf(item.mediaType.uppercase(Locale.US)) }
                .getOrDefault(MediaType.VIDEO)
            MediaProbeItem(
                itemIndex = item.itemIndex,
                mediaType = resolvedType,
                thumbnailUrl = item.thumbnailUrl,
                durationMs = item.durationMs,
                formats = item.formats.map { it.toDomain() },
            )
        }

        return MediaProbeResult(
            platform = resolvedPlatform,
            engineUsed = resolvedEngine,
            canonicalUrl = canonicalUrl.ifBlank { fallbackUrl },
            title = title.ifBlank { "${resolvedPlatform.displayName} Media" },
            author = author?.takeIf { it.isNotBlank() },
            thumbnailUrl = thumbnailUrl,
            isCarousel = isCarousel || mappedItems.size > 1,
            items = mappedItems,
            slideshowAudio = slideshowAudio?.toDomain(),
        )
    }

    private fun ProbedFormatDto.toDomain(): MediaProbeFormat = MediaProbeFormat(
        formatId = formatId,
        qualityLabel = qualityLabel,
        ext = ext,
        mimeType = mimeType,
        width = width,
        height = height,
        estimatedBytes = estimatedBytes,
        requiresMuxing = requiresMuxing,
        directUrl = directUrl,
    )

    private fun mapFailure(throwable: Throwable, fallbackPlatform: Platform): Throwable {
        if (throwable is MediaProbeException) return throwable
        val extError = (throwable as? ExtractorException)?.error
        if (extError != null) {
            return MediaProbeException(extError.toDomain(fallbackPlatform))
        }
        return MediaProbeException(
            MediaProbeError(
                code = ProbeFailureCode.NETWORK_ERROR,
                message = throwable.message ?: "Unable to extract stream metadata",
                platform = fallbackPlatform,
                retryable = true,
            ),
        )
    }

    private fun ExtractorErrorDto.toDomain(fallbackPlatform: Platform): MediaProbeError {
        val resolvedPlatform = runCatching { Platform.valueOf(platform.uppercase(Locale.US)) }
            .getOrDefault(fallbackPlatform)
        val mappedCode = when (code) {
            ExtractorErrorCode.AUTH_REQUIRED -> ProbeFailureCode.AUTH_REQUIRED
            ExtractorErrorCode.RATE_LIMITED -> ProbeFailureCode.RATE_LIMITED
            ExtractorErrorCode.UNSUPPORTED_URL -> ProbeFailureCode.UNSUPPORTED_URL
            ExtractorErrorCode.EXPIRED_CDN -> ProbeFailureCode.EXPIRED_CDN
            ExtractorErrorCode.GEO_BLOCKED -> ProbeFailureCode.GEO_BLOCKED
            ExtractorErrorCode.DRM_PROTECTED -> ProbeFailureCode.DRM_PROTECTED
            ExtractorErrorCode.NETWORK_ERROR -> ProbeFailureCode.NETWORK_ERROR
            ExtractorErrorCode.CANCELLED -> ProbeFailureCode.CANCELLED
        }
        return MediaProbeError(
            code = mappedCode,
            message = message,
            platform = resolvedPlatform,
            retryable = retryable,
            httpStatus = httpStatus,
        )
    }
}
