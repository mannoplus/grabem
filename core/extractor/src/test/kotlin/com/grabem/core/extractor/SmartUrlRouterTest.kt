package com.grabem.core.extractor

import com.grabem.core.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartUrlRouterTest {

    private val router = SmartUrlRouter()

    @Test
    fun `routes YouTube standard and youtu be links to YT_DLP`() {
        val std = router.route("https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=abc").getOrThrow()
        assertEquals(Platform.YOUTUBE, std.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, std.primaryEngine)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", std.normalizedUrl)

        val short = router.route("https://youtu.be/dQw4w9WgXcQ?t=12").getOrThrow()
        assertEquals(Platform.YOUTUBE, short.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, short.primaryEngine)
    }

    @Test
    fun `routes Instagram reels vs carousels and instagr am`() {
        val reel = router.route("https://www.instagram.com/reel/Cx9Test/?igsh=123").getOrThrow()
        assertEquals(Platform.INSTAGRAM, reel.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, reel.primaryEngine)
        assertEquals("https://www.instagram.com/reel/Cx9Test/", reel.normalizedUrl)

        val post = router.route("https://instagr.am/p/Cx9Carousel/").getOrThrow()
        assertEquals(Platform.INSTAGRAM, post.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, post.primaryEngine)

        val story = router.route("https://www.instagram.com/stories/creator/331122/").getOrThrow()
        assertEquals(Platform.INSTAGRAM, story.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, story.primaryEngine)
    }

    @Test
    fun `routes TikTok video vs photo slideshow and shortened vm links`() {
        val vm = router.route("Check this! https://vm.tiktok.com/ZM8xyz/ #cool").getOrThrow()
        assertEquals(Platform.TIKTOK, vm.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, vm.primaryEngine)

        val photoMode = router.route("https://www.tiktok.com/@creator/photo/7400001").getOrThrow()
        assertEquals(Platform.TIKTOK, photoMode.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, photoMode.primaryEngine)
    }

    @Test
    fun `routes X and Twitter video vs photo posts`() {
        val video = router.route("https://x.com/nasa/status/1800001?s=20").getOrThrow()
        assertEquals(Platform.X, video.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, video.primaryEngine)
        assertEquals("https://x.com/nasa/status/1800001", video.normalizedUrl)

        val photo = router.route("https://twitter.com/nasa/status/1800001/photo/1").getOrThrow()
        assertEquals(Platform.X, photo.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, photo.primaryEngine)
    }

    @Test
    fun `routes Reddit video, redd it, and i redd it galleries`() {
        val post = router.route("https://redd.it/1a2b3c").getOrThrow()
        assertEquals(Platform.REDDIT, post.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, post.primaryEngine)

        val img = router.route("https://i.redd.it/abcdef123.jpg").getOrThrow()
        assertEquals(Platform.REDDIT, img.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, img.primaryEngine)

        val gallery = router.route("https://www.reddit.com/gallery/1a2b3c").getOrThrow()
        assertEquals(Platform.REDDIT, gallery.platform)
        assertEquals(ExtractionEngineHint.GALLERY_DL, gallery.primaryEngine)
    }

    @Test
    fun `routes Threads, Bluesky, and LINE VOOM links`() {
        val threads = router.route("https://www.threads.net/@zuck/post/Cx123").getOrThrow()
        assertEquals(Platform.THREADS, threads.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, threads.primaryEngine)
        assertEquals(ExtractionEngineHint.OPENGRAPH, threads.secondaryEngine)

        val bsky = router.route("https://bsky.app/profile/jay.bsky.team/post/3kabcdef").getOrThrow()
        assertEquals(Platform.BLUESKY, bsky.platform)
        assertEquals(ExtractionEngineHint.ATPROTO, bsky.primaryEngine)

        val line = router.route("https://linevoom.line.me/post/1170000000").getOrThrow()
        assertEquals(Platform.LINE, line.platform)
        assertEquals(ExtractionEngineHint.OPENGRAPH, line.primaryEngine)
    }

    @Test
    fun `routes Discord CDN attachments and detects expired ex timestamp`() {
        val validUrl = "https://cdn.discordapp.com/attachments/1/2/clip.mp4?ex=7fffffff&is=67000000&hm=abc"
        val valid = router.route(validUrl, nowEpochMs = 1_700_000_000_000L).getOrThrow()
        assertEquals(Platform.DISCORD, valid.platform)
        assertEquals(ExtractionEngineHint.DIRECT, valid.primaryEngine)
        assertTrue(valid.isDiscordCdn)
        assertFalse(valid.isDiscordExpired)

        val expiredUrl = "https://cdn.discordapp.com/attachments/1/2/clip.mp4?ex=60000000&is=5ff00000&hm=abc"
        val expired = router.route(expiredUrl, nowEpochMs = 1_800_000_000_000L).getOrThrow()
        assertEquals(Platform.DISCORD, expired.platform)
        assertTrue(expired.isDiscordExpired)
    }

    @Test
    fun `routes generic web url and rejects non-url input`() {
        val generic = router.route("https://example.org/media/clip.mp4").getOrThrow()
        assertEquals(Platform.GENERIC, generic.platform)
        assertEquals(ExtractionEngineHint.YT_DLP, generic.primaryEngine)

        assertTrue(router.route("not a url").isFailure)
    }
}
