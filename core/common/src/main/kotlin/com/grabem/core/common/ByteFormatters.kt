package com.grabem.core.common

import java.util.Locale

object ByteFormatters {
    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Unknown size"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatDurationMs(durationMs: Long?): String {
        if (durationMs == null || durationMs <= 0L) return ""
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatSpeed(bytesPerSec: Float): String {
        if (bytesPerSec <= 0f) return ""
        val mbPerSec = bytesPerSec / (1024f * 1024f)
        val kbPerSec = bytesPerSec / 1024f
        return if (mbPerSec >= 0.1f) {
            String.format(Locale.US, "%.1f MB/s", mbPerSec)
        } else {
            String.format(Locale.US, "%.0f KB/s", kbPerSec)
        }
    }
}
