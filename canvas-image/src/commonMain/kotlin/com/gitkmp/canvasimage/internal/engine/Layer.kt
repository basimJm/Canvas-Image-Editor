package com.gitkmp.canvasimage.internal.engine

/**
 * Annotation drawn over the edited image. All positions and sizes are normalized to the
 * cropped image (x/y in 0..1, sizes as a fraction of image width) so layers are resolution independent.
 */
internal sealed interface Layer {
    val id: Long
    val visible: Boolean
    fun withVisible(visible: Boolean): Layer
}

/** Freehand stroke. An [erase] stroke removes ink from earlier strokes in the same consecutive drawing group. */
internal data class StrokeLayer(
    override val id: Long,
    val points: List<NormPoint>,
    val colorArgb: Int,
    val widthFraction: Float,
    val erase: Boolean = false,
    override val visible: Boolean = true,
) : Layer {
    override fun withVisible(visible: Boolean) = copy(visible = visible)
}

internal enum class ShapeKind { Rectangle, Ellipse, Line, Arrow }

/** Vector shape. For [ShapeKind.Line]/[ShapeKind.Arrow] the line runs from [start] to [end]. */
internal data class ShapeLayer(
    override val id: Long,
    val kind: ShapeKind,
    val start: NormPoint,
    val end: NormPoint,
    val colorArgb: Int,
    val strokeFraction: Float,
    val filled: Boolean = false,
    override val visible: Boolean = true,
) : Layer {
    override fun withVisible(visible: Boolean) = copy(visible = visible)
}

internal enum class TextAlignment { Start, Center, End }

internal data class TextLayer(
    override val id: Long,
    val text: String,
    val center: NormPoint,
    val sizeFraction: Float,
    val colorArgb: Int,
    val alignment: TextAlignment = TextAlignment.Center,
    val bold: Boolean = false,
    val rotationDegrees: Float = 0f,
    override val visible: Boolean = true,
) : Layer {
    override fun withVisible(visible: Boolean) = copy(visible = visible)
}

/** Bitmap overlay: a user image or a sticker. [image] may carry alpha. */
internal class ImageLayer(
    override val id: Long,
    val image: PixelImage,
    val center: NormPoint,
    val widthFraction: Float,
    val rotationDegrees: Float = 0f,
    override val visible: Boolean = true,
) : Layer {
    override fun withVisible(visible: Boolean) = copy(visible = visible)

    fun copy(
        center: NormPoint = this.center,
        widthFraction: Float = this.widthFraction,
        rotationDegrees: Float = this.rotationDegrees,
        visible: Boolean = this.visible,
    ) = ImageLayer(id, image, center, widthFraction, rotationDegrees, visible)

    override fun equals(other: Any?): Boolean = other is ImageLayer && other.id == id &&
        other.image === image && other.center == center && other.widthFraction == widthFraction &&
        other.rotationDegrees == rotationDegrees && other.visible == visible

    override fun hashCode(): Int = id.hashCode()
}

internal fun Layer.withId(id: Long): Layer = when (this) {
    is StrokeLayer -> copy(id = id)
    is ShapeLayer -> copy(id = id)
    is TextLayer -> copy(id = id)
    is ImageLayer -> ImageLayer(id, image, center, widthFraction, rotationDegrees, visible)
}

/** The editor feature that must be enabled to add or change this kind of layer. */
internal val Layer.requiredFeature: com.gitkmp.canvasimage.EditorFeature
    get() = when (this) {
        is StrokeLayer -> com.gitkmp.canvasimage.EditorFeature.Drawing
        is ShapeLayer -> com.gitkmp.canvasimage.EditorFeature.Stickers
        is TextLayer -> com.gitkmp.canvasimage.EditorFeature.Text
        is ImageLayer -> com.gitkmp.canvasimage.EditorFeature.ImageOverlays
    }
