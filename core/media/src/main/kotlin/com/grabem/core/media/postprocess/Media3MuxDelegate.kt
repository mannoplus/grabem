package com.grabem.core.media.postprocess

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Abstraction over Tier-1 AndroidX Media3 [Transformer] muxing/remuxing/audio-extraction.
 */
interface Media3MuxDelegate {
    suspend fun mux(videoPath: String, audioPath: String, outputPath: String)
    suspend fun remuxToMp4(inputPath: String, outputPath: String)
    suspend fun extractAudioM4a(inputPath: String, outputPath: String)
}

@Singleton
@OptIn(UnstableApi::class)
class Media3MuxDelegateImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : Media3MuxDelegate {

    override suspend fun mux(videoPath: String, audioPath: String, outputPath: String) {
        val videoItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(videoPath))))
            .setRemoveAudio(true)
            .build()
        val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(audioPath))))
            .setRemoveVideo(true)
            .build()

        val composition = Composition.Builder(
            listOf(
                EditedMediaItemSequence.Builder(videoItem).build(),
                EditedMediaItemSequence.Builder(audioItem).build(),
            ),
        )
            .setTransmuxVideo(true)
            .setTransmuxAudio(true)
            .build()

        runComposition(composition, outputPath)
    }

    override suspend fun remuxToMp4(inputPath: String, outputPath: String) {
        val mediaItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(inputPath))))
            .build()
        val composition = Composition.Builder(
            listOf(EditedMediaItemSequence.Builder(mediaItem).build()),
        )
            .setTransmuxVideo(true)
            .setTransmuxAudio(true)
            .build()

        runComposition(composition, outputPath)
    }

    override suspend fun extractAudioM4a(inputPath: String, outputPath: String) {
        val audioOnlyItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(File(inputPath))))
            .setRemoveVideo(true)
            .build()
        val composition = Composition.Builder(
            listOf(EditedMediaItemSequence.Builder(audioOnlyItem).build()),
        )
            .setTransmuxAudio(true)
            .build()

        runComposition(composition, outputPath)
    }

    private suspend fun runComposition(composition: Composition, outputPath: String) {
        val outFile = File(outputPath)
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val transformer = Transformer.Builder(context)
                    .setLooper(Looper.getMainLooper())
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(
                                composition: Composition,
                                exportResult: ExportResult,
                            ) {
                                if (continuation.isActive) {
                                    continuation.resume(Unit)
                                }
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                outFile.delete()
                                if (continuation.isActive) {
                                    continuation.resumeWithException(exportException)
                                }
                            }
                        },
                    )
                    .build()

                continuation.invokeOnCancellation {
                    transformer.cancel()
                    outFile.delete()
                }
                transformer.start(composition, outputPath)
            }
        }
    }
}
