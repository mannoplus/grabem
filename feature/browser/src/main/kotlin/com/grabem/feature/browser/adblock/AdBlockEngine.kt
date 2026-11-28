package com.grabem.feature.browser.adblock

import android.content.Context
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.adblock.AdBlockCategory
import com.grabem.core.domain.adblock.AdBlockDecision
import com.grabem.core.domain.adblock.AdBlockRepository
import com.grabem.core.domain.adblock.AdBlockResourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class UrlPatternRule(
    val pattern: String,
    val category: AdBlockCategory,
)

data class AdBlockRuleSnapshot(
    val domainTrie: ReversedDomainTrie,
    val popupTrie: ReversedDomainTrie,
    val urlPatterns: List<UrlPatternRule>,
    val totalRuleCount: Int,
)

/**
 * Layer 1 high-speed network ad, tracker, and pop-under blocker.
 * Loads curated EasyList / EasyPrivacy / mobile-redirect assets asynchronously off the main thread
 * into an immutable [AdBlockRuleSnapshot] for lock-free sub-millisecond lookups inside
 * `WebViewClient.shouldInterceptRequest`.
 */
@Singleton
class AdBlockEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adBlockRepository: AdBlockRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val snapshotRef = AtomicReference<AdBlockRuleSnapshot?>(null)

    init {
        scope.launch {
            loadFromAssetsInternal()
        }
    }

    val loadedRuleCount: Int
        get() = snapshotRef.get()?.totalRuleCount ?: 0

    fun isPopupDomain(host: String): Boolean {
        val snapshot = snapshotRef.get() ?: return false
        return snapshot.popupTrie.match(host) != null
    }

    /**
     * Sub-millisecond lock-free network filter evaluation.
     * Bypasses cleanly when [adBlockEnabled] is false, when [pageHost] is whitelisted, or when
     * the target host is a protected first-party media CDN.
     */
    fun shouldBlock(
        requestUrl: String,
        pageHost: String,
        resourceType: AdBlockResourceType = AdBlockResourceType.SUBRESOURCE,
        adBlockEnabled: Boolean = true,
    ): AdBlockDecision {
        if (!adBlockEnabled) return AdBlockDecision.ALLOW
        if (requestUrl.isBlank()) return AdBlockDecision.ALLOW

        val cleanPageHost = normalizeHost(pageHost)
        if (cleanPageHost.isNotBlank() && adBlockRepository.isDomainWhitelistedSync(cleanPageHost)) {
            return AdBlockDecision.ALLOW
        }

        val uri = runCatching { URI(requestUrl) }.getOrNull() ?: return AdBlockDecision.ALLOW
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return AdBlockDecision.ALLOW

        val requestHost = normalizeHost(uri.host.orEmpty())
        if (requestHost.isBlank()) return AdBlockDecision.ALLOW

        // Never false-positive on essential legitimate social video/image CDNs
        if (isProtectedMediaCdn(requestHost)) {
            return AdBlockDecision.ALLOW
        }

        val snapshot = snapshotRef.get() ?: return AdBlockDecision.ALLOW

        // For main-frame navigations, only block known pop-under/hijack redirect domains
        if (resourceType == AdBlockResourceType.MAIN_FRAME) {
            val popupCat = snapshot.popupTrie.match(requestHost)
            return if (popupCat != null) {
                AdBlockDecision(shouldBlock = true, category = AdBlockCategory.POPUP, matchedRule = requestHost)
            } else {
                AdBlockDecision.ALLOW
            }
        }

        // 1. Reversed-host Domain Trie check (O(label_count))
        snapshot.domainTrie.match(requestHost)?.let { category ->
            return AdBlockDecision(
                shouldBlock = true,
                category = category,
                matchedRule = requestHost,
            )
        }

        // 2. Compiled URL path/query pattern check (catches first-party/proxy VAST & ad paths)
        val lowerPathAndQuery = buildString {
            append(uri.rawPath.orEmpty().lowercase(Locale.US))
            val q = uri.rawQuery
            if (!q.isNullOrBlank()) {
                append('?')
                append(q.lowercase(Locale.US))
            }
        }
        if (lowerPathAndQuery.isNotEmpty()) {
            for (rule in snapshot.urlPatterns) {
                if (lowerPathAndQuery.contains(rule.pattern)) {
                    return AdBlockDecision(
                        shouldBlock = true,
                        category = rule.category,
                        matchedRule = rule.pattern,
                    )
                }
            }
        }

        return AdBlockDecision.ALLOW
    }

    private fun loadFromAssetsInternal() {
        runCatching {
            val adLines = readAssetLines("adblock/ad_domains.txt")
            val trackerLines = readAssetLines("adblock/tracker_domains.txt")
            val popupLines = readAssetLines("adblock/popup_redirect_domains.txt")
            val patternLines = readAssetLines("adblock/url_patterns.txt")
            installSnapshot(buildSnapshot(adLines, trackerLines, popupLines, patternLines))
        }
    }

    private fun readAssetLines(assetPath: String): List<String> =
        context.assets.open(assetPath).use { parseNonCommentLines(it) }

    internal fun installSnapshot(snapshot: AdBlockRuleSnapshot) {
        snapshotRef.set(snapshot)
    }

    companion object {
        private val PROTECTED_MEDIA_CDN_SUFFIXES = listOf(
            "video.twimg.com",
            "pbs.twimg.com",
            "ton.twimg.com",
            "scontent.cdninstagram.com",
            "cdninstagram.com",
            "fbcdn.net",
            "v.redd.it",
            "i.redd.it",
            "redditmedia.com",
            "cdn.discordapp.com",
            "media.discordapp.net",
            "googlevideo.com",
            "ytimg.com",
            "tiktokcdn.com",
            "tiktokcdn-us.com",
            "bsky.network",
            "cdn.bsky.app",
            "video.bsky.app",
            "line-scdn.net",
        )

        fun isProtectedMediaCdn(host: String): Boolean {
            val clean = host.trim().lowercase(Locale.US).trim('.')
            return PROTECTED_MEDIA_CDN_SUFFIXES.any { suffix ->
                clean == suffix || clean.endsWith(".$suffix")
            }
        }

        fun normalizeHost(raw: String): String =
            raw.trim()
                .lowercase(Locale.US)
                .removePrefix("www.")
                .substringBefore(':')
                .trim('.')

        fun parseNonCommentLines(input: InputStream): List<String> =
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toList()
            }

        fun buildSnapshot(
            adDomains: List<String>,
            trackerDomains: List<String>,
            popupDomains: List<String>,
            patternLines: List<String>,
        ): AdBlockRuleSnapshot {
            val domainTrie = ReversedDomainTrie()
            val popupTrie = ReversedDomainTrie()

            adDomains.forEach { domainTrie.insert(it, AdBlockCategory.AD) }
            trackerDomains.forEach { domainTrie.insert(it, AdBlockCategory.TRACKER) }
            popupDomains.forEach {
                popupTrie.insert(it, AdBlockCategory.POPUP)
                domainTrie.insert(it, AdBlockCategory.AD)
            }

            val patterns = patternLines.mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0 || idx >= line.lastIndex) return@mapNotNull null
                val cat = when (line.substring(0, idx).uppercase(Locale.US)) {
                    "AD" -> AdBlockCategory.AD
                    "TRACKER" -> AdBlockCategory.TRACKER
                    "POPUP" -> AdBlockCategory.POPUP
                    else -> return@mapNotNull null
                }
                val token = line.substring(idx + 1).trim().lowercase(Locale.US)
                if (token.isEmpty()) null else UrlPatternRule(token, cat)
            }

            return AdBlockRuleSnapshot(
                domainTrie = domainTrie,
                popupTrie = popupTrie,
                urlPatterns = patterns,
                totalRuleCount = domainTrie.size + patterns.size,
            )
        }
    }
}
