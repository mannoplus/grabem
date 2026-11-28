package com.grabem.app.share

import com.grabem.app.player.PipActionKind
import com.grabem.app.player.PipRemoteActionPlanner
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaProbeFormat
import com.grabem.core.domain.model.MediaProbeItem
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.ProbeFailureCode
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.ShareToPiPBehavior
import com.grabem.core.media.player.PipSupportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareToPipCoordinatorTest {

    @Test
    fun `builds payload for single photo, multi-photo carousel, and mixed carousel with headers`() {
        val headers = mapOf("User-Agent" to "GrabEmUA", "Cookie" to "sessionid=abc")
        val singlePhotoProbe = MediaProbeResult(
            platform = Platform.INSTAGRAM,
            engineUsed = EngineUsed.GALLERY_DL,
            canonicalUrl = "https://www.instagram.com/p/abc123/",
            title = "Sunset Shot",
            items = listOf(
                MediaProbeItem(
                    itemIndex = 0,
                    mediaType = MediaType.IMAGE,
                    formats = listOf(
                        MediaProbeFormat("orig", "1080x1350 JPG", "jpg", "image/jpeg", 1080, 1350, directUrl = "https://cdn.ig/1.jpg"),
                    ),
                ),
            ),
        )
        val photoPayload = ShareStreamCoordinator.buildPayloadFromProbe(singlePhotoProbe, "1080p", headers)
        assertNotNull(photoPayload)
        assertTrue(photoPayload!!.isSinglePhoto)
        assertEquals(1080, photoPayload.slides.first().width)
        assertEquals("sessionid=abc", photoPayload.slides.first().httpHeaders["Cookie"])

        val mixedCarouselProbe = MediaProbeResult(
            platform = Platform.THREADS,
            engineUsed = EngineUsed.GALLERY_DL,
            canonicalUrl = "https://www.threads.net/@user/post/xyz",
            title = "Mixed Post",
            isCarousel = true,
            items = listOf(
                MediaProbeItem(
                    itemIndex = 0,
                    mediaType = MediaType.IMAGE,
                    formats = listOf(MediaProbeFormat("i0", "1080x1080 JPG", "jpg", "image/jpeg", 1080, 1080, directUrl = "https://cdn.threads/0.jpg")),
                ),
                MediaProbeItem(
                    itemIndex = 1,
                    mediaType = MediaType.VIDEO,
                    formats = listOf(MediaProbeFormat("v1", "1080p MP4", "mp4", "video/mp4", 1080, 1920, directUrl = "https://cdn.threads/1.mp4")),
                ),
                MediaProbeItem(
                    itemIndex = 2,
                    mediaType = MediaType.IMAGE,
                    formats = listOf(MediaProbeFormat("i2", "1080x1350 JPG", "jpg", "image/jpeg", 1080, 1350, directUrl = "https://cdn.threads/2.jpg")),
                ),
            ),
        )
        val carouselPayload = ShareStreamCoordinator.buildPayloadFromProbe(mixedCarouselProbe, "1080p", headers)
        assertNotNull(carouselPayload)
        assertTrue(carouselPayload!!.isMultiSlide)
        assertEquals(3, carouselPayload.slides.size)
        assertEquals(MediaType.IMAGE, carouselPayload.slides[0].mediaType)
        assertEquals(MediaType.VIDEO, carouselPayload.slides[1].mediaType)
        assertEquals(MediaType.IMAGE, carouselPayload.slides[2].mediaType)
    }

    @Test
    fun `builds payload for ACTION_SEND_MULTIPLE direct image and video URIs`() {
        val payload = ShareStreamCoordinator.buildPayloadFromDirectUris(
            uris = listOf(
                DirectSharedUriInput("content://line/media/1", "image/jpeg"),
                DirectSharedUriInput("content://line/media/2", "video/mp4"),
            ),
            platform = Platform.LINE,
            timestampMs = 1000L,
        )
        assertNotNull(payload)
        assertTrue(payload!!.isCarousel)
        assertEquals(2, payload.slides.size)
        assertEquals(MediaType.IMAGE, payload.slides[0].mediaType)
        assertEquals(MediaType.VIDEO, payload.slides[1].mediaType)
        assertEquals("content://line/media/1", payload.slides[0].mediaUrl)
    }

    @Test
    fun `routes to browser fallback when PiP is disabled, unsupported, or extraction is blocked`() {
        val payload = ShareStreamCoordinator.buildPayloadFromDirectUris(
            uris = listOf(DirectSharedUriInput("content://discord/1", "video/mp4")),
            platform = Platform.DISCORD,
        )!!

        val blockedRoute = ShareStreamCoordinator.decideRouteForPayload(
            payload = payload,
            behavior = ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD,
            pipStatus = PipSupportStatus.BlockedByPermission,
        )
        assertTrue(blockedRoute is ShareRouteDecision.OpenBrowserMediaStage)
        assertEquals(PipFallbackReason.PIP_DISABLED, (blockedRoute as ShareRouteDecision.OpenBrowserMediaStage).reason)
        assertTrue(blockedRoute.autoDownload)

        val unsupportedRoute = ShareStreamCoordinator.decideRouteForPayload(
            payload = payload,
            behavior = ShareToPiPBehavior.PIP_MANUAL_DOWNLOAD,
            pipStatus = PipSupportStatus.UnsupportedDevice,
        )
        assertTrue(unsupportedRoute is ShareRouteDecision.OpenBrowserMediaStage)
        assertFalse((unsupportedRoute as ShareRouteDecision.OpenBrowserMediaStage).autoDownload)

        val supportedRoute = ShareStreamCoordinator.decideRouteForPayload(
            payload = payload,
            behavior = ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD,
            pipStatus = PipSupportStatus.Supported,
        )
        assertTrue(supportedRoute is ShareRouteDecision.OpenPip)
        assertTrue((supportedRoute as ShareRouteDecision.OpenPip).autoDownload)

        for (code in listOf(ProbeFailureCode.AUTH_REQUIRED, ProbeFailureCode.RATE_LIMITED, ProbeFailureCode.UNSUPPORTED_URL)) {
            val failRoute = ShareStreamCoordinator.decideRouteForProbeFailure(
                sourceUrl = "https://www.instagram.com/reel/123/",
                failureCode = code,
                errorMessage = "Blocked",
                behavior = ShareToPiPBehavior.PIP_AND_AUTO_DOWNLOAD,
            )
            assertTrue(failRoute is ShareRouteDecision.OpenBrowserUrl)
            assertEquals(PipFallbackReason.EXTRACTION_REQUIRES_BROWSER, (failRoute as ShareRouteDecision.OpenBrowserUrl).reason)
        }
    }

    @Test
    fun `enforces BAL fallback notification when activity is not in foreground`() {
        assertFalse(ShareStreamCoordinator.shouldUseFallbackNotification(isActivityInForeground = true))
        assertTrue(ShareStreamCoordinator.shouldUseFallbackNotification(isActivityInForeground = false))
    }

    @Test
    fun `plans max-3 RemoteActions for Single Video, Single Photo, and Carousel with wrap-around`() {
        val singleVideo = ShareStreamCoordinator.buildPayloadFromDirectUris(
            uris = listOf(DirectSharedUriInput("content://media/1", "video/mp4")),
            platform = Platform.TIKTOK,
        )!!
        val videoActions = PipRemoteActionPlanner.planActions(
            payload = singleVideo,
            activeSlideIndex = 0,
            isPlaying = true,
            isImageCropped = false,
            downloadState = PlayerDownloadHudState.Idle,
        )
        assertEquals(listOf(PipActionKind.PLAY_PAUSE, PipActionKind.GRAB_MEDIA, PipActionKind.EXPAND_PLAYER), videoActions.map { it.kind })
        assertEquals("Pause", videoActions[0].title)

        val singlePhoto = ShareStreamCoordinator.buildPayloadFromDirectUris(
            uris = listOf(DirectSharedUriInput("content://media/2", "image/jpeg")),
            platform = Platform.INSTAGRAM,
        )!!
        val photoActions = PipRemoteActionPlanner.planActions(
            payload = singlePhoto,
            activeSlideIndex = 0,
            isPlaying = false,
            isImageCropped = true,
            downloadState = PlayerDownloadHudState.Saved(null, "item-1"),
        )
        assertEquals(listOf(PipActionKind.TOGGLE_IMAGE_FIT, PipActionKind.GRAB_MEDIA, PipActionKind.EXPAND_PLAYER), photoActions.map { it.kind })
        assertEquals("Fit", photoActions[0].title)
        assertEquals("Saved", photoActions[1].title)
        assertFalse(photoActions[1].enabled)

        val carousel = ShareStreamCoordinator.buildPayloadFromDirectUris(
            uris = listOf(
                DirectSharedUriInput("content://media/1", "image/jpeg"),
                DirectSharedUriInput("content://media/2", "image/jpeg"),
                DirectSharedUriInput("content://media/3", "video/mp4"),
            ),
            platform = Platform.REDDIT,
        )!!
        val carouselActions = PipRemoteActionPlanner.planActions(
            payload = carousel,
            activeSlideIndex = 0,
            isPlaying = false,
            isImageCropped = false,
            downloadState = PlayerDownloadHudState.Idle,
        )
        assertEquals(listOf(PipActionKind.PREV_SLIDE, PipActionKind.NEXT_SLIDE, PipActionKind.GRAB_MEDIA), carouselActions.map { it.kind })
        assertEquals("Grab All (3)", carouselActions[2].title)

        // Wrap-around carousel index navigation
        assertEquals(2, PipRemoteActionPlanner.prevSlideIndex(currentIndex = 0, totalSlides = 3))
        assertEquals(0, PipRemoteActionPlanner.nextSlideIndex(currentIndex = 2, totalSlides = 3))
    }
}
