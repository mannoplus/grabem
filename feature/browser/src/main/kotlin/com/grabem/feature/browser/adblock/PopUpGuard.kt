package com.grabem.feature.browser.adblock

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

sealed interface PopUpGuardDecision {
    data object Allow : PopUpGuardDecision
    data class Block(val reason: String, val targetUrl: String?) : PopUpGuardDecision
}

sealed interface SafeNavigationDecision {
    data object AllowInWebView : SafeNavigationDecision
    data class LoadFallbackUrl(val fallbackUrl: String) : SafeNavigationDecision
    data class BlockUnsupportedScheme(val scheme: String, val reason: String) : SafeNavigationDecision
}

/**
 * Layer 3 Pop-Up, New-Tab & Redirect Hijack Guard.
 * Pure-Kotlin decision engine invoked by `WebChromeClient.onCreateWindow` and
 * `WebViewClient.shouldOverrideUrlLoading`.
 */
object PopUpGuard {

    private val BLOCKED_HIJACK_SCHEMES = setOf(
        "intent",
        "market",
        "tel",
        "sms",
        "smsto",
        "mms",
        "whatsapp",
        "tg",
        "amzn",
        "play",
    )

    private val LEGITIMATE_OAUTH_HOST_SUFFIXES = listOf(
        "accounts.google.com",
        "appleid.apple.com",
        "facebook.com",
        "instagram.com",
        "threads.net",
        "threads.com",
        "x.com",
        "twitter.com",
        "tiktok.com",
        "reddit.com",
        "bsky.app",
        "bsky.social",
        "access.line.me",
        "line.me",
        "discord.com",
    )

    /**
     * Always-on safe WebView URL scheme & `intent://` guard.
     * Prevents `ERR_UNKNOWN_URL_SCHEME` on app-specific schemes (`barcelona://`, `instagram://`,
     * `market://`, `tel:`, etc.) and only follows `intent://` `S.browser_fallback_url` when its
     * decoded scheme is `http` or `https`.
     */
    fun evaluateSafeWebViewNavigation(targetUrl: String): SafeNavigationDecision {
        val trimmed = targetUrl.trim()
        if (trimmed.isEmpty()) return SafeNavigationDecision.AllowInWebView
        if (trimmed.equals("about:blank", ignoreCase = true)) return SafeNavigationDecision.AllowInWebView

        val schemeEnd = trimmed.indexOf(':')
        if (schemeEnd <= 0) {
            return SafeNavigationDecision.AllowInWebView
        }
        val scheme = trimmed.substring(0, schemeEnd).lowercase(Locale.US)
        if (scheme == "http" || scheme == "https") {
            return SafeNavigationDecision.AllowInWebView
        }
        if (scheme == "intent") {
            val fallback = extractSafeIntentFallbackUrl(trimmed)
            return if (fallback != null) {
                SafeNavigationDecision.LoadFallbackUrl(fallback)
            } else {
                SafeNavigationDecision.BlockUnsupportedScheme(
                    scheme = "intent",
                    reason = "Blocked external intent:// link without safe http(s) fallback",
                )
            }
        }
        return SafeNavigationDecision.BlockUnsupportedScheme(
            scheme = scheme,
            reason = "Blocked unsupported $scheme:// scheme in WebView",
        )
    }

    internal fun extractSafeIntentFallbackUrl(intentUrl: String): String? {
        val fragmentIdx = intentUrl.indexOf("#Intent;", ignoreCase = true)
        if (fragmentIdx < 0) return null
        val params = intentUrl.substring(fragmentIdx + "#Intent;".length)
        val fallbackEntry = params.split(';')
            .firstOrNull { it.startsWith("S.browser_fallback_url=", ignoreCase = true) }
            ?: return null
        val rawValue = fallbackEntry.substringAfter('=')
        if (rawValue.isBlank()) return null
        val decoded = runCatching {
            URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
        }.getOrNull()?.trim() ?: return null
        val uri = runCatching { URI(decoded) }.getOrNull() ?: return null
        val fallbackScheme = uri.scheme?.lowercase(Locale.US)
        return if ((fallbackScheme == "http" || fallbackScheme == "https") && !uri.host.isNullOrBlank()) {
            decoded
        } else {
            null
        }
    }

