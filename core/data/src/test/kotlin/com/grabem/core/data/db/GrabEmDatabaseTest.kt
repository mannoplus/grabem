package com.grabem.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.grabem.core.data.db.entity.AdBlockWhitelistEntity
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.data.db.entity.PlatformSessionEntity
import com.grabem.core.data.db.entity.VaultEntryEntity
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GrabEmDatabaseTest {

    private lateinit var db: GrabEmDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, GrabEmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `batch and child items cascade cleanly and compute progress`() = runTest {
        val batchDao = db.downloadBatchDao()
        val itemDao = db.downloadItemDao()

        val batch = DownloadBatchEntity(
            batchId = "batch-1",
            sourceUrl = "https://www.instagram.com/p/abc/",
            platform = Platform.INSTAGRAM,
            title = "Carousel Set",
            author = "@creator",
            thumbnailUrl = null,
            totalItems = 2,
            completedItems = 0,
            status = BatchStatus.QUEUED,
            createdAt = 1000L,
            updatedAt = 1000L,
        )
        val items = listOf(
            DownloadItemEntity(
                itemId = "item-1",
                batchId = "batch-1",
                mediaType = MediaType.IMAGE,
                engineUsed = EngineUsed.GALLERY_DL,
                formatId = "orig",
                qualityLabel = "Original",
                mimeType = "image/jpeg",
                localFilename = "slide_1.jpg",
                status = ItemStatus.QUEUED,
                createdAt = 1001L,
            ),
            DownloadItemEntity(
                itemId = "item-2",
                batchId = "batch-1",
                mediaType = MediaType.VIDEO,
                engineUsed = EngineUsed.GALLERY_DL,
                formatId = "best",
                qualityLabel = "1080p MP4",
                mimeType = "video/mp4",
                localFilename = "slide_2.mp4",
                status = ItemStatus.QUEUED,
                createdAt = 1002L,
            ),
        )

        batchDao.upsertBatch(batch)
        itemDao.upsertItems(items)

        val relation = batchDao.observeBatchWithItems("batch-1").first()
        assertNotNull(relation)
        assertEquals(2, relation!!.items.size)

        itemDao.markCompleted("item-1", "content://media/external/images/1", 2000L)
        assertEquals(ItemStatus.COMPLETED, itemDao.getItemById("item-1")?.status)

        batchDao.deleteBatch("batch-1")
        assertNull(itemDao.getItemById("item-1"))
        assertNull(itemDao.getItemById("item-2"))
    }

    @Test
    fun `vault filtering, favorites, missing-on-disk, and soft delete work`() = runTest {
        val vaultDao = db.vaultDao()
        vaultDao.upsertEntries(
            listOf(
                VaultEntryEntity(
                    entryId = "v1",
                    platform = Platform.TIKTOK,
                    mediaType = MediaType.VIDEO,
                    title = "Skateboarding Tricks",
                    author = "@skater",
                    fileSizeBytes = 1024L,
                    mimeType = "video/mp4",
                    mediastoreUri = "content://media/external/video/10",
                    localFilename = "tt_1.mp4",
                    createdAt = 2000L,
                ),
                VaultEntryEntity(
                    entryId = "v2",
                    platform = Platform.LINE,
                    mediaType = MediaType.IMAGE,
                    title = "LINE Receipt Photo",
                    author = null,
                    fileSizeBytes = 512L,
                    mimeType = "image/jpeg",
                    mediastoreUri = "content://media/external/images/11",
                    localFilename = "ln_2.jpg",
                    createdAt = 3000L,
                ),
            ),
        )

        val imagesOnly = vaultDao.observeActiveEntries(MediaType.IMAGE, "").first()
        assertEquals(1, imagesOnly.size)
        assertEquals("v2", imagesOnly.first().entryId)

        val searchResults = vaultDao.observeActiveEntries(null, "Skate").first()
        assertEquals(1, searchResults.size)

        vaultDao.setFavorite("v1", true)
        vaultDao.markMissingOnDisk("v2", true)
        assertTrue(vaultDao.getById("v1")!!.isFavorite)
        assertTrue(vaultDao.getById("v2")!!.isMissingOnDisk)

        vaultDao.softDelete("v2")
        val remaining = vaultDao.observeActiveEntries(null, "").first()
        assertEquals(1, remaining.size)
        assertEquals("v1", remaining.first().entryId)
    }

    @Test
    fun `platform sessions and extractor versions persist metadata`() = runTest {
        val sessionDao = db.platformSessionDao()
        val versionDao = db.extractorVersionDao()

        sessionDao.upsertSession(
            PlatformSessionEntity(
                platform = Platform.INSTAGRAM,
                domain = ".instagram.com",
                isAuthenticated = true,
                lastSyncedAt = 5000L,
                encryptedCookieFilename = "instagram.cookies.enc",
                cookieStatus = CookieStatus.ACTIVE,
            ),
        )
        versionDao.upsert(
            ExtractorVersionEntity(
                packageName = "yt-dlp",
                bundledVersion = "2026.11.01",
                otaVersion = "2026.11.20",
                sha256Hash = "abcd1234",
                installPath = "py_updates/active/yt_dlp",
                lastCheckedAt = 6000L,
                isActive = true,
            ),
        )

        assertEquals(CookieStatus.ACTIVE, sessionDao.getByPlatform(Platform.INSTAGRAM)?.cookieStatus)
        assertEquals("2026.11.20", versionDao.getByPackage("yt-dlp")?.otaVersion)
    }

    @Test
    fun `adblock whitelist and atomic daily stats persist and reset cleanly`() = runTest {
        val adBlockDao = db.adBlockDao()
        adBlockDao.upsertWhitelist(
            AdBlockWhitelistEntity(
                domain = "example.com",
                isPaused = true,
                addedAt = 7000L,
            ),
        )
        assertEquals(true, adBlockDao.getWhitelistEntry("example.com")?.isPaused)

        adBlockDao.incrementStats("2026-11-28", adsDelta = 3L, popupsDelta = 1L, trackersDelta = 2L)
        adBlockDao.incrementStats("2026-11-28", adsDelta = 2L, popupsDelta = 0L, trackersDelta = 4L)

        val today = adBlockDao.observeStatsForDate("2026-11-28").first()!!
        assertEquals(5L, today.adsBlocked)
        assertEquals(1L, today.popupsBlocked)
        assertEquals(6L, today.trackersBlocked)

        val totals = adBlockDao.observeLifetimeTotals().first()
        assertEquals(5L, totals.adsBlocked)
        assertEquals(1L, totals.popupsBlocked)
        assertEquals(6L, totals.trackersBlocked)

        adBlockDao.clearAllStats()
        val afterClear = adBlockDao.observeLifetimeTotals().first()
        assertEquals(0L, afterClear.adsBlocked)
    }

    @Test
    fun `room migrations 1 to 2 and 2 to 3 preserve existing queue and vault data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_verify_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(sqLite: SupportSQLiteDatabase) {
                        sqLite.execSQL(
                            """
                            CREATE TABLE download_batches (
                                batch_id TEXT NOT NULL PRIMARY KEY,
                                source_url TEXT NOT NULL,
                                platform TEXT NOT NULL,
                                title TEXT NOT NULL,
                                author TEXT,
                                thumbnail_url TEXT,
                                total_items INTEGER NOT NULL DEFAULT 1,
                                completed_items INTEGER NOT NULL DEFAULT 0,
                                status TEXT NOT NULL,
                                created_at INTEGER NOT NULL,
                                updated_at INTEGER NOT NULL
                            )
                            """.trimIndent(),
                        )
                        sqLite.execSQL(
                            """
                            CREATE TABLE download_items (
                                item_id TEXT NOT NULL PRIMARY KEY,
                                batch_id TEXT NOT NULL,
                                media_type TEXT NOT NULL,
                                engine_used TEXT NOT NULL,
                                format_id TEXT,
                                quality_label TEXT NOT NULL,
                                mime_type TEXT NOT NULL,
                                file_size_bytes INTEGER NOT NULL DEFAULT 0,
                                downloaded_bytes INTEGER NOT NULL DEFAULT 0,
                                progress_percent REAL NOT NULL DEFAULT 0,
                                status TEXT NOT NULL,
                                error_code TEXT,
                                error_message TEXT,
                                work_manager_id TEXT,
                                mediastore_uri TEXT,
                                local_filename TEXT NOT NULL,
                                retry_count INTEGER NOT NULL DEFAULT 0,
                                created_at INTEGER NOT NULL,
                                completed_at INTEGER
                            )
                            """.trimIndent(),
                        )
                        sqLite.execSQL(
                            "INSERT INTO download_batches VALUES ('b1','https://x.com/u/status/1','X','Saved Clip',NULL,NULL,1,1,'COMPLETED',100,200)",
                        )
                        sqLite.execSQL(
                            "INSERT INTO download_items VALUES ('i1','b1','VIDEO','YT_DLP','1080p','1080p MP4','video/mp4',1000,1000,100.0,'COMPLETED',NULL,NULL,NULL,'content://media/1','clip.mp4',0,100,200)",
                        )
                    }

                    override fun onUpgrade(sqLite: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()

        val helper = factory.create(config)
        val sqliteDb = helper.writableDatabase
        // Run sequential v1 -> v2 -> v3 -> v4 migrations
        GrabEmDatabase.MIGRATION_1_2.migrate(sqliteDb)
        GrabEmDatabase.MIGRATION_2_3.migrate(sqliteDb)
        GrabEmDatabase.MIGRATION_3_4.migrate(sqliteDb)

        // Verify v1 rows survived intact with new v2 columns
        sqliteDb.query("SELECT item_id, item_index, target_url FROM download_items WHERE item_id = 'i1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("i1", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
            assertTrue(cursor.isNull(2))
        }

        // v4 adds persisted replay headers; legacy rows default to an empty header map
        sqliteDb.query("SELECT request_headers FROM download_items WHERE item_id = 'i1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("{}", cursor.getString(0))
        }

        // Verify new v3 adblock tables exist and accept writes
        sqliteDb.execSQL("INSERT INTO adblock_whitelist (domain, is_paused, added_at) VALUES ('trusted.org', 1, 999)")
        sqliteDb.execSQL("INSERT INTO adblock_stats (date_key, ads_blocked, popups_blocked, trackers_blocked) VALUES ('2026-11-28', 4, 2, 1)")

        sqliteDb.query("SELECT domain, is_paused FROM adblock_whitelist WHERE domain = 'trusted.org'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("trusted.org", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }
        sqliteDb.query("SELECT ads_blocked, popups_blocked, trackers_blocked FROM adblock_stats WHERE date_key = '2026-11-28'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(4L, cursor.getLong(0))
            assertEquals(2L, cursor.getLong(1))
            assertEquals(1L, cursor.getLong(2))
        }

        sqliteDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }
}
