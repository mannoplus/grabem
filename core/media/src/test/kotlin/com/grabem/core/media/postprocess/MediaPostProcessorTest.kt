package com.grabem.core.media.postprocess

import android.graphics.Bitmap
import android.graphics.Color
import com.grabem.core.domain.media.ImageConvertFormat
import com.grabem.core.domain.media.MediaProcessEngine
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MediaPostProcessorTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "grabem_media_test_${System.nanoTime()}")
            .apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `muxVideoAndAudio uses Tier 1 Media3 Transformer when supported`() = runTest {
        val videoFile = File(tempDir, "video.part").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val audioFile = File(tempDir, "audio.part").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val outputFile = File(tempDir, "out.mp4")

        val fakeMedia3 = object : Media3MuxDelegate {
            override suspend fun mux(videoPath: String, audioPath: String, outputPath: String) {
                File(outputPath).writeBytes(byteArrayOf(10, 20, 30, 40))
            }

            override suspend fun remuxToMp4(inputPath: String, outputPath: String) = Unit
            override suspend fun extractAudioM4a(inputPath: String, outputPath: String) = Unit
        }
        val unusedFfmpeg = object : FfmpegBinaryRunner {
            override fun isAvailable(): Boolean = false
            override suspend fun execute(args: List<String>, timeoutSeconds: Long): Result<Unit> =
                error("Should not invoke FFmpeg when Media3 succeeds")
        }

        val processor = MediaPostProcessorImpl(
            media3MuxDelegate = fakeMedia3,
            ffmpegBinaryRunner = unusedFfmpeg,
            webpImageConverter = WebpImageConverter(UnconfinedTestDispatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val result = processor.muxVideoAndAudio(
            videoPath = videoFile.absolutePath,
            audioPath = audioFile.absolutePath,
            outputPath = outputFile.absolutePath,
        )

        assertTrue(result.isSuccess)
        val output = result.getOrThrow()
        assertEquals(MediaProcessEngine.MEDIA3_TRANSFORMER, output.engine)
        assertEquals("video/mp4", output.mimeType)
        assertEquals(4L, output.fileSizeBytes)
    }

    @Test
    fun `muxVideoAndAudio falls back to Tier 3 FFmpeg binary on Media3 failure`() = runTest {
        val videoFile = File(tempDir, "vp9.webm").apply { writeBytes(byteArrayOf(1, 2)) }
        val audioFile = File(tempDir, "opus.webm").apply { writeBytes(byteArrayOf(3, 4)) }
        val outputFile = File(tempDir, "fallback.mp4")
        var capturedArgs: List<String> = emptyList()

        val failingMedia3 = object : Media3MuxDelegate {
            override suspend fun mux(videoPath: String, audioPath: String, outputPath: String) {
                throw IllegalStateException("Unsupported VP9/Opus codec in MP4 muxer")
            }

            override suspend fun remuxToMp4(inputPath: String, outputPath: String) = Unit
            override suspend fun extractAudioM4a(inputPath: String, outputPath: String) = Unit
        }
        val fakeFfmpeg = object : FfmpegBinaryRunner {
            override fun isAvailable(): Boolean = true
            override suspend fun execute(args: List<String>, timeoutSeconds: Long): Result<Unit> {
                capturedArgs = args
                File(args.last()).writeBytes(byteArrayOf(9, 8, 7, 6, 5))
                return Result.success(Unit)
            }
        }

        val processor = MediaPostProcessorImpl(
            media3MuxDelegate = failingMedia3,
            ffmpegBinaryRunner = fakeFfmpeg,
            webpImageConverter = WebpImageConverter(UnconfinedTestDispatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val result = processor.muxVideoAndAudio(
            videoPath = videoFile.absolutePath,
            audioPath = audioFile.absolutePath,
            outputPath = outputFile.absolutePath,
        )

        assertTrue(result.isSuccess)
        val output = result.getOrThrow()
        assertEquals(MediaProcessEngine.FFMPEG_BINARY, output.engine)
        assertEquals("video/mp4", output.mimeType)
        assertTrue(capturedArgs.contains("-movflags"))
        assertTrue(capturedArgs.contains("+faststart"))
    }

    @Test
    fun `extractAudio supports mp3 via FFmpeg and fails gracefully without binary`() = runTest {
        val source = File(tempDir, "clip.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val mp3Out = File(tempDir, "audio.mp3")

        val noOpMedia3 = object : Media3MuxDelegate {
            override suspend fun mux(videoPath: String, audioPath: String, outputPath: String) = Unit
            override suspend fun remuxToMp4(inputPath: String, outputPath: String) = Unit
            override suspend fun extractAudioM4a(inputPath: String, outputPath: String) {
                File(outputPath).writeBytes(byteArrayOf(7, 7, 7))
            }
        }
        val missingFfmpeg = object : FfmpegBinaryRunner {
            override fun isAvailable(): Boolean = false
            override suspend fun execute(args: List<String>, timeoutSeconds: Long) = Result.success(Unit)
        }

        val processor = MediaPostProcessorImpl(
            media3MuxDelegate = noOpMedia3,
            ffmpegBinaryRunner = missingFfmpeg,
            webpImageConverter = WebpImageConverter(UnconfinedTestDispatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val mp3Failure = processor.extractAudio(source.absolutePath, mp3Out.absolutePath, "mp3")
        assertTrue(mp3Failure.isFailure)
        assertTrue(mp3Failure.exceptionOrNull() is UnsupportedOperationException)

        val m4aOut = File(tempDir, "audio.m4a")
        val m4aResult = processor.extractAudio(source.absolutePath, m4aOut.absolutePath, "m4a")
        assertTrue(m4aResult.isSuccess)
        assertEquals(MediaProcessEngine.MEDIA3_TRANSFORMER, m4aResult.getOrThrow().engine)
        assertEquals("audio/mp4", m4aResult.getOrThrow().mimeType)
    }

    @Test
    fun `convertWebpImage writes valid JPEG and PNG outputs`() = runTest {
        val inputImg = File(tempDir, "sample.webp")
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(255, 94, 19))
        }
        FileOutputStream(inputImg).use { fos ->
            @Suppress("DEPRECATION")
            val ok = bmp.compress(Bitmap.CompressFormat.WEBP, 90, fos)
            assertTrue(ok)
        }
        bmp.recycle()

        val noOpMedia3 = object : Media3MuxDelegate {
            override suspend fun mux(videoPath: String, audioPath: String, outputPath: String) = Unit
            override suspend fun remuxToMp4(inputPath: String, outputPath: String) = Unit
            override suspend fun extractAudioM4a(inputPath: String, outputPath: String) = Unit
        }
        val missingFfmpeg = object : FfmpegBinaryRunner {
            override fun isAvailable(): Boolean = false
            override suspend fun execute(args: List<String>, timeoutSeconds: Long) = Result.success(Unit)
        }

        val processor = MediaPostProcessorImpl(
            media3MuxDelegate = noOpMedia3,
            ffmpegBinaryRunner = missingFfmpeg,
            webpImageConverter = WebpImageConverter(UnconfinedTestDispatcher()),
            ioDispatcher = UnconfinedTestDispatcher(),
        )

        val jpgOut = File(tempDir, "converted.jpg")
        val jpgResult = processor.convertWebpImage(
            inputPath = inputImg.absolutePath,
            outputPath = jpgOut.absolutePath,
            targetFormat = ImageConvertFormat.JPEG,
        )
        assertTrue(jpgResult.isSuccess)
        assertEquals("image/jpeg", jpgResult.getOrThrow().mimeType)
        assertEquals(MediaProcessEngine.ANDROID_IMAGE_FRAMEWORK, jpgResult.getOrThrow().engine)
        assertTrue(jpgOut.exists() && jpgOut.length() > 0L)

        val pngOut = File(tempDir, "converted.png")
        val pngResult = processor.convertWebpImage(
            inputPath = inputImg.absolutePath,
            outputPath = pngOut.absolutePath,
            targetFormat = ImageConvertFormat.PNG,
        )
        assertTrue(pngResult.isSuccess)
        assertEquals("image/png", pngResult.getOrThrow().mimeType)
        assertTrue(pngOut.exists() && pngOut.length() > 0L)
    }
}
