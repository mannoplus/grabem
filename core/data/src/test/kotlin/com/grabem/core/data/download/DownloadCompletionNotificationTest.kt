package com.grabem.core.data.download

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class DownloadCompletionNotificationTest {

    @Test
    fun `sanitizes notification text so private URLs and query tokens are never exposed`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = MediaDownloadNotificationHelper(context)

        assertEquals(
            "Sunset Reel",
            helper.sanitizeDisplayText("reel_01.mp4", "Sunset Reel"),
        )
        assertEquals(
            "video_01.mp4",
            helper.sanitizeDisplayText("video_01.mp4", "https://cdn.example.com/v.mp4?token=secret123"),
        )
        assertNotEquals(
            helper.completionNotificationIdFor("item-1"),
            helper.completionNotificationIdFor("item-2"),
        )
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun `returns false safely without throwing when POST_NOTIFICATIONS is denied on Android 13+`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = MediaDownloadNotificationHelper(context)

        val posted = helper.postDownloadCompletedNotification(
            itemId = "item-99",
            entryId = "vault-99",
            title = "My Video",
            filename = "my_video.mp4",
        )
        assertFalse(posted)
    }
}
