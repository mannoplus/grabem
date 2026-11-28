package com.grabem.core.domain.model

/**
 * Supported source platforms for Grab'em media extraction and Vault tagging.
 */
enum class Platform(val displayName: String, val shortCode: String) {
    YOUTUBE("YouTube", "YT"),
    INSTAGRAM("Instagram", "IG"),
    THREADS("Threads", "TH"),
    X("X", "X"),
    TIKTOK("TikTok", "TT"),
    REDDIT("Reddit", "RD"),
    BLUESKY("Bluesky", "BS"),
    DISCORD("Discord", "DC"),
    LINE("LINE", "LN"),
    GENERIC("Web", "WB"),
}

enum class MediaType {
    VIDEO,
    AUDIO,
    IMAGE,
}

enum class CookieStatus {
    PUBLIC_ONLY,
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED,
}
