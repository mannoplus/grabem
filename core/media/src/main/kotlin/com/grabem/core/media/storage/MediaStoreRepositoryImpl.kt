package com.grabem.core.media.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.repository.MediaSaveRequest
import com.grabem.core.domain.repository.MediaSaveResult
import com.grabem.core.domain.repository.MediaStoreRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Singleton
class MediaStoreRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MediaStoreRepository {

    private val resolver: ContentResolver get() = context.contentResolver

    override suspend fun saveFromUri(
        sourceUriString: String,
        request: MediaSaveRequest,
    ): Result<MediaSaveResult> = withContext(ioDispatcher) {
        runCatching {
            val sourceUri = Uri.parse(sourceUriString)
            val input = resolver.openInputStream(sourceUri)
                ?: error("Unable to open input stream for $sourceUriString")
            input.use { stream ->
                writeStream(stream, request)
            }
        }
    }

    override suspend fun saveFromFilePath(
        sourcePath: String,
        request: MediaSaveRequest,
    ): Result<MediaSaveResult> = withContext(ioDispatcher) {
        runCatching {
            val file = File(sourcePath)
            require(file.exists() && file.isFile) { "Source file missing: $sourcePath" }
            FileInputStream(file).use { stream ->
                writeStream(stream, request)
            }
        }
    }

