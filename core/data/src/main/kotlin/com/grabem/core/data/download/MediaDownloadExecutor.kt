package com.grabem.core.data.download

import android.content.Context
import androidx.room.withTransaction
import com.grabem.core.data.db.GrabEmDatabase
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.dao.VaultDao
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.data.db.entity.VaultEntryEntity
import com.grabem.core.domain.media.ImageConvertFormat
import com.grabem.core.domain.media.MediaPostProcessor
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.MediaSaveRequest
import com.grabem.core.domain.repository.MediaStoreRepository
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.ExtractorBridge
import com.grabem.core.extractor.ExtractorException
import com.grabem.core.extractor.cobalt.CobaltFallbackClient
import com.grabem.core.extractor.dto.ExtractorErrorCode
import com.grabem.core.extractor.dto.ResolveDirectResponse
import com.grabem.core.extractor.dto.ResolvedStreamDto
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

sealed interface DownloadExecutionOutcome {
    data class Completed(
        val mediastoreUri: String,
        val vaultEntryId: String = "",
        val title: String = "",
        val filename: String = "",
    ) : DownloadExecutionOutcome
    data object StoppedPaused : DownloadExecutionOutcome
    data object StoppedCancelled : DownloadExecutionOutcome
    data class RetryableFailure(val errorCode: String, val message: String) : DownloadExecutionOutcome
    data class PermanentFailure(val errorCode: String, val message: String) : DownloadExecutionOutcome
}

data class DownloadNotificationUpdate(
    val title: String,
    val stageText: String,
    val progressPercent: Int?,
    val speedBytesPerSec: Float = 0f,
)

/**
 * Dynamic permit gate ensuring concurrent active downloads never exceed
 * `UserPreferences.maxConcurrentDownloads`.
 */
@Singleton
class DownloadConcurrencyGate @Inject constructor() {
    private val inFlightCount = AtomicInteger(0)

    suspend fun <T> withPermit(
        maxConcurrent: Int,
        isStopped: () -> Boolean,
        block: suspend () -> T,
    ): T {
        val cap = maxConcurrent.coerceIn(1, 4)
        while (true) {
            if (isStopped()) throw DownloadCancelledException(isPaused = false)
            val current = inFlightCount.get()
            if (current < cap && inFlightCount.compareAndSet(current, current + 1)) {
                break
            }
            delay(150L)
        }
        return try {
            block()
        } finally {
            inFlightCount.decrementAndGet()
        }
    }
}

/**
 * Orchestrates the per-item download lifecycle:
 * `QUEUED -> PROBING -> DOWNLOADING -> [MUXING] -> SAVING -> COMPLETED / FAILED / PAUSED / CANCELLED`.
 */
