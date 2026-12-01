package com.grabem.feature.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockSessionStats
import com.grabem.core.domain.adblock.AdBlockStats
import com.grabem.core.domain.adblock.AdBlockWhitelistEntry
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.DownloadBatch
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.orchestrator.BatchDownloadOrchestrator
import com.grabem.core.domain.orchestrator.BulkDownloadWarning
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.player.BrowserHandoffPayload
import com.grabem.core.domain.player.FloatingPlayerLauncher
import com.grabem.core.domain.player.MediaSlideItem
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerStreamRequest
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.player.SharedMediaPayload
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.DownloadRepository
import com.grabem.core.domain.repository.EphemeralCookieHandle
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.media.player.GrabPlayerController
import com.grabem.feature.browser.adblock.AdBlockEngine
import com.grabem.feature.browser.cookie.WebViewCookieBridge
import com.grabem.feature.browser.sniffer.MediaTrafficSniffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BrowserFallbackModeTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `Mode A docks extracted photo carousel and auto-enqueues download when PIP_AND_AUTO_DOWNLOAD is active`() = runTest(testDispatcher) {
        val fakeOrchestrator = RecordingOrchestrator()
        val vm = buildViewModel(
            orchestrator = fakeOrchestrator,
            behavior = ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }

        val payload = SharedMediaPayload(
            batchTitle = "Instagram Carousel",
            platform = Platform.INSTAGRAM,
            sourceUrl = "https://www.instagram.com/p/demo/",
            isCarousel = true,
            slides = listOf(
                MediaSlideItem(0, MediaType.IMAGE, "https://cdn.ig/1.jpg", qualityLabel = "1080x1350 JPG"),
                MediaSlideItem(1, MediaType.IMAGE, "https://cdn.ig/2.jpg", qualityLabel = "1080x1350 JPG"),
            ),
        )

        vm.handleBrowserHandoff(
            BrowserHandoffPayload(
                mediaPayload = payload,
                initialSlideIndex = 1,
                fallbackReason = PipFallbackReason.PIP_DISABLED,
                autoDownload = true,
            ),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNotNull(state.dockedPayload)
        assertEquals(1, state.dockedSlideIndex)
        assertEquals(PipFallbackReason.PIP_DISABLED, state.fallbackBannerReason)
        assertEquals(1, fakeOrchestrator.enqueuedRequests.size)
        assertEquals(2, fakeOrchestrator.enqueuedRequests.first().items.size)
    }

    @Test
    fun `Mode B navigates WebView to targetUrl, shows fallback banner, and sniffs media`() = runTest(testDispatcher) {
        val fakeOrchestrator = RecordingOrchestrator()
        val vm = buildViewModel(
            orchestrator = fakeOrchestrator,
            behavior = ShareToPiPBehavior.PIP_MANUAL_DOWNLOAD,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }

        vm.handleBrowserHandoff(
            BrowserHandoffPayload(
                targetUrl = "https://www.instagram.com/reel/abc123/",
                fallbackReason = PipFallbackReason.EXTRACTION_REQUIRES_BROWSER,
            ),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.dockedPayload)
        assertEquals("https://www.instagram.com/reel/abc123/", state.activeUrl)
        assertEquals(PipFallbackReason.EXTRACTION_REQUIRES_BROWSER, state.fallbackBannerReason)

        vm.sniffer.inspectRequest(
            url = "https://cdn.instagram.com/v/reel_1080.mp4",
            pageUrl = "https://www.instagram.com/reel/abc123/",
            requestHeaders = mapOf("User-Agent" to "TestUA"),
            responseMimeType = "video/mp4",
        )
        advanceUntilIdle()
        assertEquals(1, vm.sniffer.sniffedMedia.value.size)
    }

    private fun buildViewModel(
        orchestrator: BatchDownloadOrchestrator,
        behavior: ShareToPiPBehavior,
    ): BrowserViewModel {
        val context: Context = ApplicationProvider.getApplicationContext()
        val cookieRepo = FakeCookieVaultRepository()
        val prefsRepo = FakePrefsRepository(UserPreferences(shareToPipBehavior = behavior, autoPlayGrabbedVideoInWindow = false))
        val downloadRepo = FakeDownloadRepository()
        val adBlockRepo = FakeAdBlockRepository()
        val playerController = GrabPlayerController(
            context = context,
            downloadRepository = downloadRepo,
            orchestrator = orchestrator,
            preferencesRepository = prefsRepo,
            ioDispatcher = testDispatcher,
        )
        return BrowserViewModel(
            cookieVaultRepository = cookieRepo,
            webViewCookieBridge = WebViewCookieBridge(cookieRepo),
            orchestrator = orchestrator,
            downloadRepository = downloadRepo,
            preferencesRepository = prefsRepo,
            floatingPlayerLauncher = object : FloatingPlayerLauncher {
                override fun openStream(request: PlayerStreamRequest) {}
                override fun bindDownloadItem(itemId: String) {}
                override fun dismiss() {}
            },
            playerController = playerController,
            adBlockEngine = AdBlockEngine(context, adBlockRepo, testDispatcher),
            adBlockRepository = adBlockRepo,
            sniffer = MediaTrafficSniffer(),
        )
    }

    private class RecordingOrchestrator : BatchDownloadOrchestrator {
        override val bulkWarnings: SharedFlow<BulkDownloadWarning> = MutableSharedFlow()
        val enqueuedRequests = mutableListOf<EnqueueBatchRequest>()
        override fun detectBulkProfileUrl(url: String, itemCount: Int): Boolean = false
        override suspend fun enqueueBatch(request: EnqueueBatchRequest): Result<EnqueueBatchOutcome> {
            enqueuedRequests += request
            return Result.success(
                EnqueueBatchOutcome.Enqueued(
                    batchId = "batch-${enqueuedRequests.size}",
                    itemIds = request.items.indices.map { "item-$it" },
                ),
            )
        }
        override suspend fun pauseBatch(batchId: String): Result<Unit> = Result.success(Unit)
        override suspend fun resumeBatch(batchId: String): Result<Unit> = Result.success(Unit)
        override suspend fun cancelBatch(batchId: String): Result<Unit> = Result.success(Unit)
        override suspend fun retryFailedOnly(batchId: String): Result<Int> = Result.success(0)
        override suspend fun pauseItem(itemId: String): Result<Unit> = Result.success(Unit)
        override suspend fun cancelItem(itemId: String): Result<Unit> = Result.success(Unit)
    }

    private class FakeDownloadRepository : DownloadRepository {
        private val flow = MutableStateFlow<List<BatchWithItems>>(emptyList())
        override fun observeBatchesWithItems(): Flow<List<BatchWithItems>> = flow
        override suspend fun enqueueBatch(batch: DownloadBatch, items: List<DownloadItem>) {}
        override suspend fun deleteBatch(batchId: String) {}
    }

    private class FakePrefsRepository(initial: UserPreferences) : UserPreferencesRepository {
        override val preferences: Flow<UserPreferences> = MutableStateFlow(initial)
        override suspend fun setDefaultVideoResolution(resolution: String) {}
        override suspend fun setPreferredAudioFormat(format: String) {}
        override suspend fun setWifiOnlyDownloads(enabled: Boolean) {}
        override suspend fun setMaxConcurrentDownloads(count: Int) {}
        override suspend fun setSleepIntervalRange(minSec: Float, maxSec: Float) {}
        override suspend fun setClipboardAutoDetect(enabled: Boolean) {}
        override suspend fun setSafOutputTreeUri(uri: String) {}
        override suspend fun setCobaltConfig(enabled: Boolean, baseUrl: String) {}
        override suspend fun setOtaAutoUpdateChannel(channel: String) {}
    }

    private class FakeCookieVaultRepository : CookieVaultRepository {
        override fun observeSessions(): Flow<List<PlatformSession>> = MutableStateFlow(emptyList())
        override suspend fun getSession(platform: Platform): PlatformSession? = null
        override suspend fun syncWebViewCookies(platform: Platform, domainCookies: Map<String, String>) =
            Result.failure<PlatformSession>(UnsupportedOperationException())
        override suspend fun importNetscapeCookies(platform: Platform, rawNetscapeContent: String) =
            Result.failure<PlatformSession>(UnsupportedOperationException())
        override suspend fun openTempCookieFile(platform: Platform): EphemeralCookieHandle =
            object : EphemeralCookieHandle {
                override val filePath: String? = null
                override fun close() {}
            }
        override suspend fun <T> withDecryptedCookieFile(platform: Platform, block: suspend (String?) -> T): T = block(null)
        override suspend fun clearSession(platform: Platform) = Result.success(Unit)
    }

    private class FakeAdBlockRepository : AdBlockRepository {
        override fun observeWhitelist(): Flow<List<AdBlockWhitelistEntry>> = MutableStateFlow(emptyList())
        override fun observeSessionStats(): Flow<AdBlockSessionStats> = MutableStateFlow(AdBlockSessionStats())
        override fun observeTodayStats(): Flow<AdBlockStats> = MutableStateFlow(AdBlockStats(""))
        override fun observeTotalStats(): Flow<AdBlockStats> = MutableStateFlow(AdBlockStats("ALL"))
        override fun isDomainWhitelistedSync(host: String): Boolean = false
        override suspend fun isDomainWhitelisted(domain: String): Boolean = false
        override suspend fun setDomainPaused(host: String, paused: Boolean) {}
        override suspend fun removeWhitelistDomain(host: String) {}
        override fun recordBlocked(category: AdBlockCategory) {}
        override suspend fun resetStats() {}
    }
}
