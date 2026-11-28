package com.grabem.core.domain.adblock

import kotlinx.coroutines.flow.Flow

enum class AdBlockCategory {
    AD,
    TRACKER,
    POPUP,
}

enum class AdBlockResourceType {
    MAIN_FRAME,
    SUBRESOURCE,
    SCRIPT,
    MEDIA,
    IMAGE,
    XHR,
    OTHER,
}

data class AdBlockDecision(
    val shouldBlock: Boolean,
    val category: AdBlockCategory? = null,
    val matchedRule: String? = null,
) {
    companion object {
        val ALLOW = AdBlockDecision(shouldBlock = false)
    }
}

data class AdBlockWhitelistEntry(
    val domain: String,
    val isPaused: Boolean = true,
    val addedAt: Long,
)

data class AdBlockStats(
    val dateKey: String,
    val adsBlocked: Long = 0L,
    val popupsBlocked: Long = 0L,
    val trackersBlocked: Long = 0L,
) {
    val total: Long get() = adsBlocked + popupsBlocked + trackersBlocked
}

data class AdBlockSessionStats(
    val adsBlocked: Long = 0L,
    val popupsBlocked: Long = 0L,
    val trackersBlocked: Long = 0L,
) {
    val total: Long get() = adsBlocked + popupsBlocked + trackersBlocked
}

interface AdBlockRepository {
    fun observeWhitelist(): Flow<List<AdBlockWhitelistEntry>>
    fun observeTodayStats(): Flow<AdBlockStats>
    fun observeTotalStats(): Flow<AdBlockStats>
    fun observeSessionStats(): Flow<AdBlockSessionStats>

    fun isDomainWhitelistedSync(domain: String): Boolean
    suspend fun isDomainWhitelisted(domain: String): Boolean
    suspend fun setDomainPaused(domain: String, paused: Boolean)
    suspend fun removeWhitelistDomain(domain: String)

    fun recordBlocked(category: AdBlockCategory)
    suspend fun resetStats()
}
