package com.grabem.feature.browser.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockResourceType
import com.grabem.core.domain.adblock.AdBlockSessionStats
import com.grabem.core.domain.adblock.AdBlockStats
import com.grabem.core.domain.adblock.AdBlockWhitelistEntry
import com.grabem.feature.browser.sniffer.MediaTrafficSniffer
import com.grabem.feature.browser.sniffer.SnifferWebViewClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AdBlockAndSnifferTest {

    private fun createEngine(repo: FakeAdBlockRepository = FakeAdBlockRepository()): AdBlockEngine {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AdBlockEngine(
            context = context,
            adBlockRepository = repo,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        engine.installSnapshot(
            AdBlockEngine.buildSnapshot(
                adDomains = listOf(
                    "doubleclick.net",
                    "googlesyndication.com",
                    "imasdk.googleapis.com",
                    "taboola.com",
                ),
                trackerDomains = listOf(
                    "google-analytics.com",
                    "connect.facebook.net",
                    "hotjar.com",
                ),
                popupDomains = listOf(
                    "popads.net",
                    "propellerads.com",
                    "onclickalgo.com",
                ),
                patternLines = listOf(
                    "AD:/vast.xml",
                    "AD:/preroll",
                    "AD:/pagead/",
                    "TRACKER:/g/collect",
                ),
            ),
        )
        return engine
    }

    @Test
    fun `domain trie blocks exact and subdomain ad hosts while never blocking legitimate social CDNs`() {
        val repo = FakeAdBlockRepository()
        val engine = createEngine(repo)

        // Exact ad host + nested subdomain
        val exact = engine.shouldBlock("https://doubleclick.net/ad.js", pageHost = "news.example.com")
        assertTrue(exact.shouldBlock)
        assertEquals(AdBlockCategory.AD, exact.category)

        val subdomain = engine.shouldBlock("https://pubads.g.doubleclick.net/gampad/ads.mp4", pageHost = "news.example.com")
        assertTrue(subdomain.shouldBlock)
        assertEquals(AdBlockCategory.AD, subdomain.category)

        // Tracker domain
        val tracker = engine.shouldBlock("https://www.google-analytics.com/analytics.js", pageHost = "news.example.com")
        assertTrue(tracker.shouldBlock)
        assertEquals(AdBlockCategory.TRACKER, tracker.category)

        // Path pattern rule on third-party host
        val vast = engine.shouldBlock("https://cdn.publisher.net/ads/vast.xml", pageHost = "news.example.com")
        assertTrue(vast.shouldBlock)
        assertEquals(AdBlockCategory.AD, vast.category)

        // False-positive safety for legitimate social media CDNs
        val safeUrls = listOf(
            "https://video.twimg.com/ext_tw_video/12345/pu/vid/1280x720/clip.mp4",
            "https://scontent.cdninstagram.com/v/t50.2886-16/reel.mp4",
            "https://v.redd.it/abc123/DASH_1080.mp4",
            "https://cdn.discordapp.com/attachments/1/2/video.mp4?ex=ffffffff",
        )
        safeUrls.forEach { url ->
            val decision = engine.shouldBlock(url, pageHost = "social.example.com", resourceType = AdBlockResourceType.MEDIA)
            assertFalse("Legitimate CDN must never be blocked: $url", decision.shouldBlock)
        }

        // Whitelisted page host bypasses filtering cleanly
        repo.pausedHosts += "news.example.com"
        val whitelisted = engine.shouldBlock("https://pubads.g.doubleclick.net/ad.js", pageHost = "news.example.com")
        assertFalse(whitelisted.shouldBlock)
    }

    @Test
    fun `popup guard blocks scripted popups, intent and market hijacks, and ad bounce chains while allowing OAuth`() {
        val engine = createEngine()
        val popupCheck: (String) -> Boolean = { host -> engine.isPopupDomain(host) }

        // Scripted pop-up without user gesture -> BLOCK
        val noGesture = PopUpGuard.evaluateCreateWindow(
            targetUrl = "https://promo.example.net/offer",
            pageHost = "video-site.example.com",
            isUserGesture = false,
            popupBlockerEnabled = true,
            isPageWhitelisted = false,
            isPopupDomainCheck = popupCheck,
        )
        assertTrue(noGesture is PopUpGuardDecision.Block)

        // Deceptive external app/store hijack redirects -> BLOCK
        listOf(
            "intent://details?id=com.spam.app#Intent;scheme=market;end",
            "market://details?id=com.spam.app",
            "tel://+18005551234",
        ).forEach { hijackUrl ->
            val res = PopUpGuard.evaluateNavigationRedirect(
                targetUrl = hijackUrl,
                pageHost = "video-site.example.com",
                hasGesture = false,
                popupBlockerEnabled = true,
                isPageWhitelisted = false,
                isPopupDomainCheck = popupCheck,
            )
            assertTrue("Expected hijack blocked: $hijackUrl", res is PopUpGuardDecision.Block)
        }

        // Known pop-under bounce domain -> BLOCK
        val bounce = PopUpGuard.evaluateNavigationRedirect(
            targetUrl = "https://go.popads.net/click?id=99",
            pageHost = "video-site.example.com",
            hasGesture = true,
            popupBlockerEnabled = true,
            isPageWhitelisted = false,
            isPopupDomainCheck = popupCheck,
        )
        assertTrue(bounce is PopUpGuardDecision.Block)

        // Legitimate OAuth & same-site navigation -> ALLOW
        val oauth = PopUpGuard.evaluateNavigationRedirect(
            targetUrl = "https://accounts.google.com/o/oauth2/v2/auth",
            pageHost = "reddit.com",
            hasGesture = true,
            popupBlockerEnabled = true,
            isPageWhitelisted = false,
            isPopupDomainCheck = popupCheck,
        )
        assertTrue(oauth is PopUpGuardDecision.Allow)

        val sameSite = PopUpGuard.evaluateNavigationRedirect(
            targetUrl = "https://m.instagram.com/accounts/login/",
            pageHost = "instagram.com",
            hasGesture = false,
            popupBlockerEnabled = true,
            isPageWhitelisted = false,
            isPopupDomainCheck = popupCheck,
        )
        assertTrue(sameSite is PopUpGuardDecision.Allow)
    }

    @Test
    fun `shouldInterceptRequest runs AdBlockEngine strictly before MediaTrafficSniffer so pre-roll ads are never sniffed`() {
        val repo = FakeAdBlockRepository()
        val engine = createEngine(repo)
        val sniffer = MediaTrafficSniffer()
        val blockedCategories = mutableListOf<AdBlockCategory>()

        val client = SnifferWebViewClient(
            sniffer = sniffer,
            adBlockEngine = engine,
            isAdBlockEnabled = { true },
            isPopupBlockerEnabled = { true },
            isCosmeticFilterEnabled = { true },
            isDomainWhitelisted = { repo.isDomainWhitelistedSync(it) },
            onBlockedRequest = { blockedCategories += it },
            onPageStartedCallback = { _, _, _ -> },
            onPageFinishedCallback = { _, _, _, _ -> },
        )

        // 1. Pre-roll video ad from doubleclick.net -> MUST be blocked with HTTP 204 and NEVER sniffed
        val adResponse = client.shouldInterceptRequest(
            view = null,
            request = fakeRequest("https://pubads.g.doubleclick.net/video/preroll_ad.mp4"),
        )
        assertNotNull("Expected HTTP 204 empty response for pre-roll ad", adResponse)
        assertEquals(204, adResponse!!.statusCode)
        assertEquals(listOf(AdBlockCategory.AD), blockedCategories)
        assertTrue("Pre-roll ad video must never enter MediaTrafficSniffer", sniffer.sniffedMedia.value.isEmpty())

        // 2. Real content stream from video.twimg.com -> MUST pass through (null) AND be sniffed
        val realResponse = client.shouldInterceptRequest(
            view = null,
            request = fakeRequest("https://video.twimg.com/ext_tw_video/999/pu/pl/master.m3u8"),
        )
        assertNull("Real stream should pass through natively to Chromium", realResponse)
        assertEquals(1, sniffer.sniffedMedia.value.size)
        assertTrue(sniffer.sniffedMedia.value.first().isHlsManifest)
    }

    private fun fakeRequest(url: String, mainFrame: Boolean = false): WebResourceRequest =
        object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse(url)
            override fun isForMainFrame(): Boolean = mainFrame
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf(
                "User-Agent" to "GrabemTest/1.1",
            )
        }

    private class FakeAdBlockRepository : AdBlockRepository {
        val pausedHosts = mutableSetOf<String>()
        private val session = MutableStateFlow(AdBlockSessionStats())

        override fun observeWhitelist(): Flow<List<AdBlockWhitelistEntry>> = MutableStateFlow(emptyList())
        override fun observeTodayStats(): Flow<AdBlockStats> = MutableStateFlow(AdBlockStats("2026-11-28"))
        override fun observeTotalStats(): Flow<AdBlockStats> = MutableStateFlow(AdBlockStats("ALL"))
        override fun observeSessionStats(): Flow<AdBlockSessionStats> = session
        override fun isDomainWhitelistedSync(domain: String): Boolean =
            AdBlockEngine.normalizeHost(domain) in pausedHosts
        override suspend fun isDomainWhitelisted(domain: String): Boolean = isDomainWhitelistedSync(domain)
        override suspend fun setDomainPaused(domain: String, paused: Boolean) {
            if (paused) pausedHosts += AdBlockEngine.normalizeHost(domain)
            else pausedHosts -= AdBlockEngine.normalizeHost(domain)
        }
        override suspend fun removeWhitelistDomain(domain: String) {
            pausedHosts -= AdBlockEngine.normalizeHost(domain)
        }
        override fun recordBlocked(category: AdBlockCategory) = Unit
        override suspend fun resetStats() = Unit
    }
}
