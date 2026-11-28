package com.grabem.feature.browser.sniffer

import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.SniffedMedia
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Stateful, non-blocking network request classifier that detects downloadable video, audio,
 * HLS manifests, and high-res images intercepted from WebView traffic.
 */
@Singleton
class MediaTrafficSniffer @Inject constructor() {

    private val _sniffedMedia = MutableStateFlow<List<SniffedMedia>>(emptyList())
    val sniffedMedia: StateFlow<List<SniffedMedia>> = _sniffedMedia.asStateFlow()

    @Volatile
    private var activePageOriginKey: String = ""

    fun resetForPage(pageUrl: String) {
        val nextKey = normalizeOriginAndPath(pageUrl)
        if (nextKey != activePageOriginKey) {
            activePageOriginKey = nextKey
            _sniffedMedia.value = emptyList()
        }
    }

    fun clear() {
        _sniffedMedia.value = emptyList()
    }

    /**
     * Classifies an intercepted network request URL + headers (and optional MIME type hint)
     * without performing blocking I/O. Returns the newly detected [SniffedMedia] if accepted.
     */
    fun inspectRequest(
        url: String,
        pageUrl: String,
        requestHeaders: Map<String, String> = emptyMap(),
        responseMimeType: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): SniffedMedia? {
        val trimmedUrl = url.trim()
        if (!isInspectableHttpUrl(trimmedUrl)) return null
        if (isIgnoredNoiseUrl(trimmedUrl)) return null

        val match = classifyMedia(trimmedUrl, responseMimeType) ?: return null
        val isDrm = isLikelyDrmProtected(trimmedUrl)
        val capturedHeaders = captureReplayHeaders(requestHeaders, pageUrl)
        val stableId = sha256Short(trimmedUrl)
        val filenameHint = deriveFilenameHint(trimmedUrl, match.defaultExt)

        val detected = SniffedMedia(
            id = stableId,
            url = trimmedUrl,
            pageUrl = pageUrl,
            mimeType = match.mimeType,
            mediaType = match.mediaType,
            headers = capturedHeaders,
            filenameHint = filenameHint,
            isHlsManifest = match.isHlsManifest,
            isDrmProtected = isDrm,
            detectedAt = nowMs,
        )

        _sniffedMedia.update { current ->
            val existingIndex = current.indexOfFirst { it.id == stableId || it.url == trimmedUrl }
            if (existingIndex >= 0) {
                val mergedHeaders = current[existingIndex].headers + capturedHeaders
                val updated = current[existingIndex].copy(
                    headers = mergedHeaders,
                    mimeType = match.mimeType,
                    detectedAt = nowMs,
                )
                current.toMutableList().apply { set(existingIndex, updated) }
            } else {
                (listOf(detected) + current).take(MAX_TRACKED_ITEMS_PER_PAGE)
            }
        }
        return detected
    }

    internal fun classifyMedia(url: String, responseMimeType: String?): MediaClassification? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val pathLower = (uri.path ?: "").lowercase(Locale.US)
        val extension = pathLower.substringAfterLast('.', missingDelimiterValue = "")
            .substringBefore(';')
            .lowercase(Locale.US)

        // 1. Direct path extension match
        classificationFromExtension(extension)?.let { return it }

        // 2. Response / Content-Type MIME hint
        val normalizedMime = responseMimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
        if (!normalizedMime.isNullOrBlank()) {
            classificationFromMime(normalizedMime)?.let { return it }
        }

        // 3. Query-parameter media hints (e.g. X `?format=jpg`, TikTok `?mime_type=video_mp4`)
        val queryLower = (uri.rawQuery ?: "").lowercase(Locale.US)
        if (queryLower.isNotBlank()) {
            val queryParams = parseQueryParams(queryLower)
            val formatParam = queryParams["format"] ?: queryParams["ext"]
            if (formatParam != null) {
                classificationFromExtension(formatParam)?.let { return it }
            }
            val mimeParam = queryParams["mime_type"]?.replace('_', '/')
            if (mimeParam != null) {
                classificationFromMime(mimeParam)?.let { return it }
            }
        }

        // 4. Streaming playlist path fragment without extension
        if (pathLower.contains(".m3u8")) {
            return MediaClassification(MediaType.VIDEO, "application/x-mpegURL", "mp4", isHlsManifest = true)
        }

