package com.grabem.core.designsystem.component

import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.MediaProbeFormat
import com.grabem.core.domain.model.MediaProbeItem
import com.grabem.core.domain.model.MediaProbeResult
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform
import com.grabem.core.domain.model.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GrabFormatSheetStateTest {

    @Test
    fun `initial resolved state matches preferred video resolution and builds audio extract fallback`() {
        val probe = MediaProbeResult(
            platform = Platform.REDDIT,
            engineUsed = EngineUsed.YT_DLP,
            canonicalUrl = "https://www.reddit.com/r/dev/comments/123/",
            title = "Reddit DASH Clip",
            items = listOf(
                MediaProbeItem(
                    itemIndex = 0,
                    mediaType = MediaType.VIDEO,
                    formats = listOf(
                        MediaProbeFormat("dash_1080", "1080p MP4", "mp4", "video/mp4", 1920, 1080, 24_000_000L, requiresMuxing = true),
                        MediaProbeFormat("dash_720", "720p MP4", "mp4", "video/mp4", 1280, 720, 12_000_000L, requiresMuxing = true),
                    ),
                ),
            ),
        )

        val prefs = UserPreferences(defaultVideoResolution = "720p", preferredAudioFormat = "m4a")
        val resolved = buildInitialResolvedSheetState(probe, prefs)
        assertEquals(FormatSelectionMode.VIDEO, resolved.selectedMode)
        assertEquals("dash_720", resolved.selectedFormatId)

        val audioModeState = GrabSheetReducer.selectMode(resolved, FormatSelectionMode.AUDIO, prefs)
        assertEquals(FormatSelectionMode.AUDIO, audioModeState.selectedMode)
        assertEquals("extract_audio_m4a", audioModeState.selectedFormatId)

        val req = audioModeState.toEnqueueBatchRequest()
        assertEquals(1, req.items.size)
        assertEquals(MediaType.AUDIO, req.items.single().mediaType)
        assertEquals("audio/mp4", req.items.single().mimeType)
        assertTrue(req.items.single().filename.endsWith(".m4a"))
    }

    @Test
    fun `carousel selection and TikTok slideshow audio emit grouped enqueue items cleanly`() {
        val probe = MediaProbeResult(
            platform = Platform.TIKTOK,
            engineUsed = EngineUsed.YT_DLP,
            canonicalUrl = "https://www.tiktok.com/@creator/photo/7400",
            title = "Photo Carousel",
            isCarousel = true,
            items = listOf(
                MediaProbeItem(0, MediaType.IMAGE, formats = listOf(MediaProbeFormat("orig", "Orig", "jpg", "image/jpeg", estimatedBytes = 500_000L))),
                MediaProbeItem(1, MediaType.IMAGE, formats = listOf(MediaProbeFormat("orig", "Orig", "jpg", "image/jpeg", estimatedBytes = 600_000L))),
                MediaProbeItem(2, MediaType.IMAGE, formats = listOf(MediaProbeFormat("orig", "Orig", "jpg", "image/jpeg", estimatedBytes = 700_000L))),
            ),
            slideshowAudio = MediaProbeFormat("audio_mp3", "Slideshow Audio", "mp3", "audio/mpeg", estimatedBytes = 1_200_000L),
        )

        var state = buildInitialResolvedSheetState(probe, UserPreferences())
        assertEquals(FormatSelectionMode.IMAGES, state.selectedMode)
        assertEquals(setOf(0, 1, 2), state.selectedItemIndices)
        assertTrue(state.includeSlideshowAudio)

        // Deselect slide 1, keep 0, 2 + slideshow audio
        state = GrabSheetReducer.toggleCarouselItem(state, 1)
        assertEquals(setOf(0, 2), state.selectedItemIndices)

        val request = state.toEnqueueBatchRequest()
        assertEquals(3, request.items.size)
        assertEquals(MediaType.IMAGE, request.items[0].mediaType)
        assertEquals(MediaType.IMAGE, request.items[1].mediaType)
        assertEquals(MediaType.AUDIO, request.items[2].mediaType)
        assertTrue(request.items[2].filename.endsWith(".mp3"))

        // Deselect All clears indices
        val emptySelection = GrabSheetReducer.toggleSelectAllCarousel(
            GrabSheetReducer.toggleSelectAllCarousel(state),
        )
        assertFalse(emptySelection.selectedItemIndices.contains(1))
    }
}
