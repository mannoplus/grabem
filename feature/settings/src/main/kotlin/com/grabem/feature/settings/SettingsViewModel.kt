package com.grabem.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockStats
import com.grabem.core.domain.adblock.AdBlockWhitelistEntry
import com.grabem.core.domain.model.ExtractorVersion
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.PlatformSession
import com.grabem.core.domain.model.UserPreferences
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.domain.repository.CookieVaultRepository
import com.grabem.core.domain.repository.ExtractorVersionRepository
import com.grabem.core.domain.repository.OtaUpdateManager
import com.grabem.core.domain.repository.UserPreferencesRepository
import com.grabem.core.domain.update.ApkUpdateState
import com.grabem.core.domain.update.AppReleaseInfo
import com.grabem.core.domain.update.AppUpdateCheckResult
import com.grabem.core.domain.update.AppUpdateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val sessions: List<PlatformSession> = emptyList(),
    val extractorVersions: List<ExtractorVersion> = emptyList(),
    val whitelistedDomains: List<AdBlockWhitelistEntry> = emptyList(),
    val adBlockTotalStats: AdBlockStats = AdBlockStats(dateKey = "ALL"),
    val cobaltUrlDraft: String = "",
    val cobaltUrlError: String? = null,
    val isRefreshingEngine: Boolean = false,
    val isUpdatingOta: Boolean = false,
    val statusMessage: String? = null,
    val installedVersionName: String = "1.0.0",
    val installedVersionCode: Long = 1L,
    val appUpdateState: ApkUpdateState = ApkUpdateState.Idle,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val cookieVaultRepository: CookieVaultRepository,
    private val extractorVersionRepository: ExtractorVersionRepository,
    private val otaUpdateManager: OtaUpdateManager,
    private val adBlockRepository: AdBlockRepository,
    private val appUpdateRepository: AppUpdateRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _transient = MutableStateFlow(TransientSettingsState())

    private val installedVersionPair: Pair<String, Long> by lazy {
        runCatching {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val name = info.versionName.orEmpty().ifBlank { "1.0.0" }
            val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            name to code
        }.getOrDefault("1.0.0" to 1L)
    }

    private val adBlockDataFlow = combine(
        adBlockRepository.observeWhitelist(),
        adBlockRepository.observeTotalStats(),
        appUpdateRepository.state,
    ) { whitelist, totals, updateState -> Triple(whitelist, totals, updateState) }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferences,
        cookieVaultRepository.observeSessions(),
        extractorVersionRepository.observeVersions(),
        adBlockDataFlow,
        _transient,
    ) { prefs, sessions, versions, (whitelist, adTotals, updateState), transient ->
        val (verName, verCode) = installedVersionPair
        SettingsUiState(
            preferences = prefs,
            sessions = sessions,
            extractorVersions = versions,
            whitelistedDomains = whitelist,
            adBlockTotalStats = adTotals,
            cobaltUrlDraft = transient.cobaltUrlDraft ?: prefs.cobaltBaseUrl,
            cobaltUrlError = transient.cobaltUrlError,
            isRefreshingEngine = transient.isRefreshingEngine,
            isUpdatingOta = transient.isUpdatingOta,
            statusMessage = transient.statusMessage,
            installedVersionName = verName,
            installedVersionCode = verCode,
            appUpdateState = updateState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    fun setDefaultVideoResolution(resolution: String) {
        viewModelScope.launch { preferencesRepository.setDefaultVideoResolution(resolution) }
    }

    fun setPreferredAudioFormat(format: String) {
        viewModelScope.launch { preferencesRepository.setPreferredAudioFormat(format) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWifiOnlyDownloads(enabled) }
    }

    fun setClipboardAutoDetect(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setClipboardAutoDetect(enabled) }
    }

    fun setAutoPlayGrabbedVideoInWindow(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoPlayGrabbedVideoInWindow(enabled) }
    }

    fun setAutoEnterPipOnBackground(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoEnterPipOnBackground(enabled) }
    }

    fun setShareToPipBehavior(behavior: ShareToPiPBehavior) {
        viewModelScope.launch { preferencesRepository.setShareToPipBehavior(behavior) }
    }

    fun setAutoCheckAppUpdates(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoCheckAppUpdates(enabled)
            if (enabled) appUpdateRepository.schedulePeriodicChecks()
        }
    }

    fun checkForAppUpdate() {
        viewModelScope.launch {
            when (val res = appUpdateRepository.checkForUpdate(force = true)) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    _transient.update { it.copy(statusMessage = "Grab'em v${res.release.versionName} is available") }
                }
                is AppUpdateCheckResult.UpToDate -> {
                    _transient.update { it.copy(statusMessage = "Grab'em v${res.currentVersion} is up to date") }
                }
                is AppUpdateCheckResult.Error -> {
                    _transient.update { it.copy(statusMessage = res.message) }
                }
            }
        }
    }

    fun downloadAndInstallAppUpdate(release: AppReleaseInfo) {
        viewModelScope.launch {
            val result = appUpdateRepository.downloadAndVerify(release)
            result.onSuccess { apkPath ->
                if (appUpdateRepository.canRequestPackageInstalls()) {
                    appUpdateRepository.launchApkInstall(apkPath).onFailure { err ->
                        _transient.update { it.copy(statusMessage = err.message ?: "Unable to open installer") }
                    }
                }
            }
        }
    }

    fun launchApkInstall(apkPath: String) {
        appUpdateRepository.launchApkInstall(apkPath).onFailure { err ->
            _transient.update { it.copy(statusMessage = err.message ?: "Unable to open installer") }
        }
    }

    fun canRequestPackageInstalls(): Boolean = appUpdateRepository.canRequestPackageInstalls()

    fun openUnknownSourcesSettings() = appUpdateRepository.openUnknownSourcesSettings()

    fun dismissAppUpdateSheet() = appUpdateRepository.dismissUpdateSheet()

    fun setAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAdBlockEnabled(enabled) }
    }

    fun setPopupBlockerEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setPopupBlockerEnabled(enabled) }
    }

    fun setCosmeticFilterEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setCosmeticFilterEnabled(enabled) }
    }

    fun removeWhitelistedDomain(domain: String) {
        viewModelScope.launch {
            adBlockRepository.removeWhitelistDomain(domain)
            _transient.update { it.copy(statusMessage = "Re-enabled Browser Shield on $domain") }
        }
    }

    fun resetAdBlockStats() {
        viewModelScope.launch {
            adBlockRepository.resetStats()
            _transient.update { it.copy(statusMessage = "Reset Ad & Pop-Up Blocker statistics") }
        }
    }

    fun setMaxConcurrentDownloads(count: Int) {
        viewModelScope.launch { preferencesRepository.setMaxConcurrentDownloads(count) }
    }

    fun setSleepIntervalMin(minSec: Float) {
        viewModelScope.launch {
            val currentMax = uiState.value.preferences.sleepIntervalMaxSec
            preferencesRepository.setSleepIntervalRange(minSec, maxOf(minSec + 1.0f, currentMax))
        }
    }

    fun onSafTreePicked(uri: Uri?) {
        if (uri == null) return
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }
        viewModelScope.launch {
            preferencesRepository.setSafOutputTreeUri(uri.toString())
            _transient.update { it.copy(statusMessage = "Custom SAF save folder updated") }
        }
    }

    fun resetSafOutputFolder() {
        viewModelScope.launch {
            preferencesRepository.setSafOutputTreeUri("")
            _transient.update { it.copy(statusMessage = "Reset save location to system MediaStore folders") }
        }
    }

    fun onCobaltUrlDraftChange(value: String) {
        _transient.update { it.copy(cobaltUrlDraft = value, cobaltUrlError = null) }
    }

    fun setCobaltEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val urlToSave = (_transient.value.cobaltUrlDraft ?: uiState.value.preferences.cobaltBaseUrl).trim()
            if (enabled && urlToSave.isNotBlank() && !isValidHttpUrl(urlToSave)) {
                _transient.update { it.copy(cobaltUrlError = "Enter a valid https:// or LAN http:// Cobalt endpoint") }
                return@launch
            }
            preferencesRepository.setCobaltConfig(enabled = enabled, baseUrl = urlToSave)
        }
    }

    fun saveCobaltUrl() {
        val raw = (_transient.value.cobaltUrlDraft ?: uiState.value.preferences.cobaltBaseUrl).trim()
        if (raw.isNotBlank() && !isValidHttpUrl(raw)) {
            _transient.update { it.copy(cobaltUrlError = "Invalid URL scheme. Must begin with https:// or http://") }
            return
        }
        viewModelScope.launch {
            val enabled = if (raw.isBlank()) false else uiState.value.preferences.cobaltEnabled
            preferencesRepository.setCobaltConfig(enabled = enabled, baseUrl = raw)
            _transient.update {
                it.copy(
                    cobaltUrlDraft = raw,
                    cobaltUrlError = null,
                    statusMessage = if (raw.isBlank()) "Cobalt URL cleared" else "Saved Cobalt endpoint (Zero-Cookie mode)",
                )
            }
        }
    }

    fun clearSession(platform: Platform) {
        viewModelScope.launch {
            cookieVaultRepository.clearSession(platform)
            _transient.update { it.copy(statusMessage = "Cleared encrypted ${platform.displayName} cookies") }
        }
    }

    fun importNetscapeCookieUri(platform: Platform, uri: Uri) {
        viewModelScope.launch {
            val rawText = withContext(ioDispatcher) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (rawText.isNullOrBlank()) {
                _transient.update { it.copy(statusMessage = "Unable to read selected cookies file") }
                return@launch
            }
            cookieVaultRepository.importNetscapeCookies(platform, rawText).fold(
                onSuccess = { session ->
                    _transient.update {
                        it.copy(statusMessage = "Encrypted ${platform.displayName} cookies (${session.cookieStatus.name})")
                    }
                },
                onFailure = { err ->
                    _transient.update { it.copy(statusMessage = err.message ?: "Invalid Netscape cookies file") }
                },
            )
        }
    }

    fun setOtaChannel(channel: String) {
        viewModelScope.launch { preferencesRepository.setOtaAutoUpdateChannel(channel) }
    }

    fun refreshRuntimeVersions() {
        viewModelScope.launch {
            _transient.update { it.copy(isRefreshingEngine = true, statusMessage = null) }
            extractorVersionRepository.refreshRuntimeVersions().fold(
                onSuccess = {
                    _transient.update {
                        it.copy(isRefreshingEngine = false, statusMessage = "Verified local Python extractor runtimes")
                    }
                },
                onFailure = { err ->
                    _transient.update {
                        it.copy(
                            isRefreshingEngine = false,
                            statusMessage = err.message ?: "Unable to probe Python runtime versions",
                        )
                    }
                },
            )
        }
    }

    fun checkAndApplyOtaUpdates() {
        viewModelScope.launch {
            _transient.update { it.copy(isUpdatingOta = true, statusMessage = null) }
            otaUpdateManager.applyAvailableUpdates(manualTrigger = true).fold(
                onSuccess = { summary ->
                    _transient.update {
                        it.copy(isUpdatingOta = false, statusMessage = summary.message)
                    }
                },
                onFailure = { err ->
                    _transient.update {
                        it.copy(
                            isUpdatingOta = false,
                            statusMessage = err.message ?: "OTA check failed (offline or PyPI unreachable)",
                        )
                    }
                },
            )
        }
    }

    fun dismissStatusMessage() {
        _transient.update { it.copy(statusMessage = null) }
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US)
        return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
    }

    private data class TransientSettingsState(
        val cobaltUrlDraft: String? = null,
        val cobaltUrlError: String? = null,
        val isRefreshingEngine: Boolean = false,
        val isUpdatingOta: Boolean = false,
        val statusMessage: String? = null,
    )
}
