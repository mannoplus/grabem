package com.grabem.core.domain.util

import com.grabem.core.domain.model.Platform

/**
 * Domain specification for platform session cookies captured from WebView or imported by user.
 */
data class PlatformCookieSpec(
    val platform: Platform,
    val primaryDomain: String,
    val loginUrl: String,
    val queryUrls: List<String>,
    val authCookieKeys: Set<String>,
)

object PlatformCookieRegistry {
    val specs: Map<Platform, PlatformCookieSpec> = listOf(
        PlatformCookieSpec(
            platform = Platform.INSTAGRAM,
            primaryDomain = ".instagram.com",
            loginUrl = "https://www.instagram.com/accounts/login/",
            queryUrls = listOf(
                "https://www.instagram.com/",
                "https://i.instagram.com/",
                "https://instagram.com/",
            ),
            authCookieKeys = setOf("sessionid", "ds_user_id"),
        ),
        PlatformCookieSpec(
            platform = Platform.THREADS,
            primaryDomain = ".threads.net",
            loginUrl = "https://www.threads.net/login",
            queryUrls = listOf(
                "https://www.threads.net/",
                "https://www.threads.com/",
                "https://www.instagram.com/",
            ),
            authCookieKeys = setOf("sessionid", "ds_user_id"),
        ),
        PlatformCookieSpec(
            platform = Platform.X,
            primaryDomain = ".x.com",
            loginUrl = "https://x.com/i/flow/login",
            queryUrls = listOf(
                "https://x.com/",
                "https://mobile.x.com/",
                "https://twitter.com/",
            ),
            authCookieKeys = setOf("auth_token", "ct0"),
        ),
        PlatformCookieSpec(
            platform = Platform.TIKTOK,
            primaryDomain = ".tiktok.com",
            loginUrl = "https://www.tiktok.com/login",
            queryUrls = listOf(
                "https://www.tiktok.com/",
                "https://m.tiktok.com/",
            ),
            authCookieKeys = setOf("sessionid", "sid_tt", "uid_tt"),
        ),
        PlatformCookieSpec(
            platform = Platform.REDDIT,
            primaryDomain = ".reddit.com",
            loginUrl = "https://www.reddit.com/login/",
            queryUrls = listOf(
                "https://www.reddit.com/",
                "https://old.reddit.com/",
                "https://oauth.reddit.com/",
            ),
            authCookieKeys = setOf("reddit_session", "token_v2"),
        ),
        PlatformCookieSpec(
            platform = Platform.BLUESKY,
            primaryDomain = ".bsky.app",
            loginUrl = "https://bsky.app/",
            queryUrls = listOf(
                "https://bsky.app/",
                "https://bsky.social/",
            ),
            authCookieKeys = setOf("bsky_session", "did", "session"),
        ),
        PlatformCookieSpec(
            platform = Platform.LINE,
            primaryDomain = ".line.me",
            loginUrl = "https://access.line.me/",
            queryUrls = listOf(
                "https://line.me/",
                "https://access.line.me/",
                "https://timeline.line.me/",
            ),
            authCookieKeys = setOf("l_sid", "SID", "line_session"),
        ),
    ).associateBy { it.platform }

    val supportedAuthPlatforms: List<Platform> = listOf(
        Platform.INSTAGRAM,
        Platform.THREADS,
        Platform.X,
        Platform.TIKTOK,
        Platform.REDDIT,
        Platform.BLUESKY,
        Platform.LINE,
    )

    fun specFor(platform: Platform): PlatformCookieSpec? = specs[platform]

    fun detectAuthPlatformForUrl(url: String): Platform? {
        val detected = PlatformDetector.detectFromUrl(url)
        return detected.takeIf { it in specs }
    }

    /**
     * Checks whether parsed cookie keys contain a known authenticated session token, or
     * falls back to any non-empty cookie set for platforms whose WebView auth uses local tokens.
     */
    fun hasAuthToken(platform: Platform, cookieNames: Set<String>): Boolean {
        val spec = specs[platform] ?: return false
        return cookieNames.any { name ->
            spec.authCookieKeys.any { authKey -> name.equals(authKey, ignoreCase = true) }
        }
    }
}
