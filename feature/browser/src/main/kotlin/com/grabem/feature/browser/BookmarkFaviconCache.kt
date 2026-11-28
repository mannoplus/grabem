package com.grabem.feature.browser

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Persists Chromium-decoded favicons per normalized domain in app files storage and provides
 * standardized remote favicon lookup URLs for unvisited bookmarks.
 */
internal object BookmarkFaviconCache {

    private const val DIR_NAME = "bookmark_favicons"
    private const val REMOTE_FAVICON_SIZE = 128

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    fun normalizeHost(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val parsedHost = runCatching {
            val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            URI(candidate).host
        }.getOrNull().orEmpty()
        return parsedHost.lowercase().removePrefix("www.")
    }

    fun cachedIconFile(context: Context, url: String): File? {
        val host = normalizeHost(url)
        if (host.isEmpty()) return null
        val file = File(File(context.filesDir, DIR_NAME), "${safeFileStem(host)}.png")
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun buildRemoteFaviconUrl(url: String): String? {
        val host = normalizeHost(url)
        if (host.isEmpty() || !host.contains(".")) return null
        val encodedPageUrl = URLEncoder.encode("https://$host", StandardCharsets.UTF_8.name())
        return "https://t2.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=$encodedPageUrl&size=$REMOTE_FAVICON_SIZE"
    }

    fun saveBitmapAsync(context: Context, url: String?, bitmap: Bitmap?) {
        if (url.isNullOrBlank() || bitmap == null || bitmap.isRecycled) return
        val host = normalizeHost(url)
        if (host.isEmpty()) return
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
        val appContext = context.applicationContext
        ioScope.launch {
            runCatching {
                val dir = File(appContext.filesDir, DIR_NAME).apply { mkdirs() }
                val target = File(dir, "${safeFileStem(host)}.png")
                val tmp = File(dir, "${safeFileStem(host)}.png.tmp")
                FileOutputStream(tmp).use { out ->
                    copy.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (tmp.renameTo(target)) {
                    _version.update { it + 1L }
                } else {
                    tmp.delete()
                }
            }
            copy.recycle()
        }
    }

    internal fun safeFileStem(host: String): String =
        host.lowercase().replace(Regex("[^a-z0-9.-]"), "_")
}
