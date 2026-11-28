package com.grabem.core.media.player

import android.util.Rational
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import com.grabem.core.domain.player.VideoGeometry
import com.grabem.core.domain.player.VideoOrientation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Analyzes Media3 [VideoSize] events into normalized [VideoGeometry] (accounting for anamorphic
 * `pixelWidthHeightRatio`) and provides PiP-safe clamped aspect ratios (`[0.4184f, 2.39f]`).
 */
class VideoDimensionAnalyzer : Player.Listener {

    private val _geometry = MutableStateFlow(VideoGeometry())
    val geometry: StateFlow<VideoGeometry> = _geometry.asStateFlow()

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        _geometry.value = analyze(
            width = videoSize.width,
            height = videoSize.height,
            pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
        )
    }

    fun updateFromDimensions(width: Int, height: Int, pixelWidthHeightRatio: Float = 1f) {
        if (width <= 0 || height <= 0) return
        _geometry.value = analyze(
            width = width,
            height = height,
            pixelWidthHeightRatio = pixelWidthHeightRatio,
        )
    }

    fun reset() {
        _geometry.value = VideoGeometry()
    }

    companion object {
        const val LANDSCAPE_THRESHOLD = 1.15f
        const val PORTRAIT_THRESHOLD = 0.85f

        /** Safe Android Picture-in-Picture aspect ratio bounds (`[1/2.39, 2.39/1]`). */
        const val PIP_MIN_ASPECT_RATIO = 0.4184f
        const val PIP_MAX_ASPECT_RATIO = 2.39f
        const val DEFAULT_ASPECT_RATIO = 16f / 9f

        fun computeEffectiveRatio(
            width: Int,
            height: Int,
            pixelWidthHeightRatio: Float = 1f,
        ): Float {
            if (width <= 0 || height <= 0) return DEFAULT_ASPECT_RATIO
            val safePar = if (pixelWidthHeightRatio.isFinite() && pixelWidthHeightRatio > 0f) {
                pixelWidthHeightRatio
            } else {
                1f
            }
            val ratio = (width.toFloat() * safePar) / height.toFloat()
            return if (ratio.isFinite() && ratio > 0f) ratio else DEFAULT_ASPECT_RATIO
        }

        fun classify(aspectRatio: Float): VideoOrientation = when {
            aspectRatio > LANDSCAPE_THRESHOLD -> VideoOrientation.LANDSCAPE_WIDE
            aspectRatio < PORTRAIT_THRESHOLD -> VideoOrientation.PORTRAIT_TALL
            else -> VideoOrientation.SQUARE
        }

        fun analyze(
            width: Int,
            height: Int,
            pixelWidthHeightRatio: Float = 1f,
        ): VideoGeometry {
            if (width <= 0 || height <= 0) return VideoGeometry()
            val ratio = computeEffectiveRatio(width, height, pixelWidthHeightRatio)
            return VideoGeometry(
                width = width,
                height = height,
                aspectRatio = ratio,
                orientation = classify(ratio),
                isResolved = true,
            )
        }

        fun clampPipAspectRatio(aspectRatio: Float): Float {
            val valid = if (aspectRatio.isFinite() && aspectRatio > 0f) aspectRatio else DEFAULT_ASPECT_RATIO
            return valid.coerceIn(PIP_MIN_ASPECT_RATIO, PIP_MAX_ASPECT_RATIO)
        }

        fun toSafePipRationalPair(aspectRatio: Float): Pair<Int, Int> {
            val clamped = clampPipAspectRatio(aspectRatio)
            // 419/1000 = 0.419 (>= 1/2.39 = 0.41841), 2390/1000 = 2.390 (<= 2.39/1)
            val numerator = (clamped * 1000f).roundToInt().coerceIn(419, 2390)
            return numerator to 1000
        }

        fun toSafePipRational(aspectRatio: Float): Rational {
            val (num, den) = toSafePipRationalPair(aspectRatio)
            return Rational(num, den)
        }

        /**
         * Computes a PiP-safe rational pair strictly clamped to `[100:239, 239:100]`,
         * falling back to square `1:1` (`1000 to 1000`) when either dimension is `<= 0`.
         */
        fun toSafePipRationalPairForDimensions(width: Int, height: Int): Pair<Int, Int> {
            if (width <= 0 || height <= 0) return 1000 to 1000
            return toSafePipRationalPair(width.toFloat() / height.toFloat())
        }

        fun toSafePipRationalForDimensions(width: Int, height: Int): Rational {
            val (num, den) = toSafePipRationalPairForDimensions(width, height)
            return Rational(num, den)
        }
    }
}