@Singleton
class MediaDownloadExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: GrabEmDatabase,
    private val batchDao: DownloadBatchDao,
    private val itemDao: DownloadItemDao,
    private val vaultDao: VaultDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val cookieVaultRepository: CookieVaultRepository,
    private val extractorBridge: ExtractorBridge,
    private val cobaltFallbackClient: CobaltFallbackClient,
    private val binaryDownloader: BinaryStreamDownloader,
    private val mediaPostProcessor: MediaPostProcessor,
    private val mediaStoreRepository: MediaStoreRepository,
    private val rateLimiter: HostRateLimiter,
    private val concurrencyGate: DownloadConcurrencyGate,
) {

    internal var nowProvider: () -> Long = { System.currentTimeMillis() }

    suspend fun executeItem(
        itemId: String,
        runAttemptCount: Int = 0,
        isWorkerStopped: () -> Boolean = { false },
        onNotify: suspend (DownloadNotificationUpdate) -> Unit = {},
    ): DownloadExecutionOutcome {
        val initialItem = itemDao.getItemById(itemId)
            ?: return DownloadExecutionOutcome.PermanentFailure("ITEM_NOT_FOUND", "Download item $itemId missing")
        val batch = batchDao.getBatchById(initialItem.batchId)
            ?: return DownloadExecutionOutcome.PermanentFailure("BATCH_NOT_FOUND", "Parent batch ${initialItem.batchId} missing")

        when (initialItem.status) {
            ItemStatus.CANCELLED -> return DownloadExecutionOutcome.StoppedCancelled
            ItemStatus.PAUSED -> return DownloadExecutionOutcome.StoppedPaused
            ItemStatus.COMPLETED -> {
                val existingUri = initialItem.mediastoreUri
                if (!existingUri.isNullOrBlank()) {
                    return DownloadExecutionOutcome.Completed(existingUri)
                }
            }
            else -> Unit
        }

        val prefs = preferencesRepository.preferences.first()
        val itemCacheDir = tempDirForItem(context, itemId).apply { mkdirs() }
        var preservePartForPause = false

        try {
            return concurrencyGate.withPermit(
                maxConcurrent = prefs.maxConcurrentDownloads,
                isStopped = isWorkerStopped,
            ) {
                executeInsidePermit(
                    initialItem = initialItem,
                    batch = batch,
                    prefs = prefs,
                    itemCacheDir = itemCacheDir,
                    runAttemptCount = runAttemptCount,
                    isWorkerStopped = isWorkerStopped,
                    onNotify = onNotify,
                    onPreservePause = { preservePartForPause = true },
                )
            }
        } catch (cancel: DownloadCancelledException) {
            val fresh = itemDao.getItemById(itemId)
            val isPaused = cancel.isPaused || fresh?.status == ItemStatus.PAUSED
            if (isPaused) {
                preservePartForPause = true
                itemDao.updateStatus(itemId, ItemStatus.PAUSED)
                DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
                return DownloadExecutionOutcome.StoppedPaused
            }
            itemDao.updateStatus(itemId, ItemStatus.CANCELLED)
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
            return DownloadExecutionOutcome.StoppedCancelled
        } finally {
            if (!preservePartForPause) {
                itemCacheDir.deleteRecursively()
            }
        }
    }

    private suspend fun executeInsidePermit(
        initialItem: DownloadItemEntity,
        batch: DownloadBatchEntity,
        prefs: UserPreferences,
        itemCacheDir: File,
        runAttemptCount: Int,
        isWorkerStopped: () -> Boolean,
        onNotify: suspend (DownloadNotificationUpdate) -> Unit,
        onPreservePause: () -> Unit,
    ): DownloadExecutionOutcome {
        val itemId = initialItem.itemId
        val checkPaused = suspend { itemDao.getItemById(itemId)?.status == ItemStatus.PAUSED }
        val checkCancelled = suspend {
            isWorkerStopped() || itemDao.getItemById(itemId)?.status == ItemStatus.CANCELLED
        }

        // Fast-path for direct Android Share Sheet content:// URIs (LINE, Discord, Gallery shares)
        val directTargetUrl = initialItem.targetUrl
        if (directTargetUrl != null && directTargetUrl.startsWith("content://", ignoreCase = true)) {
            itemDao.updateStatus(itemId, ItemStatus.SAVING)
            onNotify(DownloadNotificationUpdate(batch.title, "Saving shared media", null))
            val saveResult = mediaStoreRepository.saveFromUri(
                sourceUriString = directTargetUrl,
                request = MediaSaveRequest(
                    filename = initialItem.localFilename,
                    mimeType = initialItem.mimeType.ifBlank {
                        if (initialItem.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
                    },
                    mediaType = initialItem.mediaType,
                    customTreeUri = prefs.safOutputTreeUri.takeIf { it.isNotBlank() },
                ),
            ).getOrElse { error ->
                return handleFailure(
                    itemId = itemId,
                    batch = batch,
                    error = error,
                    runAttemptCount = runAttemptCount,
                    onPreservePause = onPreservePause,
                )
            }
            val completedAt = nowProvider()
            val directVaultEntryId = "vault_${UUID.randomUUID()}"
            database.withTransaction {
                itemDao.updateProgress(
                    itemId = itemId,
                    downloadedBytes = saveResult.fileSizeBytes,
                    fileSizeBytes = saveResult.fileSizeBytes,
                    progressPercent = 100f,
                    status = ItemStatus.COMPLETED,
                )
                itemDao.markCompleted(
                    itemId = itemId,
                    mediastoreUri = saveResult.uriString,
                    completedAt = completedAt,
                )
                vaultDao.upsertEntry(
                    VaultEntryEntity(
                        entryId = directVaultEntryId,
                        itemId = itemId,
                        platform = batch.platform,
                        mediaType = initialItem.mediaType,
                        title = batch.title,
                        author = batch.author,
                        tagsJson = "[]",
                        isFavorite = false,
                        durationMs = null,
                        resolutionLabel = initialItem.qualityLabel,
                        fileSizeBytes = saveResult.fileSizeBytes,
                        mimeType = initialItem.mimeType,
                        mediastoreUri = saveResult.uriString,
                        localFilename = initialItem.localFilename,
                        isMissingOnDisk = false,
                        isDeleted = false,
                        createdAt = completedAt,
                    ),
                )
            }
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, completedAt)
            return DownloadExecutionOutcome.Completed(
                mediastoreUri = saveResult.uriString,
                vaultEntryId = directVaultEntryId,
                title = batch.title,
                filename = initialItem.localFilename,
            )
        }

        // 1. PROBING (Just-in-time fresh stream resolution + cookie handoff)
        itemDao.updateStatus(itemId, ItemStatus.PROBING)
        DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
        onNotify(DownloadNotificationUpdate(batch.title, "Resolving fresh stream URL", null))

        val sessionCookieActive = cookieVaultRepository.getSession(batch.platform)?.isAuthenticated == true
        rateLimiter.awaitTurn(
            url = batch.sourceUrl,
            minSleepSec = prefs.sleepIntervalMinSec,
            maxSleepSec = prefs.sleepIntervalMaxSec,
            hasCookies = sessionCookieActive,
        )

        if (checkPaused()) {
            onPreservePause()
            return DownloadExecutionOutcome.StoppedPaused
        }
        if (checkCancelled()) return DownloadExecutionOutcome.StoppedCancelled

        val resolvedResult = resolveFreshStreams(
            item = initialItem,
            batch = batch,
        )

        val resolved = resolvedResult.getOrElse { error ->
            return handleFailure(
                itemId = itemId,
                batch = batch,
                error = error,
                runAttemptCount = runAttemptCount,
                onPreservePause = onPreservePause,
            )
        }

        // 2. DOWNLOADING
        itemDao.updateStatus(itemId, ItemStatus.DOWNLOADING)
        DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
        onNotify(DownloadNotificationUpdate(batch.title, "Downloading", 0))

        var lastStatusCheckMs = 0L
        var cachedStatus = ItemStatus.DOWNLOADING
        suspend fun refreshStatusThrottled(): ItemStatus {
            val now = nowProvider()
            if (now - lastStatusCheckMs >= 300L) {
                lastStatusCheckMs = now
                cachedStatus = runCatching { itemDao.getItemById(itemId)?.status }.getOrNull() ?: cachedStatus
            }
            return cachedStatus
        }

        val downloadedFiles = downloadResolvedStreams(
            item = initialItem,
            batch = batch,
            resolved = resolved,
            prefs = prefs,
            itemCacheDir = itemCacheDir,
            isPaused = { refreshStatusThrottled() == ItemStatus.PAUSED },
            isStopped = { isWorkerStopped() || refreshStatusThrottled() == ItemStatus.CANCELLED },
            onProgress = { downloaded, total, speed ->
                val pct = if (total > 0L) ((downloaded.toFloat() / total.toFloat()) * 100f).coerceIn(0f, 100f) else 0f
                itemDao.updateProgress(
                    itemId = itemId,
                    downloadedBytes = downloaded,
                    fileSizeBytes = total,
                    progressPercent = pct,
                    status = ItemStatus.DOWNLOADING,
                )
                onNotify(
                    DownloadNotificationUpdate(
                        title = batch.title,
                        stageText = "Downloading",
                        progressPercent = if (total > 0L) pct.toInt() else null,
                        speedBytesPerSec = speed,
                    ),
                )
            },
        ).getOrElse { error ->
            return handleFailure(
                itemId = itemId,
                batch = batch,
                error = error,
                runAttemptCount = runAttemptCount,
                onPreservePause = onPreservePause,
            )
        }

        rateLimiter.resetHost(batch.sourceUrl)

        if (checkPaused()) {
            onPreservePause()
            return DownloadExecutionOutcome.StoppedPaused
        }
        if (checkCancelled()) return DownloadExecutionOutcome.StoppedCancelled

        // 3. MUXING / CONVERSION (when split tracks, HLS remux, audio extraction, or WEBP conversion needed)
        val postProcessed = maybePostProcess(
            item = initialItem,
            batch = batch,
            downloaded = downloadedFiles,
            itemCacheDir = itemCacheDir,
            onNotify = onNotify,
        ).getOrElse { error ->
            return handleFailure(
                itemId = itemId,
                batch = batch,
                error = error,
                runAttemptCount = runAttemptCount,
                onPreservePause = onPreservePause,
            )
        }

        // 4. SAVING (MediaStore atomic IS_PENDING commit)
        itemDao.updateStatus(itemId, ItemStatus.SAVING)
        onNotify(DownloadNotificationUpdate(batch.title, "Saving to Gallery", null))

        val finalFilename = adjustFilenameExtension(initialItem.localFilename, postProcessed.mimeType)
        val saveResult = mediaStoreRepository.saveFromFilePath(
            sourcePath = postProcessed.file.absolutePath,
            request = MediaSaveRequest(
                filename = finalFilename,
                mimeType = postProcessed.mimeType,
                mediaType = initialItem.mediaType,
                customTreeUri = prefs.safOutputTreeUri.takeIf { it.isNotBlank() },
            ),
        ).getOrElse { error ->
            return handleFailure(
                itemId = itemId,
                batch = batch,
                error = error,
                runAttemptCount = runAttemptCount,
                onPreservePause = onPreservePause,
            )
        }

        // 5. COMPLETED + Vault insert + Aggregate Recompute
        val completedAt = nowProvider()
        val savedVaultEntryId = "vault_${UUID.randomUUID()}"
        database.withTransaction {
            itemDao.updateProgress(
                itemId = itemId,
                downloadedBytes = saveResult.fileSizeBytes,
                fileSizeBytes = saveResult.fileSizeBytes,
                progressPercent = 100f,
                status = ItemStatus.COMPLETED,
            )
            itemDao.markCompleted(
                itemId = itemId,
                mediastoreUri = saveResult.uriString,
                completedAt = completedAt,
            )
            vaultDao.upsertEntry(
                VaultEntryEntity(
                    entryId = savedVaultEntryId,
                    itemId = itemId,
                    platform = batch.platform,
                    mediaType = initialItem.mediaType,
                    title = batch.title,
                    author = batch.author,
                    tagsJson = "[]",
                    isFavorite = false,
                    durationMs = null,
                    resolutionLabel = initialItem.qualityLabel,
                    fileSizeBytes = saveResult.fileSizeBytes,
                    mimeType = postProcessed.mimeType,
                    mediastoreUri = saveResult.uriString,
                    localFilename = finalFilename,
                    isMissingOnDisk = false,
                    isDeleted = false,
                    createdAt = completedAt,
                ),
            )
        }
        DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, completedAt)
        return DownloadExecutionOutcome.Completed(
            mediastoreUri = saveResult.uriString,
            vaultEntryId = savedVaultEntryId,
            title = batch.title,
            filename = finalFilename,
        )
    }

    private suspend fun resolveFreshStreams(
        item: DownloadItemEntity,
        batch: DownloadBatchEntity,
    ): Result<ResolveDirectResponse> {
        val directTarget = item.targetUrl
        if (item.engineUsed == EngineUsed.DIRECT && !directTarget.isNullOrBlank()) {
            return Result.success(
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto(
                            role = "SINGLE",
                            url = directTarget,
                            mimeType = item.mimeType,
                            headers = item.requestHeaders,
                        ),
                    ),
                    requiresMuxing = false,
                    targetExt = extensionForMime(item.mimeType),
                ),
            )
        }

        if (item.engineUsed == EngineUsed.COBALT && cobaltFallbackClient.isConfigured()) {
            val cobaltResolved = cobaltFallbackClient.resolveDirectFallback(
                url = batch.sourceUrl,
                preferredAudioOnly = item.mediaType == MediaType.AUDIO,
            )
            if (cobaltResolved.ok && cobaltResolved.streams.isNotEmpty()) {
                return Result.success(cobaltResolved)
            }
        }

        val primaryResult = cookieVaultRepository.withDecryptedCookieFile(batch.platform) { cookiesPath ->
            extractorBridge.resolveDirectUrls(
                canonicalUrl = batch.sourceUrl,
                engineUsed = item.engineUsed.name,
                itemIndex = item.itemIndex,
                formatId = item.formatId,
                cookiesPath = cookiesPath,
            )
        }

        if (primaryResult.isSuccess) {
            return primaryResult
        }

        // WebView-sniffed item fallback when probe metadata wasn't directly resolvable via Python
        if (!directTarget.isNullOrBlank()) {
            val isHls = directTarget.contains(".m3u8", ignoreCase = true)
            return Result.success(
                ResolveDirectResponse(
                    ok = true,
                    streams = listOf(
                        ResolvedStreamDto(
                            // HLS playlists still need the Python remux pipeline, but browser
                            // replay headers keep authenticated MP4 CDNs working.
                            role = if (isHls) "HLS_PLAYLIST" else "SINGLE",
                            url = directTarget,
                            mimeType = item.mimeType,
                            headers = item.requestHeaders,
                        ),
                    ),
                    requiresMuxing = false,
                    targetExt = extensionForMime(item.mimeType),
                ),
            )
        }

        // Stateless Cobalt fallback (strict zero-cookie invariant preserved)
        if (cobaltFallbackClient.isConfigured()) {
            val fallback = cobaltFallbackClient.resolveDirectFallback(
                url = batch.sourceUrl,
                preferredAudioOnly = item.mediaType == MediaType.AUDIO,
            )
            if (fallback.ok && fallback.streams.isNotEmpty()) {
                return Result.success(fallback)
            }
        }

        return primaryResult
    }

    private suspend fun downloadResolvedStreams(
        item: DownloadItemEntity,
        batch: DownloadBatchEntity,
        resolved: ResolveDirectResponse,
        prefs: UserPreferences,
        itemCacheDir: File,
        isPaused: suspend () -> Boolean,
        isStopped: suspend () -> Boolean,
        onProgress: suspend (Long, Long, Float) -> Unit,
    ): Result<DownloadedPayload> {
        val streams = resolved.streams
        if (streams.isEmpty()) {
            return Result.failure(
                ExtractorException(
                    com.grabem.core.extractor.dto.ExtractorErrorDto(
                        code = ExtractorErrorCode.UNSUPPORTED_URL,
                        message = "No downloadable streams returned",
                        platform = batch.platform.name,
                    ),
                ),
            )
        }

        // Protocol handoff to Python downloader for HLS playlists
        val firstStream = streams.first()
        if (streams.size == 1 && firstStream.role.equals("HLS_PLAYLIST", ignoreCase = true)) {
            val partPath = File(itemCacheDir, "hls_payload.mp4").absolutePath
            return cookieVaultRepository.withDecryptedCookieFile(batch.platform) { cookiesPath ->
                extractorBridge.downloadMedia(
                    jobId = item.itemId,
                    // Download the sniffed manifest itself, not the surrounding page URL.
                    canonicalUrl = firstStream.url,
                    formatId = item.formatId.takeIf { item.engineUsed != EngineUsed.WEBVIEW },
                    outputPartPath = partPath,
                    cookiesPath = cookiesPath,
                    httpHeaders = firstStream.headers,
                    sleepMinSec = prefs.sleepIntervalMinSec,
                    sleepMaxSec = prefs.sleepIntervalMaxSec,
                    onProgress = { ev ->
                        // Best-effort non-suspend callback bridge when Python reports progress
                        val pct = if (ev.totalBytes > 0L) ((ev.downloadedBytes.toFloat() / ev.totalBytes) * 100f) else 0f
                        // Worker updates occur via OkHttp loop or final completion
                        if (pct >= 0f) Unit
                    },
                ).map { resolvedPath ->
                    DownloadedPayload.Single(
                        file = File(resolvedPath),
                        mimeType = firstStream.mimeType,
                        needsMp4Remux = true,
                    )
                }
            }
        }

        // Split DASH / muxed two-track transfer (`video` + `audio`)
        if (streams.size >= 2) {
            val videoStream = streams.firstOrNull { it.role.equals("VIDEO", ignoreCase = true) } ?: streams[0]
            val audioStream = streams.firstOrNull { it.role.equals("AUDIO", ignoreCase = true) } ?: streams[1]

            val videoPart = File(itemCacheDir, "video.part")
            val audioPart = File(itemCacheDir, "audio.part")

            binaryDownloader.downloadToPartFile(
                url = videoStream.url,
                headers = videoStream.headers,
                partFile = videoPart,
                isStopped = isStopped,
                isPaused = isPaused,
                onProgress = { dl, total, speed ->
                    onProgress(dl / 2L, total, speed)
                },
            ).getOrElse { return Result.failure(it) }

            binaryDownloader.downloadToPartFile(
                url = audioStream.url,
                headers = audioStream.headers,
                partFile = audioPart,
                isStopped = isStopped,
                isPaused = isPaused,
                onProgress = { dl, total, speed ->
                    onProgress(videoPart.length() + dl, videoPart.length() + total, speed)
                },
            ).getOrElse { return Result.failure(it) }

            return Result.success(
                DownloadedPayload.SplitAv(
                    videoFile = videoPart,
                    audioFile = audioPart,
                    targetExt = resolved.targetExt,
                ),
            )
        }

        // Single direct HTTP(S) download
        val partFile = File(itemCacheDir, "single.part")
        val bytes = binaryDownloader.downloadToPartFile(
            url = firstStream.url,
            headers = firstStream.headers,
            partFile = partFile,
            isStopped = isStopped,
            isPaused = isPaused,
            onProgress = onProgress,
        ).getOrElse { return Result.failure(it) }

        check(bytes >= 0L && partFile.exists())
        return Result.success(
            DownloadedPayload.Single(
                file = partFile,
                mimeType = firstStream.mimeType.ifBlank { item.mimeType },
                needsMp4Remux = resolved.requiresMuxing,
            ),
        )
    }

    private suspend fun maybePostProcess(
        item: DownloadItemEntity,
        batch: DownloadBatchEntity,
        downloaded: DownloadedPayload,
        itemCacheDir: File,
        onNotify: suspend (DownloadNotificationUpdate) -> Unit,
    ): Result<ProcessedOutputFile> {
        return when (downloaded) {
            is DownloadedPayload.SplitAv -> {
                itemDao.updateStatus(item.itemId, ItemStatus.MUXING)
                onNotify(DownloadNotificationUpdate(batch.title, "Muxing video & audio", null))
                val outFile = File(itemCacheDir, "muxed_output.mp4")
                mediaPostProcessor.muxVideoAndAudio(
                    videoPath = downloaded.videoFile.absolutePath,
                    audioPath = downloaded.audioFile.absolutePath,
                    outputPath = outFile.absolutePath,
                ).map { out ->
                    ProcessedOutputFile(File(out.outputPath), out.mimeType)
                }
            }

            is DownloadedPayload.Single -> {
                val srcMime = downloaded.mimeType.lowercase(Locale.US)
                val targetMime = item.mimeType.lowercase(Locale.US)

                when {
                    item.mediaType == MediaType.IMAGE &&
                        (srcMime == "image/webp" || downloaded.file.name.endsWith(".webp", ignoreCase = true)) &&
                        (targetMime == "image/jpeg" || targetMime == "image/png" ||
                            item.localFilename.endsWith(".jpg", ignoreCase = true) ||
                            item.localFilename.endsWith(".png", ignoreCase = true)) -> {
                        itemDao.updateStatus(item.itemId, ItemStatus.MUXING)
                        onNotify(DownloadNotificationUpdate(batch.title, "Converting WebP image", null))
                        val isPng = targetMime == "image/png" || item.localFilename.endsWith(".png", ignoreCase = true)
                        val outFile = File(itemCacheDir, if (isPng) "converted.png" else "converted.jpg")
                        mediaPostProcessor.convertWebpImage(
                            inputPath = downloaded.file.absolutePath,
                            outputPath = outFile.absolutePath,
                            targetFormat = if (isPng) ImageConvertFormat.PNG else ImageConvertFormat.JPEG,
                        ).map { out ->
                            ProcessedOutputFile(File(out.outputPath), out.mimeType)
                        }
                    }

                    item.mediaType == MediaType.AUDIO && srcMime.startsWith("video/") -> {
                        itemDao.updateStatus(item.itemId, ItemStatus.MUXING)
                        onNotify(DownloadNotificationUpdate(batch.title, "Extracting audio track", null))
                        val isMp3 = targetMime == "audio/mpeg" || item.localFilename.endsWith(".mp3", ignoreCase = true)
                        val ext = if (isMp3) "mp3" else "m4a"
                        val outFile = File(itemCacheDir, "extracted.$ext")
                        mediaPostProcessor.extractAudio(
                            inputPath = downloaded.file.absolutePath,
                            outputPath = outFile.absolutePath,
                            targetFormat = ext,
                        ).map { out ->
                            ProcessedOutputFile(File(out.outputPath), out.mimeType)
                        }
                    }

                    downloaded.needsMp4Remux -> {
                        itemDao.updateStatus(item.itemId, ItemStatus.MUXING)
                        onNotify(DownloadNotificationUpdate(batch.title, "Finalizing MP4 container", null))
                        val outFile = File(itemCacheDir, "remuxed.mp4")
                        mediaPostProcessor.remuxToMp4(
                            inputPath = downloaded.file.absolutePath,
                            outputPath = outFile.absolutePath,
                        ).map { out ->
                            ProcessedOutputFile(File(out.outputPath), out.mimeType)
                        }
                    }

                    else -> Result.success(
                        ProcessedOutputFile(
                            file = downloaded.file,
                            mimeType = downloaded.mimeType.ifBlank { item.mimeType },
                        ),
                    )
                }
            }
        }
    }

    private suspend fun handleFailure(
        itemId: String,
        batch: DownloadBatchEntity,
        error: Throwable,
        runAttemptCount: Int,
        onPreservePause: () -> Unit,
    ): DownloadExecutionOutcome {
        if (error is DownloadCancelledException) {
            if (error.isPaused) {
                onPreservePause()
                itemDao.updateStatus(itemId, ItemStatus.PAUSED)
                DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
                return DownloadExecutionOutcome.StoppedPaused
            }
            itemDao.updateStatus(itemId, ItemStatus.CANCELLED)
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
            return DownloadExecutionOutcome.StoppedCancelled
        }

        val (errorCode, retryable, message) = when (error) {
            is ExtractorException -> Triple(
                error.error.code.name,
                error.error.retryable,
                error.error.message,
            )
            is DownloadHttpException -> Triple(
                error.errorCode,
                error.httpCode == 429 || error.httpCode >= 500,
                error.message,
            )
            is java.io.IOException -> Triple(
                "NETWORK_ERROR",
                true,
                error.message ?: "Network error during transfer",
            )
            else -> Triple(
                "POST_PROCESS_ERROR",
                false,
                error.message ?: error::class.java.simpleName,
            )
        }

        if (errorCode == "RATE_LIMITED") {
            rateLimiter.reportRateLimit(batch.sourceUrl)
        }

        if (retryable && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            itemDao.recordRetryableFailure(
                itemId = itemId,
                status = ItemStatus.QUEUED,
                errorCode = errorCode,
                errorMessage = message,
            )
            DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
            return DownloadExecutionOutcome.RetryableFailure(errorCode, message)
        }

        itemDao.markFailed(
            itemId = itemId,
            errorCode = errorCode,
            errorMessage = message,
        )
        DownloadBatchAggregateCalculator.recompute(batchDao, itemDao, batch.batchId, nowProvider())
        return DownloadExecutionOutcome.PermanentFailure(errorCode, message)
    }

    private fun adjustFilenameExtension(filename: String, actualMimeType: String): String {
        val ext = extensionForMime(actualMimeType)
        val base = filename.substringBeforeLast('.', missingDelimiterValue = filename)
        return "$base.$ext"
    }

    private fun extensionForMime(mimeType: String): String = when (mimeType.lowercase(Locale.US)) {
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/aac" -> "m4a"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "mp4"
    }

    private sealed interface DownloadedPayload {
        data class Single(
            val file: File,
            val mimeType: String,
            val needsMp4Remux: Boolean,
        ) : DownloadedPayload

        data class SplitAv(
            val videoFile: File,
            val audioFile: File,
            val targetExt: String,
        ) : DownloadedPayload
    }

    private data class ProcessedOutputFile(
        val file: File,
        val mimeType: String,
    )

    companion object {
        const val MAX_RETRY_ATTEMPTS = 3

        fun tempDirForItem(context: Context, itemId: String): File {
            val safeId = itemId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return File(context.cacheDir, "partial_downloads/$safeId")
        }
    }
}
