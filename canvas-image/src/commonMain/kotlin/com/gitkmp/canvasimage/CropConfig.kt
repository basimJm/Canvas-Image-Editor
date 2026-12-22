package com.gitkmp.canvasimage

/** Width-to-height ratio used by the crop tool. */
public sealed interface CropAspectRatio {
    /** No constraint; the crop rectangle can be resized freely. */
    public data object Freeform : CropAspectRatio

    /** The original image ratio. */
    public data object Original : CropAspectRatio

    /** A fixed [width] : [height] ratio, e.g. `Fixed(16, 9)`. */
    public class Fixed(public val width: Int, public val height: Int) : CropAspectRatio {
        init {
            require(width > 0 && height > 0) { "Aspect ratio components must be positive: $width:$height" }
        }

        override fun equals(other: Any?): Boolean =
            other is Fixed && other.width == width && other.height == height

        override fun hashCode(): Int = 31 * width + height

        override fun toString(): String = "Fixed($width:$height)"
    }

    public companion object {
        public val Square: CropAspectRatio = Fixed(1, 1)
        public val Ratio4x3: CropAspectRatio = Fixed(4, 3)
        public val Ratio16x9: CropAspectRatio = Fixed(16, 9)
    }
}

/** Crop tool configuration. */
public class CropConfig(
    public val defaultRatio: CropAspectRatio = CropAspectRatio.Freeform,
    public val availableRatios: List<CropAspectRatio> = listOf(
        CropAspectRatio.Freeform,
        CropAspectRatio.Original,
        CropAspectRatio.Square,
        CropAspectRatio.Ratio4x3,
        CropAspectRatio.Ratio16x9,
    ),
) {
    init {
        require(availableRatios.isNotEmpty()) { "availableRatios must not be empty" }
        require(defaultRatio in availableRatios) { "defaultRatio $defaultRatio must be one of availableRatios" }
    }
}
