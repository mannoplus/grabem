package com.grabem.core.data.update

import com.grabem.core.domain.update.AppReleaseInfo
import com.grabem.core.domain.update.SemVerComparator
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubReleaseAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("content_type") val contentType: String = "",
)

/**
 * Parses GitHub Releases JSON payloads and selects the best APK asset plus optional `.sha256` asset.
 */
object GitHubReleaseParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parseLatestRelease(rawJson: String): AppReleaseInfo? {
        val dto = runCatching { json.decodeFromString<GitHubReleaseDto>(rawJson) }.getOrNull()
            ?: return null
        if (dto.draft || dto.prerelease) return null
        if (dto.tagName.isBlank()) return null

        val apkAsset = selectBestApkAsset(dto.assets) ?: return null
        val shaAsset = selectMatchingSha256Asset(dto.assets, apkAsset.name)
        val normalizedVersion = SemVerComparator.normalize(dto.tagName)

        return AppReleaseInfo(
            tagName = dto.tagName.trim(),
            versionName = normalizedVersion,
            title = dto.name.ifBlank { "Grab'em v$normalizedVersion" },
            releaseNotes = dto.body.trim().ifBlank { "Bug fixes and performance improvements." },
            htmlUrl = dto.htmlUrl.trim(),
            publishedAt = dto.publishedAt.trim(),
            apkDownloadUrl = apkAsset.browserDownloadUrl.trim(),
            apkFileName = apkAsset.name.trim(),
            apkSizeBytes = apkAsset.size.coerceAtLeast(0L),
            sha256AssetUrl = shaAsset?.browserDownloadUrl?.trim()?.takeIf { it.isNotBlank() },
            isPrerelease = dto.prerelease,
        )
    }

    internal fun selectBestApkAsset(assets: List<GitHubReleaseAssetDto>): GitHubReleaseAssetDto? {
        val apks = assets.filter {
            it.name.lowercase(Locale.US).endsWith(".apk") && it.browserDownloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null
        return apks.firstOrNull {
            val lower = it.name.lowercase(Locale.US)
            lower.startsWith("grabem-") && lower.endsWith(".apk")
        } ?: apks.firstOrNull {
            it.name.lowercase(Locale.US).contains("universal")
        } ?: apks.first()
    }

    internal fun selectMatchingSha256Asset(
        assets: List<GitHubReleaseAssetDto>,
        apkName: String,
    ): GitHubReleaseAssetDto? {
        val exactName = "$apkName.sha256"
        return assets.firstOrNull {
            it.name.equals(exactName, ignoreCase = true) && it.browserDownloadUrl.isNotBlank()
        } ?: assets.firstOrNull {
            it.name.lowercase(Locale.US).endsWith(".sha256") && it.browserDownloadUrl.isNotBlank()
        }
    }
}
