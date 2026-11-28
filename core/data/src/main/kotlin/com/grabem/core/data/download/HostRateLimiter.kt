package com.grabem.core.data.download

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Enforces anti-ban request pacing (`sleep_min_sec..sleep_max_sec` jitter, floored at `0.8s`
 * whenever authenticated cookies are attached) plus per-host exponential cooldown on HTTP 429.
 */
@Singleton
class HostRateLimiter @Inject constructor() {

    private val nextAllowedEpochMs = ConcurrentHashMap<String, Long>()
    private val consecutiveRateLimits = ConcurrentHashMap<String, Int>()

    internal var nowProvider: () -> Long = { System.currentTimeMillis() }
    internal var sleepEnabled: Boolean = true

    suspend fun awaitTurn(
        url: String,
        minSleepSec: Float,
        maxSleepSec: Float,
        hasCookies: Boolean,
    ) {
        if (!sleepEnabled) return
        val host = extractHost(url)
        val effectiveMinMs = ((if (hasCookies) max(minSleepSec, COOKIE_MIN_SLEEP_SEC) else max(0f, minSleepSec)) * 1000f).toLong()
        val effectiveMaxMs = max(effectiveMinMs, (maxSleepSec * 1000f).toLong())
        val jitterMs = if (effectiveMaxMs > effectiveMinMs) {
            Random.nextLong(effectiveMinMs, effectiveMaxMs + 1L)
        } else {
            effectiveMinMs
        }

        val now = nowProvider()
        val blockedUntil = nextAllowedEpochMs[host] ?: 0L
        val backoffWait = max(0L, blockedUntil - now)
        val totalWaitMs = max(jitterMs, backoffWait)
        if (totalWaitMs > 0L) {
            delay(totalWaitMs)
        }
    }

    fun reportRateLimit(url: String): Long {
        val host = extractHost(url)
        val streak = (consecutiveRateLimits[host] ?: 0) + 1
        consecutiveRateLimits[host] = streak
        val backoffMs = min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L shl (streak - 1).coerceAtMost(3)))
        nextAllowedEpochMs[host] = nowProvider() + backoffMs
        return backoffMs
    }

    fun resetHost(url: String) {
        val host = extractHost(url)
        consecutiveRateLimits.remove(host)
        nextAllowedEpochMs.remove(host)
    }

    internal fun extractHost(url: String): String =
        runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty().ifBlank { "generic" }

    private companion object {
        const val COOKIE_MIN_SLEEP_SEC = 0.8f
        const val BASE_BACKOFF_MS = 30_000L
        const val MAX_BACKOFF_MS = 120_000L
    }
}
