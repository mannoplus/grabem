package com.grabem.app.share

import android.content.Context
import android.content.Intent
import com.grabem.app.MainActivity
import com.grabem.core.domain.player.BrowserHandoffPayload
import com.grabem.core.domain.player.PipFallbackReason
import com.grabem.core.domain.player.SharedMediaPayload
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Shared intent contract for handing off either an extracted [SharedMediaPayload] (Mode A)
 * or an unextracted URL (Mode B) to [MainActivity]'s Grab'em Browser tab.
 */
object BrowserHandoffContract {

    const val ACTION_OPEN_IN_GRAB_BROWSER = "com.grabem.app.action.OPEN_IN_GRAB_BROWSER"
    const val EXTRA_TARGET_URL = "extra_target_url"
    const val EXTRA_MEDIA_PAYLOAD = "extra_media_payload"
    const val EXTRA_INITIAL_POSITION_MS = "extra_initial_position_ms"
    const val EXTRA_INITIAL_SLIDE_INDEX = "extra_initial_slide_index"
    const val EXTRA_FALLBACK_REASON = "extra_fallback_reason"
    const val EXTRA_AUTO_DOWNLOAD = "extra_auto_download"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encodePayload(payload: SharedMediaPayload): String = json.encodeToString(payload)

    fun decodePayload(raw: String?): SharedMediaPayload? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<SharedMediaPayload>(raw) }.getOrNull()
    }

    fun createBrowserFallbackIntent(
        context: Context,
        targetUrl: String? = null,
        mediaPayload: SharedMediaPayload? = null,
        initialPositionMs: Long = 0L,
        initialSlideIndex: Int = 0,
        fallbackReason: PipFallbackReason,
        autoDownload: Boolean = false,
    ): Intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_OPEN_IN_GRAB_BROWSER
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (!targetUrl.isNullOrBlank()) {
            putExtra(EXTRA_TARGET_URL, targetUrl)
        }
        if (mediaPayload != null) {
            putExtra(EXTRA_MEDIA_PAYLOAD, encodePayload(mediaPayload))
        }
        putExtra(EXTRA_INITIAL_POSITION_MS, initialPositionMs.coerceAtLeast(0L))
        putExtra(EXTRA_INITIAL_SLIDE_INDEX, initialSlideIndex.coerceAtLeast(0))
        putExtra(EXTRA_FALLBACK_REASON, fallbackReason.name)
        putExtra(EXTRA_AUTO_DOWNLOAD, autoDownload)
    }

    fun parseHandoff(intent: Intent?): BrowserHandoffPayload? {
        if (intent == null) return null
        if (intent.action != ACTION_OPEN_IN_GRAB_BROWSER) return null
        val targetUrl = intent.getStringExtra(EXTRA_TARGET_URL)?.takeIf { it.isNotBlank() }
        val payload = decodePayload(intent.getStringExtra(EXTRA_MEDIA_PAYLOAD))
        if (targetUrl == null && payload == null) return null
        val reason = intent.getStringExtra(EXTRA_FALLBACK_REASON)
            ?.let { raw -> runCatching { PipFallbackReason.valueOf(raw) }.getOrNull() }
        val posMs = intent.getLongExtra(EXTRA_INITIAL_POSITION_MS, 0L).coerceAtLeast(0L)
        val slideIdx = intent.getIntExtra(EXTRA_INITIAL_SLIDE_INDEX, 0).coerceAtLeast(0)
        val autoDl = intent.getBooleanExtra(EXTRA_AUTO_DOWNLOAD, false)
        return BrowserHandoffPayload(
            targetUrl = targetUrl,
            mediaPayload = payload,
            initialPositionMs = posMs,
            initialSlideIndex = slideIdx,
            fallbackReason = reason,
            autoDownload = autoDl,
        )
    }
}
