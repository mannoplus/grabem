package com.grabem.core.data.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.orchestrator.BatchEnqueueItemSpec
import com.grabem.core.domain.orchestrator.BulkDownloadWarning
import com.grabem.core.domain.orchestrator.EnqueueBatchOutcome
import com.grabem.core.domain.orchestrator.EnqueueBatchRequest
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.EphemeralCookieHandle
import com.grabem.core.domain.repository.UserPreferencesRepository
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
class BatchDownloadOrchestratorTest {

    private lateinit var context: Context
    private lateinit var db: GrabEmDatabase
    private lateinit var workManager: WorkManager
    private lateinit var cookieVault: MutableFakeCookieVaultRepo
    private lateinit var orchestrator: BatchDownloadOrchestratorImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        workManager = WorkManager.getInstance(context)
        db = Room.inMemoryDatabaseBuilder(context, GrabEmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cookieVault = MutableFakeCookieVaultRepo()
        orchestrator = BatchDownloadOrchestratorImpl(
            context = context,
            database = db,
            batchDao = db.downloadBatchDao(),
            itemDao = db.downloadItemDao(),
            workManager = workManager,
            cookieVaultRepository = cookieVault,
            preferencesRepository = FakePrefsRepo(),
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        db.close()
        File(context.cacheDir, "partial_downloads").deleteRecursively()
    }

    @Test
    fun `enqueues carousel batch, aggregates partial failure, and retries only failed items`() = runTest {
        val specs = listOf(
            BatchEnqueueItemSpec(0, MediaType.IMAGE, EngineUsed.GALLERY_DL, "orig", "Orig", "image/jpeg", "slide1.jpg"),
            BatchEnqueueItemSpec(1, MediaType.IMAGE, EngineUsed.GALLERY_DL, "orig", "Orig", "image/jpeg", "slide2.jpg"),
            BatchEnqueueItemSpec(2, MediaType.VIDEO, EngineUsed.GALLERY_DL, "best", "1080p", "video/mp4", "slide3.mp4"),
        )
        val outcome = orchestrator.enqueueBatch(
            EnqueueBatchRequest(
                sourceUrl = "https://www.instagram.com/p/CxExample123/",
                platform = Platform.INSTAGRAM,
                title = "Studio Carousel",
                author = "@artist",
                items = specs,
            ),
        ).getOrThrow()

        assertTrue(outcome is EnqueueBatchOutcome.Enqueued)
        val enqueued = outcome as EnqueueBatchOutcome.Enqueued
        assertEquals(3, enqueued.itemIds.size)

        // Simulate 2 completed slides + 1 failed slide
        db.downloadItemDao().markCompleted(enqueued.itemIds[0], "content://media/1", 2000L)
        db.downloadItemDao().markCompleted(enqueued.itemIds[1], "content://media/2", 2100L)
        db.downloadItemDao().markFailed(enqueued.itemIds[2], "EXPIRED_CDN", "403")
        val partialStatus = DownloadBatchAggregateCalculator.recompute(
            db.downloadBatchDao(),
            db.downloadItemDao(),
            enqueued.batchId,
        )
        assertEquals(BatchStatus.PARTIAL_FAILURE, partialStatus)
        assertEquals(2, db.downloadBatchDao().getBatchById(enqueued.batchId)?.completedItems)

        // Retry failed only -> must reset ONLY slide 3 back to QUEUED
        val retriedCount = orchestrator.retryFailedOnly(enqueued.batchId).getOrThrow()
        assertEquals(1, retriedCount)

        assertEquals(ItemStatus.COMPLETED, db.downloadItemDao().getItemById(enqueued.itemIds[0])?.status)
        assertEquals(ItemStatus.COMPLETED, db.downloadItemDao().getItemById(enqueued.itemIds[1])?.status)
        assertEquals(ItemStatus.QUEUED, db.downloadItemDao().getItemById(enqueued.itemIds[2])?.status)
        assertEquals(BatchStatus.RUNNING, db.downloadBatchDao().getBatchById(enqueued.batchId)?.status)
    }

    @Test
    fun `pause preserves cache parts while cancel wipes temp cache directory`() = runTest {
        val outcome = orchestrator.enqueueBatch(
            EnqueueBatchRequest(
                sourceUrl = "https://x.com/user/status/999",
                platform = Platform.X,
                title = "X Post",
                items = listOf(
                    BatchEnqueueItemSpec(0, MediaType.IMAGE, EngineUsed.GALLERY_DL, "orig", "Orig", "image/jpeg", "img1.jpg"),
                ),
            ),
        ).getOrThrow() as EnqueueBatchOutcome.Enqueued

        val itemId = outcome.itemIds.single()
        val tempDir = MediaDownloadExecutor.tempDirForItem(context, itemId).apply { mkdirs() }
        val partFile = File(tempDir, "single.part").apply { writeText("partial-bytes") }

        orchestrator.pauseBatch(outcome.batchId).getOrThrow()
        assertEquals(ItemStatus.PAUSED, db.downloadItemDao().getItemById(itemId)?.status)
        assertEquals(BatchStatus.PAUSED, db.downloadBatchDao().getBatchById(outcome.batchId)?.status)
        assertTrue("Pause must keep partial file for Range resume", partFile.exists())

        orchestrator.resumeBatch(outcome.batchId).getOrThrow()
        assertEquals(ItemStatus.QUEUED, db.downloadItemDao().getItemById(itemId)?.status)
        assertEquals(BatchStatus.QUEUED, db.downloadBatchDao().getBatchById(outcome.batchId)?.status)

        orchestrator.cancelBatch(outcome.batchId).getOrThrow()
        assertEquals(ItemStatus.CANCELLED, db.downloadItemDao().getItemById(itemId)?.status)
        assertEquals(BatchStatus.CANCELLED, db.downloadBatchDao().getBatchById(outcome.batchId)?.status)
        assertFalse("Cancel must purge temporary partial directory", tempDir.exists())
    }

    @Test
    fun `bulk profile grab with active personal cookie emits UI warning and requires confirmation`() = runTest {
        cookieVault.authenticatedSession = PlatformSession(
            platform = Platform.INSTAGRAM,
            domain = ".instagram.com",
            isAuthenticated = true,
            lastSyncedAt = 1000L,
            encryptedCookieFilename = "instagram.cookies.enc",
            cookieStatus = CookieStatus.ACTIVE,
        )

        val collectedWarnings = mutableListOf<BulkDownloadWarning>()
        val collectJob = launch(UnconfinedTestDispatcher()) {
            orchestrator.bulkWarnings.collect { collectedWarnings += it }
        }

        val outcome = orchestrator.enqueueBatch(
            EnqueueBatchRequest(
                sourceUrl = "https://www.instagram.com/some_creator_profile/",
                platform = Platform.INSTAGRAM,
                title = "Creator Profile Archive",
                items = listOf(
                    BatchEnqueueItemSpec(0, MediaType.IMAGE, EngineUsed.GALLERY_DL, "orig", "Orig", "image/jpeg", "1.jpg"),
                ),
            ),
        ).getOrThrow()

        assertTrue(outcome is EnqueueBatchOutcome.RequiresCookieSafetyConfirmation)
        assertEquals(1, collectedWarnings.size)
        assertEquals(Platform.INSTAGRAM, collectedWarnings.single().platform)

        // Confirm bypass proceeds to enqueue cleanly
        val confirmedOutcome = orchestrator.enqueueBatch(
            EnqueueBatchRequest(
                sourceUrl = "https://www.instagram.com/some_creator_profile/",
                platform = Platform.INSTAGRAM,
                title = "Creator Profile Archive",
                bypassCookieWarning = true,
                items = listOf(
                    BatchEnqueueItemSpec(0, MediaType.IMAGE, EngineUsed.GALLERY_DL, "orig", "Orig", "image/jpeg", "1.jpg"),
                ),
            ),
        ).getOrThrow()
        assertTrue(confirmedOutcome is EnqueueBatchOutcome.Enqueued)
        assertNotNull(db.downloadBatchDao().getBatchById((confirmedOutcome as EnqueueBatchOutcome.Enqueued).batchId))
        collectJob.cancel()
    }

    @Test
    fun `sniffed replay headers and chosen variant survive enqueue`() = runTest {
        val headers = mapOf(
            "User-Agent" to "GrabEm/1.0",
            "Referer" to "https://www.threads.net/@artist/post/abc",
            "Cookie" to "sessionid=xyz",
        )
        val outcome = orchestrator.enqueueBatch(
            EnqueueBatchRequest(
                sourceUrl = "https://www.threads.net/@artist/post/abc",
                platform = Platform.THREADS,
                title = "Threads Clip",
                items = listOf(
                    BatchEnqueueItemSpec(
                        itemIndex = 0,
                        mediaType = MediaType.VIDEO,
                        engineUsed = EngineUsed.DIRECT,
                        formatId = "clip_720",
                        qualityLabel = "720p",
                        mimeType = "video/mp4",
                        filename = "clip_720.mp4",
                        targetUrl = "https://cdn.example.com/v/720p/clip_720.mp4",
                        headers = headers,
                    ),
                ),
            ),
        ).getOrThrow() as EnqueueBatchOutcome.Enqueued

        val entity = db.downloadItemDao().getItemById(outcome.itemIds.single())
        assertNotNull(entity)
        assertEquals(headers, entity!!.requestHeaders)
        assertEquals("https://cdn.example.com/v/720p/clip_720.mp4", entity.targetUrl)
        assertEquals("720p", entity.qualityLabel)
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

    private class MutableFakeCookieVaultRepo : CookieVaultRepository {
        var authenticatedSession: PlatformSession? = null
        override fun observeSessions(): Flow<List<PlatformSession>> = flowOf(listOfNotNull(authenticatedSession))
        override suspend fun getSession(platform: Platform): PlatformSession? =
            authenticatedSession?.takeIf { it.platform == platform }
        override suspend fun syncWebViewCookies(platform: Platform, domainCookies: Map<String, String>) = error("Unused")
        override suspend fun importNetscapeCookies(platform: Platform, rawNetscapeContent: String) = error("Unused")
        override suspend fun openTempCookieFile(platform: Platform) = object : EphemeralCookieHandle {
            override val filePath: String? = null
            override fun close() = Unit
        }
        override suspend fun <T> withDecryptedCookieFile(platform: Platform, block: suspend (String?) -> T): T = block(null)
        override suspend fun clearSession(platform: Platform) = Result.success(Unit)
    }
}
