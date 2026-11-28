package com.grabem.core.extractor.cobalt

import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.util.PlatformDetector
import com.grabem.core.extractor.dto.ExtractorErrorCode
import com.grabem.core.extractor.dto.ExtractorErrorDto
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ProbedFormatDto
import com.grabem.core.extractor.dto.ProbedItemDto
import com.grabem.core.extractor.dto.ResolveDirectResponse
import com.grabem.core.extractor.dto.ResolvedStreamDto
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Optional self-hosted Cobalt v10 fallback extractor.
 * Disabled by default; activates ONLY when configured in Settings and primary extractors fail.
 * Privacy invariant: NEVER attaches CookieVault credentials or `Cookie` headers.
 */
interface CobaltFallbackClient {
    suspend fun isConfigured(): Boolean

    suspend fun probeFallback(
        url: String,
        preferredAudioOnly: Boolean = false,
    ): ProbeResponse

    suspend fun resolveDirectFallback(
        url: String,
        preferredAudioOnly: Boolean = false,
    ): ResolveDirectResponse
}

@Serializable
data class CobaltV10Request(
    val url: String,
    val videoQuality: String = "1080",
    val audioFormat: String = "mp3",
    val downloadMode: String = "auto",
)

@Serializable
data class CobaltPickerItem(
    val type: String = "photo",
    val url: String,
    val thumb: String? = null,
)

@Serializable
data class CobaltLocalOutput(
    val type: String? = null,
    val filename: String? = null,
)

@Serializable
data class CobaltErrorBody(
    val code: String = "error.cobalt.generic",
    val context: Map<String, String> = emptyMap(),
)

@Serializable
data class CobaltV10Response(
    val status: String,
    val url: String? = null,
    val filename: String? = null,
    val picker: List<CobaltPickerItem> = emptyList(),
    val audio: String? = null,
    @SerialName("audioFilename") val audioFilename: String? = null,
    val type: String? = null,
    val tunnel: List<String> = emptyList(),
    val output: CobaltLocalOutput? = null,
    val error: CobaltErrorBody? = null,
)

@Singleton
class CobaltFallbackClientImpl @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CobaltFallbackClient {

    internal var retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS

