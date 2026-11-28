package com.grabem.core.data.update

import com.grabem.core.domain.update.SemVerComparator
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `SemVerComparator compares versions accurately and rejects malformed tags`() {
        assertTrue(SemVerComparator.isNewer("1.0.1", "1.0.0"))
        assertTrue(SemVerComparator.isNewer("v1.10.0", "1.2.0"))
        assertTrue(SemVerComparator.isNewer("V2.0.0", "1.99.99"))
        assertFalse(SemVerComparator.isNewer("v1.1.0", "1.1.0"))
        assertFalse(SemVerComparator.isNewer("1.0.9", "1.1.0"))
        assertEquals(0, SemVerComparator.compare("v1.1.0", "1.1.0"))
        assertEquals("1.2.3", SemVerComparator.normalize("v1.2.3-beta1"))

        assertNull(SemVerComparator.parse("not-a-version"))
        assertNull(SemVerComparator.parse(""))
        assertFalse(SemVerComparator.isNewer("invalid", "1.0.0"))
    }

    @Test
    fun `GitHubReleaseParser selects grabem apk and matching sha256 asset and ignores drafts or prereleases`() {
        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "name": "Grab'em v1.2.0",
              "body": "- Added Share-to-PiP\n- Faster downloads",
              "html_url": "https://github.com/mannoplus/grabem/releases/tag/v1.2.0",
              "published_at": "2026-11-28T06:00:00Z",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "debug-symbols.zip",
                  "size": 1000,
                  "browser_download_url": "https://github.com/mannoplus/grabem/releases/download/v1.2.0/debug-symbols.zip"
                },
                {
                  "name": "grabem-v1.2.0.apk",
                  "size": 52428800,
                  "browser_download_url": "https://github.com/mannoplus/grabem/releases/download/v1.2.0/grabem-v1.2.0.apk"
                },
                {
                  "name": "grabem-v1.2.0.apk.sha256",
                  "size": 96,
                  "browser_download_url": "https://github.com/mannoplus/grabem/releases/download/v1.2.0/grabem-v1.2.0.apk.sha256"
                }
              ]
            }
        """.trimIndent()

        val release = GitHubReleaseParser.parseLatestRelease(sampleJson)
        assertNotNull(release)
        assertEquals("1.2.0", release!!.versionName)
        assertEquals("grabem-v1.2.0.apk", release.apkFileName)
        assertEquals(52428800L, release.apkSizeBytes)
        assertEquals(
            "https://github.com/mannoplus/grabem/releases/download/v1.2.0/grabem-v1.2.0.apk.sha256",
            release.sha256AssetUrl,
        )

        val prereleaseJson = sampleJson.replace("\"prerelease\": false", "\"prerelease\": true")
        assertNull(GitHubReleaseParser.parseLatestRelease(prereleaseJson))

        val draftJson = sampleJson.replace("\"draft\": false", "\"draft\": true")
        assertNull(GitHubReleaseParser.parseLatestRelease(draftJson))
    }

    @Test
    fun `notification deduplication fires once per version and respects toggle`() {
        assertTrue(
            AppUpdateCheckWorker.shouldNotifyForRelease(
                latestVersion = "1.2.0",
                lastNotifiedVersion = "1.1.0",
                autoCheckEnabled = true,
            ),
        )
        assertFalse(
            AppUpdateCheckWorker.shouldNotifyForRelease(
                latestVersion = "1.2.0",
                lastNotifiedVersion = "1.2.0",
                autoCheckEnabled = true,
            ),
        )
        assertFalse(
            AppUpdateCheckWorker.shouldNotifyForRelease(
                latestVersion = "1.2.0",
                lastNotifiedVersion = "",
                autoCheckEnabled = false,
            ),
        )
    }

    @Test
    fun `ApkDownloadManager verifies matching SHA-256 digest and rejects tampered file`() {
        val apkFile: File = tempFolder.newFile("grabem-v1.2.0.apk")
        apkFile.writeText("sample-apk-binary-payload-for-sha256-test")
        val actualHash = ApkDownloadManager.computeFileSha256(apkFile)

        assertEquals(actualHash, ApkDownloadManager.parseSha256Text("$actualHash  grabem-v1.2.0.apk\n"))
        assertTrue(ApkDownloadManager.verifySha256(apkFile, "$actualHash  grabem-v1.2.0.apk"))
        assertFalse(
            ApkDownloadManager.verifySha256(
                apkFile,
                "0000000000000000000000000000000000000000000000000000000000000000",
            ),
        )
    }
}
