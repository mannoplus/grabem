package com.grabem.feature.browser.adblock

import android.webkit.WebView

/**
 * Layer 2 Cosmetic Ad-Hiding CSS Engine.
 * Injects a compact, idempotent `<style data-grabem-cosmetic="1">` block on `onPageCommitVisible`
 * and SPA transitions to collapse ad containers, sticky banners, floating promo overlays, and
 * anti-adblock backdrops while preserving True OLED Dark Mode contrast and HTML5 `<video>` nodes.
 */
object CosmeticFilterInjector {

    private const val STYLE_TAG_ID = "grabem-cosmetic-shield"

    private val COSMETIC_CSS = """
        ins.adsbygoogle,
        .adsbygoogle,
        [id^="google_ads_iframe"],
        [id^="div-gpt-ad"],
        [data-ad-slot],
        [data-ad-unit],
        [data-google-query-id],
        .ad-banner,
        .ad-container,
        .ad-wrapper,
        .ad-slot,
        .ad-overlay,
        .sticky-ad,
        .sticky-banner-ad,
        .floating-ad,
        .promo-banner-ad,
        .outbrain-widget,
        .OUTBRAIN,
        .taboola-container,
        [id^="taboola-"],
        .mgbox,
        .fc-ab-root,
        .fc-dialog-overlay,
        .adblock-modal,
        .adblock-overlay {
            display: none !important;
            visibility: hidden !important;
            height: 0 !important;
            min-height: 0 !important;
            max-height: 0 !important;
            pointer-events: none !important;
        }
    """.trimIndent().replace("\n", " ").replace(Regex("\\s+"), " ")

    fun buildInjectionScript(): String {
        val escapedCss = COSMETIC_CSS
            .replace("\\", "\\\\")
            .replace("'", "\\'")
        return """
            (function() {
                try {
                    if (!document.getElementById('$STYLE_TAG_ID')) {
                        var style = document.createElement('style');
                        style.id = '$STYLE_TAG_ID';
                        style.setAttribute('data-grabem-cosmetic', '1');
                        style.textContent = '$escapedCss';
                        (document.head || document.documentElement).appendChild(style);
                    }
                    if (document.querySelector('.fc-ab-root, .fc-dialog-overlay, .adblock-modal, .adblock-overlay')) {
                        if (document.documentElement) document.documentElement.style.overflow = 'auto';
                        if (document.body) document.body.style.overflow = 'auto';
                    }
                } catch (e) {}
            })();
        """.trimIndent()
    }

    fun injectIfEnabled(
        webView: WebView?,
        enabled: Boolean,
        isDomainWhitelisted: Boolean,
    ) {
        if (webView == null || !enabled || isDomainWhitelisted) return
        webView.evaluateJavascript(buildInjectionScript(), null)
    }
}
