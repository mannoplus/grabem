package com.grabem.core.data.repository

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaProbeException
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.EphemeralCookieHandle
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.ExtractorException
import com.grabem.core.extractor.cobalt.CobaltFallbackClient
import com.grabem.core.extractor.dto.DownloadProgressEvent
import com.grabem.core.extractor.dto.ExtractorErrorCode
import com.grabem.core.extractor.dto.ExtractorErrorDto
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ProbedFormatDto
import com.grabem.core.extractor.dto.ProbedItemDto
import com.grabem.core.extractor.dto.ResolveDirectResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MediaExtractorGatewayTest {

    @Test
    fun `maps primary probe response into domain models using decrypted cookies`() = runTest {
        var passedCookiesPath: String? = null
        val bridge = object : ExtractorBridge {
            override suspend fun probeUrl(
                rawUrl: String,
                cookiesPath: String?,
                sleepMinSec: Float,
                sleepMaxSec: Float,
                timeoutSec: Int,
            ): Result<ProbeResponse> {
                passedCookiesPath = cookiesPath
                return Result.success(
                    ProbeResponse(
                        ok = true,
                        platform = "INSTAGRAM",
                        engineUsed = "GALLERY_DL",
                        canonicalUrl = rawUrl,
                        title = "IG Set",
                        isCarousel = true,
                        items = listOf(
                            ProbedItemDto(0, "IMAGE", formats = listOf(ProbedFormatDto("orig", "Orig", "jpg", "image/jpeg"))),
                        ),
                    ),
                )
            }

            override suspend fun resolveDirectUrls(canonicalUrl: String, engineUsed: String, itemIndex: Int, formatId: String?, cookiesPath: String?) =
                error("Unused")
            override suspend fun downloadMedia(jobId: String, canonicalUrl: String, formatId: String?, outputPartPath: String, cookiesPath: String?, httpHeaders: Map<String, String>, sleepMinSec: Float, sleepMaxSec: Float, onProgress: (DownloadProgressEvent) -> Unit) =
                error("Unused")
            override fun cancelJob(jobId: String) = Unit
            override suspend fun getRuntimeVersions() = Result.success(emptyMap<String, String>())
            override suspend fun verifyOtaEngine(otaDir: String?) = Result.success(true)
        }

        val gateway = MediaExtractorGatewayImpl(
            extractorBridge = bridge,
            cobaltFallbackClient = DisabledCobalt,
            cookieVaultRepository = StubCookieVault("/tmp/fake.cookies.txt"),
            preferencesRepository = StubPrefs(),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val result = gateway.probeUrl("https://www.instagram.com/p/Cx9/?utm_source=ig_web_copy_link")
        assertTrue(result.isSuccess)
        assertEquals("/tmp/fake.cookies.txt", passedCookiesPath)
        val probe = result.getOrThrow()
        assertEquals(Platform.INSTAGRAM, probe.platform)
        assertEquals(EngineUsed.GALLERY_DL, probe.engineUsed)
        assertEquals("https://www.instagram.com/p/Cx9/", probe.canonicalUrl)
    }

    @Test
    fun `falls back cleanly to Cobalt only when configured and maps AUTH_REQUIRED accurately`() = runTest {
        val bridge = object : ExtractorBridge {
            override suspend fun probeUrl(
                rawUrl: String,
                cookiesPath: String?,
                sleepMinSec: Float,
                sleepMaxSec: Float,
                timeoutSec: Int,
            ): Result<ProbeResponse> = Result.failure(
                ExtractorException(
                    ExtractorErrorDto(
                        code = ExtractorErrorCode.AUTH_REQUIRED,
                        message = "Login required for Stories",
                        platform = "INSTAGRAM",
                    ),
                ),
            )

            override suspend fun resolveDirectUrls(canonicalUrl: String, engineUsed: String, itemIndex: Int, formatId: String?, cookiesPath: String?) =
                error("Unused")
            override suspend fun downloadMedia(jobId: String, canonicalUrl: String, formatId: String?, outputPartPath: String, cookiesPath: String?, httpHeaders: Map<String, String>, sleepMinSec: Float, sleepMaxSec: Float, onProgress: (DownloadProgressEvent) -> Unit) =
                error("Unused")
            override fun cancelJob(jobId: String) = Unit
            override suspend fun getRuntimeVersions() = Result.success(emptyMap<String, String>())
            override suspend fun verifyOtaEngine(otaDir: String?) = Result.success(true)
        }

        val gateway = MediaExtractorGatewayImpl(
            extractorBridge = bridge,
            cobaltFallbackClient = DisabledCobalt,
            cookieVaultRepository = StubCookieVault(null),
            preferencesRepository = StubPrefs(),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val failure = gateway.probeUrl("https://www.instagram.com/stories/user/123/")
        assertTrue(failure.isFailure)
        val probeEx = failure.exceptionOrNull() as MediaProbeException
        assertEquals(ProbeFailureCode.AUTH_REQUIRED, probeEx.error.code)
        assertEquals(Platform.INSTAGRAM, probeEx.error.platform)
    }

    private object DisabledCobalt : CobaltFallbackClient {
        override suspend fun isConfigured(): Boolean = false
        override suspend fun probeFallback(url: String, preferredAudioOnly: Boolean) = error("Disabled")
        override suspend fun resolveDirectFallback(url: String, preferredAudioOnly: Boolean): ResolveDirectResponse = error("Disabled")
    }

    private class StubCookieVault(private val path: String?) : CookieVaultRepository {
        override fun observeSessions(): Flow<List<PlatformSession>> = flowOf(emptyList())
        override suspend fun getSession(platform: Platform): PlatformSession? = null
        override suspend fun syncWebViewCookies(platform: Platform, domainCookies: Map<String, String>) = error("Unused")
        override suspend fun importNetscapeCookies(platform: Platform, rawNetscapeContent: String) = error("Unused")
        override suspend fun openTempCookieFile(platform: Platform) = object : EphemeralCookieHandle {
            override val filePath: String? = path
            override fun close() = Unit
        }
        override suspend fun <T> withDecryptedCookieFile(platform: Platform, block: suspend (String?) -> T): T = block(path)
        override suspend fun clearSession(platform: Platform) = Result.success(Unit)
    }

    private class StubPrefs : UserPreferencesRepository {
        override val preferences: Flow<UserPreferences> = MutableStateFlow(UserPreferences())
        override suspend fun setDefaultVideoResolution(resolution: String) = Unit
        override suspend fun setPreferredAudioFormat(format: String) = Unit
        override suspend fun setWifiOnlyDownloads(enabled: Boolean) = Unit
        override suspend fun setMaxConcurrentDownloads(count: Int) = Unit
        override suspend fun setSleepIntervalRange(minSec: Float, maxSec: Float) = Unit
        override suspend fun setClipboardAutoDetect(enabled: Boolean) = Unit
        override suspend fun setSafOutputTreeUri(uri: String) = Unit
        override suspend fun setCobaltConfig(enabled: Boolean, baseUrl: String) = Unit
        override suspend fun setOtaAutoUpdateChannel(channel: String) = Unit
    }
}
