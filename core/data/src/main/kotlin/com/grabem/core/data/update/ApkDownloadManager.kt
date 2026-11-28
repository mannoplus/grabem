package com.grabem.core.data.update

import android.content.Context
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.update.AppReleaseInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Streams a GitHub Release `.apk` into app-private `updates/` storage, removes stale APKs,
 * and verifies optional `.sha256` checksum assets before handing off to Android's package installer.
 */
@Singleton
class ApkDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        userAgent: String,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit,
    ): Result<File> = withContext(ioDispatcher) {
        runCatching {
            val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
            // Delete any stale previously downloaded APKs
            updatesDir.listFiles()?.forEach { stale ->
                if (stale.isFile && (stale.name.endsWith(".apk") || stale.name.endsWith(".tmp"))) {
                    stale.delete()
                }
            }

            val safeName = release.apkFileName
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .ifBlank { "grabem-v${release.versionName}.apk" }
            val targetFile = File(updatesDir, safeName)
            val tmpFile = File(updatesDir, "$safeName.tmp")

            val request = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "application/octet-stream")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Failed to download APK (HTTP ${response.code})")
                }
                val body = response.body ?: throw IOException("Empty APK response body")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            onProgress(pct, downloaded, totalBytes)
                        }
                        output.flush()
                    }
                }
            }

            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }

            val shaUrl = release.sha256AssetUrl
            if (!shaUrl.isNullOrBlank()) {
                onVerifying()
                val expectedSha = fetchExpectedSha256(shaUrl, userAgent)
                    ?: run {
                        targetFile.delete()
                        throw IOException("Unable to read SHA-256 checksum file from release.")
                    }
                if (!verifySha256(targetFile, expectedSha)) {
                    targetFile.delete()
                    throw SecurityException("APK SHA-256 verification failed. File discarded for safety.")
                }
            }

            targetFile
        }
    }

    private fun fetchExpectedSha256(shaUrl: String, userAgent: String): String? {
        val req = Request.Builder()
            .url(shaUrl)
            .header("User-Agent", userAgent)
            .build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            parseSha256Text(resp.body?.string().orEmpty())
        }
    }

    companion object {
        const val UPDATES_DIR_NAME = "updates"
        private val SHA256_HEX_REGEX = Regex("""\b([a-fA-F0-9]{64})\b""")

        fun parseSha256Text(raw: String): String? =
            SHA256_HEX_REGEX.find(raw)?.groupValues?.get(1)?.lowercase()

        fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun verifySha256(file: File, expectedSha256: String): Boolean {
            val normalized = parseSha256Text(expectedSha256) ?: return false
            if (!file.exists() || !file.isFile) return false
            val actual = computeFileSha256(file)
            return actual.equals(normalized, ignoreCase = true)
        }
    }
}
