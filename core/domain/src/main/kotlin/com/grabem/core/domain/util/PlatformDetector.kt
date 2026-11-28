package com.grabem.core.domain.util

import com.grabem.core.domain.model.Platform
import java.net.URI

/**
 * Classifies canonical HTTP(S) URLs into supported Grab'em source platforms.
 */
object PlatformDetector {
    fun detectFromUrl(rawUrl: String): Platform {
        val host = runCatching { URI(rawUrl).host?.lowercase() }.getOrNull().orEmpty()
        return when {
            host.contains("youtube.com") ||
                host.contains("youtube-nocookie.com") ||
                host == "youtu.be" ||
                host.endsWith(".youtu.be") -> Platform.YOUTUBE

            host.contains("instagram.com") || host == "instagr.am" -> Platform.INSTAGRAM

            host.contains("threads.net") || host.contains("threads.com") -> Platform.THREADS

            host == "x.com" ||
                host.endsWith(".x.com") ||
                host.contains("twitter.com") ||
                host.contains("fxtwitter.com") ||
                host.contains("vxtwitter.com") ||
                host == "t.co" -> Platform.X

            host.contains("tiktok.com") -> Platform.TIKTOK

            host.contains("reddit.com") ||
                host == "redd.it" ||
                host == "v.redd.it" ||
                host == "i.redd.it" -> Platform.REDDIT

            host.contains("bsky.app") ||
                host.contains("bsky.social") ||
                host.contains("bsky.dev") -> Platform.BLUESKY

            host.contains("discordapp.com") ||
                host.contains("discordapp.net") ||
                host.contains("discord.com") -> Platform.DISCORD

            host.contains("line.me") || host == "lin.ee" -> Platform.LINE

            else -> Platform.GENERIC
        }
    }
}
