package com.grabem.feature.browser.cookie

import android.webkit.CookieManager
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.util.PlatformCookieRegistry
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges Android WebView's [CookieManager] to [CookieVaultRepository] across known platform domains.
 */
@Singleton
class WebViewCookieBridge @Inject constructor(
    private val cookieVaultRepository: CookieVaultRepository,
) {
    suspend fun syncFromWebView(
        platform: Platform,
        activeUrl: String? = null,
    ): Result<PlatformSession> {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()

        val queryUrls = buildList {
            PlatformCookieRegistry.specFor(platform)?.queryUrls?.let(::addAll)
            if (!activeUrl.isNullOrBlank() && activeUrl.startsWith("http")) {
                add(activeUrl)
            }
        }.distinct()

        val collected = LinkedHashMap<String, String>()
        queryUrls.forEach { url ->
            val rawCookie = runCatching { cookieManager.getCookie(url) }.getOrNull()
            if (!rawCookie.isNullOrBlank()) {
                collected[url] = rawCookie
            }
        }

        return cookieVaultRepository.syncWebViewCookies(platform, collected)
    }

    suspend fun clearSessionAndWebViewCookies(platform: Platform): Result<Unit> {
        // Note: Android CookieManager doesn't offer per-domain removal natively; clearing encrypted
        // vault credentials revokes python extractor access immediately, while users can purge all
        // browser cookies if desired from Settings.
        return cookieVaultRepository.clearSession(platform)
    }
}
