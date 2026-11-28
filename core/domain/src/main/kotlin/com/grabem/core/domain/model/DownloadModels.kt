package com.grabem.core.domain.model

import com.grabem.core.domain.player.ShareToPiPBehavior
import kotlinx.serialization.Serializable

@Serializable
data class BrowserBookmark(
    val id: String,
    val title: String,
    val url: String,
    val createdAt: Long = 0L,
)

enum class EngineUsed {
    YT_DLP,
    GALLERY_DL,
    WEBVIEW,
    DIRECT,
    COBALT,
}

enum class BatchStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    PARTIAL_FAILURE,
    FAILED,
    PAUSED,
    CANCELLED,
}

enum class ItemStatus {
    QUEUED,
    PROBING,
    RESOLVING,
    DOWNLOADING,
    MUXING,
    SAVING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class DownloadBatch(
    val batchId: String,
    val sourceUrl: String,
    val platform: Platform,
    val title: String,
    val author: String?,
    val thumbnailUrl: String?,
    val totalItems: Int,
    val completedItems: Int,
    val status: BatchStatus,
    val createdAt: Long,
    val updatedAt: Long,
)

data class DownloadItem(
    val itemId: String,
    val batchId: String,
    val itemIndex: Int = 0,
    val mediaType: MediaType,
    val engineUsed: EngineUsed,
    val formatId: String?,
    val qualityLabel: String,
    val mimeType: String,
    val targetUrl: String? = null,
    val fileSizeBytes: Long,
    val downloadedBytes: Long,
    val progressPercent: Float,
    val status: ItemStatus,
    val errorCode: String?,
    val errorMessage: String?,
    val workManagerId: String?,
    val mediastoreUri: String?,
    val localFilename: String,
    val retryCount: Int,
    val createdAt: Long,
    val completedAt: Long?,
)

data class BatchWithItems(
    val batch: DownloadBatch,
    val items: List<DownloadItem>,
)

data class VaultEntry(
    val entryId: String,
    val itemId: String?,
    val platform: Platform,
    val mediaType: MediaType,
    val title: String,
    val author: String?,
    val tags: List<String>,
    val isFavorite: Boolean,
    val durationMs: Long?,
    val resolutionLabel: String?,
    val fileSizeBytes: Long,
    val mimeType: String,
    val mediastoreUri: String,
    val localFilename: String,
    val isMissingOnDisk: Boolean,
    val isDeleted: Boolean,
    val createdAt: Long,
)

data class PlatformSession(
    val platform: Platform,
    val domain: String,
    val isAuthenticated: Boolean,
    val lastSyncedAt: Long?,
    val encryptedCookieFilename: String?,
    val cookieStatus: CookieStatus,
)

data class SniffedMedia(
    val id: String,
    val url: String,
    val pageUrl: String,
    val mimeType: String,
    val mediaType: MediaType,
    val headers: Map<String, String> = emptyMap(),
    val filenameHint: String,
    val isHlsManifest: Boolean = false,
    val isDrmProtected: Boolean = false,
    val detectedAt: Long = 0L,
)

data class ExtractorVersion(
    val packageName: String,
    val bundledVersion: String,
    val otaVersion: String?,
    val sha256Hash: String?,
    val installPath: String?,
    val lastCheckedAt: Long?,
    val isActive: Boolean,
)

data class UserPreferences(
    val defaultVideoResolution: String = "1080p",
    val preferredAudioFormat: String = "m4a",
    val wifiOnlyDownloads: Boolean = true,
    val maxConcurrentDownloads: Int = 2,
    val sleepIntervalMinSec: Float = 1.0f,
    val sleepIntervalMaxSec: Float = 3.0f,
    val clipboardAutoDetect: Boolean = true,
    val safOutputTreeUri: String = "",
    val cobaltEnabled: Boolean = false,
    val cobaltBaseUrl: String = "",
    val otaAutoUpdateChannel: String = "stable",
    val autoPlayGrabbedVideoInWindow: Boolean = true,
    val autoEnterPipOnBackground: Boolean = true,
    val adblockEnabled: Boolean = true,
    val popupBlockerEnabled: Boolean = true,
    val cosmeticFilterEnabled: Boolean = true,
    val browserBookmarks: List<BrowserBookmark> = emptyList(),
    val shareToPipBehavior: ShareToPiPBehavior = ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD,
    val autoCheckAppUpdates: Boolean = true,
    val lastNotifiedAppVersion: String = "",
    val lastAppUpdateCheckAtMs: Long = 0L,
    val appUpdateEtag: String = "",
)
