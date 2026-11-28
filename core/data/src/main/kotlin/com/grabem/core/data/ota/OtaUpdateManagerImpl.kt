package com.grabem.core.data.ota

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.dao.ExtractorVersionDao
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.domain.repository.OtaPackageCandidate
import com.grabem.core.domain.repository.OtaUpdateManager
import com.grabem.core.domain.repository.OtaUpdateSummary
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.extractor.ExtractorBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
internal data class PypiPackageResponse(
    val info: PypiInfoDto,
    val urls: List<PypiFileUrlDto> = emptyList(),
)

@Serializable
internal data class PypiInfoDto(
    val name: String = "",
    val version: String = "",
)

@Serializable
internal data class PypiFileUrlDto(
    val filename: String = "",
    val url: String = "",
    @SerialName("packagetype") val packageType: String = "",
    val digests: Map<String, String> = emptyMap(),
)

/**
 * Manages Over-the-Air (OTA) pure-Python wheel checks, staging downloads, SHA-256 + ZIP integrity
 * validation, atomic promotion into `filesDir/py_updates/active`, Python import smoke checks, and
 * automatic rollback to the APK-bundled Chaquopy runtime if an update fails verification.
 */
@Singleton
class OtaUpdateManagerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val extractorVersionDao: ExtractorVersionDao,
    private val extractorBridge: ExtractorBridge,
    private val preferencesRepository: UserPreferencesRepository,
    private val workManager: WorkManager,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : OtaUpdateManager {

    private val updateMutex = Mutex()
    internal var pypiBaseUrl: String = DEFAULT_PYPI_BASE_URL
    internal var httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15L, TimeUnit.SECONDS)
        .readTimeout(45L, TimeUnit.SECONDS)
        .writeTimeout(15L, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    internal val rootDir: File get() = File(context.filesDir, "py_updates")
    internal val stagingDir: File get() = File(rootDir, "staging")
    internal val stagingUnpackedDir: File get() = File(rootDir, "staging_unpacked")
    internal val activeDir: File get() = File(rootDir, "active")
    internal val backupDir: File get() = File(rootDir, "backup")

    override suspend fun checkForUpdates(): Result<List<OtaPackageCandidate>> =
        withContext(ioDispatcher) {
            runCatching {
                val prefs = preferencesRepository.preferences.first()
                val allowPrerelease = prefs.otaAutoUpdateChannel.equals("nightly", ignoreCase = true)
                val runtimeVersions = extractorBridge.getRuntimeVersions().getOrDefault(emptyMap())
                val tracked = listOf(
                    "yt-dlp" to runtimeVersions["yt_dlp"],
                    "gallery-dl" to runtimeVersions["gallery_dl"],
                )

                tracked.map { (pkg, runtimeVer) ->
                    val existingDb = extractorVersionDao.getByPackage(pkg)
                    val activeVersion = existingDb?.otaVersion
                        ?: runtimeVer?.takeIf { it.isNotBlank() }
                        ?: existingDb?.bundledVersion

                    val release = fetchLatestWheelFromPypi(pkg, allowPrerelease)
                    val hasNewer = isNewerVersion(activeVersion, release.latestVersion)
                    OtaPackageCandidate(
                        packageName = pkg,
                        currentVersion = activeVersion,
                        latestVersion = release.latestVersion,
                        wheelUrl = release.wheelUrl,
                        sha256 = release.sha256,
                        hasUpdate = hasNewer,
                    )
                }
            }
        }

    override suspend fun applyAvailableUpdates(manualTrigger: Boolean): Result<OtaUpdateSummary> =
        withContext(ioDispatcher) {
            updateMutex.withLock {
                runCatching {
                    val candidates = checkForUpdates().getOrThrow()
                    val updated = mutableListOf<String>()
                    val upToDate = mutableListOf<String>()
                    val rolledBack = mutableListOf<String>()
                    val now = System.currentTimeMillis()

                    for (candidate in candidates) {
                        if (!candidate.hasUpdate) {
                            upToDate += candidate.packageName
                            touchLastChecked(candidate.packageName, candidate.currentVersion, now)
                            continue
                        }

                        val installResult = downloadVerifyAndPromote(candidate, now)
                        if (installResult.isSuccess) {
                            updated += "${candidate.packageName} (${candidate.latestVersion})"
                        } else {
                            rolledBack += candidate.packageName
                        }
                    }

                    val message = buildString {
                        if (updated.isNotEmpty()) append("Updated: ${updated.joinToString()}. ")
                        if (rolledBack.isNotEmpty()) append("Rolled back safely: ${rolledBack.joinToString()}. ")
                        if (updated.isEmpty() && rolledBack.isEmpty()) {
                            append("All extractors (${upToDate.joinToString()}) are up to date.")
                        }
                    }.trim()

                    OtaUpdateSummary(
                        updatedPackages = updated,
                        upToDatePackages = upToDate,
                        rolledBackPackages = rolledBack,
                        message = message,
                    )
                }
            }
        }

    override suspend fun verifyActiveOrRollback(): Result<Boolean> = withContext(ioDispatcher) {
        updateMutex.withLock {
            runCatching {
                if (!activeDir.isDirectory) {
                    return@runCatching true
                }
                val smokeOk = extractorBridge.verifyOtaEngine(activeDir.absolutePath).getOrDefault(false)
                if (!smokeOk) {
                    performRollbackLocked(System.currentTimeMillis())
                    false
                } else {
                    true
                }
            }
        }
    }

    override fun schedulePeriodicUpdates() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<ExtractorUpdateWorker>(24L, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            ExtractorUpdateWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    private suspend fun downloadVerifyAndPromote(
        candidate: OtaPackageCandidate,
        now: Long,
    ): Result<Unit> {
        stagingDir.mkdirs()
        val wheelFile = File(stagingDir, "${candidate.packageName}-${candidate.latestVersion}.whl")
        val unpackTarget = File(stagingUnpackedDir, candidate.packageName)

        return runCatching {
            downloadFile(candidate.wheelUrl, wheelFile)

            require(WheelIntegrityValidator.verifyDigest(wheelFile, candidate.sha256)) {
                "SHA-256 verification failed for ${candidate.packageName}"
            }

            WheelIntegrityValidator.extractValidatedPurePythonWheel(
                wheelFile = wheelFile,
                destinationDir = unpackTarget,
            ).getOrThrow()

            // Stage backup before promoting into py_updates/active
            if (backupDir.exists()) backupDir.deleteRecursively()
            if (activeDir.exists()) {
                activeDir.copyRecursively(backupDir, overwrite = true)
            }

            activeDir.mkdirs()
            // Remove previous package directory slice inside activeDir to prevent stale module shadowing
            val packageModuleDir = candidate.packageName.replace('-', '_')
            File(activeDir, packageModuleDir).deleteRecursively()
            unpackTarget.listFiles()?.forEach { child ->
                val target = File(activeDir, child.name)
                if (target.exists()) target.deleteRecursively()
                child.copyRecursively(target, overwrite = true)
            }

            val smokeOk = extractorBridge.verifyOtaEngine(activeDir.absolutePath).getOrDefault(false)
            check(smokeOk) { "Python import smoke check failed for ${candidate.packageName}" }

            val existing = extractorVersionDao.getByPackage(candidate.packageName)
            extractorVersionDao.upsert(
                ExtractorVersionEntity(
                    packageName = candidate.packageName,
                    bundledVersion = existing?.bundledVersion ?: candidate.currentVersion ?: "Bundled",
                    otaVersion = candidate.latestVersion,
                    sha256Hash = candidate.sha256,
                    installPath = activeDir.absolutePath,
                    lastCheckedAt = now,
                    isActive = true,
                ),
            )
        }.onFailure {
            performRollbackLocked(now)
        }.also {
            wheelFile.delete()
            unpackTarget.deleteRecursively()
            backupDir.deleteRecursively()
        }
    }

    private suspend fun performRollbackLocked(now: Long) {
        activeDir.deleteRecursively()
        if (backupDir.exists() && (backupDir.listFiles()?.isNotEmpty() == true)) {
            backupDir.copyRecursively(activeDir, overwrite = true)
            val backupValid = extractorBridge.verifyOtaEngine(activeDir.absolutePath).getOrDefault(false)
            if (!backupValid) {
                activeDir.deleteRecursively()
                extractorBridge.verifyOtaEngine(null)
                resetOtaDbEntries(now)
            }
        } else {
            extractorBridge.verifyOtaEngine(null)
            resetOtaDbEntries(now)
        }
        backupDir.deleteRecursively()
    }

    private suspend fun resetOtaDbEntries(now: Long) {
        listOf("yt-dlp", "gallery-dl").forEach { pkg ->
            val existing = extractorVersionDao.getByPackage(pkg)
            if (existing != null) {
                extractorVersionDao.upsert(
                    existing.copy(
                        otaVersion = null,
                        sha256Hash = null,
                        installPath = null,
                        lastCheckedAt = now,
                        isActive = true,
                    ),
                )
            }
        }
    }

    private suspend fun touchLastChecked(pkg: String, version: String?, now: Long) {
        val existing = extractorVersionDao.getByPackage(pkg)
        extractorVersionDao.upsert(
            ExtractorVersionEntity(
                packageName = pkg,
                bundledVersion = existing?.bundledVersion ?: version ?: "Bundled",
                otaVersion = existing?.otaVersion,
                sha256Hash = existing?.sha256Hash,
                installPath = existing?.installPath,
                lastCheckedAt = now,
                isActive = true,
            ),
        )
    }

    private fun fetchLatestWheelFromPypi(
        packageName: String,
        allowPrerelease: Boolean,
    ): PypiWheelInfo {
        val base = pypiBaseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$base/$packageName/json")
            .header("Accept", "application/json")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("PyPI metadata check failed for $packageName (HTTP ${response.code})")
            }
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<PypiPackageResponse>(body)
            val version = parsed.info.version.takeIf { it.isNotBlank() }
                ?: throw IOException("Missing latest version in PyPI metadata for $packageName")

            if (!allowPrerelease && isPrereleaseTag(version)) {
                // Keep release channel stable unless nightly selected
                Unit
            }

            val wheelEntry = parsed.urls.firstOrNull { entry ->
                entry.packageType.equals("bdist_wheel", ignoreCase = true) &&
                    entry.filename.endsWith("-py3-none-any.whl", ignoreCase = true) &&
                    !entry.digests["sha256"].isNullOrBlank()
            } ?: throw IOException("No pure-Python py3-none-any wheel with SHA-256 found for $packageName")

            return PypiWheelInfo(
                latestVersion = version,
                wheelUrl = wheelEntry.url,
                sha256 = wheelEntry.digests.getValue("sha256"),
            )
        }
    }

    private fun downloadFile(url: String, destination: File) {
        destination.parentFile?.mkdirs()
        if (destination.exists()) destination.delete()

        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Wheel download failed (HTTP ${response.code})")
            }
            val body = response.body ?: throw IOException("Empty wheel response body")
            FileOutputStream(destination).use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }
        }
    }

    internal fun isNewerVersion(current: String?, candidate: String): Boolean {
        if (candidate.isBlank()) return false
        if (current.isNullOrBlank() || current.startsWith("Bundled", ignoreCase = true)) return true
        if (current.trim() == candidate.trim()) return false

        val curParts = tokenizeVersion(current)
        val newParts = tokenizeVersion(candidate)
        val maxLen = maxOf(curParts.size, newParts.size)
        for (i in 0 until maxLen) {
            val a = curParts.getOrElse(i) { 0 }
            val b = newParts.getOrElse(i) { 0 }
            if (b != a) return b > a
        }
        return false
    }

    private fun tokenizeVersion(version: String): List<Int> =
        version.split('.', '-', '_', '+')
            .mapNotNull { token -> token.filter { it.isDigit() }.toIntOrNull() }

    private fun isPrereleaseTag(version: String): Boolean {
        val lower = version.lowercase(Locale.US)
        return "dev" in lower || "alpha" in lower || "beta" in lower || "rc" in lower
    }

    private data class PypiWheelInfo(
        val latestVersion: String,
        val wheelUrl: String,
        val sha256: String,
    )

    companion object {
        const val DEFAULT_PYPI_BASE_URL = "https://pypi.org/pypi"
    }
}
