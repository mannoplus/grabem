package com.grabem.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareTextParserTest {

    @Test
    fun `extractFirstUrl parses noisy TikTok caption and strips tracking`() {
        val noisy = "Check out this crazy clip! https://vt.tiktok.com/ZS2AbCdEf/?utm_source=copy&si=xyz123 #fyp"
        val extracted = ShareTextParser.extractFirstUrl(noisy)
        assertEquals("https://vt.tiktok.com/ZS2AbCdEf/?utm_source=copy&si=xyz123", extracted)
        assertEquals("https://vt.tiktok.com/ZS2AbCdEf/", ShareTextParser.normalizeUrl(noisy))
    }

    @Test
    fun `extractFirstUrl handles X share with trailing punctuation`() {
        val noisy = "Look at this thread (https://x.com/user/status/123456789?s=20&t=abc)."
        assertEquals("https://x.com/user/status/123456789?s=20&t=abc", ShareTextParser.extractFirstUrl(noisy))
        assertEquals("https://x.com/user/status/123456789", ShareTextParser.normalizeUrl(noisy))
    }

    @Test
    fun `normalizeUrl preserves YouTube video id and Discord CDN signature params`() {
        val yt = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracking123"
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ShareTextParser.normalizeUrl(yt))

        val discord = "https://cdn.discordapp.com/attachments/1/2/clip.mp4?ex=6748f000&is=67479e80&hm=deadbeef"
        assertEquals(discord, ShareTextParser.normalizeUrl(discord))
    }

    @Test
    fun `extractFirstUrl returns null for plain text without URL`() {
        assertNull(ShareTextParser.extractFirstUrl("Just some text without any link"))
        assertNull(ShareTextParser.extractFirstUrl("   "))
        assertNull(ShareTextParser.extractFirstUrl(null))
    }
}
