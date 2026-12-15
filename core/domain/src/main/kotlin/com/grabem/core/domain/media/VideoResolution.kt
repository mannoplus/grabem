package com.grabem.core.domain.media

import java.util.Locale

/**
 * A single selectable row inside the pre-download resolution picker.
 *
 * @param label Human readable quality label (e.g. `1080p` or `Best Available`).
 * @param height Target vertical resolution in pixels, or `null` for the adaptive best row.
 * @param isAvailable Whether the active source actually exposes this resolution.
 * @param isDefault Whether this row matches the saved default from Settings.
 */
data class ResolutionOption(
    val label: String,
    val height: Int?,
    val isAvailable: Boolean,
    val isDefault: Boolean,
    val subtitle: String? = null,
)

/**
 * Immutable state for the pre-download resolution sheet, shared by the in-app browser player
 * and the Detected Media Streams bottom sheet.
 */
data class ResolutionPickerModel(
    val title: String,
    val options: List<ResolutionOption>,
    val selectedIndex: Int,
) {
    val selectedOption: ResolutionOption?
        get() = options.getOrNull(selectedIndex)
}

/**
 * Pure resolution inference + preset catalog used to build the pre-download quality picker.
 *
 * Resolution is inferred from stream URLs because WebView sniffing only exposes adaptive
 * manifests and CDN asset links, not decoded stream metadata. Unrecognised URLs degrade to the
 * honest `Best Available` row instead of inventing a quality.
 */
object VideoResolutionCatalog {

    const val BEST_AVAILABLE_LABEL = "Best Available"

    val PRESET_HEIGHTS: List<Int> = listOf(2160, 1080, 720, 480)

    private val PATTERNS: List<Regex> = listOf(
        Regex("""(?:^|[^0-9])(\d{3,4})p(?:[^a-zA-Z0-9]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^0-9])(\d{3,4})x(\d{3,4})(?:[^0-9]|$)"""),
        Regex("""(?:height|quality|res|size|h)=(\d{3,4})""", RegexOption.IGNORE_CASE),
        Regex("""[/_\-](\d{3,4})[/_\-.?&]"""),
    )

    /**
     * Infers the vertical resolution encoded in a media URL or filename hint.
     * Returns `null` when the URL carries no reliable resolution signal.
     */
    fun inferHeight(url: String, filenameHint: String = ""): Int? {
        val haystack = "$url $filenameHint"
        val candidates = buildList {
            PATTERNS.forEachIndexed { index, pattern ->
                pattern.findAll(haystack).forEach { match ->
                    val raw = if (index == 1) {
                        // `1920x1080`: the vertical resolution is the second capture group.
                        match.groupValues.getOrNull(2) ?: match.groupValues[1]
                    } else {
                        match.groupValues[1]
                    }
                    raw.toIntOrNull()?.let(::add)
                }
            }
        }
        return candidates
            .map(::normalizeHeight)
            .filter { it in MIN_TRACKED_HEIGHT..MAX_TRACKED_HEIGHT }
            .maxOrNull()
    }

    fun labelForHeight(height: Int?): String =
        height?.let { "${normalizeHeight(it)}p" } ?: BEST_AVAILABLE_LABEL

    /**
     * Builds the picker rows in a stable order (`2160p`, `1080p`, `720p`, `480p`, `Best Available`).
     *
     * Preset rows are enabled only when the source exposes that exact height. When nothing was
     * detected every preset stays disabled and only `Best Available` is selectable, which keeps the
     * UI truthful instead of offering qualities the CDN cannot deliver.
     */
    fun buildOptions(
        detectedHeights: Set<Int>,
        defaultLabel: String,
    ): List<ResolutionOption> {
        val normalized = detectedHeights.map(::normalizeHeight).toSet()
        val anyDetected = normalized.isNotEmpty()

        val presets = PRESET_HEIGHTS.map { height ->
            val available = height in normalized
            ResolutionOption(
                label = "${height}p",
                height = height,
                isAvailable = available,
                isDefault = matchesDefault(defaultLabel, height),
                subtitle = when {
                    !anyDetected -> "Not detected in this stream"
                    available -> "Detected stream variant"
                    else -> "Not detected in this stream"
                },
            )
        }

        val bestHeight = normalized.maxOrNull()
        val best = ResolutionOption(
            label = BEST_AVAILABLE_LABEL,
            height = bestHeight,
            isAvailable = true,
            isDefault = bestHeight == null || !presets.any { it.isAvailable && it.isDefault },
            subtitle = bestHeight?.let { "Highest detected · up to ${it}p" }
                ?: "Highest quality available from this source",
        )

        return presets + best
    }

    /** Index that should be preselected: saved default when detected, otherwise `Best Available`. */
    fun defaultSelectedIndex(options: List<ResolutionOption>): Int {
        if (options.isEmpty()) return 0
        val savedDefault = options.indexOfFirst { it.isDefault && it.isAvailable }
        if (savedDefault >= 0) return savedDefault
        val best = options.indexOfFirst { it.label == BEST_AVAILABLE_LABEL }
        return if (best >= 0) best else options.lastIndex
    }

