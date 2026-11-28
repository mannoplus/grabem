package com.grabem.core.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.grabem.core.domain.model.BrowserBookmark
import com.grabem.core.domain.model.UserPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createRepo(scope: TestScope): UserPreferencesRepositoryImpl {
        val file = File(tempFolder.newFolder(), "test_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { file },
        )
        return UserPreferencesRepositoryImpl(dataStore)
    }

    @Test
    fun `emits expected default preferences`() = runTest(UnconfinedTestDispatcher()) {
        val repo = createRepo(this)
        val prefs = repo.preferences.first()
        assertEquals(UserPreferences(), prefs)
        assertEquals("1080p", prefs.defaultVideoResolution)
        assertEquals("m4a", prefs.preferredAudioFormat)
        assertTrue(prefs.wifiOnlyDownloads)
        assertEquals(2, prefs.maxConcurrentDownloads)
        assertFalse(prefs.cobaltEnabled)
        assertEquals("stable", prefs.otaAutoUpdateChannel)
    }

    @Test
    fun `updates and clamps concurrency and sleep interval bounds`() = runTest(UnconfinedTestDispatcher()) {
        val repo = createRepo(this)

        repo.setMaxConcurrentDownloads(99)
        repo.setSleepIntervalRange(minSec = 0.1f, maxSec = 0.2f)
        repo.setCobaltConfig(enabled = true, baseUrl = " https://cobalt.local ")

        val updated = repo.preferences.first()
        assertEquals(4, updated.maxConcurrentDownloads)
        assertEquals(0.8f, updated.sleepIntervalMinSec, 0.001f)
        assertEquals(1.5f, updated.sleepIntervalMaxSec, 0.001f)
        assertTrue(updated.cobaltEnabled)
        assertEquals("https://cobalt.local", updated.cobaltBaseUrl)
    }

    @Test
    fun `persists and updates user browser bookmarks cleanly`() = runTest(UnconfinedTestDispatcher()) {
        val repo = createRepo(this)
        assertTrue(repo.preferences.first().browserBookmarks.isEmpty())

        val bookmarks = listOf(
            BrowserBookmark(id = "bm-1", title = "Vimeo", url = "https://vimeo.com", createdAt = 100L),
            BrowserBookmark(id = "bm-2", title = "News", url = "https://news.ycombinator.com", createdAt = 200L),
        )
        repo.saveBrowserBookmarks(bookmarks)

        val loaded = repo.preferences.first().browserBookmarks
        assertEquals(2, loaded.size)
        assertEquals("Vimeo", loaded[0].title)
        assertEquals("https://news.ycombinator.com", loaded[1].url)
    }
}
