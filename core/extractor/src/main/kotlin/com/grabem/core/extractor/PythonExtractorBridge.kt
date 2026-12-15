package com.grabem.core.extractor

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.grabem.core.common.PythonDispatcher
import com.grabem.core.extractor.dto.DownloadMediaRequest
import com.grabem.core.extractor.dto.DownloadMediaResponse
import com.grabem.core.extractor.dto.DownloadProgressEvent
import com.grabem.core.extractor.dto.ExtractorErrorCode
import com.grabem.core.extractor.dto.ExtractorErrorDto
import com.grabem.core.extractor.dto.ProbeRequest
import com.grabem.core.extractor.dto.ProbeResponse
import com.grabem.core.extractor.dto.ResolveDirectRequest
import com.grabem.core.extractor.dto.ResolveDirectResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

class ExtractorException(val error: ExtractorErrorDto) : Exception(error.message)

interface ExtractorBridge {
    suspend fun probeUrl(
        rawUrl: String,
        cookiesPath: String? = null,
        sleepMinSec: Float = 1.0f,
        sleepMaxSec: Float = 3.0f,
        timeoutSec: Int = 20,
    ): Result<ProbeResponse>

    suspend fun resolveDirectUrls(
        canonicalUrl: String,
        engineUsed: String,
        itemIndex: Int = 0,
        formatId: String? = null,
        cookiesPath: String? = null,
    ): Result<ResolveDirectResponse>

    suspend fun downloadMedia(
        jobId: String,
        canonicalUrl: String,
        formatId: String?,
        outputPartPath: String,
        cookiesPath: String? = null,
        httpHeaders: Map<String, String> = emptyMap(),
        sleepMinSec: Float = 1.0f,
        sleepMaxSec: Float = 3.0f,
        onProgress: (DownloadProgressEvent) -> Unit,
    ): Result<String>

    fun cancelJob(jobId: String)
    suspend fun getRuntimeVersions(): Result<Map<String, String>>
    suspend fun verifyOtaEngine(otaDir: String? = null): Result<Boolean>
}

@Singleton
class ActiveBridgeRegistry @Inject constructor() {
    private val flags = ConcurrentHashMap<String, AtomicBoolean>()

    fun register(jobId: String): AtomicBoolean {
        val flag = AtomicBoolean(false)
        flags[jobId] = flag
        return flag
    }

    fun cancel(jobId: String) {
        flags[jobId]?.set(true)
    }

    fun isCancelled(jobId: String): Boolean = flags[jobId]?.get() == true

    fun unregister(jobId: String) {
        flags.remove(jobId)
    }
}

/**
 * Kotlin-to-Python bridge managing lazy Chaquopy startup, OTA sys.path preparation,
 * @PythonDispatcher isolation, kotlinx.serialization contracts, and cooperative cancellation.
 */