    /**
     * Quality label recorded on the queued download item. `Best Available` resolves to the item's
     * own detected height so the Vault never claims a resolution the file does not have.
     */
    fun qualityLabelFor(option: ResolutionOption?, itemHeight: Int?): String = when {
        option == null -> labelForHeight(itemHeight)
        option.label == BEST_AVAILABLE_LABEL -> labelForHeight(itemHeight)
        else -> option.label
    }

    fun buildPicker(
        title: String,
        variants: List<ResolutionVariant>,
        defaultLabel: String,
    ): ResolutionPickerModel {
        val heights = variants.mapNotNull { it.height }.toSet()
        val options = buildOptions(heights, defaultLabel)
        return ResolutionPickerModel(
            title = title,
            options = options,
            selectedIndex = defaultSelectedIndex(options),
        )
    }

    fun select(model: ResolutionPickerModel, index: Int): ResolutionPickerModel {
        val option = model.options.getOrNull(index) ?: return model
        if (!option.isAvailable) return model
        return model.copy(selectedIndex = index)
    }

    private fun matchesDefault(defaultLabel: String, height: Int): Boolean {
        val trimmed = defaultLabel.trim()
        if (trimmed.equals("best", ignoreCase = true) ||
            trimmed.equals(BEST_AVAILABLE_LABEL, ignoreCase = true)
        ) {
            return false
        }
        val target = trimmed.filter { it.isDigit() }.toIntOrNull() ?: return false
        return normalizeHeight(target) == height
    }

    private fun normalizeHeight(raw: Int): Int = when {
        raw >= 2000 -> 2160
        raw >= 1400 -> 1440
        raw >= 1000 -> 1080
        raw >= 700 -> 720
        raw >= 460 -> 480
        raw >= 340 -> 360
        else -> raw
    }

    /**
     * Groups the same asset exposed at several qualities (e.g. `clip_720.mp4` and `clip_1080.mp4`)
     * into one variant family, so a quality choice maps to a real URL instead of only a label.
     */
    fun contentKey(url: String): String {
        val base = url.substringBefore('#').substringBefore('?').lowercase(Locale.US)
        return base.split('/').joinToString("/") { segment ->
            if (inferHeight(segment) == null) return@joinToString segment
            segment
                .replace(DIMENSION_TOKEN, "")
                .replace(SUFFIX_TOKEN, "")
                .replace(BARE_TOKEN) { match ->
                    val value = match.value.toIntOrNull()
                    if (value != null && value in COMMON_HEIGHTS) "" else match.value
                }
                .replace(REPEATED_SEPARATORS, "_")
        }
    }

    /**
     * Picks the real candidate that satisfies [option].
     *
     * `Best Available` returns the highest detected variant. A preset returns an exact height
     * match when present, otherwise the highest variant at or below the requested height.
     */
    fun selectCandidate(
        candidates: List<ResolutionCandidate>,
        option: ResolutionOption?,
    ): ResolutionCandidate? {
        if (candidates.isEmpty()) return null
        val best = candidates.maxByOrNull { it.height ?: 0 } ?: candidates.first()
        if (option == null || option.label == BEST_AVAILABLE_LABEL) return best
        val target = option.height ?: return best
        candidates.firstOrNull { it.height == target }?.let { return it }
        candidates
            .filter { (it.height ?: 0) in 1..target }
            .maxByOrNull { it.height ?: 0 }
            ?.let { return it }
        // Every variant is larger than the request: fall back to the cheapest available option
        // instead of silently upgrading the person to the heaviest file.
        return candidates
            .filter { (it.height ?: 0) > target }
            .minByOrNull { it.height ?: 0 }
            ?: best
    }

    private val DIMENSION_TOKEN = Regex("""\d{3,4}x\d{3,4}""")
    private val SUFFIX_TOKEN = Regex("""\d{3,4}p""", RegexOption.IGNORE_CASE)
    private val BARE_TOKEN = Regex("""(?<![0-9])\d{3,4}(?![0-9])""")
    private val REPEATED_SEPARATORS = Regex("""[_\-.]{2,}""")
    private val COMMON_HEIGHTS = setOf(144, 240, 360, 480, 540, 576, 720, 1080, 1440, 2160, 4320)

    private const val MIN_TRACKED_HEIGHT = 144
    private const val MAX_TRACKED_HEIGHT = 4320
}

/**
 * Minimal projection of a downloadable stream used for resolution selection. Kept independent
 * from any feature model so both the browser sniffer and the floating player can reuse it.
 */
data class ResolutionCandidate(
    val url: String,
    val height: Int?,
    val contentKey: String = VideoResolutionCatalog.contentKey(url),
) {
    companion object {
        fun fromUrl(url: String, filenameHint: String = ""): ResolutionCandidate =
            ResolutionCandidate(
                url = url,
                height = VideoResolutionCatalog.inferHeight(url, filenameHint),
            )
    }
}

/** A detected downloadable variant with an optional known resolution. */
data class ResolutionVariant(
    val height: Int?,
    val label: String,
    val url: String,
) {
    companion object {
        fun fromUrl(url: String, filenameHint: String = ""): ResolutionVariant {
            val height = VideoResolutionCatalog.inferHeight(url, filenameHint)
            return ResolutionVariant(
                height = height,
                label = VideoResolutionCatalog.labelForHeight(height),
                url = url,
            )
        }
    }
}
