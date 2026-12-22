package com.gitkmp.canvasimage.internal.engine

/** Rectangle in normalized (0..1) coordinates, independent of image resolution. */
internal data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left in 0f..1f && right in 0f..1f && top in 0f..1f && bottom in 0f..1f) { "Out of range: $this" }
        require(right > left && bottom > top) { "Empty rect: $this" }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val Full = NormRect(0f, 0f, 1f, 1f)
    }
}

internal data class NormPoint(val x: Float, val y: Float)

/**
 * Geometry edits, applied in the order crop → flip → rotate.
 * [crop] is expressed in the coordinate space of the original (unrotated, unflipped) image.
 */
internal data class Geometry(
    val crop: NormRect = NormRect.Full,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val quarterTurns: Int = 0,
    /** Cut-out applied to the final image after every other stage. */
    val shape: CropShape = CropShape.Rectangle,
) {
    init {
        require(quarterTurns in 0..3) { "quarterTurns must be in 0..3" }
    }
}

/** Tonal and color adjustments. Every value is in -1..1 (sharpness in 0..1); 0 means unchanged. */
internal data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val exposure: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val sharpness: Float = 0f,
) {
    val isIdentity: Boolean get() = this == Adjustments()
    val hasColorChange: Boolean
        get() = copy(sharpness = 0f) != Adjustments()
}

internal enum class AdjustmentKind { Brightness, Contrast, Saturation, Exposure, Temperature, Tint, Highlights, Shadows, Sharpness }

internal fun Adjustments.with(kind: AdjustmentKind, value: Float): Adjustments {
    val v = if (kind == AdjustmentKind.Sharpness) value.coerceIn(0f, 1f) else value.coerceIn(-1f, 1f)
    return when (kind) {
        AdjustmentKind.Brightness -> copy(brightness = v)
        AdjustmentKind.Contrast -> copy(contrast = v)
        AdjustmentKind.Saturation -> copy(saturation = v)
        AdjustmentKind.Exposure -> copy(exposure = v)
        AdjustmentKind.Temperature -> copy(temperature = v)
        AdjustmentKind.Tint -> copy(tint = v)
        AdjustmentKind.Highlights -> copy(highlights = v)
        AdjustmentKind.Shadows -> copy(shadows = v)
        AdjustmentKind.Sharpness -> copy(sharpness = v)
    }
}

internal enum class FilterType { Grayscale, Sepia, Vintage, BlackAndWhite, Blur, Pixelate, Vignette }

/** One step of the filter pipeline; [intensity] in 0..1 blends the effect with its input. */
internal data class FilterSpec(val type: FilterType, val intensity: Float = 1f) {
    init {
        require(intensity in 0f..1f) { "intensity must be in 0..1" }
    }
}

/** Absolute output size requested by the user; applied only at export. */
internal data class ResizeSpec(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) { "Resize target must be positive" }
    }
}

/**
 * Complete, immutable description of an edit. The original pixels are never modified; the same
 * recipe renders identically on a preview proxy and on the full-resolution source.
 *
 * [layers] are ordered bottom to top.
 */
internal data class EditRecipe(
    val geometry: Geometry = Geometry(),
    val adjustments: Adjustments = Adjustments(),
    val filters: List<FilterSpec> = emptyList(),
    val layers: List<Layer> = emptyList(),
    val resize: ResizeSpec? = null,
) {
    val isIdentity: Boolean get() = this == EditRecipe()
}
