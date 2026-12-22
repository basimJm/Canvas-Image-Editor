package com.gitkmp.canvasimage

/**
 * Top-level, immutable SDK configuration. Every property has a sensible default.
 *
 * Instances are created with the DSL, which keeps the API source- and binary-compatible when
 * new options are added:
 *
 * ```
 * val config = CanvasImageConfig {
 *     features = setOf(EditorFeature.Crop, EditorFeature.Filters)
 *     export = ExportConfig(ExportFormat.Png)
 * }
 * ```
 */
public class CanvasImageConfig private constructor(
    public val features: Set<EditorFeature>,
    public val crop: CropConfig,
    public val export: ExportConfig,
    public val sizeLimits: ImageSizeLimits,
    public val sources: ImageSourceConfig,
    public val theme: CanvasImageTheme,
) {
    /** Returns whether [feature] is enabled. */
    public fun isEnabled(feature: EditorFeature): Boolean = feature in features

    /** Mutable builder used by the [CanvasImageConfig] DSL. */
    public class Builder internal constructor() {
        public var features: Set<EditorFeature> = EditorFeature.entries.toSet()
        public var crop: CropConfig = CropConfig()
        public var export: ExportConfig = ExportConfig()
        public var sizeLimits: ImageSizeLimits = ImageSizeLimits()
        public var sources: ImageSourceConfig = ImageSourceConfig()
        public var theme: CanvasImageTheme = CanvasImageTheme.Dark
        internal fun build(): CanvasImageConfig {
            val enabled = features.toSet()
            require(enabled.isNotEmpty()) { "At least one editor feature must be enabled" }
            return CanvasImageConfig(enabled, crop, export, sizeLimits, sources, theme)
        }
    }

    public companion object {
        /** Default configuration: all features, JPEG q90, gallery + camera, single selection. */
        public val Default: CanvasImageConfig = CanvasImageConfig {}
    }
}

/** Builds a [CanvasImageConfig]. Throws [IllegalArgumentException] if the configuration is invalid. */
public fun CanvasImageConfig(block: CanvasImageConfig.Builder.() -> Unit): CanvasImageConfig =
    CanvasImageConfig.Builder().apply(block).build()
