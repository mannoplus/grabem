package com.grabem.core.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform

@Entity(
    tableName = "download_batches",
    indices = [
        Index(value = ["platform", "status"], name = "idx_batches_platform_status"),
        Index(value = ["created_at"], orders = [Index.Order.DESC], name = "idx_batches_created_at"),
    ],
)
data class DownloadBatchEntity(
    @PrimaryKey
    @ColumnInfo(name = "batch_id")
    val batchId: String,
    @ColumnInfo(name = "source_url")
    val sourceUrl: String,
    @ColumnInfo(name = "platform")
    val platform: Platform,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "author")
    val author: String?,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    @ColumnInfo(name = "total_items")
    val totalItems: Int = 1,
    @ColumnInfo(name = "completed_items")
    val completedItems: Int = 0,
    @ColumnInfo(name = "status")
    val status: BatchStatus,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "download_items",
    foreignKeys = [
        ForeignKey(
            entity = DownloadBatchEntity::class,
            parentColumns = ["batch_id"],
            childColumns = ["batch_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["batch_id"], name = "idx_items_batch_id"),
        Index(value = ["status"], name = "idx_items_status"),
    ],
)
data class DownloadItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "item_id")
    val itemId: String,
    @ColumnInfo(name = "batch_id")
    val batchId: String,
    @ColumnInfo(name = "item_index", defaultValue = "0")
    val itemIndex: Int = 0,
    @ColumnInfo(name = "media_type")
    val mediaType: MediaType,
    @ColumnInfo(name = "engine_used")
    val engineUsed: EngineUsed,
    @ColumnInfo(name = "format_id")
    val formatId: String?,
    @ColumnInfo(name = "quality_label")
    val qualityLabel: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "target_url")
    val targetUrl: String? = null,
    @ColumnInfo(name = "request_headers", defaultValue = "'{}'")
    val requestHeaders: Map<String, String> = emptyMap(),
    @ColumnInfo(name = "file_size_bytes")
    val fileSizeBytes: Long = 0L,
    @ColumnInfo(name = "downloaded_bytes")
    val downloadedBytes: Long = 0L,
    @ColumnInfo(name = "progress_percent")
    val progressPercent: Float = 0f,
    @ColumnInfo(name = "status")
    val status: ItemStatus,
    @ColumnInfo(name = "error_code")
    val errorCode: String? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "work_manager_id")
    val workManagerId: String? = null,
    @ColumnInfo(name = "mediastore_uri")
    val mediastoreUri: String? = null,
    @ColumnInfo(name = "local_filename")
    val localFilename: String,
    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
)

data class BatchWithItemsRelation(
    @Embedded val batch: DownloadBatchEntity,
    @Relation(
        parentColumn = "batch_id",
        entityColumn = "batch_id",
    )
    val items: List<DownloadItemEntity>,
)

@Entity(
    tableName = "vault_entries",
    foreignKeys = [
        ForeignKey(
            entity = DownloadItemEntity::class,
            parentColumns = ["item_id"],
            childColumns = ["item_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["item_id"], unique = true, name = "idx_vault_item_id"),
        Index(value = ["mediastore_uri"], unique = true, name = "idx_vault_mediastore_uri"),
        Index(
            value = ["is_deleted", "platform", "media_type", "created_at"],
            orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.ASC, Index.Order.DESC],
            name = "idx_vault_filter",
        ),
        Index(
            value = ["is_favorite", "created_at"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "idx_vault_favorite",
        ),
    ],
)
data class VaultEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "entry_id")
    val entryId: String,
    @ColumnInfo(name = "item_id")
    val itemId: String? = null,
    @ColumnInfo(name = "platform")
    val platform: Platform,
    @ColumnInfo(name = "media_type")
    val mediaType: MediaType,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "author")
    val author: String? = null,
    @ColumnInfo(name = "tags_json")
    val tagsJson: String = "[]",
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long? = null,
    @ColumnInfo(name = "resolution_label")
    val resolutionLabel: String? = null,
    @ColumnInfo(name = "file_size_bytes")
    val fileSizeBytes: Long,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "mediastore_uri")
    val mediastoreUri: String,
    @ColumnInfo(name = "local_filename")
    val localFilename: String,
    @ColumnInfo(name = "is_missing_on_disk")
    val isMissingOnDisk: Boolean = false,
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(tableName = "platform_sessions")
data class PlatformSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "platform")
    val platform: Platform,
    @ColumnInfo(name = "domain")
    val domain: String,
    @ColumnInfo(name = "is_authenticated")
    val isAuthenticated: Boolean = false,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long? = null,
    @ColumnInfo(name = "encrypted_cookie_filename")
    val encryptedCookieFilename: String? = null,
    @ColumnInfo(name = "cookie_status")
    val cookieStatus: CookieStatus = CookieStatus.PUBLIC_ONLY,
)

@Entity(tableName = "extractor_versions")
data class ExtractorVersionEntity(
    @PrimaryKey
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "bundled_version")
    val bundledVersion: String,
    @ColumnInfo(name = "ota_version")
    val otaVersion: String? = null,
    @ColumnInfo(name = "sha256_hash")
    val sha256Hash: String? = null,
    @ColumnInfo(name = "install_path")
    val installPath: String? = null,
    @ColumnInfo(name = "last_checked_at")
    val lastCheckedAt: Long? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = false,
)

@Entity(tableName = "adblock_whitelist")
data class AdBlockWhitelistEntity(
    @PrimaryKey
    @ColumnInfo(name = "domain")
    val domain: String,
    @ColumnInfo(name = "is_paused", defaultValue = "1")
    val isPaused: Boolean = true,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
)

@Entity(tableName = "adblock_stats")
data class AdBlockStatsEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_key")
    val dateKey: String,
    @ColumnInfo(name = "ads_blocked", defaultValue = "0")
    val adsBlocked: Long = 0L,
    @ColumnInfo(name = "popups_blocked", defaultValue = "0")
    val popupsBlocked: Long = 0L,
    @ColumnInfo(name = "trackers_blocked", defaultValue = "0")
    val trackersBlocked: Long = 0L,
)
