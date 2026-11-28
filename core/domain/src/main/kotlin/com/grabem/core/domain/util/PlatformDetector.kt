package com.grabem.core.domain.util

import com.grabem.core.domain.model.Platform
import java.net.URI
import java.util.Locale

/**
 * Classifies canonical HTTP(S) URLs into supported Grab'em source platforms using strict
 * parsed-hostname matching (`host == domain || host.endsWith(".$domain")`).
 */
object PlatformDetector {

    fun matchesDomain(host: String, domain: String): Boolean {
        val normalizedHost = host.trim().lowercase(Locale.US).trimEnd('.')
        val normalizedDomain = domain.trim().lowercase(Locale.US).trimEnd('.')
        if (normalizedHost.isEmpty() || normalizedDomain.isEmpty()) return false
        return normalizedHost == normalizedDomain || normalizedHost.endsWith(".$normalizedDomain")
    }

    fun detectFromUrl(rawUrl: String): Platform {
        val host = runCatching { URI(rawUrl.trim()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        if (host.isBlank()) return Platform.GENERIC
        return when {
            matchesDomain(host, "youtube.com") ||
                matchesDomain(host, "youtube-nocookie.com") ||
                matchesDomain(host, "youtu.be") -> Platform.YOUTUBE

            matchesDomain(host, "instagram.com") ||
                matchesDomain(host, "instagr.am") -> Platform.INSTAGRAM

            matchesDomain(host, "threads.net") ||
                matchesDomain(host, "threads.com") -> Platform.THREADS

            matchesDomain(host, "x.com") ||
                matchesDomain(host, "twitter.com") ||
                matchesDomain(host, "fxtwitter.com") ||
                matchesDomain(host, "vxtwitter.com") ||
                matchesDomain(host, "t.co") -> Platform.X

            matchesDomain(host, "tiktok.com") -> Platform.TIKTOK

            matchesDomain(host, "reddit.com") ||
                matchesDomain(host, "redd.it") -> Platform.REDDIT

            matchesDomain(host, "bsky.app") ||
                matchesDomain(host, "bsky.social") ||
                matchesDomain(host, "bsky.dev") -> Platform.BLUESKY

            matchesDomain(host, "discordapp.com") ||
                matchesDomain(host, "discordapp.net") ||
                matchesDomain(host, "discord.com") -> Platform.DISCORD

            matchesDomain(host, "line.me") ||
                matchesDomain(host, "lin.ee") -> Platform.LINE

            else -> Platform.GENERIC
        }
    }
}