    override suspend fun existsOnDisk(mediastoreUri: String): Boolean = withContext(ioDispatcher) {
        runCatching {
            val uri = Uri.parse(mediastoreUri)
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val path = uri.path ?: return@runCatching false
                val file = File(path)
                file.exists() && file.length() > 0L
            } else {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.length != 0L
                } ?: false
            }
        }.getOrDefault(false)
    }

    override suspend fun deleteMedia(mediastoreUri: String): Boolean = withContext(ioDispatcher) {
        runCatching {
            val uri = Uri.parse(mediastoreUri)
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                uri.path?.let { File(it).delete() } ?: false
            } else {
                resolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    private suspend fun writeStream(
        input: InputStream,
        request: MediaSaveRequest,
    ): MediaSaveResult {
        val normalizedRequest = request.copy(mimeType = normalizedMimeFor(request))
        val safeName = ensureFilenameExtension(
            sanitizeFilename(request.filename),
            normalizedRequest.mimeType,
        )
        val treeUriStr = request.customTreeUri?.takeIf { it.isNotBlank() }
        if (treeUriStr != null) {
            return writeToSafTree(input, safeName, normalizedRequest.mimeType, Uri.parse(treeUriStr))
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeToMediaStoreQPlus(input, safeName, normalizedRequest)
        } else {
            writeToLegacyPublicDirectory(input, safeName, normalizedRequest)
        }
    }

    /**
     * Never let a mislabelled upstream MIME type drop a video into the Images collection:
     * the [MediaType] decides the collection, and the MIME is normalised to match it.
     */
    private fun normalizedMimeFor(request: MediaSaveRequest): String = when (request.mediaType) {
        MediaType.VIDEO -> request.mimeType
            .takeIf { it.startsWith("video/", ignoreCase = true) }
            ?: "video/mp4"
        MediaType.IMAGE -> request.mimeType
            .takeIf { it.startsWith("image/", ignoreCase = true) }
            ?: "image/jpeg"
        MediaType.AUDIO -> request.mimeType
            .takeIf { it.startsWith("audio/", ignoreCase = true) }
            ?: "audio/mp4"
    }

    private fun writeToMediaStoreQPlus(
        input: InputStream,
        safeName: String,
        request: MediaSaveRequest,
    ): MediaSaveResult {
        val normalizedMime = request.mimeType
        val displayName = safeName

        val (collectionUri, relativePath) = when (request.mediaType) {
            MediaType.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to
                "${Environment.DIRECTORY_MOVIES}/GrabEm"
            MediaType.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to
                "${Environment.DIRECTORY_PICTURES}/GrabEm"
            MediaType.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to
                "${Environment.DIRECTORY_MUSIC}/GrabEm"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, normalizedMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, values)
            ?: error("MediaStore insert returned null for $displayName")

        return try {
            val bytesWritten = resolver.openOutputStream(itemUri)?.use { out ->
                input.copyTo(out)
            } ?: error("Unable to open MediaStore output stream for $itemUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
            MediaSaveResult(uriString = itemUri.toString(), fileSizeBytes = bytesWritten)
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    private suspend fun writeToLegacyPublicDirectory(
        input: InputStream,
        safeName: String,
        request: MediaSaveRequest,
    ): MediaSaveResult {
        val baseDirType = when (request.mediaType) {
            MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
            MediaType.IMAGE -> Environment.DIRECTORY_PICTURES
            MediaType.AUDIO -> Environment.DIRECTORY_MUSIC
        }
        val targetDir = File(Environment.getExternalStoragePublicDirectory(baseDirType), "GrabEm")
        if (!targetDir.exists()) targetDir.mkdirs()

        val destFile = resolveUniqueFile(targetDir, safeName)
        val bytesWritten = try {
            destFile.outputStream().use { out -> input.copyTo(out) }
        } catch (t: Throwable) {
            destFile.delete()
            throw t
        }

        val scannedUri = suspendCancellableCoroutine<Uri?> { cont ->
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(request.mimeType),
            ) { _, uri ->
                if (cont.isActive) cont.resume(uri)
            }
        }
        return MediaSaveResult(
            uriString = (scannedUri ?: Uri.fromFile(destFile)).toString(),
            fileSizeBytes = bytesWritten,
        )
    }

    private fun writeToSafTree(
        input: InputStream,
        safeName: String,
        mimeType: String,
        treeUri: Uri,
    ): MediaSaveResult {
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Invalid SAF directory URI: $treeUri")
        val targetDoc = treeDoc.createFile(mimeType, safeName)
            ?: error("Failed to create SAF document for $safeName")

        return try {
            val bytesWritten = resolver.openOutputStream(targetDoc.uri)?.use { out ->
                input.copyTo(out)
            } ?: error("Unable to open SAF output stream for ${targetDoc.uri}")
            MediaSaveResult(uriString = targetDoc.uri.toString(), fileSizeBytes = bytesWritten)
        } catch (t: Throwable) {
            runCatching { targetDoc.delete() }
            throw t
        }
    }

    private fun resolveUniqueFile(dir: File, filename: String): File {
        var candidate = File(dir, filename)
        if (!candidate.exists()) return candidate
        val dotIdx = filename.lastIndexOf('.')
        val stem = if (dotIdx > 0) filename.substring(0, dotIdx) else filename
        val ext = if (dotIdx > 0) filename.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$counter$ext")
            counter++
        }
        return candidate
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").trim('_')
        return cleaned.ifBlank { "grabem_${System.currentTimeMillis()}" }.take(120)
    }

    /**
     * Keeps `DISPLAY_NAME` aligned with the published MIME so Gallery/Google Photos buckets the
     * file correctly (a `.jpg` name on a `video/mp4` stream yields a broken photo entry).
     */
    private fun ensureFilenameExtension(filename: String, mimeType: String): String {
        val expected = when (mimeType.lowercase(Locale.US)) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/aac" -> "m4a"
            else -> return filename
        }
        val currentExt = filename.substringAfterLast('.', "").lowercase(Locale.US)
        val isVideoFamily = expected in VIDEO_EXTENSIONS
        val matches = if (isVideoFamily) {
            currentExt in VIDEO_EXTENSIONS
        } else {
            currentExt == expected || (expected == "jpg" && currentExt == "jpeg")
        }
        if (matches) return filename
        val stem = filename.substringBeforeLast('.', filename)
        return "$stem.$expected"
    }

    private companion object {
        val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mov", "m4v")
    }
}
