package com.grabem.core.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.grabem.core.data.db.entity.AdBlockStatsEntity
import com.grabem.core.data.db.entity.AdBlockWhitelistEntity
import com.grabem.core.data.db.entity.BatchWithItemsRelation
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.data.db.entity.PlatformSessionEntity
import com.grabem.core.data.db.entity.VaultEntryEntity
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadBatchDao {
    @Upsert
    suspend fun upsertBatch(batch: DownloadBatchEntity)

    @Transaction
    @Query("SELECT * FROM download_batches ORDER BY created_at DESC")
    fun observeAllBatchesWithItems(): Flow<List<BatchWithItemsRelation>>

    @Transaction
    @Query("SELECT * FROM download_batches WHERE batch_id = :batchId LIMIT 1")
    fun observeBatchWithItems(batchId: String): Flow<BatchWithItemsRelation?>

    @Query("SELECT * FROM download_batches WHERE batch_id = :batchId LIMIT 1")
    suspend fun getBatchById(batchId: String): DownloadBatchEntity?

    @Query("UPDATE download_batches SET completed_items = :completedItems, status = :status, updated_at = :updatedAt WHERE batch_id = :batchId")
    suspend fun updateBatchAggregate(
        batchId: String,
        completedItems: Int,
        status: BatchStatus,
        updatedAt: Long,
    )

    @Query("DELETE FROM download_batches WHERE batch_id = :batchId")
    suspend fun deleteBatch(batchId: String)
}

@Dao
interface DownloadItemDao {
    @Upsert
    suspend fun upsertItem(item: DownloadItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<DownloadItemEntity>)

    @Query("SELECT * FROM download_items WHERE item_id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: String): DownloadItemEntity?

    @Query("SELECT * FROM download_items WHERE batch_id = :batchId ORDER BY created_at ASC")
    suspend fun getItemsForBatch(batchId: String): List<DownloadItemEntity>

    @Query("SELECT * FROM download_items WHERE status = :status ORDER BY created_at ASC")
    fun observeByStatus(status: ItemStatus): Flow<List<DownloadItemEntity>>

    @Query(
        "UPDATE download_items SET downloaded_bytes = :downloadedBytes, file_size_bytes = :fileSizeBytes, " +
            "progress_percent = :progressPercent, status = :status WHERE item_id = :itemId",
    )
    suspend fun updateProgress(
        itemId: String,
        downloadedBytes: Long,
        fileSizeBytes: Long,
        progressPercent: Float,
        status: ItemStatus,
    )

    @Query(
        "UPDATE download_items SET status = 'COMPLETED', progress_percent = 100.0, " +
            "mediastore_uri = :mediastoreUri, completed_at = :completedAt, error_code = NULL, error_message = NULL " +
            "WHERE item_id = :itemId",
    )
    suspend fun markCompleted(
        itemId: String,
        mediastoreUri: String,
        completedAt: Long,
    )

    @Query(
        "UPDATE download_items SET status = :status, error_code = NULL, error_message = NULL WHERE item_id = :itemId",
    )
    suspend fun updateStatus(itemId: String, status: ItemStatus)

    @Query(
        "UPDATE download_items SET status = :status, work_manager_id = :workManagerId, error_code = NULL, error_message = NULL WHERE item_id = :itemId",
    )
    suspend fun updateStatusAndWorkId(
        itemId: String,
        status: ItemStatus,
        workManagerId: String?,
    )

    @Query(
        "UPDATE download_items SET retry_count = retry_count + 1, status = :status, error_code = :errorCode, error_message = :errorMessage WHERE item_id = :itemId",
    )
    suspend fun recordRetryableFailure(
        itemId: String,
        status: ItemStatus,
        errorCode: String,
        errorMessage: String,
    )

    @Query("SELECT COUNT(*) FROM download_items WHERE status IN ('PROBING', 'RESOLVING', 'DOWNLOADING', 'MUXING', 'SAVING')")
    suspend fun countActiveItems(): Int

    @Query("SELECT * FROM download_items WHERE status IN ('PROBING', 'RESOLVING', 'DOWNLOADING', 'MUXING', 'SAVING')")
    suspend fun getInFlightItems(): List<DownloadItemEntity>

    @Query("UPDATE download_items SET status = 'PAUSED' WHERE status IN ('PROBING', 'RESOLVING', 'DOWNLOADING', 'MUXING', 'SAVING')")
    suspend fun pauseAllInFlightItems()

    @Query(
        "UPDATE download_items SET status = 'FAILED', error_code = :errorCode, error_message = :errorMessage " +
            "WHERE item_id = :itemId",
    )
    suspend fun markFailed(
        itemId: String,
        errorCode: String,
        errorMessage: String,
    )
}

@Dao
interface VaultDao {
    @Upsert
    suspend fun upsertEntry(entry: VaultEntryEntity)

