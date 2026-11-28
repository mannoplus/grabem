package com.grabem.core.extractor.cobalt

import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.dto.ExtractorErrorCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CobaltFallbackClientTest {

    private lateinit var server: MockWebServer
    private lateinit var prefsRepo: FakeUserPreferencesRepository
    private lateinit var client: CobaltFallbackClientImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        prefsRepo = FakeUserPreferencesRepository()
        client = CobaltFallbackClientImpl(
            userPreferencesRepository = prefsRepo,
            ioDispatcher = UnconfinedTestDispatcher(),
        ).apply {
            retryDelayMs = 0L
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `disabled by default makes zero network requests`() = runTest {
        assertFalse(client.isConfigured())

        val result = client.probeFallback("https://www.instagram.com/reel/abc/")
        assertFalse(result.ok)
        assertEquals(ExtractorErrorCode.UNSUPPORTED_URL, result.error?.code)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `parses tunnel and picker responses without sending any Cookie header`() = runTest {
        prefsRepo.setCobaltConfig(enabled = true, baseUrl = server.url("/").toString())
        assertTrue(client.isConfigured())

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": "picker",
                      "picker": [
                        {"type": "photo", "url": "https://cdn.cobalt/slide1.jpg", "thumb": "https://cdn.cobalt/t1.jpg"},
                        {"type": "video", "url": "https://cdn.cobalt/slide2.mp4", "thumb": "https://cdn.cobalt/t2.jpg"}
                      ],
                      "audio": "https://cdn.cobalt/sound.mp3",
                      "audioFilename": "slide_sound.mp3"
                    }
                    """.trimIndent(),
                ),
        )

        val response = client.probeFallback("https://www.tiktok.com/@u/photo/999")
        assertTrue(response.ok)
        assertEquals("COBALT", response.engineUsed)
        assertTrue(response.isCarousel)
        assertEquals(2, response.items.size)
        assertEquals("IMAGE", response.items[0].mediaType)
        assertEquals("https://cdn.cobalt/slide1.jpg", response.items[0].formats.first().directUrl)
        assertEquals("VIDEO", response.items[1].mediaType)
        assertNotNull(response.slideshowAudio)
        assertEquals("https://cdn.cobalt/sound.mp3", response.slideshowAudio?.directUrl)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertNull("Privacy invariant: never send Cookie header to Cobalt", recorded.getHeader("Cookie"))
        assertNull("Privacy invariant: never send Authorization header from CookieVault", recorded.getHeader("Authorization"))
    }

    @Test
    fun `parses local-processing split merge and Cobalt rate limit errors`() = runTest {
        prefsRepo.setCobaltConfig(enabled = true, baseUrl = server.url("/").toString())

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": "local-processing",
                      "type": "merge",
                      "tunnel": [
                        "https://cobalt.local/tunnel/video.mp4",
                        "https://cobalt.local/tunnel/audio.m4a"
                      ],
                      "output": {
                        "type": "video/mp4",
                        "filename": "reddit_dash_post.mp4"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val resolved = client.resolveDirectFallback("https://www.reddit.com/r/videos/comments/123/")
        assertTrue(resolved.ok)
        assertTrue(resolved.requiresMuxing)
        assertEquals(2, resolved.streams.size)
        assertEquals("video", resolved.streams[0].role)
        assertEquals("audio", resolved.streams[1].role)

        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody(
                    """
                    {
                      "status": "error",
                      "error": {
                        "code": "error.cobalt.rate_exceeded"
                      }
                    }
                    """.trimIndent(),
                ),
        )

        val errorProbe = client.probeFallback("https://x.com/user/status/456")
        assertFalse(errorProbe.ok)
        assertEquals(ExtractorErrorCode.RATE_LIMITED, errorProbe.error?.code)
        assertTrue(errorProbe.error?.retryable == true)
    }

    private class FakeUserPreferencesRepository : UserPreferencesRepository {
        private val state = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = state

        override suspend fun setDefaultVideoResolution(resolution: String) = Unit
        override suspend fun setPreferredAudioFormat(format: String) = Unit
        override suspend fun setWifiOnlyDownloads(enabled: Boolean) = Unit
        override suspend fun setMaxConcurrentDownloads(count: Int) = Unit
        override suspend fun setSleepIntervalRange(minSec: Float, maxSec: Float) = Unit
        override suspend fun setClipboardAutoDetect(enabled: Boolean) = Unit
        override suspend fun setSafOutputTreeUri(uri: String) = Unit
        override suspend fun setCobaltConfig(enabled: Boolean, baseUrl: String) {
            state.value = state.value.copy(cobaltEnabled = enabled, cobaltBaseUrl = baseUrl)
        }
        override suspend fun setOtaAutoUpdateChannel(channel: String) = Unit
    }
}
