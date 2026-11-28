package com.grabem.core.domain.update

import kotlinx.coroutines.flow.StateFlow

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String? = null,
    val isPrerelease: Boolean = false,
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateCheckResult
    data class UpToDate(val currentVersion: String, val latestVersion: String) : AppUpdateCheckResult
    data class Error(val message: String, val isRateLimited: Boolean = false) : AppUpdateCheckResult
}

sealed interface ApkUpdateState {
    data object Idle : ApkUpdateState
    data object Checking : ApkUpdateState
    data class UpToDate(val checkedAtMs: Long) : ApkUpdateState
    data class UpdateAvailable(val release: AppReleaseInfo) : ApkUpdateState
    data class Downloading(
        val percent: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val release: AppReleaseInfo,
    ) : ApkUpdateState
    data class Verifying(val release: AppReleaseInfo) : ApkUpdateState
    data class ReadyToInstall(
        val apkFilePath: String,
        val release: AppReleaseInfo,
    ) : ApkUpdateState
    data class Error(
        val message: String,
        val release: AppReleaseInfo? = null,
    ) : ApkUpdateState
}

/**
 * Strict semantic version comparator (`major.minor.patch`) stripping leading `v`/`V`
 * and optional pre-release/build metadata suffixes.
 */
object SemVerComparator {

    private val SEMVER_REGEX = Regex("""^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:[-+].*)?$""")

    fun normalize(raw: String): String {
        val parsed = parse(raw) ?: return raw.trim().removePrefix("v").removePrefix("V")
        return "${parsed.first}.${parsed.second}.${parsed.third}"
    }

    fun parse(raw: String): Triple<Int, Int, Int>? {
        val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].ifBlank { "0" }.toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    /**
     * Returns negative if `versionA < versionB`, zero if equal, positive if `versionA > versionB`.
     * Returns `null` if either version string is malformed.
     */
    fun compare(versionA: String, versionB: String): Int? {
        val a = parse(versionA) ?: return null
        val b = parse(versionB) ?: return null
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val cmp = compare(remoteTag, currentVersion) ?: return false
        return cmp > 0
    }
}

interface AppUpdateRepository {
    val state: StateFlow<ApkUpdateState>

    suspend fun checkForUpdate(force: Boolean = false): AppUpdateCheckResult
    suspend fun downloadAndVerify(release: AppReleaseInfo): Result<String>
    fun canRequestPackageInstalls(): Boolean
    fun openUnknownSourcesSettings()
    fun launchApkInstall(apkFilePath: String): Result<Unit>
    fun clearError()
    fun dismissUpdateSheet()
    fun schedulePeriodicChecks()
    fun triggerThrottledLaunchCheck()

    companion object {
        const val GITHUB_OWNER = "mannoplus"
        const val GITHUB_REPO = "grabem"
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        const val ACTION_OPEN_APP_UPDATE = "com.grabem.app.action.OPEN_APP_UPDATE"
        const val EXTRA_AUTO_START_DOWNLOAD = "extra_auto_start_download"
    }
}
