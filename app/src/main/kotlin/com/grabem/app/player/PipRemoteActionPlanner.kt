package com.grabem.app.player

import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.SharedMediaPayload

enum class PipActionKind {
    PLAY_PAUSE,
    TOGGLE_IMAGE_FIT,
    PREV_SLIDE,
    NEXT_SLIDE,
    GRAB_MEDIA,
    EXPAND_PLAYER,
}

data class PipActionSpec(
    val kind: PipActionKind,
    val title: String,
    val contentDescription: String,
    val enabled: Boolean = true,
)

/**
 * Pure planner enforcing Android's maximum of 3 PiP `RemoteAction` buttons and selecting
 * context-aware controls for Single Video, Single Photo, and Multi-Slide Carousel payloads.
 */
object PipRemoteActionPlanner {

    const val MAX_PIP_ACTIONS = 3

    fun nextSlideIndex(currentIndex: Int, totalSlides: Int): Int {
        if (totalSlides <= 1) return 0
        val normalized = ((currentIndex % totalSlides) + totalSlides) % totalSlides
        return (normalized + 1) % totalSlides
    }

    fun prevSlideIndex(currentIndex: Int, totalSlides: Int): Int {
        if (totalSlides <= 1) return 0
        val normalized = ((currentIndex % totalSlides) + totalSlides) % totalSlides
        return (normalized - 1 + totalSlides) % totalSlides
    }

    fun planActions(
        payload: SharedMediaPayload?,
        activeSlideIndex: Int,
        isPlaying: Boolean,
        isImageCropped: Boolean,
        downloadState: PlayerDownloadHudState,
    ): List<PipActionSpec> {
        val slides = payload?.slides.orEmpty()
        if (slides.size > 1) {
            return listOf(
                PipActionSpec(
                    kind = PipActionKind.PREV_SLIDE,
                    title = "Prev",
                    contentDescription = "Previous slide",
                ),
                PipActionSpec(
                    kind = PipActionKind.NEXT_SLIDE,
                    title = "Next",
                    contentDescription = "Next slide",
                ),
                buildGrabAction(
                    idleLabel = "Grab All (${slides.size})",
                    downloadState = downloadState,
                ),
            ).take(MAX_PIP_ACTIONS)
        }

        val activeSlide = payload?.slideAt(activeSlideIndex)
        if (activeSlide != null && activeSlide.mediaType == MediaType.IMAGE) {
            val fitLabel = if (isImageCropped) "Fit" else "Fill"
            return listOf(
                PipActionSpec(
                    kind = PipActionKind.TOGGLE_IMAGE_FIT,
                    title = fitLabel,
                    contentDescription = if (isImageCropped) "Fit photo" else "Fill photo",
                ),
                buildGrabAction(
                    idleLabel = "Grab Photo",
                    downloadState = downloadState,
                ),
                PipActionSpec(
                    kind = PipActionKind.EXPAND_PLAYER,
                    title = "Expand",
                    contentDescription = "Expand photo viewer",
                ),
            ).take(MAX_PIP_ACTIONS)
        }

        // Single video (or legacy floating video controller handoff)
        return listOf(
            PipActionSpec(
                kind = PipActionKind.PLAY_PAUSE,
                title = if (isPlaying) "Pause" else "Play",
                contentDescription = if (isPlaying) "Pause video" else "Play video",
            ),
            buildGrabAction(
                idleLabel = "Grab Video",
                downloadState = downloadState,
            ),
            PipActionSpec(
                kind = PipActionKind.EXPAND_PLAYER,
                title = "Expand",
                contentDescription = "Expand full-screen controls",
            ),
        ).take(MAX_PIP_ACTIONS)
    }

    private fun buildGrabAction(
        idleLabel: String,
        downloadState: PlayerDownloadHudState,
    ): PipActionSpec = when (downloadState) {
        PlayerDownloadHudState.Idle -> PipActionSpec(
            kind = PipActionKind.GRAB_MEDIA,
            title = idleLabel,
            contentDescription = idleLabel,
            enabled = true,
        )
        is PlayerDownloadHudState.Downloading -> PipActionSpec(
            kind = PipActionKind.GRAB_MEDIA,
            title = "Grabbing ${downloadState.progressPercent}%",
            contentDescription = "Downloading ${downloadState.progressPercent} percent",
            enabled = false,
        )
        is PlayerDownloadHudState.Saved -> PipActionSpec(
            kind = PipActionKind.GRAB_MEDIA,
            title = "Saved",
            contentDescription = "Saved to Gallery",
            enabled = false,
        )
        is PlayerDownloadHudState.Failed -> PipActionSpec(
            kind = PipActionKind.GRAB_MEDIA,
            title = "Retry Grab",
            contentDescription = "Retry download",
            enabled = true,
        )
    }
}
