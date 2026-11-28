package com.grabem.feature.browser.sniffer

import com.grabem.core.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTrafficSnifferTest {

    @Test
    fun `detects supported video, hls, audio, and image URLs with captured headers`() {
        val sniffer = MediaTrafficSniffer()
        val pageUrl = "https://www.instagram.com/reel/abc/"
        val reqHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 GrabEmTest",
            "Referer" to "https://www.instagram.com/",
            "Cookie" to "sessionid=xyz",
        )

        val hls = sniffer.inspectRequest(
            url = "https://cdn.example.com/stream/master.m3u8?token=1",
            pageUrl = pageUrl,
            requestHeaders = reqHeaders,
        )
        val mp4 = sniffer.inspectRequest(
            url = "https://video.example.com/clip.mp4",
            pageUrl = pageUrl,
            requestHeaders = reqHeaders,
        )
        val webm = sniffer.inspectRequest(
            url = "https://video.example.com/loop.webm",
            pageUrl = pageUrl,
        )
        val jpg = sniffer.inspectRequest(
            url = "https://pbs.twimg.com/media/Abc123?format=jpg&name=orig",
            pageUrl = "https://x.com/user/status/1",
        )
        val png = sniffer.inspectRequest(
            url = "https://cdn.example.com/img/photo.png",
            pageUrl = pageUrl,
        )
        val webp = sniffer.inspectRequest(
            url = "https://cdn.example.com/img/sticker.webp",
            pageUrl = pageUrl,
        )
        val mimeAudio = sniffer.inspectRequest(
            url = "https://cdn.example.com/media/blob_endpoint",
            pageUrl = pageUrl,
            responseMimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
        )

        assertNotNull(hls)
        assertTrue(hls!!.isHlsManifest)
        assertEquals(MediaType.VIDEO, hls.mediaType)
        assertEquals("Mozilla/5.0 GrabEmTest", hls.headers["User-Agent"])
        assertEquals("https://www.instagram.com/", hls.headers["Referer"])
        assertEquals("sessionid=xyz", hls.headers["Cookie"])

        assertEquals("video/mp4", mp4?.mimeType)
        assertEquals("video/webm", webm?.mimeType)
        assertEquals("image/jpeg", jpg?.mimeType)
        assertEquals("image/png", png?.mimeType)
        assertEquals("image/webp", webp?.mimeType)
        assertEquals(MediaType.AUDIO, mimeAudio?.mediaType)
        assertEquals("audio/mp4", mimeAudio?.mimeType)
        assertEquals(7, sniffer.sniffedMedia.value.size)
    }

    @Test
    fun `filters out noise scripts, tracking hosts, ts segments, and deduplicates candidates`() {
        val sniffer = MediaTrafficSniffer()
        val pageUrl = "https://www.tiktok.com/@user/video/123"

        assertNull(sniffer.inspectRequest("https://www.tiktok.com/app.js", pageUrl))
        assertNull(sniffer.inspectRequest("https://www.tiktok.com/favicon.ico", pageUrl))
        assertNull(sniffer.inspectRequest("https://cdn.example.com/seg_001.ts", pageUrl))
        assertNull(sniffer.inspectRequest("https://doubleclick.net/ad/video.mp4", pageUrl))
        assertNull(sniffer.inspectRequest("blob:https://www.tiktok.com/1234", pageUrl))

        val first = sniffer.inspectRequest(
            url = "https://v16.tiktokcdn.com/video/tos/clip?mime_type=video_mp4",
            pageUrl = pageUrl,
            requestHeaders = mapOf("User-Agent" to "UA-1"),
        )
        val duplicate = sniffer.inspectRequest(
            url = "https://v16.tiktokcdn.com/video/tos/clip?mime_type=video_mp4",
            pageUrl = pageUrl,
            requestHeaders = mapOf("Cookie" to "sid=1"),
        )

        assertNotNull(first)
        assertNotNull(duplicate)
        assertEquals(1, sniffer.sniffedMedia.value.size)
        val merged = sniffer.sniffedMedia.value.first()
        assertEquals("UA-1", merged.headers["User-Agent"])
        assertEquals("sid=1", merged.headers["Cookie"])
        assertFalse(merged.isDrmProtected)
    }

    @Test
    fun `marks DRM protected manifests and resets on new page navigation`() {
        val sniffer = MediaTrafficSniffer()
        val drm = sniffer.inspectRequest(
            url = "https://drm.example.com/widevine/master.m3u8",
            pageUrl = "https://example.com/watch/1",
        )
        assertNotNull(drm)
        assertTrue(drm!!.isDrmProtected)

        sniffer.resetForPage("https://example.com/watch/2")
        assertTrue(sniffer.sniffedMedia.value.isEmpty())
    }
}
