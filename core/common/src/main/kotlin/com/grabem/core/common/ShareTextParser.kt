package com.grabem.core.common

import java.net.URI

/**
 * Extracts and normalizes URLs from noisy Android Share-sheet payloads
 * (e.g. TikTok/X captions containing promotional text + links).
 */
object ShareTextParser {
    private val urlRegex = Regex("""https?://[^\s<>"{}|\\^`\[\]]+""", RegexOption.IGNORE_CASE)
    private val trailingPunctuation = charArrayOf('.', ',', '!', '?', ';', ':', ')', ']', '"', '\'')

    private val trackingParams = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "igsh", "igshid", "si", "s", "t", "fbclid", "gclid", "ref", "ref_src",
    )

    fun extractFirstUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = urlRegex.find(rawText) ?: return null
        val cleaned = match.value.trimEnd(*trailingPunctuation)
        return runCatching {
            val uri = URI(cleaned)
            val scheme = uri.scheme?.lowercase()
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) cleaned else null
        }.getOrNull()
    }

    fun normalizeUrl(rawUrl: String): String {
        val extracted = extractFirstUrl(rawUrl) ?: return rawUrl.trim()
        return runCatching {
            val uri = URI(extracted)
            val host = uri.host?.lowercase().orEmpty()
            val query = uri.rawQuery ?: return@runCatching extracted

            // Preserve all Discord CDN signature parameters (ex, is, hm)
            if (host.contains("discordapp.com") || host.contains("discordapp.net")) {
                return@runCatching extracted
            }

            val keptPairs = query.split("&")
                .filter { it.isNotBlank() }
                .filter { pair ->
                    val key = pair.substringBefore("=").lowercase()
                    key !in trackingParams
                }

            val rebuiltQuery = if (keptPairs.isEmpty()) null else keptPairs.joinToString("&")
            URI(
                uri.scheme,
                uri.userInfo,
                uri.host,
                uri.port,
                uri.path,
                rebuiltQuery,
                uri.fragment,
            ).toASCIIString()
        }.getOrDefault(extracted)
    }
}
