package com.grabem.core.domain.player

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.Platform

enum class VideoOrientation {
    LANDSCAPE_WIDE,
    PORTRAIT_TALL,
    SQUARE,
}

data class VideoGeometry(
    val width: Int = 16,
    val height: Int = 9,
    val aspectRatio: Float = 16f / 9f,
    val orientation: VideoOrientation = VideoOrientation.LANDSCAPE_WIDE,
    val isResolved: Boolean = false,
)

sealed interface PlayerDownloadHudState {
    data object Idle : PlayerDownloadHudState

    data class Downloading(
        val progressPercent: Int,
        val itemId: String,
    ) : PlayerDownloadHudState

    data class Saved(
        val mediastoreUri: String?,
        val itemId: String,
    ) : PlayerDownloadHudState

    data class Failed(
        val message: String,
        val itemId: String?,
    ) : PlayerDownloadHudState
}

data class PlayerStreamRequest(
    val streamUrl: String,
    val title: String,
    val author: String? = null,
    val platform: Platform = Platform.GENERIC,
    val qualityLabel: String = "HD",
    val mimeType: String = "video/mp4",
    val canonicalSourceUrl: String = streamUrl,
    val engineUsed: EngineUsed = EngineUsed.DIRECT,
    val formatId: String? = null,
    val filename: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val existingItemId: String? = null,
    val audioUrl: String? = null,
    val initialPositionMs: Long = 0L,
)

/**
 * Pure-Kotlin launcher contract implemented in `:core:media` by `GrabPlayerController`
 * so feature modules (`:feature:grab`, `:feature:browser`, `:app`) can trigger floating video
 * playback without depending directly on Media3 ExoPlayer.
 */
interface FloatingPlayerLauncher {
    fun openStream(request: PlayerStreamRequest)
    fun bindDownloadItem(itemId: String)
    fun dismiss()
}
