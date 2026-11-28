package com.grabem.feature.browser.sniffer

import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockResourceType
import com.grabem.feature.browser.adblock.AdBlockEngine
import com.grabem.feature.browser.adblock.CosmeticFilterInjector
import com.grabem.feature.browser.adblock.PopUpGuard
import com.grabem.feature.browser.adblock.PopUpGuardDecision
import com.grabem.feature.browser.adblock.SafeNavigationDecision
import java.io.ByteArrayInputStream
import java.net.URI

/**
 * Custom [WebViewClient] coordinating all 3 Ad/Pop-Up Blocker layers strictly ahead of
 * [MediaTrafficSniffer]:
 * 1) Layer 1 ([AdBlockEngine]): runs FIRST in [shouldInterceptRequest]; blocked requests return an
 *    empty HTTP 204 response and NEVER reach [MediaTrafficSniffer] (preventing pre-roll ad grabs).
 * 2) Layer 2 ([CosmeticFilterInjector]): injects compact CSS on [onPageCommitVisible] & [onPageFinished].
 * 3) Layer 3 ([PopUpGuard]): blocks deceptive `intent://`, `market://`, `tel://`, and ad-bounce
 *    redirects inside [shouldOverrideUrlLoading].
 */
class SnifferWebViewClient(
    private val sniffer: MediaTrafficSniffer,
    private val adBlockEngine: AdBlockEngine? = null,
    private val isAdBlockEnabled: () -> Boolean = { true },
    private val isPopupBlockerEnabled: () -> Boolean = { true },
    private val isCosmeticFilterEnabled: () -> Boolean = { true },
    private val isDomainWhitelisted: (String) -> Boolean = { false },
    private val onBlockedRequest: (AdBlockCategory) -> Unit = {},
    private val onPopUpBlocked: (reason: String, targetUrl: String?) -> Unit = { _, _ -> },
    private val onPageStartedCallback: (url: String, canBack: Boolean, canForward: Boolean) -> Unit,
    private val onPageFinishedCallback: (url: String, title: String, canBack: Boolean, canForward: Boolean) -> Unit,
    private val onMainFrameIntercepted: (url: String) -> Unit = {},
) : WebViewClient() {

    @Volatile
    private var currentPageUrl: String = ""

    @Volatile
    private var currentPageHost: String = ""

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse? {
        if (request == null) return null
        val targetUrl = request.url?.toString().orEmpty()
        if (targetUrl.isBlank()) return null

        val pageHost = currentPageHost.ifBlank { extractHost(currentPageUrl.ifBlank { targetUrl }) }
        val resourceType = if (request.isForMainFrame) {
            AdBlockResourceType.MAIN_FRAME
        } else {
            AdBlockResourceType.SUBRESOURCE
        }

        // LAYER 1: Run AdBlockEngine STRICTLY BEFORE MediaTrafficSniffer
        val engine = adBlockEngine
        if (engine != null) {
            val decision = engine.shouldBlock(
                requestUrl = targetUrl,
                pageHost = pageHost,
                resourceType = resourceType,
                adBlockEnabled = isAdBlockEnabled(),
            )
            if (decision.shouldBlock) {
                val category = decision.category ?: AdBlockCategory.AD
                onBlockedRequest(category)
                return emptyBlockedResponse(category)
            }
        }

        val headers = request.requestHeaders?.toMutableMap() ?: mutableMapOf()
        val cookieHeader = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
        if (!cookieHeader.isNullOrBlank() && headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            headers["Cookie"] = cookieHeader
        }

        sniffer.inspectRequest(
            url = targetUrl,
            pageUrl = currentPageUrl.ifBlank { targetUrl },
            requestHeaders = headers,
        )

        if (request.isForMainFrame) {
            onMainFrameIntercepted(targetUrl)
        }
        return null
    }

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean {
        val targetUrl = request?.url?.toString().orEmpty()
        if (targetUrl.isBlank()) return false

        // Always-on scheme safety guard (prevents ERR_UNKNOWN_URL_SCHEME and unsafe intent:// launches)
        when (val safeDecision = PopUpGuard.evaluateSafeWebViewNavigation(targetUrl)) {
            SafeNavigationDecision.AllowInWebView -> Unit
            is SafeNavigationDecision.LoadFallbackUrl -> {
                view?.loadUrl(safeDecision.fallbackUrl)
                return true
            }
            is SafeNavigationDecision.BlockUnsupportedScheme -> {
                if (safeDecision.scheme == "intent" || safeDecision.scheme == "market") {
                    onBlockedRequest(AdBlockCategory.POPUP)
                }
                return true
            }
        }

        val pageHost = currentPageHost.ifBlank { extractHost(currentPageUrl) }
        val decision = PopUpGuard.evaluateNavigationRedirect(
            targetUrl = targetUrl,
            pageHost = pageHost,
            hasGesture = request?.hasGesture() == true,
            popupBlockerEnabled = isPopupBlockerEnabled(),
            isPageWhitelisted = isDomainWhitelisted(pageHost),
            isPopupDomainCheck = { host -> adBlockEngine?.isPopupDomain(host) == true },
        )
        return when (decision) {
            PopUpGuardDecision.Allow -> false
            is PopUpGuardDecision.Block -> {
                onBlockedRequest(AdBlockCategory.POPUP)
                onPopUpBlocked(decision.reason, decision.targetUrl)
                true
            }
        }
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        val resolvedUrl = url.orEmpty()
        if (resolvedUrl.isNotBlank()) {
            currentPageUrl = resolvedUrl
            currentPageHost = extractHost(resolvedUrl)
            sniffer.resetForPage(resolvedUrl)
        }
        onPageStartedCallback(
            resolvedUrl,
            view?.canGoBack() == true,
            view?.canGoForward() == true,
        )
    }

    override fun onPageCommitVisible(view: WebView?, url: String?) {
        super.onPageCommitVisible(view, url)
        val host = extractHost(url.orEmpty()).ifBlank { currentPageHost }
        CosmeticFilterInjector.injectIfEnabled(
            webView = view,
            enabled = isCosmeticFilterEnabled(),
            isDomainWhitelisted = isDomainWhitelisted(host),
        )
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        val resolvedUrl = url.orEmpty()
        if (resolvedUrl.isNotBlank()) {
            currentPageUrl = resolvedUrl
            currentPageHost = extractHost(resolvedUrl)
        }
        // Idempotent SPA fallback cosmetic injection
        CosmeticFilterInjector.injectIfEnabled(
            webView = view,
            enabled = isCosmeticFilterEnabled(),
            isDomainWhitelisted = isDomainWhitelisted(currentPageHost),
        )
        onPageFinishedCallback(
            resolvedUrl,
            view?.title.orEmpty(),
            view?.canGoBack() == true,
            view?.canGoForward() == true,
        )
    }

    companion object {
        fun emptyBlockedResponse(category: AdBlockCategory): WebResourceResponse =
            WebResourceResponse(
                "text/plain",
                "utf-8",
                204,
                "No Content",
                mapOf("X-Grabem-Blocked" to category.name),
                ByteArrayInputStream(ByteArray(0)),
            )

        private fun extractHost(url: String): String =
            runCatching { URI(url).host.orEmpty() }.getOrDefault("")
    }
}
