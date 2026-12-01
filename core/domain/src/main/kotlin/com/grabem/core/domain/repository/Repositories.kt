package com.grabem.core.domain.repository

import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.BrowserBookmark
import com.grabem.core.domain.model.DownloadBatch
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.ExtractorVersion
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.model.VaultEntry
import com.grabem.core.domain.player.ShareToPiPBehavior
import kotlinx.coroutines.flow.Flow

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setDefaultVideoResolution(resolution: String)
    suspend fun setPreferredAudioFormat(format: String)
    suspend fun setWifiOnlyDownloads(enabled: Boolean)
    suspend fun setMaxConcurrentDownloads(count: Int)
    suspend fun setSleepIntervalRange(minSec: Float, maxSec: Float)
    suspend fun setClipboardAutoDetect(enabled: Boolean)
    suspend fun setSafOutputTreeUri(uri: String)
    suspend fun setCobaltConfig(enabled: Boolean, baseUrl: String)
    suspend fun setOtaAutoUpdateChannel(channel: String)
    suspend fun setAutoPlayGrabbedVideoInWindow(enabled: Boolean) {}
    suspend fun setAutoEnterPipOnBackground(enabled: Boolean) {}
    suspend fun setAdBlockEnabled(enabled: Boolean) {}
    suspend fun setPopupBlockerEnabled(enabled: Boolean) {}
    suspend fun setCosmeticFilterEnabled(enabled: Boolean) {}
    suspend fun saveBrowserBookmarks(bookmarks: List<BrowserBookmark>) {}
    suspend fun setShareToPipBehavior(behavior: ShareToPiPBehavior) {}
    suspend fun setAutoCheckAppUpdates(enabled: Boolean) {}
    suspend fun setLastNotifiedAppVersion(version: String) {}
    suspend fun setAppUpdateCheckMetadata(checkedAtMs: Long, etag: String?) {}
}

data class MediaSaveRequest(
    val filename: String,
    val mimeType: String,
    val mediaType: MediaType,
    val customTreeUri: String? = null,
)

data class MediaSaveResult(
    val uriString: String,
    val fileSizeBytes: Long,
)

interface MediaStoreRepository {
    suspend fun saveFromUri(
        sourceUriString: String,
        request: MediaSaveRequest,
    ): Result<MediaSaveResult>

    suspend fun saveFromFilePath(
        sourcePath: String,
        request: MediaSaveRequest,
    ): Result<MediaSaveResult>

    suspend fun existsOnDisk(mediastoreUri: String): Boolean
    suspend fun deleteMedia(mediastoreUri: String): Boolean
}

interface VaultRepository {
    fun observeEntries(
        mediaType: MediaType? = null,
        query: String = "",
    ): Flow<List<VaultEntry>>

    suspend fun upsertEntries(entries: List<VaultEntry>)
    suspend fun setFavorite(entryId: String, isFavorite: Boolean)
    suspend fun softDelete(entryId: String)
    suspend fun syncVaultIntegrity(): Int
}

interface DownloadRepository {
    fun observeBatchesWithItems(): Flow<List<BatchWithItems>>
    suspend fun enqueueBatch(batch: DownloadBatch, items: List<DownloadItem>)
    suspend fun deleteBatch(batchId: String)
}

/**
 * Ephemeral decrypted cookie file handle backed by Keystore-encrypted storage.
 * Callers must invoke [close] (typically via `.use { ... }`) immediately after extractor execution.
 */
interface EphemeralCookieHandle : AutoCloseable {
    val filePath: String?
}

interface CookieVaultRepository {
    fun observeSessions(): Flow<List<PlatformSession>>
    suspend fun getSession(platform: Platform): PlatformSession?

    /**
     * Serializes raw `CookieManager.getCookie(url)` strings keyed by domain/URL into Netscape format,
     * encrypts at rest, and updates `platform_sessions`.
     */
    suspend fun syncWebViewCookies(
        platform: Platform,
        domainCookies: Map<String, String>,
    ): Result<PlatformSession>

    /**
     * Imports user-provided Netscape `cookies.txt` content (e.g. desktop export), encrypts at rest,
     * and updates `platform_sessions`.
     */
    suspend fun importNetscapeCookies(
        platform: Platform,
        rawNetscapeContent: String,
    ): Result<PlatformSession>

    suspend fun openTempCookieFile(platform: Platform): EphemeralCookieHandle

    suspend fun <T> withDecryptedCookieFile(
        platform: Platform,
        block: suspend (cookieFilePath: String?) -> T,
    ): T

    suspend fun clearSession(platform: Platform): Result<Unit>
}

interface MediaExtractorGateway {
    suspend fun probeUrl(rawUrl: String): Result<MediaProbeResult>
    suspend fun probeWithCobaltFallback(rawUrl: String): Result<MediaProbeResult>
    suspend fun getRuntimeVersions(): Result<Map<String, String>>
}

interface ExtractorVersionRepository {
    fun observeVersions(): Flow<List<ExtractorVersion>>
    suspend fun refreshRuntimeVersions(): Result<List<ExtractorVersion>>
}

data class OtaPackageCandidate(
    val packageName: String,
    val currentVersion: String?,
    val latestVersion: String,
    val wheelUrl: String,
    val sha256: String,
    val hasUpdate: Boolean,
)

data class OtaUpdateSummary(
    val updatedPackages: List<String> = emptyList(),
    val upToDatePackages: List<String> = emptyList(),
    val rolledBackPackages: List<String> = emptyList(),
    val message: String,
)

interface OtaUpdateManager {
    suspend fun checkForUpdates(): Result<List<OtaPackageCandidate>>
    suspend fun applyAvailableUpdates(manualTrigger: Boolean = true): Result<OtaUpdateSummary>
    suspend fun verifyActiveOrRollback(): Result<Boolean>
    fun schedulePeriodicUpdates()
}
