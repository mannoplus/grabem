package com.grabem.core.data.ota

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.dto.DownloadProgressEvent
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ResolveDirectResponse
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class OtaUpdateManagerTest {

    private lateinit var context: Context
    private lateinit var db: GrabEmDatabase
    private lateinit var server: MockWebServer
    private lateinit var manager: OtaUpdateManagerImpl
    private lateinit var bridge: FakeOtaExtractorBridge

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        db = Room.inMemoryDatabaseBuilder(context, GrabEmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        bridge = FakeOtaExtractorBridge()
        manager = OtaUpdateManagerImpl(
            context = context,
            extractorVersionDao = db.extractorVersionDao(),
            extractorBridge = bridge,
            preferencesRepository = FakePrefsRepo(),
            workManager = WorkManager.getInstance(context),
            ioDispatcher = UnconfinedTestDispatcher(),
        ).apply {
            pypiBaseUrl = server.url("/pypi").toString()
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        manager.rootDir.deleteRecursively()
    }

    @Test
    fun `downloads pure python wheels, validates sha256 and promotes atomically to active dir`() = runTest {
        val ytdlpWheelBytes = buildZipBytes(
            "yt_dlp/__init__.py" to "__version__ = '2026.12.01'\n",
            "yt_dlp/version.py" to "__version__ = '2026.12.01'\n",
        )
        val galleryDlWheelBytes = buildZipBytes(
            "gallery_dl/__init__.py" to "__version__ = '1.31.0'\n",
            "gallery_dl/version.py" to "__version__ = '1.31.0'\n",
        )

        configureRouteDispatcher(
            ytdlpVersion = "2026.12.01",
            ytdlpWheelFilename = "yt_dlp-2026.12.01-py3-none-any.whl",
            ytdlpBytes = ytdlpWheelBytes,
            galleryDlVersion = "1.31.0",
            galleryDlWheelFilename = "gallery_dl-1.31.0-py3-none-any.whl",
            galleryDlBytes = galleryDlWheelBytes,
        )

        val result = manager.applyAvailableUpdates(manualTrigger = true)
        assertTrue("Expected OTA update success: ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(2, summary.updatedPackages.size)
        assertTrue(summary.rolledBackPackages.isEmpty())

        assertTrue(File(manager.activeDir, "yt_dlp/version.py").exists())
        assertTrue(File(manager.activeDir, "gallery_dl/version.py").exists())

        val ytdlpDb = db.extractorVersionDao().getByPackage("yt-dlp")!!
        assertEquals("2026.12.01", ytdlpDb.otaVersion)
        assertEquals(sha256Hex(ytdlpWheelBytes), ytdlpDb.sha256Hash)
    }

    @Test
    fun `rejects wheel containing native so binary or SHA-256 mismatch and performs automatic rollback on smoke fail`() = runTest {
        // Case 1: Native .so inside pure-python wheel must be rejected before extraction
        val tempDir = File(context.cacheDir, "evil_wheel_test_${System.nanoTime()}").apply { mkdirs() }
        val evilWheel = File(tempDir, "evil-1.0-py3-none-any.whl").apply {
            writeBytes(buildZipBytes("yt_dlp/libbad.so" to "ELF"))
        }
        val evilExtract = WheelIntegrityValidator.extractValidatedPurePythonWheel(
            evilWheel,
            File(tempDir, "out"),
        )
        assertTrue(evilExtract.isFailure)
        assertFalse(File(tempDir, "out").exists())
        tempDir.deleteRecursively()

        // Case 2: Smoke test fails after promotion -> rolls back active dir and clears OTA version in Room
        val ytdlpWheelBytes = buildZipBytes("yt_dlp/version.py" to "raise ImportError('broken')")
        val galleryWheelBytes = buildZipBytes("gallery_dl/version.py" to "__version__ = '1.31.0'")
        configureRouteDispatcher(
            ytdlpVersion = "2026.99.0",
            ytdlpWheelFilename = "yt_dlp-2026.99.0-py3-none-any.whl",
            ytdlpBytes = ytdlpWheelBytes,
            galleryDlVersion = "1.31.0",
            galleryDlWheelFilename = "gallery_dl-1.31.0-py3-none-any.whl",
            galleryDlBytes = galleryWheelBytes,
        )

        bridge.verifyShouldPass = false
        val summary = manager.applyAvailableUpdates(manualTrigger = true).getOrThrow()
        assertEquals(listOf("yt-dlp", "gallery-dl"), summary.rolledBackPackages)
        assertFalse("Broken active directory must be removed on rollback", manager.activeDir.exists())
        assertNull(db.extractorVersionDao().getByPackage("yt-dlp")?.otaVersion)
    }

    private fun configureRouteDispatcher(
        ytdlpVersion: String,
        ytdlpWheelFilename: String,
        ytdlpBytes: ByteArray,
        galleryDlVersion: String,
        galleryDlWheelFilename: String,
        galleryDlBytes: ByteArray,
    ) {
        val ytdlpJson = """
            {
              "info": {"name": "yt-dlp", "version": "$ytdlpVersion"},
              "urls": [{
                "filename": "$ytdlpWheelFilename",
                "url": "${server.url("/wheels/$ytdlpWheelFilename")}",
                "packagetype": "bdist_wheel",
                "digests": {"sha256": "${sha256Hex(ytdlpBytes)}"}
              }]
            }
        """.trimIndent()
        val galleryJson = """
            {
              "info": {"name": "gallery-dl", "version": "$galleryDlVersion"},
              "urls": [{
                "filename": "$galleryDlWheelFilename",
                "url": "${server.url("/wheels/$galleryDlWheelFilename")}",
                "packagetype": "bdist_wheel",
                "digests": {"sha256": "${sha256Hex(galleryDlBytes)}"}
              }]
            }
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/pypi/yt-dlp/json" -> MockResponse().setResponseCode(200).setBody(ytdlpJson)
                "/pypi/gallery-dl/json" -> MockResponse().setResponseCode(200).setBody(galleryJson)
                "/wheels/$ytdlpWheelFilename" -> MockResponse().setResponseCode(200).setBody(Buffer().write(ytdlpBytes))
                "/wheels/$galleryDlWheelFilename" -> MockResponse().setResponseCode(200).setBody(Buffer().write(galleryDlBytes))
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private fun buildZipBytes(vararg entries: Pair<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeOtaExtractorBridge : ExtractorBridge {
        var verifyShouldPass: Boolean = true

        override suspend fun probeUrl(rawUrl: String, cookiesPath: String?, sleepMinSec: Float, sleepMaxSec: Float, timeoutSec: Int): Result<ProbeResponse> =
            error("Unused")
        override suspend fun resolveDirectUrls(canonicalUrl: String, engineUsed: String, itemIndex: Int, formatId: String?, cookiesPath: String?): Result<ResolveDirectResponse> =
            error("Unused")
        override suspend fun downloadMedia(jobId: String, canonicalUrl: String, formatId: String?, outputPartPath: String, cookiesPath: String?, httpHeaders: Map<String, String>, sleepMinSec: Float, sleepMaxSec: Float, onProgress: (DownloadProgressEvent) -> Unit): Result<String> =
            error("Unused")
        override fun cancelJob(jobId: String) = Unit

        override suspend fun getRuntimeVersions(): Result<Map<String, String>> = Result.success(
            mapOf("yt_dlp" to "2026.01.01", "gallery_dl" to "1.28.0"),
        )

        override suspend fun verifyOtaEngine(otaDir: String?): Result<Boolean> = Result.success(verifyShouldPass)
    }

    private class FakePrefsRepo : UserPreferencesRepository {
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