@Singleton
class PythonExtractorBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    @PythonDispatcher private val pythonDispatcher: CoroutineDispatcher,
    private val router: SmartUrlRouter,
    private val cancelRegistry: ActiveBridgeRegistry,
) : ExtractorBridge {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun otaActivePath(): String? {
        val dir = File(context.filesDir, "py_updates/active")
        return if (dir.isDirectory) dir.absolutePath else null
    }

    private fun ensurePythonStarted(): Python {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context))
        }
        return Python.getInstance()
    }

    override suspend fun probeUrl(
        rawUrl: String,
        cookiesPath: String?,
        sleepMinSec: Float,
        sleepMaxSec: Float,
        timeoutSec: Int,
    ): Result<ProbeResponse> {
        val decision = router.route(rawUrl).getOrElse { err ->
            return Result.failure(
                ExtractorException(
                    ExtractorErrorDto(
                        code = ExtractorErrorCode.UNSUPPORTED_URL,
                        message = err.message ?: "Invalid URL",
                    ),
                ),
            )
        }
        if (decision.isDiscordExpired) {
            return Result.failure(
                ExtractorException(
                    ExtractorErrorDto(
                        code = ExtractorErrorCode.EXPIRED_CDN,
                        message = "Discord CDN link signature (ex=) has expired. Re-share from Discord.",
                        platform = "DISCORD",
                        httpStatus = 410,
                    ),
                ),
            )
        }

        val jobId = "probe-${UUID.randomUUID()}"
        cancelRegistry.register(jobId)
        val parentJob = coroutineContext[Job]
        val handle = parentJob?.invokeOnCompletion { if (it != null) cancelRegistry.cancel(jobId) }

        return try {
            withContext(pythonDispatcher) {
                coroutineContext.ensureActive()
                val py = ensurePythonStarted()
                val module = py.getModule("grabem_bridge")
                val request = ProbeRequest(
                    jobId = jobId,
                    url = decision.normalizedUrl,
                    engineHint = decision.primaryEngine.name,
                    cookiesPath = cookiesPath,
                    sleepMinSec = sleepMinSec,
                    sleepMaxSec = sleepMaxSec,
                    timeoutSec = timeoutSec,
                    otaDir = otaActivePath(),
                )
                val rawResponse = module.callAttr("probe_url", json.encodeToString(request)).toString()
                coroutineContext.ensureActive()
                val parsed = json.decodeFromString<ProbeResponse>(rawResponse)
                if (parsed.ok) {
                    Result.success(parsed)
                } else {
                    Result.failure(
                        ExtractorException(
                            parsed.error ?: ExtractorErrorDto(
                                code = ExtractorErrorCode.UNSUPPORTED_URL,
                                message = "Probe failed",
                            ),
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            handle?.dispose()
            cancelRegistry.unregister(jobId)
        }
    }

    override suspend fun resolveDirectUrls(
        canonicalUrl: String,
        engineUsed: String,
        itemIndex: Int,
        formatId: String?,
        cookiesPath: String?,
    ): Result<ResolveDirectResponse> {
        val jobId = "resolve-${UUID.randomUUID()}"
        return withContext(pythonDispatcher) {
            runCatching {
                coroutineContext.ensureActive()
                val py = ensurePythonStarted()
                val module = py.getModule("grabem_bridge")
                val request = ResolveDirectRequest(
                    jobId = jobId,
                    canonicalUrl = canonicalUrl,
                    engineUsed = engineUsed,
                    itemIndex = itemIndex,
                    formatId = formatId,
                    cookiesPath = cookiesPath,
                    otaDir = otaActivePath(),
                )
                val raw = module.callAttr("resolve_direct_urls", json.encodeToString(request)).toString()
                val parsed = json.decodeFromString<ResolveDirectResponse>(raw)
                if (!parsed.ok) {
                    throw ExtractorException(
                        parsed.error ?: ExtractorErrorDto(
                            code = ExtractorErrorCode.EXPIRED_CDN,
                            message = "Unable to resolve fresh CDN stream",
                        ),
                    )
                }
                parsed
            }
        }
    }

    override suspend fun downloadMedia(
        jobId: String,
        canonicalUrl: String,
        formatId: String?,
        outputPartPath: String,
        cookiesPath: String?,
        httpHeaders: Map<String, String>,
        sleepMinSec: Float,
        sleepMaxSec: Float,
        onProgress: (DownloadProgressEvent) -> Unit,
    ): Result<String> {
        cancelRegistry.register(jobId)
        val parentJob = coroutineContext[Job]
        val handle = parentJob?.invokeOnCompletion { if (it != null) cancelRegistry.cancel(jobId) }

        val callbackProxy = object {
            @Suppress("unused")
            fun onProgress(payloadJson: String) {
                runCatching { json.decodeFromString<DownloadProgressEvent>(payloadJson) }
                    .getOrNull()
                    ?.let(onProgress)
            }

            @Suppress("unused")
            fun isCancelled(id: String): Boolean = cancelRegistry.isCancelled(id)
        }

        return try {
            withContext(pythonDispatcher) {
                coroutineContext.ensureActive()
                val py = ensurePythonStarted()
                val module = py.getModule("grabem_bridge")
                val request = DownloadMediaRequest(
                    jobId = jobId,
                    canonicalUrl = canonicalUrl,
                    formatId = formatId,
                    outputPartPath = outputPartPath,
                    cookiesPath = cookiesPath,
                    httpHeaders = httpHeaders,
                    sleepMinSec = sleepMinSec,
                    sleepMaxSec = sleepMaxSec,
                    otaDir = otaActivePath(),
                )
                val raw = module.callAttr("download_media", json.encodeToString(request), callbackProxy).toString()
                val parsed = json.decodeFromString<DownloadMediaResponse>(raw)
                if (parsed.ok && parsed.outputPath != null) {
                    Result.success(parsed.outputPath)
                } else {
                    Result.failure(
                        ExtractorException(
                            parsed.error ?: ExtractorErrorDto(
                                code = ExtractorErrorCode.NETWORK_ERROR,
                                message = "Python download failed",
                            ),
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            handle?.dispose()
            cancelRegistry.unregister(jobId)
        }
    }

    override fun cancelJob(jobId: String) {
        cancelRegistry.cancel(jobId)
    }

    override suspend fun getRuntimeVersions(): Result<Map<String, String>> =
        withContext(pythonDispatcher) {
            runCatching {
                val py = ensurePythonStarted()
                val raw = py.getModule("grabem_bridge")
                    .callAttr("get_runtime_versions", otaActivePath())
                    .toString()
                json.decodeFromString<Map<String, String?>>(raw)
                    .mapValues { it.value ?: "" }
            }
        }

    override suspend fun verifyOtaEngine(otaDir: String?): Result<Boolean> =
        withContext(pythonDispatcher) {
            runCatching {
                val py = ensurePythonStarted()
                py.getModule("grabem_bridge")
                    .callAttr("verify_ota_engine", otaDir)
                    .toBoolean()
            }
        }
}