    internal var httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(10L, TimeUnit.SECONDS)
        .readTimeout(25L, TimeUnit.SECONDS)
        .writeTimeout(10L, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun isConfigured(): Boolean = withContext(ioDispatcher) {
        val prefs = userPreferencesRepository.preferences.first()
        prefs.cobaltEnabled && isValidBaseUrl(prefs.cobaltBaseUrl)
    }

    override suspend fun probeFallback(
        url: String,
        preferredAudioOnly: Boolean,
    ): ProbeResponse = withContext(ioDispatcher) {
        val platform = PlatformDetector.detectFromUrl(url)
        val prefs = userPreferencesRepository.preferences.first()
        if (!prefs.cobaltEnabled || !isValidBaseUrl(prefs.cobaltBaseUrl)) {
            return@withContext disabledProbeResponse(url, platform.name)
        }

        val requestPayload = CobaltV10Request(
            url = url,
            videoQuality = mapVideoQuality(prefs.defaultVideoResolution),
            audioFormat = mapAudioFormat(prefs.preferredAudioFormat),
            downloadMode = if (preferredAudioOnly) "audio" else "auto",
        )

        val responseResult = executeCobaltCall(
            baseUrl = prefs.cobaltBaseUrl,
            payload = requestPayload,
        )

        val cobaltResp = responseResult.getOrElse { throwable ->
            return@withContext ProbeResponse(
                ok = false,
                platform = platform.name,
                engineUsed = ENGINE_COBALT,
                canonicalUrl = url,
                error = ExtractorErrorDto(
                    code = ExtractorErrorCode.NETWORK_ERROR,
                    message = throwable.message ?: "Cobalt instance request failed",
                    platform = platform.name,
                    retryable = true,
                ),
            )
        }

        mapToProbeResponse(
            sourceUrl = url,
            platformName = platform.name,
            preferredAudioOnly = preferredAudioOnly,
            cobalt = cobaltResp,
        )
    }

    override suspend fun resolveDirectFallback(
        url: String,
        preferredAudioOnly: Boolean,
    ): ResolveDirectResponse = withContext(ioDispatcher) {
        val platform = PlatformDetector.detectFromUrl(url)
        val prefs = userPreferencesRepository.preferences.first()
        if (!prefs.cobaltEnabled || !isValidBaseUrl(prefs.cobaltBaseUrl)) {
            return@withContext ResolveDirectResponse(
                ok = false,
                error = ExtractorErrorDto(
                    code = ExtractorErrorCode.UNSUPPORTED_URL,
                    message = "Cobalt fallback is disabled in Settings",
                    platform = platform.name,
                    retryable = false,
                ),
            )
        }

        val requestPayload = CobaltV10Request(
            url = url,
            videoQuality = mapVideoQuality(prefs.defaultVideoResolution),
            audioFormat = mapAudioFormat(prefs.preferredAudioFormat),
            downloadMode = if (preferredAudioOnly) "audio" else "auto",
        )

        val cobaltResp = executeCobaltCall(prefs.cobaltBaseUrl, requestPayload).getOrElse { throwable ->
            return@withContext ResolveDirectResponse(
                ok = false,
                error = ExtractorErrorDto(
                    code = ExtractorErrorCode.NETWORK_ERROR,
                    message = throwable.message ?: "Cobalt instance request failed",
                    platform = platform.name,
                    retryable = true,
                ),
            )
        }

        mapToResolveDirectResponse(platform.name, preferredAudioOnly, cobaltResp)
    }

    private suspend fun executeCobaltCall(
        baseUrl: String,
        payload: CobaltV10Request,
    ): Result<CobaltV10Response> {
        val endpoint = normalizeEndpoint(baseUrl)
        val bodyJson = json.encodeToString(payload)
        var lastError: Throwable? = null

        for (attempt in 0..MAX_RETRIES) {
            try {
                // Privacy invariant: build request cleanly with zero Cookie/CookieVault headers.
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Accept", APPLICATION_JSON)
                    .header("Content-Type", APPLICATION_JSON)
                    .post(bodyJson.toRequestBody(APPLICATION_JSON.toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (response.code >= 500 && attempt < MAX_RETRIES) {
                        lastError = IOException("Cobalt HTTP ${response.code}")
                    } else if (rawBody.isBlank()) {
                        return Result.failure(IOException("Empty Cobalt response (HTTP ${response.code})"))
                    } else {
                        val decoded = json.decodeFromString<CobaltV10Response>(rawBody)
                        return Result.success(decoded)
                    }
                }
            } catch (io: IOException) {
                lastError = io
            } catch (e: Exception) {
                return Result.failure(e)
            }

            if (attempt < MAX_RETRIES && retryDelayMs > 0L) {
                delay(retryDelayMs * (attempt + 1))
            }
        }
        return Result.failure(lastError ?: IOException("Cobalt request failed after retries"))
    }

    internal fun mapToProbeResponse(
        sourceUrl: String,
        platformName: String,
        preferredAudioOnly: Boolean,
        cobalt: CobaltV10Response,
    ): ProbeResponse {
        when (cobalt.status.lowercase(Locale.US)) {
            "tunnel", "redirect" -> {
                val targetUrl = cobalt.url?.takeIf { it.isNotBlank() }
                    ?: return errorProbe(
                        sourceUrl = sourceUrl,
                        platformName = platformName,
                        code = ExtractorErrorCode.NETWORK_ERROR,
                        message = "Cobalt returned ${cobalt.status} without a media URL",
                    )
                val ext = inferExtension(cobalt.filename, targetUrl, preferredAudioOnly)
                val isAudio = preferredAudioOnly || ext in AUDIO_EXTENSIONS
                val mediaType = if (isAudio) "AUDIO" else "VIDEO"
                val mimeType = mimeTypeForExt(ext, isAudio)
                return ProbeResponse(
                    ok = true,
                    platform = platformName,
                    engineUsed = ENGINE_COBALT,
                    canonicalUrl = sourceUrl,
                    title = cobalt.filename?.substringBeforeLast('.') ?: "Cobalt Media",
                    items = listOf(
                        ProbedItemDto(
                            itemIndex = 0,
                            mediaType = mediaType,
                            formats = listOf(
                                ProbedFormatDto(
                                    formatId = "cobalt_${cobalt.status}",
                                    qualityLabel = if (isAudio) ext.uppercase(Locale.US) else "Best",
                                    ext = ext,
                                    mimeType = mimeType,
                                    requiresMuxing = false,
                                    directUrl = targetUrl,
                                ),
                            ),
                        ),
                    ),
                )
            }

            "picker" -> {
                if (cobalt.picker.isEmpty()) {
                    return errorProbe(
                        sourceUrl = sourceUrl,
                        platformName = platformName,
                        code = ExtractorErrorCode.UNSUPPORTED_URL,
                        message = "Cobalt picker contained no downloadable items",
                    )
                }
                val probedItems = cobalt.picker.mapIndexed { index, item ->
                    val typeLower = item.type.lowercase(Locale.US)
                    val isVideo = typeLower == "video" || typeLower == "gif"
                    val mediaType = if (isVideo) "VIDEO" else "IMAGE"
                    val ext = if (isVideo) "mp4" else inferExtension(null, item.url, isAudio = false, defaultExt = "jpg")
                    val mime = if (isVideo) "video/mp4" else mimeTypeForExt(ext, isAudio = false)
                    ProbedItemDto(
                        itemIndex = index,
                        mediaType = mediaType,
                        thumbnailUrl = item.thumb,
                        formats = listOf(
                            ProbedFormatDto(
                                formatId = "cobalt_picker_$index",
                                qualityLabel = if (isVideo) "Original Video" else "Original",
                                ext = ext,
                                mimeType = mime,
                                directUrl = item.url,
                            ),
                        ),
                    )
                }
                val slideshowAudio = cobalt.audio?.takeIf { it.isNotBlank() }?.let { audioUrl ->
                    val audioExt = inferExtension(cobalt.audioFilename, audioUrl, isAudio = true)
                    ProbedFormatDto(
                        formatId = "cobalt_picker_audio",
                        qualityLabel = audioExt.uppercase(Locale.US),
                        ext = audioExt,
                        mimeType = mimeTypeForExt(audioExt, isAudio = true),
                        directUrl = audioUrl,
                    )
                }
                return ProbeResponse(
                    ok = true,
                    platform = platformName,
                    engineUsed = ENGINE_COBALT,
                    canonicalUrl = sourceUrl,
                    title = cobalt.audioFilename?.substringBeforeLast('.') ?: "Cobalt Carousel (${probedItems.size})",
                    thumbnailUrl = cobalt.picker.firstOrNull()?.thumb,
                    isCarousel = probedItems.size > 1,
                    items = probedItems,
                    slideshowAudio = slideshowAudio,
                )
            }

            "local-processing" -> {
                if (cobalt.tunnel.isEmpty()) {
                    return errorProbe(
                        sourceUrl = sourceUrl,
                        platformName = platformName,
                        code = ExtractorErrorCode.NETWORK_ERROR,
                        message = "Cobalt local-processing returned empty stream list",
                    )
                }
                val mergeRequired = cobalt.type.equals("merge", ignoreCase = true) || cobalt.tunnel.size > 1
                val outMime = cobalt.output?.type ?: if (cobalt.type == "audio") "audio/mp4" else "video/mp4"
                val outExt = cobalt.output?.filename?.substringAfterLast('.', "")
                    ?.takeIf { it.isNotBlank() }
                    ?: if (outMime.startsWith("audio/")) "m4a" else "mp4"
                return ProbeResponse(
                    ok = true,
                    platform = platformName,
                    engineUsed = ENGINE_COBALT,
                    canonicalUrl = sourceUrl,
                    title = cobalt.output?.filename?.substringBeforeLast('.') ?: "Cobalt Stream",
                    items = listOf(
                        ProbedItemDto(
                            itemIndex = 0,
                            mediaType = if (outMime.startsWith("audio/")) "AUDIO" else "VIDEO",
                            formats = listOf(
                                ProbedFormatDto(
                                    formatId = "cobalt_local_${cobalt.type ?: "merge"}",
                                    qualityLabel = if (mergeRequired) "Split AV (Merge)" else "Stream",
                                    ext = outExt,
                                    mimeType = outMime,
                                    requiresMuxing = mergeRequired,
                                    directUrl = cobalt.tunnel.first(),
                                ),
                            ),
                        ),
                    ),
                )
            }

            "error" -> {
                val rawCode = cobalt.error?.code.orEmpty()
                val mapped = mapCobaltErrorCode(rawCode)
                return errorProbe(
                    sourceUrl = sourceUrl,
                    platformName = platformName,
                    code = mapped,
                    message = "Cobalt error: $rawCode",
                    retryable = mapped == ExtractorErrorCode.RATE_LIMITED || mapped == ExtractorErrorCode.NETWORK_ERROR,
                )
            }

            else -> return errorProbe(
                sourceUrl = sourceUrl,
                platformName = platformName,
                code = ExtractorErrorCode.UNSUPPORTED_URL,
                message = "Unsupported Cobalt response status: ${cobalt.status}",
            )
        }
    }

    internal fun mapToResolveDirectResponse(
        platformName: String,
        preferredAudioOnly: Boolean,
        cobalt: CobaltV10Response,
    ): ResolveDirectResponse = when (cobalt.status.lowercase(Locale.US)) {
        "tunnel", "redirect" -> {
            val targetUrl = cobalt.url?.takeIf { it.isNotBlank() }
            if (targetUrl == null) {
                ResolveDirectResponse(
                    ok = false,
                    error = ExtractorErrorDto(ExtractorErrorCode.NETWORK_ERROR, "Missing URL in Cobalt response", platformName),
                )
            } else {
                val ext = inferExtension(cobalt.filename, targetUrl, preferredAudioOnly)
                val isAudio = preferredAudioOnly || ext in AUDIO_EXTENSIONS
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto(
                            role = if (isAudio) "audio" else "video",
                            url = targetUrl,
                            mimeType = mimeTypeForExt(ext, isAudio),
                        ),
                    ),
                    requiresMuxing = false,
                    targetExt = ext,
                )
            }
        }

        "local-processing" -> {
            val streams = cobalt.tunnel.mapIndexed { index, streamUrl ->
                val role = when {
                    cobalt.tunnel.size == 1 && cobalt.type == "audio" -> "audio"
                    index == 0 -> "video"
                    else -> "audio"
                }
                val mime = if (role == "audio") "audio/mp4" else "video/mp4"
                ResolvedStreamDto(role = role, url = streamUrl, mimeType = mime)
            }
            if (streams.isEmpty()) {
                ResolveDirectResponse(
                    ok = false,
                    error = ExtractorErrorDto(ExtractorErrorCode.NETWORK_ERROR, "Empty Cobalt tunnel array", platformName),
                )
            } else {
                val outExt = cobalt.output?.filename?.substringAfterLast('.', "")
                    ?.takeIf { it.isNotBlank() } ?: "mp4"
                ResolveDirectResponse(
                    ok = true,
                    streams = streams,
                    requiresMuxing = streams.size > 1 || cobalt.type.equals("merge", ignoreCase = true),
                    targetExt = outExt,
                )
            }
        }

        "picker" -> {
            val first = cobalt.picker.firstOrNull()
            if (first == null) {
                ResolveDirectResponse(
                    ok = false,
                    error = ExtractorErrorDto(ExtractorErrorCode.UNSUPPORTED_URL, "Empty Cobalt picker", platformName),
                )
            } else {
                val isVideo = first.type.equals("video", ignoreCase = true) || first.type.equals("gif", ignoreCase = true)
                val ext = if (isVideo) "mp4" else "jpg"
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto(
                            role = if (isVideo) "video" else "image",
                            url = first.url,
                            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
                        ),
                    ),
                    requiresMuxing = false,
                    targetExt = ext,
                )
            }
        }

        "error" -> {
            val rawCode = cobalt.error?.code.orEmpty()
            val mapped = mapCobaltErrorCode(rawCode)
            ResolveDirectResponse(
                ok = false,
                error = ExtractorErrorDto(
                    code = mapped,
                    message = "Cobalt error: $rawCode",
                    platform = platformName,
                    retryable = mapped == ExtractorErrorCode.RATE_LIMITED,
                ),
            )
        }

        else -> ResolveDirectResponse(
            ok = false,
            error = ExtractorErrorDto(ExtractorErrorCode.UNSUPPORTED_URL, "Unknown Cobalt status ${cobalt.status}", platformName),
        )
    }

    private fun disabledProbeResponse(url: String, platformName: String): ProbeResponse =
        errorProbe(
            sourceUrl = url,
            platformName = platformName,
            code = ExtractorErrorCode.UNSUPPORTED_URL,
            message = "Cobalt fallback is disabled in Settings",
            retryable = false,
        )

    private fun errorProbe(
        sourceUrl: String,
        platformName: String,
        code: ExtractorErrorCode,
        message: String,
        retryable: Boolean = false,
    ): ProbeResponse = ProbeResponse(
        ok = false,
        platform = platformName,
        engineUsed = ENGINE_COBALT,
        canonicalUrl = sourceUrl,
        error = ExtractorErrorDto(
            code = code,
            message = message,
            platform = platformName,
            retryable = retryable,
        ),
    )

    internal fun isValidBaseUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US)
        return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
    }

    private fun normalizeEndpoint(baseUrl: String): String =
        "${baseUrl.trim().trimEnd('/')}/"

    private fun mapCobaltErrorCode(rawCode: String): ExtractorErrorCode {
        val lower = rawCode.lowercase(Locale.US)
        return when {
            "rate" in lower || "limit" in lower -> ExtractorErrorCode.RATE_LIMITED
            "auth" in lower || "private" in lower || "login" in lower -> ExtractorErrorCode.AUTH_REQUIRED
            "region" in lower || "geo" in lower -> ExtractorErrorCode.GEO_BLOCKED
            "drm" in lower -> ExtractorErrorCode.DRM_PROTECTED
            "unsupported" in lower || "link" in lower || "fetch.empty" in lower || "invalid" in lower ->
                ExtractorErrorCode.UNSUPPORTED_URL
            else -> ExtractorErrorCode.NETWORK_ERROR
        }
    }

    private fun mapVideoQuality(pref: String): String = when {
        pref.contains("2160") || pref.contains("4k", ignoreCase = true) -> "2160"
        pref.contains("1440") -> "1440"
        pref.contains("1080") -> "1080"
        pref.contains("720") -> "720"
        pref.contains("480") -> "480"
        pref.contains("360") -> "360"
        else -> "1080"
    }

    private fun mapAudioFormat(pref: String): String = when (pref.lowercase(Locale.US)) {
        "mp3", "ogg", "opus", "wav", "best" -> pref.lowercase(Locale.US)
        "m4a" -> "best"
        else -> "mp3"
    }

    private fun inferExtension(
        filename: String?,
        url: String,
        isAudio: Boolean,
        defaultExt: String = if (isAudio) "mp3" else "mp4",
    ): String {
        val fromName = filename?.substringAfterLast('.', "")?.lowercase(Locale.US)
            ?.takeIf { it in KNOWN_EXTENSIONS }
        if (fromName != null) return fromName

        val fromPath = runCatching { URI(url).path }.getOrNull()
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.US)
            ?.takeIf { it in KNOWN_EXTENSIONS }
        return fromPath ?: defaultExt
    }

    private fun mimeTypeForExt(ext: String, isAudio: Boolean): String = when (ext.lowercase(Locale.US)) {
        "mp4", "m4v" -> if (isAudio) "audio/mp4" else "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> if (isAudio) "audio/mpeg" else "video/mp4"
    }

    private companion object {
        const val ENGINE_COBALT = "COBALT"
        const val APPLICATION_JSON = "application/json"
        const val MAX_RETRIES = 2
        const val DEFAULT_RETRY_DELAY_MS = 400L
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "opus", "ogg", "wav")
        val KNOWN_EXTENSIONS = setOf("mp4", "m4v", "webm", "mp3", "m4a", "aac", "opus", "ogg", "wav", "jpg", "jpeg", "png", "webp")
    }
}