        return null
    }

    private fun classificationFromExtension(ext: String): MediaClassification? = when (ext) {
        "m3u8" -> MediaClassification(MediaType.VIDEO, "application/x-mpegURL", "mp4", isHlsManifest = true)
        "mp4", "m4v", "mov" -> MediaClassification(MediaType.VIDEO, "video/mp4", "mp4", isHlsManifest = false)
        "webm" -> MediaClassification(MediaType.VIDEO, "video/webm", "webm", isHlsManifest = false)
        "m4a", "aac" -> MediaClassification(MediaType.AUDIO, "audio/mp4", "m4a", isHlsManifest = false)
        "mp3" -> MediaClassification(MediaType.AUDIO, "audio/mpeg", "mp3", isHlsManifest = false)
        "jpg", "jpeg" -> MediaClassification(MediaType.IMAGE, "image/jpeg", "jpg", isHlsManifest = false)
        "png" -> MediaClassification(MediaType.IMAGE, "image/png", "png", isHlsManifest = false)
        "webp" -> MediaClassification(MediaType.IMAGE, "image/webp", "webp", isHlsManifest = false)
        else -> null
    }

    private fun classificationFromMime(mime: String): MediaClassification? = when {
        mime == "application/vnd.apple.mpegurl" ||
            mime == "application/x-mpegurl" ||
            mime == "audio/mpegurl" -> MediaClassification(
            mediaType = MediaType.VIDEO,
            mimeType = "application/x-mpegURL",
            defaultExt = "mp4",
            isHlsManifest = true,
        )
        mime == "video/mp4" -> MediaClassification(MediaType.VIDEO, "video/mp4", "mp4", isHlsManifest = false)
        mime == "video/webm" -> MediaClassification(MediaType.VIDEO, "video/webm", "webm", isHlsManifest = false)
        mime.startsWith("video/") -> MediaClassification(MediaType.VIDEO, mime, "mp4", isHlsManifest = false)
        mime == "audio/mpeg" -> MediaClassification(MediaType.AUDIO, "audio/mpeg", "mp3", isHlsManifest = false)
        mime == "audio/mp4" || mime == "audio/aac" -> MediaClassification(MediaType.AUDIO, mime, "m4a", isHlsManifest = false)
        mime.startsWith("audio/") -> MediaClassification(MediaType.AUDIO, mime, "m4a", isHlsManifest = false)
        mime == "image/jpeg" || mime == "image/jpg" -> MediaClassification(MediaType.IMAGE, "image/jpeg", "jpg", isHlsManifest = false)
        mime == "image/png" -> MediaClassification(MediaType.IMAGE, "image/png", "png", isHlsManifest = false)
        mime == "image/webp" -> MediaClassification(MediaType.IMAGE, "image/webp", "webp", isHlsManifest = false)
        else -> null
    }

    private fun isInspectableHttpUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    private fun isIgnoredNoiseUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (IGNORED_HOST_SUBSTRINGS.any { lower.contains(it) }) return true
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (IGNORED_PATH_EXTENSIONS.any { pathOnly.endsWith(it) }) return true
        if (IGNORED_ASSET_SUBSTRINGS.any { pathOnly.contains(it) }) return true
        // Skip small HLS media segments (.ts / .m4s) when tracking playlists (.m3u8) cleanly
        if (pathOnly.endsWith(".ts") || pathOnly.endsWith(".m4s")) return true
        return false
    }

    private fun isLikelyDrmProtected(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return DRM_INDICATORS.any { lower.contains(it) }
    }

    private fun captureReplayHeaders(
        requestHeaders: Map<String, String>,
        pageUrl: String,
    ): Map<String, String> {
        val captured = LinkedHashMap<String, String>()
        requestHeaders.forEach { (key, value) ->
            when (key.lowercase(Locale.US)) {
                "user-agent" -> if (value.isNotBlank()) captured["User-Agent"] = value
                "referer" -> if (value.isNotBlank()) captured["Referer"] = value
                "origin" -> if (value.isNotBlank()) captured["Origin"] = value
                "cookie" -> if (value.isNotBlank()) captured["Cookie"] = value
            }
        }
        if ("Referer" !in captured && isInspectableHttpUrl(pageUrl)) {
            captured["Referer"] = pageUrl
        }
        return captured
    }

    private fun deriveFilenameHint(url: String, defaultExt: String): String {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        val rawSegment = path.substringAfterLast('/', "").substringBefore('?')
        val sanitized = rawSegment.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (sanitized.isBlank() || sanitized == "_") {
            return "sniffed_${sha256Short(url)}.$defaultExt"
        }
        return if (sanitized.contains('.')) sanitized else "$sanitized.$defaultExt"
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> =
        rawQuery.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val key = pair.substring(0, idx)
                    val value = runCatching {
                        URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                    }.getOrDefault(pair.substring(idx + 1))
                    key to value
                }
            }
            .toMap()

    private fun normalizeOriginAndPath(url: String): String =
        runCatching {
            val uri = URI(url)
            "${uri.host.orEmpty()}${uri.path.orEmpty()}"
        }.getOrDefault(url)

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    internal data class MediaClassification(
        val mediaType: MediaType,
        val mimeType: String,
        val defaultExt: String,
        val isHlsManifest: Boolean,
    )

    private companion object {
        const val MAX_TRACKED_ITEMS_PER_PAGE = 40

        val IGNORED_HOST_SUBSTRINGS = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "google-analytics.com",
            "googletagmanager.com",
            "facebook.com/tr",
            "connect.facebook.net",
            "scorecardresearch.com",
        )

        val IGNORED_PATH_EXTENSIONS = listOf(
            ".js", ".mjs", ".css", ".woff", ".woff2", ".ttf", ".eot",
            ".svg", ".ico", ".json", ".xml", ".html", ".htm", ".vtt", ".srt",
        )

        val IGNORED_ASSET_SUBSTRINGS = listOf(
            "favicon",
            "spacer.gif",
            "/pixel",
            "apple-touch-icon",
            "twemoji",
            "/emoji/",
            "_normal.",
        )

        val DRM_INDICATORS = listOf(
            "widevine",
            "playready",
            "clearkey",
            "sample-aes",
            "drm_license",
            "acquirelicense",
        )
    }
}
