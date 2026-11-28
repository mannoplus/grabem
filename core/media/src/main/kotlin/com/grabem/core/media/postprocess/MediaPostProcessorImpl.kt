package com.grabem.core.media.postprocess

import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.media.ImageConvertFormat
import com.grabem.core.domain.media.MediaPostProcessor
import com.grabem.core.domain.media.MediaProcessEngine
import com.grabem.core.domain.media.MediaProcessOutput
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * 3-Tier Hybrid Media Post-Processor:
 * - Tier 1: AndroidX Media3 Transformer (lossless transmux & audio track extraction to `.m4a`).
 * - Tier 2: Android ImageDecoder / BitmapFactory (`.webp` -> `.jpg` / `.png`).
 * - Tier 3: Optional 16 KB-aligned FFmpeg binary CLI fallback for `.mp3` encoding or unsupported containers.
 */
@Singleton
class MediaPostProcessorImpl @Inject constructor(
    private val media3MuxDelegate: Media3MuxDelegate,
    private val ffmpegBinaryRunner: FfmpegBinaryRunner,
    private val webpImageConverter: WebpImageConverter,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MediaPostProcessor {

    override suspend fun muxVideoAndAudio(
        videoPath: String,
        audioPath: String,
        outputPath: String,
    ): Result<MediaProcessOutput> = withContext(ioDispatcher) {
        val videoFile = File(videoPath)
        val audioFile = File(audioPath)
        if (!videoFile.exists() || !audioFile.exists()) {
            return@withContext Result.failure(
                IllegalArgumentException("Missing input track for muxing (video=${videoFile.exists()}, audio=${audioFile.exists()})"),
            )
        }

        val tier1 = runCatching {
            media3MuxDelegate.mux(videoPath, audioPath, outputPath)
            verifyOutputFile(outputPath, "video/mp4", MediaProcessEngine.MEDIA3_TRANSFORMER)
        }
        if (tier1.isSuccess) return@withContext tier1

        if (ffmpegBinaryRunner.isAvailable()) {
            val args = listOf(
                "-y",
                "-i", videoPath,
                "-i", audioPath,
                "-c", "copy",
                "-movflags", "+faststart",
                outputPath,
            )
            return@withContext runCatching {
                ffmpegBinaryRunner.execute(args).getOrThrow()
                verifyOutputFile(outputPath, "video/mp4", MediaProcessEngine.FFMPEG_BINARY)
            }
        }

        tier1
    }

    override suspend fun remuxToMp4(
        inputPath: String,
        outputPath: String,
    ): Result<MediaProcessOutput> = withContext(ioDispatcher) {
        if (!File(inputPath).exists()) {
            return@withContext Result.failure(IllegalArgumentException("Missing input media: $inputPath"))
        }

        val tier1 = runCatching {
            media3MuxDelegate.remuxToMp4(inputPath, outputPath)
            verifyOutputFile(outputPath, "video/mp4", MediaProcessEngine.MEDIA3_TRANSFORMER)
        }
        if (tier1.isSuccess) return@withContext tier1

        if (ffmpegBinaryRunner.isAvailable()) {
            val args = listOf(
                "-y",
                "-i", inputPath,
                "-c", "copy",
                "-movflags", "+faststart",
                outputPath,
            )
            return@withContext runCatching {
                ffmpegBinaryRunner.execute(args).getOrThrow()
                verifyOutputFile(outputPath, "video/mp4", MediaProcessEngine.FFMPEG_BINARY)
            }
        }

        tier1
    }

    override suspend fun extractAudio(
        inputPath: String,
        outputPath: String,
        targetFormat: String,
    ): Result<MediaProcessOutput> = withContext(ioDispatcher) {
        if (!File(inputPath).exists()) {
            return@withContext Result.failure(IllegalArgumentException("Missing input media: $inputPath"))
        }

        val normalizedFmt = targetFormat.trim().lowercase(Locale.US)
        if (normalizedFmt == "mp3") {
            if (!ffmpegBinaryRunner.isAvailable()) {
                return@withContext Result.failure(
                    UnsupportedOperationException(
                        "MP3 encoding requires the optional 16 KB-aligned FFmpeg engine binary; use M4A for pure Android Media3 extraction",
                    ),
                )
            }
            val args = listOf(
                "-y",
                "-i", inputPath,
                "-vn",
                "-c:a", "libmp3lame",
                "-q:a", "2",
                outputPath,
            )
            return@withContext runCatching {
                ffmpegBinaryRunner.execute(args).getOrThrow()
                verifyOutputFile(outputPath, "audio/mpeg", MediaProcessEngine.FFMPEG_BINARY)
            }
        }

        // Default `.m4a` extraction uses Tier-1 Media3 Transformer first, then FFmpeg copy fallback.
        val tier1 = runCatching {
            media3MuxDelegate.extractAudioM4a(inputPath, outputPath)
            verifyOutputFile(outputPath, "audio/mp4", MediaProcessEngine.MEDIA3_TRANSFORMER)
        }
        if (tier1.isSuccess) return@withContext tier1

        if (ffmpegBinaryRunner.isAvailable()) {
            val args = listOf(
                "-y",
                "-i", inputPath,
                "-vn",
                "-c:a", "aac",
                "-b:a", "192k",
                outputPath,
            )
            return@withContext runCatching {
                ffmpegBinaryRunner.execute(args).getOrThrow()
                verifyOutputFile(outputPath, "audio/mp4", MediaProcessEngine.FFMPEG_BINARY)
            }
        }

        tier1
    }

    override suspend fun convertWebpImage(
        inputPath: String,
        outputPath: String,
        targetFormat: ImageConvertFormat,
        quality: Int,
    ): Result<MediaProcessOutput> = runCatching {
        val outFile = webpImageConverter.convert(
            inputPath = inputPath,
            outputPath = outputPath,
            targetFormat = targetFormat,
            quality = quality,
        )
        val mime = if (targetFormat == ImageConvertFormat.PNG) "image/png" else "image/jpeg"
        verifyOutputFile(outFile.absolutePath, mime, MediaProcessEngine.ANDROID_IMAGE_FRAMEWORK)
    }

    private fun verifyOutputFile(
        outputPath: String,
        mimeType: String,
        engine: MediaProcessEngine,
    ): MediaProcessOutput {
        val file = File(outputPath)
        check(file.exists() && file.length() > 0L) {
            "Post-processed output file missing or empty: $outputPath"
        }
        return MediaProcessOutput(
            outputPath = file.absolutePath,
            mimeType = mimeType,
            fileSizeBytes = file.length(),
            engine = engine,
        )
    }
}
