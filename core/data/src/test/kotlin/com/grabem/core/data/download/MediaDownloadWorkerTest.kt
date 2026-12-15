package com.grabem.core.data.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.domain.media.ImageConvertFormat
import com.grabem.core.domain.media.MediaPostProcessor
import com.grabem.core.domain.media.MediaProcessEngine
import com.grabem.core.domain.media.MediaProcessOutput
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.EphemeralCookieHandle
import com.grabem.core.domain.repository.MediaSaveRequest
import com.grabem.core.domain.repository.MediaSaveResult
import com.grabem.core.domain.repository.MediaStoreRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.cobalt.CobaltFallbackClient
import com.grabem.core.extractor.dto.DownloadProgressEvent
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ResolveDirectResponse
import com.grabem.core.extractor.dto.ResolvedStreamDto
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MediaDownloadWorkerTest {

    private lateinit var context: Context
    private lateinit var db: GrabEmDatabase
    private lateinit var server: MockWebServer
    private lateinit var recordingItemDao: RecordingDownloadItemDao
    private lateinit var savedFiles: MutableList<String>
    private lateinit var rateLimiter: HostRateLimiter

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, GrabEmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        recordingItemDao = RecordingDownloadItemDao(db.downloadItemDao())
        savedFiles = mutableListOf()
        rateLimiter = HostRateLimiter().apply { sleepEnabled = false }
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
        File(context.cacheDir, "partial_downloads").deleteRecursively()
    }

    @Test
    fun `split AV download transitions QUEUED to PROBING to DOWNLOADING to MUXING to SAVING to COMPLETED and cleans cache`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("VIDEO_BYTES_123456"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("AUDIO_BYTES_7890"))

        val batchId = "batch_mux_1"
        val itemId = "item_mux_1"
        seedBatchAndItem(batchId, itemId, Platform.REDDIT, "https://www.reddit.com/r/dev/comments/abc/")
        assertEquals(ItemStatus.QUEUED, db.downloadItemDao().getItemById(itemId)?.status)

        val resolver = FakeExtractorBridge(
            resolveResult = Result.success(
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto("VIDEO", server.url("/dash_v.mp4").toString(), "video/mp4"),
                        ResolvedStreamDto("AUDIO", server.url("/dash_a.mp4").toString(), "audio/mp4"),
                    ),
                    requiresMuxing = true,
                    targetExt = "mp4",
                ),
            ),
        )

        val worker = buildWorkerForId(itemId, "Test Download", resolver)
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(workDataOf(MediaDownloadWorker.KEY_MEDIASTORE_URI to "content://media/external/video/media/99")), result)

        // Initial seed QUEUED + runtime transitions tracked by RecordingDownloadItemDao
        assertEquals(
            listOf(
                ItemStatus.PROBING,
                ItemStatus.DOWNLOADING,
                ItemStatus.MUXING,
                ItemStatus.SAVING,
                ItemStatus.COMPLETED,
            ),
            recordingItemDao.recordedTransitions,
        )

        val savedItem = db.downloadItemDao().getItemById(itemId)!!
        assertEquals(ItemStatus.COMPLETED, savedItem.status)
        assertEquals("content://media/external/video/media/99", savedItem.mediastoreUri)

        val savedBatch = db.downloadBatchDao().getBatchById(batchId)!!
        assertEquals(BatchStatus.COMPLETED, savedBatch.status)
        assertEquals(1, savedBatch.completedItems)

        val vaultEntries = db.vaultDao().getAllActiveOnce()
        assertEquals(1, vaultEntries.size)
        assertEquals(itemId, vaultEntries.first().itemId)

        // Verify temporary .part cache directory was cleaned up completely
        assertFalse(MediaDownloadExecutor.tempDirForItem(context, itemId).exists())
    }

    @Test
    fun `HTTP 403 transitions to FAILED and wipes temp cache directory`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))

        val batchId = "batch_fail_1"
        val itemId = "item_fail_1"
        seedBatchAndItem(batchId, itemId, Platform.INSTAGRAM, "https://www.instagram.com/reel/expired/")

        val resolver = FakeExtractorBridge(
            resolveResult = Result.success(
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto("SINGLE", server.url("/expired.mp4").toString(), "video/mp4"),
                    ),
                    requiresMuxing = false,
                ),
            ),
        )

        val worker = buildWorkerForId(itemId, "Test Download", resolver)
        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Failure)

        val failedItem = db.downloadItemDao().getItemById(itemId)!!
        assertEquals(ItemStatus.FAILED, failedItem.status)
        assertEquals("EXPIRED_CDN", failedItem.errorCode)

        val failedBatch = db.downloadBatchDao().getBatchById(batchId)!!
        assertEquals(BatchStatus.FAILED, failedBatch.status)

        assertFalse(MediaDownloadExecutor.tempDirForItem(context, itemId).exists())
    }

    @Test
    fun `direct sniffed item downloads the chosen variant with replay headers`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("SNIFFED_VIDEO_BYTES"))

        val batchId = "batch_headers_1"
        val itemId = "item_headers_1"
        val targetUrl = server.url("/v/720p/clip_720.mp4").toString()
        val headers = mapOf(
            "Referer" to "https://www.threads.net/@artist/post/abc",
            "Cookie" to "sessionid=xyz",
        )
        seedSniffedItem(batchId, itemId, targetUrl, headers)

        val worker = buildWorkerForId(
            itemId,
            "Threads Clip",
            FakeExtractorBridge(resolveResult = Result.failure(UnsupportedOperationException("Must not re-resolve a DIRECT sniffed item"))),
        )
        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)

        val recorded = server.takeRequest()
        assertEquals("/v/720p/clip_720.mp4", recorded.path)
        assertEquals("https://www.threads.net/@artist/post/abc", recorded.getHeader("Referer"))
        assertEquals("sessionid=xyz", recorded.getHeader("Cookie"))
    }

    @Test
    fun `HTTP 429 triggers WorkManager retry cleanly`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))

        val batchId = "batch_rate_1"
        val itemId = "item_rate_1"
        seedBatchAndItem(batchId, itemId, Platform.X, "https://x.com/user/status/429")

        val resolver = FakeExtractorBridge(
            resolveResult = Result.success(
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto("SINGLE", server.url("/rate.mp4").toString(), "video/mp4"),
                    ),
                ),
            ),
        )

        val worker = buildWorkerForId(itemId, "Test Download", resolver)
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.retry(), result)

        val retriedItem = db.downloadItemDao().getItemById(itemId)!!
        assertEquals(1, retriedItem.retryCount)
        assertEquals("RATE_LIMITED", retriedItem.errorCode)
        assertNotNull(rateLimiter)
    }

    private suspend fun seedBatchAndItem(
        batchId: String,
        itemId: String,
        platform: Platform,
        url: String,
    ) {
        db.downloadBatchDao().upsertBatch(
            DownloadBatchEntity(
                batchId = batchId,
                sourceUrl = url,
                platform = platform,
                title = "Test Download",
                author = "@tester",
                thumbnailUrl = null,
                totalItems = 1,
                completedItems = 0,
                status = BatchStatus.QUEUED,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        db.downloadItemDao().upsertItem(
            DownloadItemEntity(
                itemId = itemId,
                batchId = batchId,
                itemIndex = 0,
                mediaType = MediaType.VIDEO,
                engineUsed = EngineUsed.YT_DLP,
                formatId = "best",
                qualityLabel = "1080p",
                mimeType = "video/mp4",
                status = ItemStatus.QUEUED,
                localFilename = "test_video.mp4",
                createdAt = 1001L,
            ),
        )
    }

    private suspend fun seedSniffedItem(
        batchId: String,
        itemId: String,
        targetUrl: String,
        headers: Map<String, String>,
    ) {
        db.downloadBatchDao().upsertBatch(
            DownloadBatchEntity(
                batchId = batchId,
                sourceUrl = "https://www.threads.net/@artist/post/abc",
                platform = Platform.THREADS,
                title = "Threads Clip",
                author = "@artist",
                thumbnailUrl = null,
                totalItems = 1,
                completedItems = 0,
                status = BatchStatus.QUEUED,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        db.downloadItemDao().upsertItem(
            DownloadItemEntity(
                itemId = itemId,
                batchId = batchId,
                itemIndex = 0,
                mediaType = MediaType.VIDEO,
                engineUsed = EngineUsed.DIRECT,
                formatId = "clip_720",
                qualityLabel = "720p",
                mimeType = "video/mp4",
                status = ItemStatus.QUEUED,
                localFilename = "clip_720.mp4",
                targetUrl = targetUrl,
                requestHeaders = headers,
                createdAt = 1001L,
            ),
        )
    }

    private fun buildWorkerForId(itemId: String, title: String, extractorBridge: ExtractorBridge): MediaDownloadWorker {
        val io = UnconfinedTestDispatcher()
        val executor = MediaDownloadExecutor(
            context = context,
            database = db,
            batchDao = db.downloadBatchDao(),
            itemDao = recordingItemDao,
            vaultDao = db.vaultDao(),
            preferencesRepository = FakePrefsRepo(),
            cookieVaultRepository = FakeCookieVaultRepo(),
            extractorBridge = extractorBridge,
            cobaltFallbackClient = DisabledCobaltClient(),
            binaryDownloader = OkHttpStreamDownloader(io),
            mediaPostProcessor = FakeMediaPostProcessor(),
            mediaStoreRepository = FakeMediaStoreRepository(savedFiles),
            rateLimiter = rateLimiter,
            concurrencyGate = DownloadConcurrencyGate(),
        )
        val notificationHelper = MediaDownloadNotificationHelper(context)

        return TestListenableWorkerBuilder<MediaDownloadWorker>(context)
            .setInputData(
                workDataOf(
                    MediaDownloadWorker.KEY_ITEM_ID to itemId,
                    MediaDownloadWorker.KEY_TITLE to title,
                ),
            )
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ): ListenableWorker = MediaDownloadWorker(
                        appContext = appContext,
                        workerParams = workerParameters,
                        executor = executor,
                        notificationHelper = notificationHelper,
                    )
                },
            )
            .build()
    }

    /**
     * Tracks every non-duplicate status transition on [DownloadItemDao] cleanly.
     */
    private class RecordingDownloadItemDao(
        private val delegate: DownloadItemDao,
    ) : DownloadItemDao by delegate {
        val recordedTransitions = mutableListOf<ItemStatus>()
        var latestQueriedId: String? = null

        private fun record(status: ItemStatus) {
            if (recordedTransitions.lastOrNull() != status) {
                recordedTransitions += status
            }
        }

        override suspend fun updateStatus(itemId: String, status: ItemStatus) {
            record(status)
            delegate.updateStatus(itemId, status)
        }

        override suspend fun updateProgress(
            itemId: String,
            downloadedBytes: Long,
            fileSizeBytes: Long,
            progressPercent: Float,
            status: ItemStatus,
        ) {
            record(status)
            delegate.updateProgress(itemId, downloadedBytes, fileSizeBytes, progressPercent, status)
        }

        override suspend fun markCompleted(itemId: String, mediastoreUri: String, completedAt: Long) {
            record(ItemStatus.COMPLETED)
            delegate.markCompleted(itemId, mediastoreUri, completedAt)
        }

        override suspend fun markFailed(itemId: String, errorCode: String, errorMessage: String) {
            record(ItemStatus.FAILED)
            delegate.markFailed(itemId, errorCode, errorMessage)
        }
    }

    private class FakeExtractorBridge(
        private val resolveResult: Result<ResolveDirectResponse>,
    ) : ExtractorBridge {
        override suspend fun probeUrl(
            rawUrl: String,
            cookiesPath: String?,
            sleepMinSec: Float,
            sleepMaxSec: Float,
            timeoutSec: Int,
        ): Result<ProbeResponse> = error("Unused")

        override suspend fun resolveDirectUrls(
            canonicalUrl: String,
            engineUsed: String,
            itemIndex: Int,
            formatId: String?,
            cookiesPath: String?,
        ): Result<ResolveDirectResponse> = resolveResult

        override suspend fun downloadMedia(
            jobId: String,
            canonicalUrl: String,
            formatId: String?,
            outputPartPath: String,
            cookiesPath: String?,
            httpHeaders: Map<String, String>,
            sleepMinSec: Float,
            sleepMaxSec: Float,
            onProgress: (DownloadProgressEvent) -> Unit,
        ): Result<String> = Result.failure(UnsupportedOperationException("Not used"))

        override fun cancelJob(jobId: String) = Unit
        override suspend fun getRuntimeVersions(): Result<Map<String, String>> = Result.success(emptyMap())
        override suspend fun verifyOtaEngine(otaDir: String?): Result<Boolean> = Result.success(true)
    }

    private class DisabledCobaltClient : CobaltFallbackClient {
        override suspend fun isConfigured(): Boolean = false
        override suspend fun probeFallback(url: String, preferredAudioOnly: Boolean) = error("Disabled")
        override suspend fun resolveDirectFallback(url: String, preferredAudioOnly: Boolean) = error("Disabled")
    }

    private class FakeMediaPostProcessor : MediaPostProcessor {
        override suspend fun muxVideoAndAudio(
            videoPath: String,
            audioPath: String,
            outputPath: String,
        ): Result<MediaProcessOutput> {
            val out = File(outputPath)
            out.writeBytes(File(videoPath).readBytes() + File(audioPath).readBytes())
            return Result.success(
                MediaProcessOutput(out.absolutePath, "video/mp4", out.length(), MediaProcessEngine.MEDIA3_TRANSFORMER),
            )
        }

        override suspend fun remuxToMp4(inputPath: String, outputPath: String) = error("Unused")
        override suspend fun extractAudio(inputPath: String, outputPath: String, targetFormat: String) = error("Unused")
        override suspend fun convertWebpImage(
            inputPath: String,
            outputPath: String,
            targetFormat: ImageConvertFormat,
            quality: Int,
        ) = error("Unused")
    }

    private class FakeMediaStoreRepository(
        private val savedFiles: MutableList<String>,
    ) : MediaStoreRepository {
        override suspend fun saveFromUri(sourceUriString: String, request: MediaSaveRequest) = error("Unused")
        override suspend fun saveFromFilePath(sourcePath: String, request: MediaSaveRequest): Result<MediaSaveResult> {
            val src = File(sourcePath)
            savedFiles += request.filename
            return Result.success(MediaSaveResult("content://media/external/video/media/99", src.length()))
        }

        override suspend fun existsOnDisk(mediastoreUri: String) = true
        override suspend fun deleteMedia(mediastoreUri: String) = true
    }

    private class FakePrefsRepo : UserPreferencesRepository {
        override val preferences: Flow<UserPreferences> = MutableStateFlow(
            UserPreferences(sleepIntervalMinSec = 0f, sleepIntervalMaxSec = 0f),
        )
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

    private class FakeCookieVaultRepo : CookieVaultRepository {
        override fun observeSessions(): Flow<List<PlatformSession>> = flowOf(emptyList())
        override suspend fun getSession(platform: Platform): PlatformSession? = null
        override suspend fun syncWebViewCookies(platform: Platform, domainCookies: Map<String, String>) = error("Unused")
        override suspend fun importNetscapeCookies(platform: Platform, rawNetscapeContent: String) = error("Unused")
        override suspend fun openTempCookieFile(platform: Platform) = object : EphemeralCookieHandle {
            override val filePath: String? = null
            override fun close() = Unit
        }
        override suspend fun <T> withDecryptedCookieFile(platform: Platform, block: suspend (String?) -> T): T =
            block(null)
        override suspend fun clearSession(platform: Platform) = Result.success(Unit)
    }
}
