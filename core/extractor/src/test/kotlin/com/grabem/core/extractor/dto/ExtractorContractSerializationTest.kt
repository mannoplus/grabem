package com.grabem.core.extractor.dto

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractorContractSerializationTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `deserializes carousel ProbeResponse with TikTok slideshow audio`() {
        val raw = """
            {
              "schema_version": "1.0",
              "ok": true,
              "platform": "TIKTOK",
              "engine_used": "GALLERY_DL",
              "canonical_url": "https://www.tiktok.com/@user/photo/123",
              "title": "Photo Dump",
              "author": "@user",
              "thumbnail_url": "https://cdn.tiktok/1.jpg",
              "is_carousel": true,
              "items": [
                {
                  "item_index": 0,
                  "media_type": "IMAGE",
                  "thumbnail_url": "https://cdn.tiktok/1.jpg",
                  "duration_ms": null,
                  "formats": [
                    {
                      "format_id": "gdl_0",
                      "quality_label": "Original",
                      "ext": "jpg",
                      "mime_type": "image/jpeg"
                    }
                  ]
                }
              ],
              "slideshow_audio": {
                "format_id": "slideshow_audio",
                "quality_label": "Slideshow Audio (MP3)",
                "ext": "mp3",
                "mime_type": "audio/mpeg",
                "estimated_bytes": 1420000
              }
            }
        """.trimIndent()

        val parsed = json.decodeFromString<ProbeResponse>(raw)
        assertTrue(parsed.ok)
        assertTrue(parsed.isCarousel)
        assertEquals(1, parsed.items.size)
        assertEquals("slideshow_audio", parsed.slideshowAudio?.formatId)
        assertEquals(1420000L, parsed.slideshowAudio?.estimatedBytes)
    }

    @Test
    fun `deserializes DASH ResolveDirectResponse and standardized errors`() {
        val resolveRaw = """
            {
              "schema_version": "1.0",
              "ok": true,
              "streams": [
                {"role": "VIDEO", "url": "https://v.redd.it/1/DASH_1080.mp4", "mime_type": "video/mp4"},
                {"role": "AUDIO", "url": "https://v.redd.it/1/DASH_AUDIO_128.mp4", "mime_type": "audio/mp4"}
              ],
              "requires_muxing": true,
              "target_ext": "mp4"
            }
        """.trimIndent()

        val resolved = json.decodeFromString<ResolveDirectResponse>(resolveRaw)
        assertTrue(resolved.requiresMuxing)
        assertEquals(2, resolved.streams.size)

        val errRaw = """
            {
              "schema_version": "1.0",
              "ok": false,
              "error": {
                "code": "DRM_PROTECTED",
                "message": "DRM-protected stream",
                "platform": "GENERIC",
                "retryable": false
              }
            }
        """.trimIndent()
        val errResp = json.decodeFromString<ProbeResponse>(errRaw)
        assertFalse(errResp.ok)
        assertNotNull(errResp.error)
        assertEquals(ExtractorErrorCode.DRM_PROTECTED, errResp.error?.code)

        val reqJson = json.encodeToString(ProbeRequest(jobId = "j1", url = "https://x.com/a/status/1"))
        assertTrue(reqJson.contains("\"schema_version\":\"1.0\""))
    }
}
