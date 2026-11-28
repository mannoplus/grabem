package com.grabem.core.data.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.update.ApkUpdateState
import com.grabem.core.domain.update.AppReleaseInfo
import com.grabem.core.domain.update.AppUpdateCheckResult
import com.grabem.core.domain.update.AppUpdateRepository
import com.grabem.core.domain.update.SemVerComparator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class AppUpdateRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val preferencesRepository: UserPreferencesRepository,
    private val downloadManager: ApkDownloadManager,
    private val notifier: AppUpdateNotifier,
    private val workManager: WorkManager,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : AppUpdateRepository {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _state = MutableStateFlow<ApkUpdateState>(ApkUpdateState.Idle)
    override val state: StateFlow<ApkUpdateState> = _state.asStateFlow()

    @Volatile
    private var cachedRelease: AppReleaseInfo? = null

    private fun installedVersionName(): String {
        return runCatching {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName.orEmpty().ifBlank { "1.0.0" }
        }.getOrDefault("1.0.0")
    }

    override suspend fun checkForUpdate(force: Boolean): AppUpdateCheckResult = withContext(ioDispatcher) {
        val currentVersion = installedVersionName()
        val prefs = preferencesRepository.preferences.first()
        val nowMs = System.currentTimeMillis()
        _state.value = ApkUpdateState.Checking

        val requestBuilder = Request.Builder()
            .url(AppUpdateRepository.LATEST_RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "GrabEm-Android/$currentVersion")
        if (!force && prefs.appUpdateEtag.isNotBlank()) {
            requestBuilder.header("If-None-Match", prefs.appUpdateEtag)
        }

        val outcome = runCatching {
            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                when (response.code) {
                    304 -> {
                        preferencesRepository.setAppUpdateCheckMetadata(nowMs, null)
                        val cached = cachedRelease
                        if (cached != null && SemVerComparator.isNewer(cached.tagName, currentVersion)) {
                            _state.value = ApkUpdateState.UpdateAvailable(cached)
                            AppUpdateCheckResult.UpdateAvailable(cached)
                        } else {
                            _state.value = ApkUpdateState.UpToDate(nowMs)
                            AppUpdateCheckResult.UpToDate(currentVersion, currentVersion)
                        }
                    }
                    404 -> {
                        preferencesRepository.setAppUpdateCheckMetadata(nowMs, null)
                        _state.value = ApkUpdateState.UpToDate(nowMs)
                        AppUpdateCheckResult.UpToDate(currentVersion, currentVersion)
                    }
                    403, 429 -> {
                        val msg = "GitHub API rate limit reached. Try again later."
                        _state.value = ApkUpdateState.Error(msg)
                        AppUpdateCheckResult.Error(msg, isRateLimited = true)
                    }
                    in 200..299 -> {
                        val body = response.body?.string().orEmpty()
                        val etag = response.header("ETag")
                        preferencesRepository.setAppUpdateCheckMetadata(nowMs, etag)
                        val parsed = GitHubReleaseParser.parseLatestRelease(body)
                        if (parsed == null) {
                            _state.value = ApkUpdateState.UpToDate(nowMs)
                            AppUpdateCheckResult.UpToDate(currentVersion, currentVersion)
                        } else {
                            cachedRelease = parsed
                            if (SemVerComparator.isNewer(parsed.tagName, currentVersion)) {
                                _state.value = ApkUpdateState.UpdateAvailable(parsed)
                                AppUpdateCheckResult.UpdateAvailable(parsed)
                            } else {
                                _state.value = ApkUpdateState.UpToDate(nowMs)
                                AppUpdateCheckResult.UpToDate(currentVersion, parsed.versionName)
                            }
                        }
                    }
                    else -> {
                        val msg = "Unable to check GitHub releases (HTTP ${response.code})."
                        _state.value = ApkUpdateState.Error(msg)
                        AppUpdateCheckResult.Error(msg)
                    }
                }
            }
        }.getOrElse { err ->
            val msg = if (err is IOException) {
                "Offline or unable to reach GitHub. Check your connection."
            } else {
                err.message ?: "Update check failed."
            }
            _state.value = ApkUpdateState.Error(msg)
            AppUpdateCheckResult.Error(msg)
        }

        outcome
    }

    override suspend fun downloadAndVerify(release: AppReleaseInfo): Result<String> {
        val currentVersion = installedVersionName()
        _state.value = ApkUpdateState.Downloading(
            percent = 0,
            bytesDownloaded = 0L,
            totalBytes = release.apkSizeBytes,
            release = release,
        )
        return downloadManager.downloadAndVerifyApk(
            release = release,
            userAgent = "GrabEm-Android/$currentVersion",
            onProgress = { pct, downloaded, total ->
                _state.value = ApkUpdateState.Downloading(
                    percent = pct,
                    bytesDownloaded = downloaded,
                    totalBytes = total,
                    release = release,
                )
            },
            onVerifying = {
                _state.value = ApkUpdateState.Verifying(release)
            },
        ).map { file ->
            _state.value = ApkUpdateState.ReadyToInstall(file.absolutePath, release)
            file.absolutePath
        }.onFailure { err ->
            _state.value = ApkUpdateState.Error(
                message = err.message ?: "Failed to download update APK.",
                release = release,
            )
        }
    }

    override fun canRequestPackageInstalls(): Boolean =
        ApkInstaller.canRequestPackageInstalls(context)

    override fun openUnknownSourcesSettings() {
        runCatching {
            context.startActivity(ApkInstaller.createUnknownAppSourcesIntent(context))
        }
    }

    override fun launchApkInstall(apkFilePath: String): Result<Unit> =
        ApkInstaller.launchApkInstall(context, java.io.File(apkFilePath))

    override fun clearError() {
        val current = _state.value
        if (current is ApkUpdateState.Error) {
            _state.value = current.release?.let { ApkUpdateState.UpdateAvailable(it) } ?: ApkUpdateState.Idle
        }
    }

    override fun dismissUpdateSheet() {
        if (_state.value !is ApkUpdateState.Downloading && _state.value !is ApkUpdateState.Verifying) {
            _state.value = ApkUpdateState.Idle
        }
    }

    override fun schedulePeriodicChecks() {
        notifier.ensureChannelCreated()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AppUpdateCheckWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            AppUpdateCheckWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    override fun triggerThrottledLaunchCheck() {
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.autoCheckAppUpdates) return@launch
            val elapsed = System.currentTimeMillis() - prefs.lastAppUpdateCheckAtMs
            if (elapsed < LAUNCH_CHECK_THROTTLE_MS) return@launch

            val result = checkForUpdate(force = false)
            if (result is AppUpdateCheckResult.UpdateAvailable &&
                AppUpdateCheckWorker.shouldNotifyForRelease(
                    latestVersion = result.release.versionName,
                    lastNotifiedVersion = prefs.lastNotifiedAppVersion,
                    autoCheckEnabled = prefs.autoCheckAppUpdates,
                )
            ) {
                if (notifier.notifyUpdateAvailable(result.release)) {
                    preferencesRepository.setLastNotifiedAppVersion(result.release.versionName)
                }
            }
        }
    }

    companion object {
        private const val LAUNCH_CHECK_THROTTLE_MS = 6L * 60L * 60L * 1000L
    }
}
