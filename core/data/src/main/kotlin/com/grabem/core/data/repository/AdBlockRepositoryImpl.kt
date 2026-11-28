package com.grabem.core.data.repository

import com.grabem.core.common.IoDispatcher
import com.grabem.core.data.db.dao.AdBlockDao
import com.grabem.core.data.db.entity.AdBlockWhitelistEntity
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockSessionStats
import com.grabem.core.domain.adblock.AdBlockStats
import com.grabem.core.domain.adblock.AdBlockWhitelistEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Singleton
class AdBlockRepositoryImpl @Inject constructor(
    private val adBlockDao: AdBlockDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : AdBlockRepository {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val pausedDomainsCache = AtomicReference<Set<String>>(emptySet())
    private val _sessionStats = MutableStateFlow(AdBlockSessionStats())

    init {
        scope.launch {
            adBlockDao.observeWhitelist().collect { entries ->
                pausedDomainsCache.set(
                    entries.asSequence()
                        .filter { it.isPaused }
                        .map { normalizeDomain(it.domain) }
                        .filter { it.isNotBlank() }
                        .toSet(),
                )
            }
        }
    }

    override fun observeWhitelist(): Flow<List<AdBlockWhitelistEntry>> =
        adBlockDao.observeWhitelist().map { list ->
            list.map {
                AdBlockWhitelistEntry(
                    domain = it.domain,
                    isPaused = it.isPaused,
                    addedAt = it.addedAt,
                )
            }
        }

    override fun observeTodayStats(): Flow<AdBlockStats> {
        val today = todayDateKey()
        return adBlockDao.observeStatsForDate(today).map { entity ->
            if (entity == null) {
                AdBlockStats(dateKey = today)
            } else {
                AdBlockStats(
                    dateKey = entity.dateKey,
                    adsBlocked = entity.adsBlocked,
                    popupsBlocked = entity.popupsBlocked,
                    trackersBlocked = entity.trackersBlocked,
                )
            }
        }
    }

    override fun observeTotalStats(): Flow<AdBlockStats> =
        adBlockDao.observeLifetimeTotals().map { entity ->
            AdBlockStats(
                dateKey = entity.dateKey,
                adsBlocked = entity.adsBlocked,
                popupsBlocked = entity.popupsBlocked,
                trackersBlocked = entity.trackersBlocked,
            )
        }

    override fun observeSessionStats(): StateFlow<AdBlockSessionStats> = _sessionStats.asStateFlow()

    override fun isDomainWhitelistedSync(domain: String): Boolean {
        val clean = normalizeDomain(domain)
        if (clean.isBlank()) return false
        val paused = pausedDomainsCache.get()
        if (clean in paused) return true
        // Subdomain inheritance for paused parent domains (e.g. m.example.com inherits example.com)
        var dotIdx = clean.indexOf('.')
        while (dotIdx > 0 && dotIdx < clean.length - 1) {
            val parent = clean.substring(dotIdx + 1)
            if (parent in paused) return true
            dotIdx = clean.indexOf('.', dotIdx + 1)
        }
        return false
    }

    override suspend fun isDomainWhitelisted(domain: String): Boolean = withContext(ioDispatcher) {
        val clean = normalizeDomain(domain)
        if (clean.isBlank()) return@withContext false
        if (isDomainWhitelistedSync(clean)) return@withContext true
        adBlockDao.getWhitelistEntry(clean)?.isPaused == true
    }

    override suspend fun setDomainPaused(domain: String, paused: Boolean) = withContext(ioDispatcher) {
        val clean = normalizeDomain(domain)
        if (clean.isBlank()) return@withContext
        if (paused) {
            adBlockDao.upsertWhitelist(
                AdBlockWhitelistEntity(
                    domain = clean,
                    isPaused = true,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            pausedDomainsCache.set(pausedDomainsCache.get() + clean)
        } else {
            adBlockDao.deleteWhitelist(clean)
            pausedDomainsCache.set(pausedDomainsCache.get() - clean)
        }
    }

    override suspend fun removeWhitelistDomain(domain: String) {
        setDomainPaused(domain, paused = false)
    }

    override fun recordBlocked(category: AdBlockCategory) {
        _sessionStats.update { current ->
            when (category) {
                AdBlockCategory.AD -> current.copy(adsBlocked = current.adsBlocked + 1L)
                AdBlockCategory.POPUP -> current.copy(popupsBlocked = current.popupsBlocked + 1L)
                AdBlockCategory.TRACKER -> current.copy(trackersBlocked = current.trackersBlocked + 1L)
            }
        }
        val dateKey = todayDateKey()
        scope.launch {
            runCatching {
                adBlockDao.incrementStats(
                    dateKey = dateKey,
                    adsDelta = if (category == AdBlockCategory.AD) 1L else 0L,
                    popupsDelta = if (category == AdBlockCategory.POPUP) 1L else 0L,
                    trackersDelta = if (category == AdBlockCategory.TRACKER) 1L else 0L,
                )
            }
        }
    }

    override suspend fun resetStats() = withContext(ioDispatcher) {
        _sessionStats.value = AdBlockSessionStats()
        adBlockDao.clearAllStats()
    }

    companion object {
        fun normalizeDomain(raw: String): String =
            raw.trim()
                .lowercase(Locale.US)
                .removePrefix("www.")
                .removePrefix("m.")
                .substringBefore(':')
                .trim('.')

        fun todayDateKey(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }
            return fmt.format(Date())
        }
    }
}
