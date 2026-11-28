package com.grabem.core.media.postprocess

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.grabem.core.common.IoDispatcher
import com.grabem.core.domain.media.ImageConvertFormat
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Tier-2 Android Framework image normalizer converting `.webp` downloads to `.jpg` (q=95)
 * or `.png` while copying descriptive EXIF metadata without touching pixels' orientation.
 */
@Singleton
class WebpImageConverter @Inject constructor(
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun convert(
        inputPath: String,
        outputPath: String,
        targetFormat: ImageConvertFormat = ImageConvertFormat.JPEG,
        quality: Int = DEFAULT_JPEG_QUALITY,
    ): File = withContext(ioDispatcher) {
        val srcFile = File(inputPath)
        require(srcFile.exists() && srcFile.isFile) { "Source image missing: $inputPath" }

        val bitmap = decodeSoftwareBitmap(srcFile)
            ?: error("Unable to decode image for conversion: $inputPath")

        val outFile = File(outputPath)
        outFile.parentFile?.mkdirs()
        val tempOut = File(outFile.parentFile, "${outFile.name}.converting")
        if (tempOut.exists()) tempOut.delete()

        try {
            val compressFormat = when (targetFormat) {
                ImageConvertFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageConvertFormat.PNG -> Bitmap.CompressFormat.PNG
            }
            val effectiveQuality = if (targetFormat == ImageConvertFormat.PNG) 100 else quality.coerceIn(50, 100)

            FileOutputStream(tempOut).use { fos ->
                val ok = bitmap.compress(compressFormat, effectiveQuality, fos)
                fos.fd.sync()
                check(ok) { "Bitmap.compress failed for $outputPath" }
            }

            if (targetFormat == ImageConvertFormat.JPEG) {
                copyBasicExifTags(srcFile, tempOut)
            }

            if (outFile.exists()) outFile.delete()
            check(tempOut.renameTo(outFile)) { "Failed renaming converted image to $outputPath" }
            outFile
        } finally {
            bitmap.recycle()
            if (tempOut.exists()) tempOut.delete()
        }
    }

    private fun decodeSoftwareBitmap(file: File): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull() ?: BitmapFactory.decodeFile(file.absolutePath)
        } else {
            BitmapFactory.decodeFile(file.absolutePath)
        }

    private fun copyBasicExifTags(source: File, destination: File) {
        runCatching {
            val srcExif = ExifInterface(source.absolutePath)
            val dstExif = ExifInterface(destination.absolutePath)
            var updated = false
            EXIF_TAGS_TO_PRESERVE.forEach { tag ->
                val value = srcExif.getAttribute(tag)
                if (!value.isNullOrBlank()) {
                    dstExif.setAttribute(tag, value)
                    updated = true
                }
            }
            if (updated) dstExif.saveAttributes()
        }
    }

    private companion object {
        const val DEFAULT_JPEG_QUALITY = 95
        val EXIF_TAGS_TO_PRESERVE = listOf(
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_IMAGE_DESCRIPTION,
        )
    }
}
