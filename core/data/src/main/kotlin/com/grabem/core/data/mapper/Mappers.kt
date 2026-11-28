package com.grabem.core.data.mapper

import com.grabem.core.data.db.entity.BatchWithItemsRelation
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.data.db.entity.PlatformSessionEntity
import com.grabem.core.data.db.entity.VaultEntryEntity
import com.grabem.core.domain.model.BatchWithItems
import com.grabem.core.domain.model.DownloadBatch
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.ExtractorVersion
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.VaultEntry
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

fun DownloadBatchEntity.toDomain(): DownloadBatch = DownloadBatch(
    batchId = batchId,
    sourceUrl = sourceUrl,
    platform = platform,
    title = title,
    author = author,
    thumbnailUrl = thumbnailUrl,
    totalItems = totalItems,
    completedItems = completedItems,
    status = status,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun DownloadBatch.toEntity(): DownloadBatchEntity = DownloadBatchEntity(
    batchId = batchId,
    sourceUrl = sourceUrl,
    platform = platform,
    title = title,
    author = author,
    thumbnailUrl = thumbnailUrl,
    totalItems = totalItems,
    completedItems = completedItems,
    status = status,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun DownloadItemEntity.toDomain(): DownloadItem = DownloadItem(
    itemId = itemId,
    batchId = batchId,
    itemIndex = itemIndex,
    mediaType = mediaType,
    engineUsed = engineUsed,
    formatId = formatId,
    qualityLabel = qualityLabel,
    mimeType = mimeType,
    targetUrl = targetUrl,
    fileSizeBytes = fileSizeBytes,
    downloadedBytes = downloadedBytes,
    progressPercent = progressPercent,
    status = status,
    errorCode = errorCode,
    errorMessage = errorMessage,
    workManagerId = workManagerId,
    mediastoreUri = mediastoreUri,
    localFilename = localFilename,
    retryCount = retryCount,
    createdAt = createdAt,
    completedAt = completedAt,
)

fun DownloadItem.toEntity(): DownloadItemEntity = DownloadItemEntity(
    itemId = itemId,
    batchId = batchId,
    itemIndex = itemIndex,
    mediaType = mediaType,
    engineUsed = engineUsed,
    formatId = formatId,
    qualityLabel = qualityLabel,
    mimeType = mimeType,
    targetUrl = targetUrl,
    fileSizeBytes = fileSizeBytes,
    downloadedBytes = downloadedBytes,
    progressPercent = progressPercent,
    status = status,
    errorCode = errorCode,
    errorMessage = errorMessage,
    workManagerId = workManagerId,
    mediastoreUri = mediastoreUri,
    localFilename = localFilename,
    retryCount = retryCount,
    createdAt = createdAt,
    completedAt = completedAt,
)

fun BatchWithItemsRelation.toDomain(): BatchWithItems = BatchWithItems(
    batch = batch.toDomain(),
    items = items.map { it.toDomain() },
)

fun VaultEntryEntity.toDomain(): VaultEntry {
    val parsedTags = runCatching { json.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList())
    return VaultEntry(
        entryId = entryId,
        itemId = itemId,
        platform = platform,
        mediaType = mediaType,
        title = title,
        author = author,
        tags = parsedTags,
        isFavorite = isFavorite,
        durationMs = durationMs,
        resolutionLabel = resolutionLabel,
        fileSizeBytes = fileSizeBytes,
        mimeType = mimeType,
        mediastoreUri = mediastoreUri,
        localFilename = localFilename,
        isMissingOnDisk = isMissingOnDisk,
        isDeleted = isDeleted,
        createdAt = createdAt,
    )
}

fun VaultEntry.toEntity(): VaultEntryEntity = VaultEntryEntity(
    entryId = entryId,
    itemId = itemId,
    platform = platform,
    mediaType = mediaType,
    title = title,
    author = author,
    tagsJson = json.encodeToString(tags),
    isFavorite = isFavorite,
    durationMs = durationMs,
    resolutionLabel = resolutionLabel,
    fileSizeBytes = fileSizeBytes,
    mimeType = mimeType,
    mediastoreUri = mediastoreUri,
    localFilename = localFilename,
    isMissingOnDisk = isMissingOnDisk,
    isDeleted = isDeleted,
    createdAt = createdAt,
)

fun PlatformSessionEntity.toDomain(): PlatformSession = PlatformSession(
    platform = platform,
    domain = domain,
    isAuthenticated = isAuthenticated,
    lastSyncedAt = lastSyncedAt,
    encryptedCookieFilename = encryptedCookieFilename,
    cookieStatus = cookieStatus,
)

fun PlatformSession.toEntity(): PlatformSessionEntity = PlatformSessionEntity(
    platform = platform,
    domain = domain,
    isAuthenticated = isAuthenticated,
    lastSyncedAt = lastSyncedAt,
    encryptedCookieFilename = encryptedCookieFilename,
    cookieStatus = cookieStatus,
)

fun ExtractorVersionEntity.toDomain(): ExtractorVersion = ExtractorVersion(
    packageName = packageName,
    bundledVersion = bundledVersion,
    otaVersion = otaVersion,
    sha256Hash = sha256Hash,
    installPath = installPath,
    lastCheckedAt = lastCheckedAt,
    isActive = isActive,
)

fun ExtractorVersion.toEntity(): ExtractorVersionEntity = ExtractorVersionEntity(
    packageName = packageName,
    bundledVersion = bundledVersion,
    otaVersion = otaVersion,
    sha256Hash = sha256Hash,
    installPath = installPath,
    lastCheckedAt = lastCheckedAt,
    isActive = isActive,
)
