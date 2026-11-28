package com.grabem.core.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.grabem.core.domain.model.BrowserBookmark
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.repository.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserPreferencesRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : UserPreferencesRepository {

    private val bookmarkJson = Json { ignoreUnknownKeys = true }

    override val preferences: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            UserPreferences(
                defaultVideoResolution = prefs[KEY_DEFAULT_VIDEO_RESOLUTION] ?: "1080p",
                preferredAudioFormat = prefs[KEY_PREFERRED_AUDIO_FORMAT] ?: "m4a",
                wifiOnlyDownloads = prefs[KEY_WIFI_ONLY_DOWNLOADS] ?: true,
                maxConcurrentDownloads = (prefs[KEY_MAX_CONCURRENT_DOWNLOADS] ?: 2).coerceIn(1, 4),
                sleepIntervalMinSec = (prefs[KEY_SLEEP_INTERVAL_MIN_SEC] ?: 1.0f).coerceIn(0.8f, 5.0f),
                sleepIntervalMaxSec = (prefs[KEY_SLEEP_INTERVAL_MAX_SEC] ?: 3.0f).coerceIn(1.5f, 10.0f),
                clipboardAutoDetect = prefs[KEY_CLIPBOARD_AUTO_DETECT] ?: true,
                safOutputTreeUri = prefs[KEY_SAF_OUTPUT_TREE_URI] ?: "",
                cobaltEnabled = prefs[KEY_COBALT_ENABLED] ?: false,
                cobaltBaseUrl = prefs[KEY_COBALT_BASE_URL] ?: "",
                otaAutoUpdateChannel = prefs[KEY_OTA_AUTO_UPDATE_CHANNEL] ?: "stable",
                autoPlayGrabbedVideoInWindow = prefs[KEY_AUTO_PLAY_GRABBED_VIDEO_IN_WINDOW] ?: true,
                autoEnterPipOnBackground = prefs[KEY_AUTO_ENTER_PIP_ON_BACKGROUND] ?: true,
                adblockEnabled = prefs[KEY_ADBLOCK_ENABLED] ?: true,
                popupBlockerEnabled = prefs[KEY_POPUP_BLOCKER_ENABLED] ?: true,
                cosmeticFilterEnabled = prefs[KEY_COSMETIC_FILTER_ENABLED] ?: true,
                browserBookmarks = decodeBookmarks(prefs[KEY_BROWSER_BOOKMARKS]),
                shareToPipBehavior = decodeShareToPipBehavior(prefs[KEY_SHARE_TO_PIP_BEHAVIOR]),
                autoCheckAppUpdates = prefs[KEY_AUTO_CHECK_APP_UPDATES] ?: true,
                lastNotifiedAppVersion = prefs[KEY_LAST_NOTIFIED_APP_VERSION] ?: "",
                lastAppUpdateCheckAtMs = prefs[KEY_LAST_APP_UPDATE_CHECK_AT_MS] ?: 0L,
                appUpdateEtag = prefs[KEY_APP_UPDATE_ETAG] ?: "",
            )
        }

    override suspend fun setDefaultVideoResolution(resolution: String) {
        dataStore.edit { it[KEY_DEFAULT_VIDEO_RESOLUTION] = resolution }
    }

    override suspend fun setPreferredAudioFormat(format: String) {
        dataStore.edit { it[KEY_PREFERRED_AUDIO_FORMAT] = format }
    }

    override suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        dataStore.edit { it[KEY_WIFI_ONLY_DOWNLOADS] = enabled }
    }

    override suspend fun setMaxConcurrentDownloads(count: Int) {
        dataStore.edit { it[KEY_MAX_CONCURRENT_DOWNLOADS] = count.coerceIn(1, 4) }
    }

    override suspend fun setSleepIntervalRange(minSec: Float, maxSec: Float) {
        val clampedMin = minSec.coerceIn(0.8f, 5.0f)
        val clampedMax = maxSec.coerceIn(clampedMin + 0.5f, 10.0f)
        dataStore.edit {
            it[KEY_SLEEP_INTERVAL_MIN_SEC] = clampedMin
            it[KEY_SLEEP_INTERVAL_MAX_SEC] = clampedMax
        }
    }

    override suspend fun setClipboardAutoDetect(enabled: Boolean) {
        dataStore.edit { it[KEY_CLIPBOARD_AUTO_DETECT] = enabled }
    }

    override suspend fun setSafOutputTreeUri(uri: String) {
        dataStore.edit { it[KEY_SAF_OUTPUT_TREE_URI] = uri.trim() }
    }

    override suspend fun setCobaltConfig(enabled: Boolean, baseUrl: String) {
        dataStore.edit {
            it[KEY_COBALT_ENABLED] = enabled
            it[KEY_COBALT_BASE_URL] = baseUrl.trim()
        }
    }

    override suspend fun setOtaAutoUpdateChannel(channel: String) {
        dataStore.edit { it[KEY_OTA_AUTO_UPDATE_CHANNEL] = channel }
    }

    override suspend fun setAutoPlayGrabbedVideoInWindow(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_PLAY_GRABBED_VIDEO_IN_WINDOW] = enabled }
    }

    override suspend fun setAutoEnterPipOnBackground(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_ENTER_PIP_ON_BACKGROUND] = enabled }
    }

    override suspend fun setAdBlockEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ADBLOCK_ENABLED] = enabled }
    }

    override suspend fun setPopupBlockerEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_POPUP_BLOCKER_ENABLED] = enabled }
    }

    override suspend fun setCosmeticFilterEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_COSMETIC_FILTER_ENABLED] = enabled }
    }

    override suspend fun saveBrowserBookmarks(bookmarks: List<BrowserBookmark>) {
        val encoded = bookmarkJson.encodeToString(bookmarks)
        dataStore.edit { it[KEY_BROWSER_BOOKMARKS] = encoded }
    }

    override suspend fun setShareToPipBehavior(behavior: ShareToPiPBehavior) {
        dataStore.edit { it[KEY_SHARE_TO_PIP_BEHAVIOR] = behavior.name }
    }

    override suspend fun setAutoCheckAppUpdates(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_CHECK_APP_UPDATES] = enabled }
    }

    override suspend fun setLastNotifiedAppVersion(version: String) {
        dataStore.edit { it[KEY_LAST_NOTIFIED_APP_VERSION] = version.trim() }
    }

    override suspend fun setAppUpdateCheckMetadata(checkedAtMs: Long, etag: String?) {
        dataStore.edit {
            it[KEY_LAST_APP_UPDATE_CHECK_AT_MS] = checkedAtMs
            if (etag != null) {
                it[KEY_APP_UPDATE_ETAG] = etag
            }
        }
    }

    private fun decodeShareToPipBehavior(raw: String?): ShareToPiPBehavior {
        if (raw.isNullOrBlank()) return ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD
        return runCatching { ShareToPiPBehavior.valueOf(raw) }
            .getOrDefault(ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD)
    }

    private fun decodeBookmarks(raw: String?): List<BrowserBookmark> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            bookmarkJson.decodeFromString<List<BrowserBookmark>>(raw)
        }.getOrDefault(emptyList())
    }

    companion object {
        val KEY_DEFAULT_VIDEO_RESOLUTION = stringPreferencesKey("default_video_resolution")
        val KEY_PREFERRED_AUDIO_FORMAT = stringPreferencesKey("preferred_audio_format")
        val KEY_WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val KEY_MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
        val KEY_SLEEP_INTERVAL_MIN_SEC = floatPreferencesKey("sleep_interval_min_sec")
        val KEY_SLEEP_INTERVAL_MAX_SEC = floatPreferencesKey("sleep_interval_max_sec")
        val KEY_CLIPBOARD_AUTO_DETECT = booleanPreferencesKey("clipboard_auto_detect")
        val KEY_SAF_OUTPUT_TREE_URI = stringPreferencesKey("saf_output_tree_uri")
        val KEY_COBALT_ENABLED = booleanPreferencesKey("cobalt_enabled")
        val KEY_COBALT_BASE_URL = stringPreferencesKey("cobalt_base_url")
        val KEY_OTA_AUTO_UPDATE_CHANNEL = stringPreferencesKey("ota_auto_update_channel")
        val KEY_AUTO_PLAY_GRABBED_VIDEO_IN_WINDOW = booleanPreferencesKey("auto_play_grabbed_video_in_window")
        val KEY_AUTO_ENTER_PIP_ON_BACKGROUND = booleanPreferencesKey("auto_enter_pip_on_background")
        val KEY_ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
        val KEY_POPUP_BLOCKER_ENABLED = booleanPreferencesKey("popup_blocker_enabled")
        val KEY_COSMETIC_FILTER_ENABLED = booleanPreferencesKey("cosmetic_filter_enabled")
        val KEY_BROWSER_BOOKMARKS = stringPreferencesKey("browser_bookmarks")
        val KEY_SHARE_TO_PIP_BEHAVIOR = stringPreferencesKey("share_to_pip_behavior")
        val KEY_AUTO_CHECK_APP_UPDATES = booleanPreferencesKey("auto_check_app_updates")
        val KEY_LAST_NOTIFIED_APP_VERSION = stringPreferencesKey("last_notified_app_version")
        val KEY_LAST_APP_UPDATE_CHECK_AT_MS = longPreferencesKey("last_app_update_check_at_ms")
        val KEY_APP_UPDATE_ETAG = stringPreferencesKey("app_update_etag")
    }
}