    fun evaluateCreateWindow(
        targetUrl: String?,
        pageHost: String,
        isUserGesture: Boolean,
        popupBlockerEnabled: Boolean,
        isPageWhitelisted: Boolean,
        isPopupDomainCheck: (String) -> Boolean,
    ): PopUpGuardDecision {
        if (!popupBlockerEnabled || isPageWhitelisted) return PopUpGuardDecision.Allow

        if (!isUserGesture) {
            return PopUpGuardDecision.Block(
                reason = "Blocked scripted pop-up without user gesture",
                targetUrl = targetUrl,
            )
        }

        if (!targetUrl.isNullOrBlank()) {
            val uri = runCatching { URI(targetUrl) }.getOrNull()
            val scheme = uri?.scheme?.lowercase(Locale.US).orEmpty()
            if (scheme in BLOCKED_HIJACK_SCHEMES) {
                return PopUpGuardDecision.Block(
                    reason = "Blocked deceptive $scheme:// pop-up redirect",
                    targetUrl = targetUrl,
                )
            }
            val host = AdBlockEngine.normalizeHost(uri?.host.orEmpty())
            if (host.isNotBlank() && isPopupDomainCheck(host)) {
                return PopUpGuardDecision.Block(
                    reason = "Blocked pop-under ad host ($host)",
                    targetUrl = targetUrl,
                )
            }
        }

        return PopUpGuardDecision.Allow
    }

    fun evaluateNavigationRedirect(
        targetUrl: String,
        pageHost: String,
        hasGesture: Boolean,
        popupBlockerEnabled: Boolean,
        isPageWhitelisted: Boolean,
        isPopupDomainCheck: (String) -> Boolean,
    ): PopUpGuardDecision {
        if (!popupBlockerEnabled || isPageWhitelisted) return PopUpGuardDecision.Allow
        if (targetUrl.isBlank()) return PopUpGuardDecision.Allow

        val uri = runCatching { URI(targetUrl) }.getOrNull() ?: return PopUpGuardDecision.Allow
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()

        // 1. Block deceptive external app/store hijack schemes (`intent://`, `market://`, `tel://`, etc.)
        if (scheme in BLOCKED_HIJACK_SCHEMES) {
            return PopUpGuardDecision.Block(
                reason = "Blocked external $scheme:// hijack redirect",
                targetUrl = targetUrl,
            )
        }

        if (scheme != "http" && scheme != "https") {
            return PopUpGuardDecision.Allow
        }

        val targetHost = AdBlockEngine.normalizeHost(uri.host.orEmpty())
        val currentHost = AdBlockEngine.normalizeHost(pageHost)
        if (targetHost.isBlank()) return PopUpGuardDecision.Allow

        // 2. Always allow same-site navigation or legitimate social/OAuth login redirects
        if (isSameSite(currentHost, targetHost) || isLegitimateOAuthHost(targetHost)) {
            return PopUpGuardDecision.Allow
        }

        // 3. Block known ad-network pop-under / bounce-chain redirect hosts
        if (isPopupDomainCheck(targetHost)) {
            return PopUpGuardDecision.Block(
                reason = "Blocked ad redirect chain to $targetHost",
                targetUrl = targetUrl,
            )
        }

        // 4. Block unrequested off-domain hijack redirects with suspicious click/redirect paths
        val lowerPath = uri.rawPath.orEmpty().lowercase(Locale.US)
        if (!hasGesture && (lowerPath.contains("/afu.php") || lowerPath.contains("/popunder") || lowerPath.contains("/click.php"))) {
            return PopUpGuardDecision.Block(
                reason = "Blocked unrequested ad bounce redirect",
                targetUrl = targetUrl,
            )
        }

        return PopUpGuardDecision.Allow
    }

    fun isLegitimateOAuthHost(host: String): Boolean {
        val clean = AdBlockEngine.normalizeHost(host)
        return LEGITIMATE_OAUTH_HOST_SUFFIXES.any { suffix ->
            clean == suffix || clean.endsWith(".$suffix")
        }
    }

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        if (hostA.isBlank() || hostB.isBlank()) return false
        if (hostA == hostB) return true
        val rootA = registrableSuffix(hostA)
        val rootB = registrableSuffix(hostB)
        return rootA.isNotBlank() && rootA == rootB
    }

    private fun registrableSuffix(host: String): String {
        val parts = host.split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts.last()}" else host
    }
}
