package com.grabem.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ByteFormattersTest {

    @Test
    fun `formats bytes across units`() {
        assertEquals("Unknown size", ByteFormatters.formatBytes(null))
        assertEquals("Unknown size", ByteFormatters.formatBytes(0L))
        assertEquals("512 B", ByteFormatters.formatBytes(512L))
        assertEquals("12 KB", ByteFormatters.formatBytes(12 * 1024L))
        assertEquals("4.5 MB", ByteFormatters.formatBytes((4.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", ByteFormatters.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formats durations and transfer speeds cleanly`() {
        assertEquals("", ByteFormatters.formatDurationMs(null))
        assertEquals("01:42", ByteFormatters.formatDurationMs(102_000L))
        assertEquals("1:02:03", ByteFormatters.formatDurationMs(3_723_000L))
        assertEquals("8.4 MB/s", ByteFormatters.formatSpeed(8.4f * 1024f * 1024f))
        assertEquals("0.5 MB/s", ByteFormatters.formatSpeed(512f * 1024f))
        assertEquals("64 KB/s", ByteFormatters.formatSpeed(64f * 1024f))
    }
}
