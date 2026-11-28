package com.grabem.core.domain.media

enum class MediaProcessEngine {
    MEDIA3_TRANSFORMER,
    ANDROID_IMAGE_FRAMEWORK,
    FFMPEG_BINARY,
}

enum class ImageConvertFormat {
    JPEG,
    PNG,
}

data class MediaProcessOutput(
    val outputPath: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val engine: MediaProcessEngine,
)

/**
 * Post-processes downloaded raw fragments/streams into gallery-ready files:
 * Tier 1: AndroidX Media3 Transformer muxing / remuxing / M4A extraction.
 * Tier 2: Android ImageDecoder / BitmapFactory WebP -> JPG/PNG conversion with EXIF copy.
 * Tier 3: Optional 16 KB-aligned native FFmpeg binary fallback for unsupported containers or MP3.
 */
interface MediaPostProcessor {
    suspend fun muxVideoAndAudio(
        videoPath: String,
        audioPath: String,
        outputPath: String,
    ): Result<MediaProcessOutput>

    suspend fun remuxToMp4(
        inputPath: String,
        outputPath: String,
    ): Result<MediaProcessOutput>

    suspend fun extractAudio(
        inputPath: String,
        outputPath: String,
        targetFormat: String = "m4a",
    ): Result<MediaProcessOutput>

    suspend fun convertWebpImage(
        inputPath: String,
        outputPath: String,
        targetFormat: ImageConvertFormat = ImageConvertFormat.JPEG,
        quality: Int = 95,
    ): Result<MediaProcessOutput>
}
