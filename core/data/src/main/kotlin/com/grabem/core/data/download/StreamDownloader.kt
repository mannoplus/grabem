package com.grabem.core.data.download

import com.grabem.core.common.IoDispatcher
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request

class DownloadHttpException(
    val httpCode: Int,
    val errorCode: String,
    override val message: String,
) : IOException(message)

class DownloadCancelledException(
    val isPaused: Boolean = false,
) : RuntimeException(if (isPaused) "Download paused" else "Download cancelled")

interface BinaryStreamDownloader {
    suspend fun downloadToPartFile(
        url: String,
        headers: Map<String, String>,
        partFile: File,
        isStopped: suspend () -> Boolean,
        isPaused: suspend () -> Boolean,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Float) -> Unit,
    ): Result<Long>
}

@Singleton
class OkHttpStreamDownloader @Inject constructor(
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : BinaryStreamDownloader {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 2 })
        .connectTimeout(15L, TimeUnit.SECONDS)
        .readTimeout(30L, TimeUnit.SECONDS)
        .writeTimeout(15L, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override suspend fun downloadToPartFile(
        url: String,
        headers: Map<String, String>,
        partFile: File,
        isStopped: suspend () -> Boolean,
        isPaused: suspend () -> Boolean,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Float) -> Unit,
    ): Result<Long> = withContext(ioDispatcher) {
        runCatching {
            partFile.parentFile?.mkdirs()
            val existingLength = if (partFile.exists() && partFile.length() > 0L) partFile.length() else 0L

            val requestBuilder = Request.Builder().url(url)
            headers.forEach { (key, value) ->
                if (key.isNotBlank() && value.isNotBlank()) {
                    requestBuilder.header(key, value)
                }
            }
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                requestBuilder.header("User-Agent", DEFAULT_USER_AGENT)
            }
            if (existingLength > 0L) {
                requestBuilder.header("Range", "bytes=$existingLength-")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                when (response.code) {
                    429 -> throw DownloadHttpException(429, "RATE_LIMITED", "HTTP 429 rate limited")
                    401 -> throw DownloadHttpException(401, "AUTH_REQUIRED", "HTTP 401 unauthorized")
                    403 -> throw DownloadHttpException(403, "EXPIRED_CDN", "HTTP 403 forbidden or expired signature")
                    404, 410 -> throw DownloadHttpException(response.code, "EXPIRED_CDN", "HTTP ${response.code} asset unavailable")
                    416 -> {
                        if (existingLength > 0L) {
                            onProgress(existingLength, existingLength, 0f)
                            return@runCatching existingLength
                        }
                        throw DownloadHttpException(416, "NETWORK_ERROR", "HTTP 416 range mismatch")
                    }
                    !in 200..299 -> throw DownloadHttpException(response.code, "NETWORK_ERROR", "HTTP ${response.code}")
                }

                val isPartialResume = response.code == 206 && existingLength > 0L
                val body = response.body ?: throw IOException("Empty HTTP response body")
                val bodyContentLength = body.contentLength()
                var totalDownloaded = if (isPartialResume) existingLength else 0L
                val expectedTotal = when {
                    bodyContentLength <= 0L -> 0L
                    isPartialResume -> existingLength + bodyContentLength
                    else -> bodyContentLength
                }

                val buffer = ByteArray(BUFFER_BYTES)
                var lastReportMs = System.currentTimeMillis()
                var bytesSinceLastReport = 0L

                FileOutputStream(partFile, isPartialResume).use { output ->
                    body.byteStream().use { input ->
                        while (true) {
                            if (isPaused()) throw DownloadCancelledException(isPaused = true)
                            if (isStopped()) throw DownloadCancelledException(isPaused = false)

                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue

                            output.write(buffer, 0, read)
                            totalDownloaded += read
                            bytesSinceLastReport += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastReportMs
                            if (elapsedMs >= PROGRESS_INTERVAL_MS) {
                                val speed = (bytesSinceLastReport.toFloat() * 1000f) / max(1L, elapsedMs)
                                onProgress(totalDownloaded, max(expectedTotal, totalDownloaded), speed)
                                lastReportMs = now
                                bytesSinceLastReport = 0L
                            }
                        }
                        output.flush()
                    }
                }

                val finalTotal = max(expectedTotal, totalDownloaded)
                onProgress(totalDownloaded, finalTotal, 0f)
                totalDownloaded
            }
        }
    }

    private companion object {
        const val BUFFER_BYTES = 32 * 1024
        const val PROGRESS_INTERVAL_MS = 250L
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
