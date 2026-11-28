package com.grabem.feature.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeWebViewRedirectTest {

    @Test
    fun `allows http and https and blocks unsupported custom app schemes unconditionally`() {
        assertEquals(
            SafeNavigationDecision.AllowInWebView,
            PopUpGuard.evaluateSafeWebViewNavigation("https://www.threads.com/@user/post/123"),
        )
        assertEquals(
            SafeNavigationDecision.AllowInWebView,
            PopUpGuard.evaluateSafeWebViewNavigation("http://example.com/video"),
        )
        assertEquals(
            SafeNavigationDecision.AllowInWebView,
            PopUpGuard.evaluateSafeWebViewNavigation("about:blank"),
        )

        for (blocked in listOf(
            "barcelona://post?id=123",
            "instagram://media?id=123",
            "market://details?id=com.example.app",
            "tel:+15551234567",
            "whatsapp://send?text=hi",
        )) {
            val decision = PopUpGuard.evaluateSafeWebViewNavigation(blocked)
            assertTrue("Expected block for $blocked", decision is SafeNavigationDecision.BlockUnsupportedScheme)
        }
    }

    @Test
    fun `extracts safe http or https browser_fallback_url from intent links and blocks unsafe ones`() {
        val safeIntent =
            "intent://post/123#Intent;scheme=barcelona;package=com.instagram.barcelona;" +
                "S.browser_fallback_url=https%3A%2F%2Fwww.threads.com%2F%40user%2Fpost%2F123;end"
        val decision = PopUpGuard.evaluateSafeWebViewNavigation(safeIntent)
        assertEquals(
            SafeNavigationDecision.LoadFallbackUrl("https://www.threads.com/@user/post/123"),
            decision,
        )

        val noFallbackIntent = "intent://post/123#Intent;scheme=barcelona;package=com.instagram.barcelona;end"
        assertTrue(
            PopUpGuard.evaluateSafeWebViewNavigation(noFallbackIntent) is SafeNavigationDecision.BlockUnsupportedScheme,
        )

        val unsafeFallbackIntent =
            "intent://x#Intent;S.browser_fallback_url=javascript%3Aalert(1);end"
        assertTrue(
            PopUpGuard.evaluateSafeWebViewNavigation(unsafeFallbackIntent) is SafeNavigationDecision.BlockUnsupportedScheme,
        )
    }
}
