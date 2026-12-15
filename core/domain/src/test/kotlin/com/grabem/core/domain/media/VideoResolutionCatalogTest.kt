package com.grabem.core.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoResolutionCatalogTest {

    @Test
    fun `infers height from common CDN url shapes`() {
        assertEquals(1080, VideoResolutionCatalog.inferHeight("https://cdn.example.com/v/1080p/clip.mp4"))
        assertEquals(720, VideoResolutionCatalog.inferHeight("https://cdn.example.com/clip_720.mp4"))
        assertEquals(2160, VideoResolutionCatalog.inferHeight("https://cdn.example.com/clip-2160p.mp4"))
        assertEquals(480, VideoResolutionCatalog.inferHeight("https://cdn.example.com/a/b/480/clip.mp4"))
        assertEquals(1080, VideoResolutionCatalog.inferHeight("https://cdn.example.com/clip.mp4?height=1080"))
        assertEquals(1080, VideoResolutionCatalog.inferHeight("https://cdn.example.com/1920x1080/clip.mp4"))
    }

    @Test
    fun `returns null when url carries no resolution signal`() {
        assertNull(VideoResolutionCatalog.inferHeight("https://cdn.example.com/abc123/clip.mp4"))
        assertNull(VideoResolutionCatalog.inferHeight("https://cdn.example.com/abcdef.mp4"))
    }

    @Test
    fun `detected presets are enabled and only best available is selectable without detections`() {
        val options = VideoResolutionCatalog.buildOptions(setOf(1080, 720), "1080p")

        val labels = options.map { it.label }
        assertEquals(listOf("2160p", "1080p", "720p", "480p", "Best Available"), labels)

        assertFalse(options.first { it.label == "2160p" }.isAvailable)
        assertTrue(options.first { it.label == "1080p" }.isAvailable)
        assertTrue(options.first { it.label == "1080p" }.isDefault)
        assertTrue(options.first { it.label == "Best Available" }.isAvailable)

        val empty = VideoResolutionCatalog.buildOptions(emptySet(), "1080p")
        assertTrue(empty.filter { it.label != VideoResolutionCatalog.BEST_AVAILABLE_LABEL }.none { it.isAvailable })
        assertTrue(empty.last().isAvailable)
    }

    @Test
    fun `saved default is preselected when detected otherwise best available`() {
        val detected = VideoResolutionCatalog.buildOptions(setOf(1080, 720), "720p")
        val selected = detected[VideoResolutionCatalog.defaultSelectedIndex(detected)]
        assertEquals("720p", selected.label)

        val missingDefault = VideoResolutionCatalog.buildOptions(setOf(720), "2160p")
        val fallback = missingDefault[VideoResolutionCatalog.defaultSelectedIndex(missingDefault)]
        assertEquals(VideoResolutionCatalog.BEST_AVAILABLE_LABEL, fallback.label)
        assertTrue(missingDefault.first { it.label == "2160p" }.isDefault)
    }

    @Test
    fun `quality label never claims more than the item actually has`() {
        val best = VideoResolutionCatalog.buildOptions(setOf(720), "1080p")
            .first { it.label == VideoResolutionCatalog.BEST_AVAILABLE_LABEL }
        assertEquals("720p", VideoResolutionCatalog.qualityLabelFor(best, 720))
        assertEquals("Best Available", VideoResolutionCatalog.qualityLabelFor(best, null))

        val hd = VideoResolutionCatalog.buildOptions(setOf(1080), "1080p")
            .first { it.label == "1080p" }
        assertEquals("1080p", VideoResolutionCatalog.qualityLabelFor(hd, 1080))
    }

    @Test
    fun `selecting an unavailable preset is ignored`() {
        val model = VideoResolutionCatalog.buildPicker(
            title = "Pick",
            variants = listOf(ResolutionVariant.fromUrl("https://cdn/clip_720.mp4")),
            defaultLabel = "1080p",
        )
        val unavailableIndex = model.options.indexOfFirst { !it.isAvailable }
        val unchanged = VideoResolutionCatalog.select(model, unavailableIndex)
        assertEquals(model.selectedIndex, unchanged.selectedIndex)

        val availableIndex = model.options.indexOfFirst { it.label == "720p" }
        val updated = VideoResolutionCatalog.select(model, availableIndex)
        assertEquals(availableIndex, updated.selectedIndex)
    }

    @Test
    fun `variant families group quality tokens of the same asset`() {
        val hd = VideoResolutionCatalog.contentKey("https://cdn.example.com/v/1080p/clip.mp4")
        val sd = VideoResolutionCatalog.contentKey("https://cdn.example.com/v/720p/clip.mp4")
        val named = VideoResolutionCatalog.contentKey("https://cdn.example.com/clip_1080.mp4")
        val namedSd = VideoResolutionCatalog.contentKey("https://cdn.example.com/clip_720.mp4")

        assertEquals(hd, sd)
        assertEquals(named, namedSd)
        assertEquals(
            VideoResolutionCatalog.contentKey("https://cdn.example.com/photo.jpg"),
            VideoResolutionCatalog.contentKey("https://cdn.example.com/photo.jpg?token=abc"),
        )
    }

    @Test
    fun `candidate selection maps presets to the real variant url`() {
        val candidates = listOf(
            ResolutionCandidate.fromUrl("https://cdn/clip_1080.mp4"),
            ResolutionCandidate.fromUrl("https://cdn/clip_720.mp4"),
        )
        val options = VideoResolutionCatalog.buildOptions(setOf(1080, 720), "1080p")
        val hd = options.first { it.label == "1080p" }
        val sd = options.first { it.label == "720p" }
        val best = options.first { it.label == VideoResolutionCatalog.BEST_AVAILABLE_LABEL }

        assertEquals("https://cdn/clip_720.mp4", VideoResolutionCatalog.selectCandidate(candidates, sd)?.url)
        assertEquals("https://cdn/clip_1080.mp4", VideoResolutionCatalog.selectCandidate(candidates, hd)?.url)
        assertEquals("https://cdn/clip_1080.mp4", VideoResolutionCatalog.selectCandidate(candidates, best)?.url)
    }

    @Test
    fun `lower request falls back to the closest smaller variant`() {
        val candidates = listOf(
            ResolutionCandidate.fromUrl("https://cdn/clip_1080.mp4"),
            ResolutionCandidate.fromUrl("https://cdn/clip_720.mp4"),
        )
        val option = ResolutionOption(label = "480p", height = 480, isAvailable = true, isDefault = false)
        val picked = VideoResolutionCatalog.selectCandidate(candidates, option)
        assertEquals("https://cdn/clip_720.mp4", picked?.url)
    }
}
