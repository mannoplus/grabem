package com.grabem.feature.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserHelpersTest {

    @Test
    fun `normalizes bookmark urls and avoids hardcoded social defaults`() {
        assertEquals("https://duckduckgo.com/", DEFAULT_BROWSER_URL)
        assertEquals("https://example.com", BrowserViewModel.normalizeBookmarkUrl("example.com"))
        assertEquals("https://vimeo.com/channels", BrowserViewModel.normalizeBookmarkUrl("  https://vimeo.com/channels  "))
        assertNull(BrowserViewModel.normalizeBookmarkUrl(""))
        assertNull(BrowserViewModel.normalizeBookmarkUrl("https://"))
        assertNull(BrowserViewModel.normalizeBookmarkUrl("not a url"))

        assertTrue(BrowserViewModel.urlsMatchForBookmark("https://example.com/", "https://example.com"))
        assertFalse(BrowserViewModel.urlsMatchForBookmark("https://example.com/a", "https://example.com/b"))
        assertEquals("example.com", BrowserViewModel.hostOrTitle("https://www.example.com/watch?v=1"))
    }

    @Test
    fun `normalizes host and builds favicon urls for saved bookmarks`() {
        assertEquals("duckduckgo.com", BookmarkFaviconCache.normalizeHost("https://www.duckduckgo.com/"))
        assertEquals("github.com", BookmarkFaviconCache.normalizeHost("github.com/explore"))
        assertEquals("", BookmarkFaviconCache.normalizeHost(""))

        val faviconUrl = BookmarkFaviconCache.buildRemoteFaviconUrl("https://www.reddit.com/r/androiddev")
        assertTrue(faviconUrl != null && faviconUrl.contains("reddit.com") && faviconUrl.contains("size=128"))
        assertNull(BookmarkFaviconCache.buildRemoteFaviconUrl(""))
        assertNull(BookmarkFaviconCache.buildRemoteFaviconUrl("localhost"))
    }
}
