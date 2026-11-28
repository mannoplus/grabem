package com.grabem.core.media.player

import android.app.AppOpsManager
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Test

class PipGuardAndAspectRatioTest {

    @Test
    fun `PipAvailabilityGuard evaluates Supported, BlockedByPermission, and UnsupportedDevice`() {
        assertEquals(
            PipSupportStatus.Supported,
            PipAvailabilityGuard.evaluatePipSupport(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasPipFeature = true,
                appOpsMode = AppOpsManager.MODE_ALLOWED,
            ),
        )
        assertEquals(
            PipSupportStatus.BlockedByPermission,
            PipAvailabilityGuard.evaluatePipSupport(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasPipFeature = true,
                appOpsMode = AppOpsManager.MODE_IGNORED,
            ),
        )
        assertEquals(
            PipSupportStatus.UnsupportedDevice,
            PipAvailabilityGuard.evaluatePipSupport(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                hasPipFeature = false,
                appOpsMode = AppOpsManager.MODE_ALLOWED,
            ),
        )
        assertEquals(
            PipSupportStatus.UnsupportedDevice,
            PipAvailabilityGuard.evaluatePipSupport(
                sdkInt = Build.VERSION_CODES.N_MR1,
                hasPipFeature = true,
                appOpsMode = AppOpsManager.MODE_ALLOWED,
            ),
        )
    }

    @Test
    fun `clamps portrait, landscape, square, ultra-tall, ultra-wide, and 0x0 dimensions safely`() {
        // Portrait 4:5 (0.8)
        assertEquals(800 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(1080, 1350))
        // Portrait 9:16 (0.5625)
        assertEquals(563 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(1080, 1920))
        // Ultra-tall 9:21 (0.4285, within [0.4184, 2.39]) and 9:30 (0.3 -> clamped to 0.419)
        assertEquals(429 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(900, 2100))
        assertEquals(419 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(900, 3000))
        // Landscape 16:9 (1.778)
        assertEquals(1778 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(1920, 1080))
        // Ultra-wide 32:9 (3.555 -> clamped to 2.39)
        assertEquals(2390 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(3840, 1080))
        // Square 1:1
        assertEquals(1000 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(1080, 1080))
        // Zero-dimension fallback (0x0 -> 1:1)
        assertEquals(1000 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(0, 0))
        assertEquals(1000 to 1000, VideoDimensionAnalyzer.toSafePipRationalPairForDimensions(-10, 500))
    }
}
