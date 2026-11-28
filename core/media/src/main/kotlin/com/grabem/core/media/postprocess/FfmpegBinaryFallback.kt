package com.grabem.core.media.postprocess

import android.content.Context
import android.os.Build
import com.grabem.core.common.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Tier-3 FFmpeg CLI binary fallback (16 KB-aligned NDK binary executable).
 * Zero dependency on retired `com.arthenica:ffmpeg-kit-*` Maven artifacts.
 */
interface FfmpegBinaryRunner {
    fun isAvailable(): Boolean
    suspend fun execute(args: List<String>, timeoutSeconds: Long = 120L): Result<Unit>
}

@Singleton
class ProcessFfmpegBinaryRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : FfmpegBinaryRunner {

    internal fun locateExecutable(): File? {
        val nativeDir = runCatching { context.applicationInfo?.nativeLibraryDir }.getOrNull()
        val candidates = buildList {
            if (!nativeDir.isNullOrBlank()) {
                add(File(nativeDir, "libffmpeg_bin.so"))
                add(File(nativeDir, "ffmpeg"))
            }
            add(File(context.filesDir, "bin/ffmpeg"))
        }
        return candidates.firstOrNull { it.exists() && it.isFile && it.canExecute() }
    }

    override fun isAvailable(): Boolean = locateExecutable() != null

    override suspend fun execute(args: List<String>, timeoutSeconds: Long): Result<Unit> =
        withContext(ioDispatcher) {
            runCatching {
                val binary = locateExecutable()
                    ?: error("16 KB-aligned FFmpeg binary is not installed on this device")

                val command = listOf(binary.absolutePath) + args
                val process = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start()

                val completed = awaitProcessWithTimeout(process, timeoutSeconds)
                if (!completed) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        process.destroyForcibly()
                    } else {
                        process.destroy()
                    }
                    error("FFmpeg binary timed out after ${timeoutSeconds}s")
                }

                val output = process.inputStream.bufferedReader().use { it.readText() }
                val exitCode = process.exitValue()
                require(exitCode == 0) {
                    "FFmpeg exited with status $exitCode: ${output.takeLast(400)}"
                }
            }
        }

    private fun awaitProcessWithTimeout(process: Process, timeoutSeconds: Long): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        }
        val deadlineMs = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(timeoutSeconds)
        while (System.currentTimeMillis() < deadlineMs) {
            try {
                process.exitValue()
                return true
            } catch (_: IllegalThreadStateException) {
                Thread.sleep(100L)
            }
        }
        return try {
            process.exitValue()
            true
        } catch (_: IllegalThreadStateException) {
            false
        }
    }
}
