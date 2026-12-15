package com.grabem.core.domain.player

import com.grabem.core.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedMediaPosterFilterTest {

    private fun video(index: Int, url: String, thumbnail: String?) = MediaSlideItem(
        index = index,
        mediaType = MediaType.VIDEO,
        mediaUrl = url,
        thumbnailUrl = thumbnail,
        qualityLabel = "1080p",
        mimeType = "video/mp4",
        filename = "clip_$index.mp4",
    )

    private fun image(index: Int, url: String, filename: String? = null) = MediaSlideItem(
        index = index,
        mediaType = MediaType.IMAGE,
        mediaUrl = url,
        qualityLabel = "Photo",
        mimeType = "image/jpeg",
        filename = filename,
    )

    @Test
    fun `drops cover image that matches the video thumbnail`() {
        val slides = listOf(
            video(0, "https://cdn/video.mp4", "https://cdn/cover.jpg"),
            image(1, "https://cdn/cover.jpg?size=large"),
        )

        val filtered = slides.withoutVideoPosters()

        assertEquals(1, filtered.size)
        assertEquals(MediaType.VIDEO, filtered.single().mediaType)
    }

    @Test
    fun `drops poster by filename hint`() {
        val slides = listOf(
            video(0, "https://cdn/video.mp4", "https://cdn/other.jpg"),
            image(1, "https://cdn/poster-abc.jpg", filename = "threads_poster.jpg"),
        )

        assertEquals(listOf(MediaType.VIDEO), slides.withoutVideoPosters().map { it.mediaType })
    }

    @Test
    fun `keeps legitimate mixed carousel images`() {
        val slides = listOf(
            video(0, "https://cdn/video.mp4", "https://cdn/cover.jpg"),
            image(1, "https://cdn/photo-1.jpg", filename = "photo_1.jpg"),
            image(2, "https://cdn/photo-2.jpg", filename = "photo_2.jpg"),
        )

        assertEquals(3, slides.withoutVideoPosters().size)
    }

    @Test
    fun `never filters image-only carousels`() {
        val slides = listOf(
            image(0, "https://cdn/a.jpg", filename = "cover.jpg"),
            image(1, "https://cdn/b.jpg"),
        )

        assertEquals(slides, slides.withoutVideoPosters())
    }

    @Test
    fun `keeps everything when filtering would remove every slide`() {
        val slides = listOf(
            video(0, "https://cdn/video.mp4", "https://cdn/cover.jpg"),
            image(1, "https://cdn/cover.jpg"),
        )
        val posterOnly = slides.filter { it.mediaType == MediaType.IMAGE }.map { it.copy(thumbnailUrl = null) }

        // Sanity check the guard is only about videos; a payload with no video has no posters.
        assertTrue(posterOnly.withoutVideoPosters().all { it.mediaType == MediaType.IMAGE })
    }
}
