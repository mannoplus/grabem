package com.grabem.core.media.player

import androidx.media3.common.VideoSize
import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.player.PlayerDownloadHudState
import com.grabem.core.domain.player.VideoOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartPlayerTests {

    @Test
    fun `classifies landscape, ultrawide, portrait, 4x5, square, and anamorphic streams accurately`() {
        val analyzer = VideoDimensionAnalyzer()

        // 16:9 Landscape
        analyzer.onVideoSizeChanged(VideoSize(1920, 1080))
        assertEquals(VideoOrientation.LANDSCAPE_WIDE, analyzer.geometry.value.orientation)
        assertEquals(16f / 9f, analyzer.geometry.value.aspectRatio, 0.01f)
        assertTrue(analyzer.geometry.value.isResolved)

        // 21:9 Ultrawide
        analyzer.onVideoSizeChanged(VideoSize(2560, 1080))
        assertEquals(VideoOrientation.LANDSCAPE_WIDE, analyzer.geometry.value.orientation)
        assertEquals(2.37f, analyzer.geometry.value.aspectRatio, 0.02f)

        // 9:16 Portrait (Reels / TikTok / Shorts)
        analyzer.onVideoSizeChanged(VideoSize(1080, 1920))
        assertEquals(VideoOrientation.PORTRAIT_TALL, analyzer.geometry.value.orientation)
        assertEquals(9f / 16f, analyzer.geometry.value.aspectRatio, 0.01f)

        // 4:5 Vertical Feed
        analyzer.onVideoSizeChanged(VideoSize(1080, 1350))
        assertEquals(VideoOrientation.PORTRAIT_TALL, analyzer.geometry.value.orientation)
        assertEquals(0.80f, analyzer.geometry.value.aspectRatio, 0.01f)

        // 1:1 Square
        analyzer.onVideoSizeChanged(VideoSize(1080, 1080))
        assertEquals(VideoOrientation.SQUARE, analyzer.geometry.value.orientation)
        assertEquals(1.0f, analyzer.geometry.value.aspectRatio, 0.01f)

        // Anamorphic PAL 720x576 with pixelWidthHeightRatio = 1.4222 -> true display 16:9
        analyzer.onVideoSizeChanged(VideoSize(720, 576, 1.4222f))
        assertEquals(VideoOrientation.LANDSCAPE_WIDE, analyzer.geometry.value.orientation)
        assertEquals(1.777f, analyzer.geometry.value.aspectRatio, 0.02f)

        // Anamorphic 1080x1080 with PAR 0.70 -> true display 0.70 (PORTRAIT_TALL)
        analyzer.onVideoSizeChanged(VideoSize(1080, 1080, 0.70f))
        assertEquals(VideoOrientation.PORTRAIT_TALL, analyzer.geometry.value.orientation)
        assertEquals(0.70f, analyzer.geometry.value.aspectRatio, 0.01f)

        // Zero dimensions ignored after reset
        analyzer.reset()
        assertFalse(analyzer.geometry.value.isResolved)
        analyzer.onVideoSizeChanged(VideoSize(0, 0))
        assertFalse(analyzer.geometry.value.isResolved)
    }

    @Test
    fun `clamps extreme aspect ratios strictly inside Android PiP safe bounds`() {
        // Ultra-tall 1:4 -> clamped to >= 0.4184f (419/1000)
        val tallClamped = VideoDimensionAnalyzer.clampPipAspectRatio(0.25f)
        assertEquals(VideoDimensionAnalyzer.PIP_MIN_ASPECT_RATIO, tallClamped, 0.0001f)
        val tallRational = VideoDimensionAnalyzer.toSafePipRational(0.25f)
        assertTrue(tallRational.toFloat() >= 1f / 2.39f)
        assertEquals(419, tallRational.numerator)
        assertEquals(1000, tallRational.denominator)

        // Ultra-wide 32:9 (3.55f) -> clamped to <= 2.39f (Rational reduces 2390/1000 -> 239/100)
        val wideClamped = VideoDimensionAnalyzer.clampPipAspectRatio(32f / 9f)
        assertEquals(VideoDimensionAnalyzer.PIP_MAX_ASPECT_RATIO, wideClamped, 0.0001f)
        val wideRational = VideoDimensionAnalyzer.toSafePipRational(32f / 9f)
        assertTrue(wideRational.toFloat() <= 2.39f)
        assertEquals(239, wideRational.numerator)
        assertEquals(100, wideRational.denominator)

        // Invalid / non-finite values safely fall back to 16:9 (1778/1000 reduces -> 889/500)
        val nanRational = VideoDimensionAnalyzer.toSafePipRational(Float.NaN)
        assertEquals(889, nanRational.numerator)
        assertEquals(500, nanRational.denominator)

        val infRational = VideoDimensionAnalyzer.toSafePipRational(Float.POSITIVE_INFINITY)
        assertEquals(889, infRational.numerator)
        assertEquals(500, infRational.denominator)

        val negRational = VideoDimensionAnalyzer.toSafePipRational(-2f)
        assertEquals(889, negRational.numerator)
        assertEquals(500, negRational.denominator)
    }

    @Test
    fun `maps download item lifecycle through IDLE, DOWNLOADING, SAVED, and FAILED HUD states`() {
        // IDLE
        assertEquals(PlayerDownloadHudState.Idle, PlayerDownloadHudReducer.mapItemToHudState(null))

        // QUEUED -> DOWNLOADING 0%
        val queued = sampleDownloadItem(status = ItemStatus.QUEUED, progress = 0f)
        assertEquals(
            PlayerDownloadHudState.Downloading(progressPercent = 0, itemId = "item-1"),
            PlayerDownloadHudReducer.mapItemToHudState(queued),
        )

        // DOWNLOADING 64.6% -> 65%
        val downloading = sampleDownloadItem(status = ItemStatus.DOWNLOADING, progress = 64.6f)
        assertEquals(
            PlayerDownloadHudState.Downloading(progressPercent = 65, itemId = "item-1"),
            PlayerDownloadHudReducer.mapItemToHudState(downloading),
        )

        // COMPLETED -> SAVED with MediaStore URI
        val saved = sampleDownloadItem(
            status = ItemStatus.COMPLETED,
            progress = 100f,
            mediastoreUri = "content://media/external/video/media/42",
        )
        assertEquals(
            PlayerDownloadHudState.Saved(
                mediastoreUri = "content://media/external/video/media/42",
                itemId = "item-1",
            ),
            PlayerDownloadHudReducer.mapItemToHudState(saved),
        )

        // FAILED -> FAILED with error message
        val failed = sampleDownloadItem(
            status = ItemStatus.FAILED,
            progress = 30f,
            errorMessage = "Network dropped",
        )
        assertEquals(
            PlayerDownloadHudState.Failed(message = "Network dropped", itemId = "item-1"),
            PlayerDownloadHudReducer.mapItemToHudState(failed),
        )

        // CANCELLED -> returns to IDLE
        val cancelled = sampleDownloadItem(status = ItemStatus.CANCELLED, progress = 12f)
        assertEquals(PlayerDownloadHudState.Idle, PlayerDownloadHudReducer.mapItemToHudState(cancelled))
    }

    private fun sampleDownloadItem(
        status: ItemStatus,
        progress: Float,
        mediastoreUri: String? = null,
        errorMessage: String? = null,
    ): DownloadItem = DownloadItem(
        itemId = "item-1",
        batchId = "batch-1",
        itemIndex = 0,
        mediaType = MediaType.VIDEO,
        engineUsed = EngineUsed.DIRECT,
        formatId = "1080p",
        qualityLabel = "1080p MP4",
        mimeType = "video/mp4",
        targetUrl = "https://cdn.example.com/video.mp4",
        fileSizeBytes = 10_000_000L,
        downloadedBytes = (progress * 100_000f).toLong(),
        progressPercent = progress,
        status = status,
        errorCode = null,
        errorMessage = errorMessage,
        workManagerId = null,
        mediastoreUri = mediastoreUri,
        localFilename = "video.mp4",
        retryCount = 0,
        createdAt = 1_700_000_000_000L,
        completedAt = if (status == ItemStatus.COMPLETED) 1_700_000_010_000L else null,
    )
}
