package com.gitkmp.canvasimage

/** Encoded output format. Supported identically on Android and iOS. */
public enum class ExportFormat(public val mimeType: String) {
    Jpeg("image/jpeg"),
    Png("image/png"),
}

/**
 * Export settings.
 *
 * @param quality Compression quality 1..100. Ignored for lossless [ExportFormat.Png].
 */
public class ExportConfig(
    public val format: ExportFormat = ExportFormat.Jpeg,
    public val quality: Int = 90,
) {
    init {
        require(quality in 1..100) { "quality must be in 1..100 but was $quality" }
    }
}

/**
 * Upper bounds applied to the longest image edge, in pixels. `null` means unbounded.
 *
 * @param maxInputLongEdge Source images larger than this are downsampled on load.
 * @param maxOutputLongEdge Exported images are scaled down to fit this bound.
 */
public class ImageSizeLimits(
    public val maxInputLongEdge: Int? = DEFAULT_MAX_INPUT_LONG_EDGE,
    public val maxOutputLongEdge: Int? = null,
) {
    init {
        require(maxInputLongEdge == null || maxInputLongEdge > 0) { "maxInputLongEdge must be positive" }
        require(maxOutputLongEdge == null || maxOutputLongEdge > 0) { "maxOutputLongEdge must be positive" }
    }

    public companion object {
        public const val DEFAULT_MAX_INPUT_LONG_EDGE: Int = 8192
    }
}

/**
 * Which acquisition sources are offered and how many images may be selected.
 */
public class ImageSourceConfig(
    public val galleryEnabled: Boolean = true,
    public val cameraEnabled: Boolean = true,
    public val maxSelection: Int = 1,
) {
    init {
        require(galleryEnabled || cameraEnabled) { "At least one image source must be enabled" }
        require(maxSelection >= 1) { "maxSelection must be >= 1" }
    }

    public val allowMultiple: Boolean get() = maxSelection > 1
}
