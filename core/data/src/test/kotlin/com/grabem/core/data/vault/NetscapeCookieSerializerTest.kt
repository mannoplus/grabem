package com.grabem.core.data.vault

import com.grabem.core.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetscapeCookieSerializerTest {

    @Test
    fun `serializes cookies into valid 7-column netscape format across platforms`() {
        val cases = mapOf(
            Platform.INSTAGRAM to ("https://www.instagram.com/" to "sessionid=abc%3D123; csrftoken=tok1; __Host-next=1"),
            Platform.THREADS to ("https://www.threads.net/" to "sessionid=th_sess"),
            Platform.X to ("https://x.com/" to "auth_token=x_auth; ct0=x_ct0"),
            Platform.TIKTOK to ("https://www.tiktok.com/" to "sid_tt=tt123; ttwid=tw456"),
            Platform.REDDIT to ("https://www.reddit.com/" to "reddit_session=rd999"),
            Platform.BLUESKY to ("https://bsky.app/" to "bsky_session=bs777"),
            Platform.LINE to ("https://access.line.me/" to "l_sid=ln888"),
        )

        cases.forEach { (platform, entry) ->
            val output = NetscapeCookieSerializer.serialize(
                platform = platform,
                domainCookies = mapOf(entry.first to entry.second),
                nowEpochSec = 1_700_000_000L,
            )
            assertTrue("Expected Netscape header for $platform", output.startsWith("# Netscape HTTP Cookie File"))
            val dataLines = output.lines().filter { it.isNotBlank() && !it.startsWith("#") }
            assertTrue("Expected cookie rows for $platform", dataLines.isNotEmpty())
            dataLines.forEach { row ->
                val cols = row.split('\t')
                assertEquals("Must have 7 tab-separated columns: $row", 7, cols.size)
                val domain = cols[0]
                val includeSubdomains = cols[1]
                if (domain.startsWith(".")) {
                    assertEquals("TRUE", includeSubdomains)
                } else {
                    assertEquals("FALSE", includeSubdomains)
                }
            }
        }
    }

    @Test
    fun `preserves equals inside base64 cookie values and deduplicates across subdomains`() {
        val output = NetscapeCookieSerializer.serialize(
            platform = Platform.X,
            domainCookies = mapOf(
                "https://x.com/" to "auth_token=oldVal==; guest_id=v1%3A99",
                "https://mobile.x.com/" to "auth_token=newVal==",
            ),
            nowEpochSec = 1_700_000_000L,
        )

        val rows = output.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val authRows = rows.filter { it.endsWith("\tauth_token\tnewVal==") }
        assertEquals(1, authRows.size)
        assertFalse(output.contains("oldVal=="))
        assertEquals(setOf("auth_token", "guest_id"), NetscapeCookieSerializer.extractCookieNames(output))
    }

    @Test
    fun `normalizes imported netscape cookies including HttpOnly prefix`() {
        val raw = """
            # Netscape HTTP Cookie File
            .instagram.com	FALSE	/	TRUE	1893456000	sessionid	ig_secret
            #HttpOnly_.instagram.com	FALSE	/	TRUE	1893456000	rur	FTW
        """.trimIndent()

        val normalized = NetscapeCookieSerializer.normalizeImportedNetscape(raw)
        val lines = normalized.lines().filter { it.isNotBlank() && (!it.startsWith("#") || it.startsWith("#HttpOnly_")) }
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith(".instagram.com\tTRUE\t"))
        assertTrue(lines[1].startsWith("#HttpOnly_.instagram.com\tTRUE\t"))
    }
}