    @Upsert
    suspend fun upsertEntries(entries: List<VaultEntryEntity>)

    @Query(
        """
        SELECT * FROM vault_entries
        WHERE is_deleted = 0
          AND (:platform IS NULL OR platform = :platform)
          AND (:mediaType IS NULL OR media_type = :mediaType)
          AND (:query = '' OR title LIKE '%' || :query || '%' OR author LIKE '%' || :query || '%' OR local_filename LIKE '%' || :query || '%')
        ORDER BY created_at DESC
        """,
    )
    fun observeActiveEntries(
        platform: Platform?,
        mediaType: MediaType?,
        query: String,
    ): Flow<List<VaultEntryEntity>>

    @Query("SELECT * FROM vault_entries WHERE is_deleted = 0 ORDER BY created_at DESC")
    suspend fun getAllActiveOnce(): List<VaultEntryEntity>

    @Query("SELECT * FROM vault_entries WHERE entry_id = :entryId LIMIT 1")
    suspend fun getById(entryId: String): VaultEntryEntity?

    @Query("UPDATE vault_entries SET is_favorite = :isFavorite WHERE entry_id = :entryId")
    suspend fun setFavorite(entryId: String, isFavorite: Boolean)

    @Query("UPDATE vault_entries SET is_missing_on_disk = :missing WHERE entry_id = :entryId")
    suspend fun markMissingOnDisk(entryId: String, missing: Boolean)

    @Query("UPDATE vault_entries SET is_deleted = 1 WHERE entry_id = :entryId")
    suspend fun softDelete(entryId: String)
}

@Dao
interface PlatformSessionDao {
    @Upsert
    suspend fun upsertSession(session: PlatformSessionEntity)

    @Query("SELECT * FROM platform_sessions ORDER BY platform ASC")
    fun observeAll(): Flow<List<PlatformSessionEntity>>

    @Query("SELECT * FROM platform_sessions WHERE platform = :platform LIMIT 1")
    suspend fun getByPlatform(platform: Platform): PlatformSessionEntity?
}

@Dao
interface ExtractorVersionDao {
    @Upsert
    suspend fun upsert(version: ExtractorVersionEntity)

    @Query("SELECT * FROM extractor_versions ORDER BY package_name ASC")
    fun observeAll(): Flow<List<ExtractorVersionEntity>>

    @Query("SELECT * FROM extractor_versions WHERE package_name = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): ExtractorVersionEntity?
}

@Dao
interface AdBlockDao {
    @Upsert
    suspend fun upsertWhitelist(entry: AdBlockWhitelistEntity)

    @Query("SELECT * FROM adblock_whitelist ORDER BY added_at DESC")
    fun observeWhitelist(): Flow<List<AdBlockWhitelistEntity>>

    @Query("SELECT * FROM adblock_whitelist WHERE domain = :domain LIMIT 1")
    suspend fun getWhitelistEntry(domain: String): AdBlockWhitelistEntity?

    @Query("DELETE FROM adblock_whitelist WHERE domain = :domain")
    suspend fun deleteWhitelist(domain: String)

    @Query("SELECT * FROM adblock_stats WHERE date_key = :dateKey LIMIT 1")
    fun observeStatsForDate(dateKey: String): Flow<AdBlockStatsEntity?>

    @Query(
        """
        SELECT 'ALL' AS date_key,
               COALESCE(SUM(ads_blocked), 0) AS ads_blocked,
               COALESCE(SUM(popups_blocked), 0) AS popups_blocked,
               COALESCE(SUM(trackers_blocked), 0) AS trackers_blocked
        FROM adblock_stats
        """,
    )
    fun observeLifetimeTotals(): Flow<AdBlockStatsEntity>

    @Query(
        """
        INSERT INTO adblock_stats (date_key, ads_blocked, popups_blocked, trackers_blocked)
        VALUES (:dateKey, :adsDelta, :popupsDelta, :trackersDelta)
        ON CONFLICT(date_key) DO UPDATE SET
            ads_blocked = ads_blocked + :adsDelta,
            popups_blocked = popups_blocked + :popupsDelta,
            trackers_blocked = trackers_blocked + :trackersDelta
        """,
    )
    suspend fun incrementStats(
        dateKey: String,
        adsDelta: Long,
        popupsDelta: Long,
        trackersDelta: Long,
    )

    @Query("DELETE FROM adblock_stats")
    suspend fun clearAllStats()
}
